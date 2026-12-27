"""Release checks use local fixtures only. Never contact Google Play."""
from contextlib import nullcontext
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import release_checks as checks


class ReleaseChecks(unittest.TestCase):
    def setUp(self):
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        root = Path(directory.name)
        (root / "build").mkdir()
        self.aab = root / "build/test.aab"
        self.aab.write_bytes(b"bundle")
        self.source = root / "Player.java"
        self.source.write_text("v1")
        (root / ".gitignore").write_text("build/\n")
        subprocess.run(["git", "init", "-q"], cwd=root, check=True)
        subprocess.run(["git", "add", "."], cwd=root, check=True)
        self.replace(checks, "ROOT", root)
        self.replace(checks, "release_temp_root", return_value=root / "build")
        checks.write_json(Path(str(self.aab) + ".build.json"), checks.identity(self.aab, 2))
        self.phone = self.replace(checks, "disposable_phone", return_value=nullcontext("emulator-5554"))
        self.smoke = self.replace(checks.release_smoke, "run")

    def replace(self, *args, **kwargs):
        patcher = patch.object(*args, **kwargs)
        self.addCleanup(patcher.stop)
        return patcher.start()

    def run_checks(self, fail=None):
        # Leave the real git ls-files call intact.
        run = subprocess.run

        def command(args, **kwargs):
            if args[0] == "git":
                return run(args, **kwargs)
            self.assertTrue(kwargs["check"])
            self.assertNotIn("--tests", args)
            if args[0] == "./gradlew":
                self.assertEqual(args[1:], [":fermata:testMobileDebugUnitTest", ":fermata:testAutoDebugUnitTest"])
                self.phone.assert_not_called()
                if fail == "unit":
                    raise subprocess.CalledProcessError(1, "gradlew")
            elif fail == "device":
                raise subprocess.CalledProcessError(1, "instrumentation")

        with patch.object(subprocess, "run", side_effect=command):
            checks.test_release(self.aab, 2, "old.aab", 1)

    def test_requires_full_checks_for_the_same_bundle_and_sources(self):
        with self.assertRaisesRegex(ValueError, "Missing"):
            checks.require_tests(self.aab, 2)
        self.run_checks()
        checks.require_tests(self.aab, 2)
        with self.assertRaises(ValueError):
            checks.require_tests(self.aab, 3)
        self.source.write_text("v2")
        with self.assertRaises(ValueError):
            checks.require_tests(self.aab, 2)
        self.source.write_text("v1")
        self.aab.write_bytes(b"other")
        with self.assertRaises(ValueError):
            checks.require_tests(self.aab, 2)

    def test_failed_rerun_invalidates_previous_success(self):
        self.run_checks()
        self.phone.reset_mock()
        self.smoke.reset_mock()
        with self.assertRaises(subprocess.CalledProcessError):
            self.run_checks(fail="unit")
        self.phone.assert_not_called()
        self.smoke.assert_not_called()
        with self.assertRaisesRegex(ValueError, "Missing"):
            checks.require_tests(self.aab, 2)

    def test_failed_device_test_cannot_publish(self):
        with self.assertRaises(subprocess.CalledProcessError):
            self.run_checks(fail="device")
        self.smoke.assert_called_once()
        with self.assertRaisesRegex(ValueError, "Missing"):
            checks.require_tests(self.aab, 2)

    def test_smoke_failure_cannot_publish(self):
        self.smoke.side_effect = RuntimeError("no playback")
        with self.assertRaisesRegex(RuntimeError, "no playback"):
            self.run_checks()
        with self.assertRaisesRegex(ValueError, "Missing"):
            checks.require_tests(self.aab, 2)

    def test_new_source_during_run_invalidates_results(self):
        self.smoke.side_effect = lambda *_: (checks.ROOT / "New.java").write_text("new")
        with self.assertRaisesRegex(ValueError, "sources"):
            self.run_checks()
        self.assertFalse(Path(str(self.aab) + ".tested.json").exists())
