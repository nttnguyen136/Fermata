#!/usr/bin/env python3
"""Install and run Google's Android Auto Desktop Head Unit against a test phone."""
import argparse
import contextlib
import os
import platform
import re
import signal
import subprocess
import sys

from emulator import ADB, ROOT, SDK, adb

DIR = SDK / "extras/google/auto"
DHU = DIR / "desktop-head-unit"
PACKAGE = "com.nttng.dev.sumicar"
ANDROID_AUTO = "com.google.android.projection.gearhead"


def environment():
    env = os.environ.copy()
    # Ubuntu may lack libc++ and libc++abi. Use the NDK host libraries only for DHU.
    if platform.system() == "Linux" and platform.machine() == "x86_64":
        catalog = (ROOT / "gradle/libs.versions.toml").read_text()
        ndk = re.search(r'^ndkVersion = "([^"]+)"', catalog, re.M)[1]
        libs = SDK / "ndk" / ndk / "toolchains/llvm/prebuilt/linux-x86_64/lib"
        if (libs / "libc++abi.so.1").exists():
            env["LD_LIBRARY_PATH"] = os.pathsep.join(filter(None, [str(libs), env.get("LD_LIBRARY_PATH")]))
    return env


def phone(serial):
    output = subprocess.check_output([ADB, "devices"], text=True)
    phones = [fields[0] for line in output.splitlines() if len(fields := line.split()) == 2
              and fields[1] == "device" and not fields[0].startswith("emulator-")
              and not (fields[0].endswith(":5555") and
                       adb(fields[0], "shell", "getprop", "waydroid.tools_version", check=False))]
    if serial is None and len(phones) == 1:
        serial = phones[0]
    if serial not in phones or adb(serial, "shell", "getprop", "ro.kernel.qemu") == "1":
        raise RuntimeError("Select an authorized Android Auto phone with --serial (see adb devices)")
    return serial


def check_phone(serial, package):
    for name in (ANDROID_AUTO, package):
        info = adb(serial, "shell", "dumpsys", "package", name)
        version = re.search(r"versionCode=(\d+)", info)
        if not version:
            raise RuntimeError(f"Missing package {name} on the selected phone")
        print(f"{name} versionCode={version[1]}")
        if name == package and "me.aap.fermata.auto.CarService" not in info:
            raise RuntimeError("CarService is missing from this build")
    print("CarService declared. Confirm projection by opening SumiCar on the DHU display.")


@contextlib.contextmanager
def forward(serial):
    # Allocate an unused host port and only remove our own mapping.
    port = adb(serial, "forward", "tcp:0", "tcp:5277")
    if not port.isdecimal():
        raise RuntimeError("adb did not return a local port")
    try:
        yield port
    finally:
        adb(serial, "forward", "--remove", f"tcp:{port}", check=False)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("action", choices=("install", "doctor", "run"))
    parser.add_argument("--serial", default=os.getenv("ANDROID_SERIAL"))
    parser.add_argument("--profile", choices=("default", "default_720p", "default_wide"), default="default_720p")
    parser.add_argument("--package", default=PACKAGE,
                        choices=(PACKAGE, PACKAGE + ".debug", PACKAGE + ".auto", PACKAGE + ".auto.debug"))
    args = parser.parse_args()
    if args.action == "install":
        subprocess.run([SDK / "cmdline-tools/latest/bin/sdkmanager", "extras;google;auto"], check=True)
    if not DHU.is_file():
        raise RuntimeError("DHU missing. Run python3 scripts/dhu.py install")
    env = environment()
    subprocess.run([DHU, "--version"], env=env, cwd=DIR, check=True)
    config = DIR / "config" / (args.profile + ".ini")
    if not config.is_file():
        raise RuntimeError(f"Missing DHU profile {config}")
    if args.action == "install":
        return
    serial = phone(args.serial)
    check_phone(serial, args.package)
    if args.action == "run":
        print("Start head unit server on the phone. Test projection and gestures per docs/android-auto.md.")
        with forward(serial) as port:
            subprocess.run([DHU, "--config=" + str(config), "--adb=127.0.0.1:" + port],
                           cwd=DIR, env=env, check=True)


if __name__ == "__main__":
    signal.signal(signal.SIGTERM, signal.default_int_handler)
    try:
        main()
    except KeyboardInterrupt:
        sys.exit(130)
    except (OSError, RuntimeError, subprocess.SubprocessError) as error:
        sys.exit(str(error))
