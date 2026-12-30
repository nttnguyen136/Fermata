#!/usr/bin/env python3
"""Manage Waydroid or a disposable phone AVD and run SumiCar instrumentation."""
import argparse
import contextlib
import os
from pathlib import Path
import re
import shutil
import socket
import subprocess
import sys
import tempfile
import time

import waydroid_device

ROOT = Path(__file__).resolve().parents[1]
SDK = Path(os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT") or Path.home() / "Android/Sdk")
ADB = SDK / "platform-tools/adb"
HOME = Path(os.environ.get("XDG_CACHE_HOME", Path.home() / ".cache")) / "sumicar/avds"
NAME = "sumicar_navigation"
IMAGE = "system-images;android-35;google_apis;x86_64"
AVD_GIB = 8
STATE = HOME / "serial"
AVDMANAGER = SDK / "cmdline-tools/latest/bin/avdmanager"
ENV = dict(os.environ, ANDROID_AVD_HOME=str(HOME), ANDROID_HOME=str(SDK))


def adb(serial, *args, check=True):
    return subprocess.run([ADB, "-s", serial, *args], capture_output=True, text=True,
                          check=check, timeout=12).stdout.strip()


def devices():
    lines = subprocess.check_output([ADB, "devices"], text=True, timeout=15).splitlines()
    return [fields[0] for line in lines if len(fields := line.split()) >= 2 and fields[1] == "device"]


def select_device(backend, serial=None):
    if backend == "waydroid":
        local = waydroid_device.address(waydroid_device.wake())
        matches = []
        if local in devices() and adb(local, "shell", "getprop", "waydroid.tools_version", check=False):
            matches.append(local)
    else:
        if not serial and STATE.exists():
            serial = STATE.read_text().strip()
        matches = [device for device in devices() if device.startswith("emulator-")]
    if serial:
        if serial not in matches:
            raise RuntimeError(f"{serial} is not a connected {backend} device")
        return serial
    if len(matches) > 1:
        raise RuntimeError(f"Multiple {backend} devices. Select one with --serial")
    return matches[0] if matches else None


def free_port():
    taken = devices()
    for port in range(5554, 5585, 2):
        if f"emulator-{port}" in taken:
            continue
        with socket.socket() as console, socket.socket() as transport:
            try:
                console.bind(("127.0.0.1", port))
                transport.bind(("127.0.0.1", port + 1))
                return port
            except OSError:
                continue
    raise RuntimeError("No free emulator port pair in 5554–5585")


def wait_ready(serial, process=None):
    deadline = time.monotonic() + 180
    while time.monotonic() < deadline:
        if process and process.poll() is not None:
            raise RuntimeError(f"Emulator exited. See {HOME}/emulator.log")
        if (adb(serial, "shell", "getprop", "sys.boot_completed", check=False) == "1"
                and adb(serial, "shell", "pm", "path", "android", check=False).startswith("package:")
                and adb(serial, "shell", "am", "get-started-user-state", "0", check=False) == "RUNNING_UNLOCKED"):
            return
        time.sleep(2)
    raise RuntimeError(f"{serial} not ready after 180s. Check adb devices and the emulator log")


def owned(serial):
    return adb(serial, "emu", "avd", "name", check=False).splitlines()[:1] == [NAME]


def release_temp_root():
    return Path(os.environ.get("SUMICAR_TEST_TMPDIR") or ROOT / "build").resolve()


def check_release_avd():
    root = release_temp_root()
    # The default build directory is created by the build, including on a fresh clone.
    if not os.environ.get("SUMICAR_TEST_TMPDIR"):
        root.mkdir(exist_ok=True)
    with tempfile.TemporaryDirectory(dir=root) as temp:
        if shutil.disk_usage(temp).free < AVD_GIB * 1024**3:
            raise RuntimeError(f"Need {AVD_GIB} GiB free under {root}. Set SUMICAR_TEST_TMPDIR.")
    print(f"OK    Disposable AVD space ({AVD_GIB} GiB under {root})")


def start(image):
    HOME.mkdir(parents=True, exist_ok=True)
    if STATE.exists():
        serial = STATE.read_text().strip()
        if serial in devices():
            if not owned(serial):
                raise RuntimeError(f"{serial} is now a different AVD")
            wait_ready(serial)
            print(serial)
            return
        STATE.unlink()
    for path, gib in [(HOME, AVD_GIB), (ROOT, 2), (Path(os.getenv("TMPDIR", "/tmp")), 1)]:
        if shutil.disk_usage(path).free < gib * 1024**3:
            raise RuntimeError(f"Need at least {gib} GiB free on {path}")
    if not (HOME / f"{NAME}.ini").exists():
        subprocess.run([AVDMANAGER, "create", "avd", "-n", NAME, "-k", image, "-d", "pixel_5"],
                       input="no\n", text=True, env=ENV, check=True, stdout=sys.stderr)
    port = free_port()
    serial = f"emulator-{port}"
    with (HOME / "emulator.log").open("w") as log:
        process = subprocess.Popen([SDK / "emulator/emulator", "-avd", NAME, "-port", str(port),
                                    "-no-window", "-no-audio", "-no-snapshot", "-gpu", "swiftshader_indirect"],
                                   env=ENV, start_new_session=True, stdin=subprocess.DEVNULL,
                                   stdout=log, stderr=subprocess.STDOUT)
    try:
        wait_ready(serial, process)
        if not owned(serial):
            raise RuntimeError(f"Could not verify {NAME} on {serial}")
        adb(serial, "shell", "settings", "put", "secure", "immersive_mode_confirmations", "confirmed")
        STATE.write_text(serial + "\n")
        print(serial)
    except BaseException:
        process.terminate()
        process.wait(timeout=20)
        raise


def stop():
    if STATE.exists():
        serial = STATE.read_text().strip()
        if serial in devices():
            if not owned(serial):
                raise RuntimeError(f"Refusing to stop unrelated {serial}")
            adb(serial, "emu", "kill")
            for _ in range(30):
                if serial not in devices() and not (HOME / f"{NAME}.avd/hardware-qemu.ini.lock").exists():
                    break
                time.sleep(1)
            else:
                raise RuntimeError("Emulator has not shut down")
        STATE.unlink()
    if (HOME / f"{NAME}.ini").exists():
        if (HOME / f"{NAME}.avd/hardware-qemu.ini.lock").exists():
            raise RuntimeError("AVD is still in use")
        subprocess.run([AVDMANAGER, "delete", "avd", "-n", NAME], env=ENV, check=True)


def orientation(serial):
    config = adb(serial, "shell", "dumpsys", "window", "displays")
    match = re.search(r"overrideConfig=\{[^\n]*?\b(port|land)\b", config)
    size = re.search(r"\bcur=(\d+)x(\d+)", config)
    if not match and size:
        return "landscape" if int(size[1]) > int(size[2]) else "portrait"
    return {"port": "portrait", "land": "landscape"}.get(match[1]) if match else None


@contextlib.contextmanager
def rotate(serial, direction):
    if direction == "current":
        yield
        return
    old = adb(serial, "shell", "wm", "user-rotation").split()
    # Save the previous locked rotation as well, even if the accelerometer is currently active.
    saved = adb(serial, "shell", "settings", "get", "system", "user_rotation")
    fixed = adb(serial, "shell", "wm", "fixed-to-user-rotation")
    if not old or old[0] not in ("lock", "free") or not re.fullmatch(r"[a-z_]+", fixed):
        raise RuntimeError(f"Cannot read rotation on {serial}")
    try:
        # The API 35 launcher can keep portrait even when wm reports lock 1.
        adb(serial, "shell", "wm", "fixed-to-user-rotation", "enabled")
        rotation = "0" if direction == "portrait" else "1"
        adb(serial, "shell", "wm", "user-rotation", "lock", rotation)
        for _ in range(20):
            time.sleep(0.5)
            if orientation(serial) == direction:
                break
        else:
            raise RuntimeError(f"Display did not reach {direction}")
        yield
    finally:
        try:
            if old == ["free"] and saved in ("0", "1", "2", "3"):
                adb(serial, "shell", "wm", "user-rotation", "lock", saved)
            adb(serial, "shell", "wm", "user-rotation", *old)
        finally:
            adb(serial, "shell", "wm", "fixed-to-user-rotation", fixed)


def test(args):
    serial = select_device(args.backend, args.serial or os.environ.get("ANDROID_SERIAL"))
    if not serial:
        raise RuntimeError(f"Run python3 scripts/emulator.py start --backend {args.backend} first")
    wait_ready(serial)
    session = waydroid_device.setup(adb, serial) if args.backend == "waydroid" else contextlib.nullcontext()
    with session:
        run_tests(args, serial)


def run_tests(args, serial):
    directions = ["portrait", "landscape"] if args.orientation == "both" else [args.orientation]
    failed = []
    for direction in directions:
        try:
            with rotate(serial, direction):
                print(f"Testing {serial} in {direction}", flush=True)
                subprocess.run([sys.executable, ROOT / "scripts/test-phone-navigation.py"], cwd=ROOT,
                               env=dict(os.environ, ANDROID_SERIAL=serial, SUMICAR_ORIENTATION=direction,
                                        SUMICAR_TESTS=args.tests, SUMICAR_FLAVOR=args.flavor),
                               check=True)
                if direction != "current" and orientation(serial) != direction:
                    raise RuntimeError("Display orientation changed during the run")
        except (RuntimeError, subprocess.CalledProcessError) as error:
            print(error, file=sys.stderr)
            failed.append(direction)
    if failed:
        raise RuntimeError("Failed orientations: " + ", ".join(failed))


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    commands = parser.add_subparsers(dest="command", required=True)
    launch = commands.add_parser("start")
    launch.add_argument("--image")
    commands.add_parser("check-release-space")
    commands.add_parser("check-release-image")
    shutdown = commands.add_parser("stop")
    run = commands.add_parser("test")
    for command in (launch, shutdown, run):
        command.add_argument("--backend", choices=("waydroid", "avd"), default="waydroid")
    run.add_argument("--serial")
    run.add_argument("--tests", default="", help="Comma-separated test method names")
    run.add_argument("--flavor", choices=("mobile", "auto"), default="mobile")
    run.add_argument("--orientation", choices=("portrait", "landscape", "both", "current"), default="both")
    args = parser.parse_args()
    try:
        if args.command == "start":
            if args.backend == "avd":
                start(args.image or IMAGE)
            elif args.image:
                parser.error("--image requires --backend avd")
            else:
                serial = waydroid_device.start(ADB)
                select_device("waydroid", serial)
                wait_ready(serial)
                print(serial)
        elif args.command == "check-release-space":
            check_release_avd()
        elif args.command == "check-release-image":
            if not SDK.joinpath(*IMAGE.split(";"), "system.img").is_file():
                raise RuntimeError(f"Install {IMAGE} with sdkmanager")
            print(f"OK    {IMAGE}")
        elif args.command == "stop":
            if args.backend == "avd":
                stop()
            else:
                waydroid_device.stop(ADB)
        else:
            test(args)
    except (OSError, RuntimeError, subprocess.SubprocessError) as error:
        sys.exit(str(error))
