"""Local Waydroid session for SumiCar instrumentation on Linux."""
import contextlib
import ipaddress
import os
from pathlib import Path
import socket
import subprocess
import tempfile
import time

DISPLAY = "waydroid-test"
WESTON = "fermata-weston"
SESSION = "fermata-waydroid"
PROXY = Path.home() / ".local/opt/fermata/tinyproxy"


def status():
    output = subprocess.check_output(["waydroid", "status"], text=True, timeout=10)
    return {key: value.strip() for line in output.splitlines() if ":" in line
            for key, value in [line.split(":", 1)]}


def address(info):
    try:
        ip = ipaddress.IPv4Address(info.get("IP address", "").strip())
    except ValueError:
        return None
    return f"{ip}:5555" if ip.is_private and not ip.is_loopback else None


def active(unit):
    return subprocess.run(["systemctl", "--user", "is-active", "--quiet", unit], timeout=10).returncode == 0


def wake():
    info = status()
    if info.get("Container") == "FROZEN":
        subprocess.run(["waydroid", "show-full-ui"], check=True, timeout=15)
    return info


def start(adb_path):
    if wake().get("Session") == "STOPPED":
        if not active(WESTON):
            subprocess.run(["systemd-run", "--user", "--collect", f"--unit={WESTON}", "weston",
                            "--backend=headless", "--renderer=pixman", f"--socket={DISPLAY}",
                            "--width=720", "--height=1280", "--idle-time=0", "--no-config"], check=True)
        for _ in range(50):
            if (Path(os.environ["XDG_RUNTIME_DIR"]) / DISPLAY).is_socket():
                break
            time.sleep(0.1)
        else:
            raise RuntimeError(f"Weston did not start. See journalctl --user -u {WESTON}")
        subprocess.run(["systemd-run", "--user", "--collect", f"--unit={SESSION}",
                        f"--setenv=WAYLAND_DISPLAY={DISPLAY}", "waydroid", "session", "start"], check=True)
    for _ in range(60):
        serial = address(status())
        if serial:
            subprocess.run([adb_path, "connect", serial], capture_output=True, timeout=10)
            state = subprocess.check_output([adb_path, "devices"], text=True, timeout=10)
            if f"{serial}\tdevice" in state.splitlines():
                return serial
            if f"{serial}\tunauthorized" in state.splitlines():
                raise RuntimeError("Authorize this computer for USB debugging in Waydroid, then retry")
        time.sleep(1)
    raise RuntimeError(f"Waydroid not ready. See journalctl --user -u {SESSION}")


def stop(adb_path):
    # Leave an independently launched desktop session alone.
    if active(SESSION):
        serial = address(status())
        if serial:
            subprocess.run([adb_path, "disconnect", serial], timeout=10)
        subprocess.run(["waydroid", "session", "stop"], check=True, timeout=30)
    if active(WESTON):
        subprocess.run(["systemctl", "--user", "stop", WESTON], check=True, timeout=15)


@contextlib.contextmanager
def web_proxy(adb, serial):
    """Optional loopback-only proxy for hosts where Docker blocks bridge forwarding."""
    if not PROXY.is_file() or any(
            adb(serial, "shell", "settings", "get", "global", key) not in ("", "null")
            for key in ("http_proxy", "global_http_proxy_host", "global_proxy_pac_url")):
        yield
        return
    with tempfile.TemporaryDirectory() as directory:
        config = Path(directory) / "tinyproxy.conf"
        with socket.socket() as sock:
            sock.bind(("127.0.0.1", 0))
            port = sock.getsockname()[1]
        config.write_text(f"Listen 127.0.0.1\nPort {port}\nAllow 127.0.0.1\nConnectPort 443\n"
                          f"PidFile \"{directory}/pid\"\nLogLevel Critical\nTimeout 60\n")
        with contextlib.ExitStack() as stack:
            proxy = stack.enter_context(subprocess.Popen([PROXY, "-d", "-c", config]))
            stack.callback(proxy.terminate)
            remote = adb(serial, "reverse", "tcp:0", f"tcp:{port}")
            if not remote.isdigit():
                raise RuntimeError("Cannot establish the Waydroid proxy connection")
            stack.callback(adb, serial, "reverse", "--remove", f"tcp:{remote}")
            if proxy.poll() is not None:
                raise RuntimeError("Tinyproxy failed to start")
            adb(serial, "shell", "settings", "put", "global", "http_proxy", f"127.0.0.1:{remote}")
            # Clear the active Android proxy before deleting the settings entry.
            stack.callback(adb, serial, "shell", "settings", "delete", "global", "http_proxy")
            stack.callback(adb, serial, "shell", "settings", "put", "global", "http_proxy", ":0")
            yield


@contextlib.contextmanager
def setup(adb, serial):
    with contextlib.ExitStack() as stack:
        def shell(*args):
            return adb(serial, "shell", *args)

        for prop, value in (("size", "720x1280"), ("density", "320")):
            old = shell("wm", prop).splitlines()
            previous = old[-1].split()[-1] if old[-1].startswith("Override") else "reset"
            if previous != value:
                shell("wm", prop, value)
                stack.callback(shell, "wm", prop, previous)
        for group, key, value in (("system", "screen_off_timeout", "3600000"),
                                  ("secure", "immersive_mode_confirmations", "confirmed")):
            old = shell("settings", "get", group, key)
            shell("settings", "put", group, key, value)
            if old == "null":
                stack.callback(shell, "settings", "delete", group, key)
            else:
                stack.callback(shell, "settings", "put", group, key, old)
        shell("input", "keyevent", "KEYCODE_WAKEUP")
        shell("wm", "dismiss-keyguard")
        stack.enter_context(web_proxy(adb, serial))
        yield
