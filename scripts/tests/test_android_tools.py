"""Host-side regression tests. No device, keys, network or Play account needed."""
import importlib.util
from pathlib import Path
import sys
import tempfile
import unittest
from unittest.mock import call, patch

SCRIPTS = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(SCRIPTS))
import dhu
import emulator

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

    def test_latency_percentiles_and_counts(self):
        result = phone.metrics(["panel ms=1", "js_seek ms=11", "custom_view", "renderer_stall",
                                "cycles_completed count=50"] + [f"panel ms={n}" for n in range(2, 21)])
        self.assertEqual({"samples": 20, "p50": 10, "p95": 19, "max": 20}, result["latency_ms"]["panel"])
        self.assertEqual(11, result["latency_ms"]["js_seek"]["p95"])
        self.assertEqual(1, result["events"]["renderer_stall"])
        self.assertEqual(1, result["events"]["custom_view"])
        self.assertEqual(50, result["cycles_completed"])


class DeviceTests(unittest.TestCase):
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
