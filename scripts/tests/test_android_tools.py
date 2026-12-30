"""Host-side regression tests. No device, keys, network or Play account needed."""
import contextlib
import importlib.util
from pathlib import Path
import sys
import tempfile
import unittest
from unittest.mock import Mock, call, patch

SCRIPTS = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(SCRIPTS))
import dhu
import emulator
import waydroid_device as waydroid

spec = importlib.util.spec_from_file_location("phone", SCRIPTS / "test-phone-navigation.py")
phone = importlib.util.module_from_spec(spec)
spec.loader.exec_module(phone)


class ReportTests(unittest.TestCase):
    def setUp(self):
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.file = Path(directory.name) / "TEST-test.xml"

    def report(self, cases, serial="emulator-5554"):
        xml = "".join(f'<testcase classname="{phone.CLASS}" name="{name}">{child}</testcase>'
                      for name, child in cases)
        self.file.write_text(f'<testsuites><testsuite><properties><property name="device" '
                             f'value="{serial}"/></properties>{xml}</testsuite></testsuites>')
        return [self.file]

    def test_suite_requires_navigation_and_video_tests(self):
        names = phone.required_tests()
        self.assertTrue({"mainTabsAndBackNavigation", "fullscreenSurvivesFiftyCycles",
                         "phoneWebVideoControls", "carPlayerSwipeDown", "carYoutubeNextKeepsPlaying",
                         "playbackDiagnosticsCanBeEnabledClearedAndStopped"} <= names)
        phone.validate(self.report([(name, "") for name in names]), "emulator-5554", names)

    def test_selection(self):
        available = {"a", "b", "c"}
        self.assertEqual((available, []), phone.selection(available, ""))
        chosen, args = phone.selection(available, "b,a")
        self.assertEqual({"b", "a"}, chosen)
        self.assertTrue(args[-1].endswith("=b:a"))
        for invalid in ("a,a", "a,", "unknown"):
            with self.assertRaises(ValueError):
                phone.selection(available, invalid)
        with self.assertRaisesRegex(ValueError, "unexpected"):
            phone.validate(self.report([("a", ""), ("b", ""), ("c", "")]), "emulator-5554", chosen)

    def test_missing_results_even_when_gradle_exits_zero(self):
        for files in ([], self.report([("mainTabsAndBackNavigation", "")])):
            with self.assertRaises(ValueError):
                phone.validate(files, "emulator-5554", {"mainTabsAndBackNavigation", "video"})

    def test_failed_skipped_duplicate_or_wrong_device(self):
        for tag in ("failure", "error", "skipped"):
            with self.subTest(tag=tag), self.assertRaisesRegex(ValueError, tag):
                phone.validate(self.report([("test", f"<{tag}/>")]), "emulator-5554", {"test"})
        with self.assertRaisesRegex(ValueError, "ran 2 times"):
            phone.validate(self.report([("test", "")] * 2), "emulator-5554", {"test"})
        with self.assertRaisesRegex(ValueError, "device"):
            phone.validate(self.report([("test", "")]), "emulator-5556", {"test"})

    @patch.object(phone.subprocess, "check_output", return_value="13\n")
    def test_tcp_platform_checks_exact_device_and_release(self, query):
        serial, flags = phone.platform_options("192.168.240.112:5555")
        self.assertEqual("192.168.240.112_5555 - 13", serial)
        self.assertIn("-Pandroid.experimental.androidTest.builtin_test_platform=true", flags)
        phone.validate(self.report([("test", "")], serial), serial, {"test"})
        with self.assertRaisesRegex(ValueError, "device"):
            phone.validate(self.report([("test", "")], "192.168.240.113_5555 - 13"), serial, {"test"})
        self.assertEqual(("emulator-5554", []), phone.platform_options("emulator-5554"))
        query.assert_called_once()

    def test_latency_percentiles_and_counts(self):
        result = phone.metrics(["panel ms=1", "js_seek ms=11", "custom_view", "renderer_stall",
                                "cycles_completed count=50"] + [f"panel ms={n}" for n in range(2, 21)])
        self.assertEqual({"samples": 20, "p50": 10, "p95": 19, "max": 20}, result["latency_ms"]["panel"])
        self.assertEqual(11, result["latency_ms"]["js_seek"]["p95"])
        self.assertEqual(1, result["events"]["renderer_stall"])
        self.assertEqual(1, result["events"]["custom_view"])
        self.assertEqual(50, result["cycles_completed"])


