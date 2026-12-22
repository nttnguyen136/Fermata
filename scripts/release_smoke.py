"""Exercise the actual mobileRelease APK splits on a disposable AVD."""
import contextlib
from functools import partial
from http.server import SimpleHTTPRequestHandler, ThreadingHTTPServer
import os
import re
import subprocess
import threading
import time
import xml.etree.ElementTree as ET

from emulator import ADB, ROOT, adb

PACKAGE = "com.nttng.dev.sumicar"
ACTIVITY = PACKAGE + "/me.aap.fermata.ui.activity.MainActivity"


@contextlib.contextmanager
def fixture(serial):
    handler = partial(SimpleHTTPRequestHandler, directory=ROOT / "scripts/fixtures")

    with ThreadingHTTPServer(("127.0.0.1", 0), handler) as server:
        port = server.server_port
        thread = threading.Thread(target=server.serve_forever, daemon=True)
        thread.start()
        try:
            adb(serial, "reverse", f"tcp:{port}", f"tcp:{port}")
            yield f"http://127.0.0.1:{port}/playback.html"
        finally:
            adb(serial, "reverse", "--remove", f"tcp:{port}", check=False)
            server.shutdown()
            thread.join()


class Phone:
    def __init__(self, serial, report):
        self.serial = serial
        self.report = report

    def shell(self, *args):
        return adb(self.serial, "shell", *args)

    def screenshot(self, name):
        with (self.report / (name + ".png")).open("wb") as image:
            subprocess.run([ADB, "-s", self.serial, "exec-out", "screencap", "-p"],
                           stdout=image, check=True, timeout=15)

    def install(self, bundle, code, temp):
        tool = ["java", "-jar", os.environ["BUNDLETOOL_JAR"]]
        args = [f"--device-id={self.serial}", f"--adb={ADB}"]
        apks = temp / f"{code}.apks"
        subprocess.run([*tool, "build-apks", f"--bundle={bundle}", f"--output={apks}",
                        "--connected-device", *args], check=True, timeout=180)
        subprocess.run([*tool, "install-apks", f"--apks={apks}", *args], check=True, timeout=180)
        info = self.shell("dumpsys", "package", PACKAGE)
        installed = re.search(r"firstInstallTime=(.+)", info)
        if not installed or not re.search(rf"versionCode={code}\b", info):
            raise RuntimeError(f"Expected installed {PACKAGE} version {code}")
        self.shell("am", "start", "-W", "-n", ACTIVITY, "-a", "android.intent.action.MAIN",
                   "-c", "android.intent.category.LAUNCHER")
        self.wait("floating_button")
        if not any("topResumedActivity" in line and PACKAGE + "/" in line
                   for line in self.shell("dumpsys", "activity", "activities").splitlines()):
            raise RuntimeError(f"{PACKAGE} {code} did not reach foreground")
        self.screenshot(f"launch-{code}")
        return installed[1]

    def wait(self, name, text=None):
        deadline = time.monotonic() + 25
        while time.monotonic() < deadline:
            path = "/sdcard/sumicar-ui.xml"
            self.shell("rm", "-f", path)
            self.shell("uiautomator", "dump", path)
            xml = adb(self.serial, "shell", "cat", path, check=False)
            if not xml:
                time.sleep(0.25)
                continue
            for node in ET.fromstring(xml).iter("node"):
                if node.get("package") != PACKAGE or node.get("enabled") != "true":
                    continue
                if name and not node.get("resource-id", "").endswith(":id/" + name):
                    continue
                if text and text != node.get("text"):
                    continue
                x, y, right, bottom = map(int, re.findall(r"-?\d+", node.get("bounds")))
                if right > x and bottom > y:
                    return str((x + right) // 2), str((y + bottom) // 2)
        raise RuntimeError(f"Timed out waiting for {name} {text or ''}")

    def tap(self, name, text=None):
        self.shell("input", "tap", *self.wait(name, text))

    def playback(self, url):
        self.tap("floating_button")
        self.tap("web_browser_fragment")
        self.tap("browser_addr")
        self.shell("input", "text", url)
        self.shell("input", "keyevent", "ENTER")
        self.tap(None, "Sumicar fullscreen test")
        self.wait("video_position", "00:30")
        self.screenshot("fullscreen")
        for button, position in [("web_next", "01:00"), ("web_previous", "00:30"),
                                 ("web_forward", "00:40"), ("web_rewind", "00:30")]:
            self.tap(button)
            self.wait("video_position", position)
            self.screenshot(button)
        # Pause before the three-second auto-hide. The fixture only reports 32
        # after receiving both playing and pause on the same video element.
        toggle = self.wait("web_toggle")
        self.shell("input", "tap", *toggle)
        time.sleep(1)
        self.shell("input", "tap", *toggle)
        self.wait("video_position", "00:32")
        self.screenshot("paused")
        self.tap("web_exit")
        self.wait("browser_addr")
        self.tap(None, "Sumicar fullscreen test")
        x, y = map(int, self.wait("web_toggle"))
        self.shell("input", "swipe", str(x // 2), str(y * 2 // 3), str(x // 2), str(y // 6), "220")
        self.wait(None, "Video settings opened")
        self.screenshot("video-settings")
        self.tap(None, "Video settings opened")
        # The same paused fullscreen session must regain Android touch controls.
        self.wait("video_position", "00:32")
        self.tap("web_forward")
        self.wait("video_position", "00:42")
        self.tap("web_exit")
        self.wait("browser_addr")


def run(serial, previous, current, temp, report):
    phone = Phone(serial, report)
    try:
        first = phone.install(*previous, temp)
        if first != phone.install(*current, temp):
            raise RuntimeError("Update did not preserve firstInstallTime")
        with fixture(serial) as url:
            phone.playback(url)
    except Exception:
        phone.screenshot("failure")
        raise
    finally:
        crashes = adb(serial, "logcat", "-b", "crash", "-d")
        (report / "crash.log").write_text(crashes)
    if re.search(r"Process: " + re.escape(PACKAGE) + r"[:,]", crashes):
        raise RuntimeError("Release crashed, see crash.log")