class DeviceTests(unittest.TestCase):
    @patch.object(emulator, "devices", return_value=["emulator-5554", "192.168.240.112:5555", "usb"])
    @patch.object(waydroid, "wake", return_value={"IP address": "192.168.240.112"})
    @patch.object(emulator, "adb", return_value="1.6.3")
    def test_select_only_local_waydroid(self, adb, wake, devices):
        self.assertEqual("192.168.240.112:5555", emulator.select_device("waydroid"))
        self.assertEqual("emulator-5554", emulator.select_device("avd", "emulator-5554"))
        for serial in ("usb", "emulator-5554"):
            with self.assertRaises(RuntimeError):
                emulator.select_device("waydroid", serial)
        adb.return_value = ""
        self.assertIsNone(emulator.select_device("waydroid"))

    @patch.object(waydroid, "status", return_value={"Container": "FROZEN"})
    @patch.object(waydroid.subprocess, "run")
    def test_frozen_session_wakes_before_adb(self, run, status):
        waydroid.wake()
        run.assert_called_once_with(["waydroid", "show-full-ui"], check=True, timeout=15)

    @patch.object(waydroid, "PROXY")
    @patch.object(waydroid.subprocess, "Popen")
    def test_proxy_cleans_up_on_test_failure(self, popen, binary):
        binary.is_file.return_value = True
        proc = popen.return_value.__enter__.return_value
        proc.poll.return_value = None
        adb = Mock(side_effect=lambda *args: "4242" if args[1] == "reverse" else "null")
        with self.assertRaisesRegex(RuntimeError, "aborted"):
            with waydroid.web_proxy(adb, "serial"):
                raise RuntimeError("aborted")
        self.assertEqual(adb.call_args_list[-3:], [
            call("serial", "shell", "settings", "put", "global", "http_proxy", ":0"),
            call("serial", "shell", "settings", "delete", "global", "http_proxy"),
            call("serial", "reverse", "--remove", "tcp:4242")])
        proc.terminate.assert_called_once()

    @patch.object(waydroid, "PROXY")
    @patch.object(waydroid.subprocess, "Popen")
    def test_existing_android_proxy_is_preserved(self, popen, binary):
        binary.is_file.return_value = True
        adb = Mock(return_value="proxy.example:8080")
        with waydroid.web_proxy(adb, "serial"):
            pass
        popen.assert_not_called()
        adb.assert_called_once_with("serial", "shell", "settings", "get", "global", "http_proxy")

    @patch.object(waydroid, "active", return_value=False)
    @patch.object(waydroid.subprocess, "run")
    def test_stop_leaves_unmanaged_session_alone(self, run, active):
        waydroid.stop(emulator.ADB)
        run.assert_not_called()

    @patch.object(waydroid, "web_proxy", return_value=contextlib.nullcontext())
    @patch.object(emulator, "adb")
    def test_waydroid_settings_restored_after_failure(self, adb, proxy):
        def shell(serial, command, *args):
            return {("wm", "size"): "Physical size: 720x1248",
                    ("wm", "density"): "Physical density: 180\nOverride density: 240",
                    ("settings", "get", "system", "screen_off_timeout"): "60000"}.get(args, "null")
        adb.side_effect = shell
        with self.assertRaisesRegex(RuntimeError, "aborted"):
            with waydroid.setup(adb, "serial"):
                raise RuntimeError("aborted")
        self.assertEqual(adb.call_args_list[-4:], [
            call("serial", "shell", "settings", "delete", "secure", "immersive_mode_confirmations"),
            call("serial", "shell", "settings", "put", "system", "screen_off_timeout", "60000"),
            call("serial", "shell", "wm", "density", "240"),
            call("serial", "shell", "wm", "size", "reset")])

    @patch.object(dhu.subprocess, "check_output", return_value="192.168.240.112:5555\tdevice\nusb\tdevice")
    @patch.object(dhu, "adb", side_effect=["1.6.3", "0"])
    def test_dhu_ignores_waydroid(self, adb, devices):
        self.assertEqual("usb", dhu.phone(None))

    @patch.object(emulator, "adb")
    def test_rotation_restored_on_error(self, adb):
        adb.side_effect = ["free", "0", "default", "", "", "overrideConfig={w851dp h393dp land}", "", "", ""]
        with patch.object(emulator.time, "sleep"), self.assertRaisesRegex(RuntimeError, "test aborted"):
            with emulator.rotate("serial", "landscape"):
                raise RuntimeError("test aborted")
        self.assertEqual(adb.call_args_list[-3:], [
            call("serial", "shell", "wm", "user-rotation", "lock", "0"),
            call("serial", "shell", "wm", "user-rotation", "free"),
            call("serial", "shell", "wm", "fixed-to-user-rotation", "default")])

    @patch.object(dhu, "adb")
    def test_dhu_removes_only_its_own_forward(self, adb):
        adb.return_value = "42500"
        with self.assertRaises(KeyboardInterrupt):
            with dhu.forward("phone") as port:
                self.assertEqual("42500", port)
                raise KeyboardInterrupt
        self.assertEqual(adb.call_args_list, [
            call("phone", "forward", "tcp:0", "tcp:5277"),
            call("phone", "forward", "--remove", "tcp:42500", check=False)])

    def test_dhu_refuses_emulators_and_ambiguous_selection(self):
        for devices in ("emulator-5554\tdevice", "a\tdevice\nb\tdevice", "a\tunauthorized"):
            with patch.object(dhu.subprocess, "check_output", return_value=devices), self.assertRaises(RuntimeError):
                dhu.phone(None)
