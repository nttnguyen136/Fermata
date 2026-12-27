"""Exercise the release environment checks using temporary files only."""
import os
from pathlib import Path
import runpy
import stat
import subprocess
import sys
import tempfile
import unittest
from unittest.mock import MagicMock, patch

SCRIPTS = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(SCRIPTS))
import emulator


class ReleaseEnvironment(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.root = Path(tmp.name)
        self.password = self.root / "source"
        self.output = self.root / "destination"

    def copy_password(self):
        return subprocess.run([sys.executable, "-S", SCRIPTS / "signing-password.py",
                               self.root / "upload.p12", self.output], capture_output=True,
                              env={"SUMICAR_UPLOAD_PASSWORD_FILE": str(self.password)})

    def test_private_headless_credential_needs_no_desktop_or_dbus(self):
        self.password.write_bytes(b"fixture")
        self.password.chmod(0o400)
        result = self.copy_password()
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(result.stdout + result.stderr, b"")
        self.assertEqual(self.output.read_bytes(), b"fixture")
        self.assertEqual(stat.S_IMODE(self.output.stat().st_mode), 0o600)

    def test_rejects_missing_shared_empty_and_symlink_credentials(self):
        def rejected():
            result = self.copy_password()
            self.assertNotEqual(result.returncode, 0)
            self.assertNotIn(b"fixture", result.stdout + result.stderr)
            self.assertFalse(self.output.exists())

        rejected()
        self.password.write_bytes(b"fixture")
        self.password.chmod(0o640)
        rejected()
        self.password.chmod(0o600)
        self.password.rename(self.root / "other")
        self.password.symlink_to(self.root / "other")
        rejected()
        self.password.unlink()
        self.password.touch(mode=0o600)
        rejected()

    def test_keyring_reports_locked_even_when_search_hides_attributes(self):
        reader = runpy.run_path(str(SCRIPTS / "signing-password.py"))["from_keyring"]
        dbus = MagicMock()
        service = dbus.Interface.return_value
        service.SearchItems.return_value = ([], [])
        service.ReadAlias.return_value = "/collection/login"
        service.Get.return_value = True
        with self.assertRaisesRegex(SystemExit, "keyring locked"):
            reader(self.root / "upload.p12", dbus)
        service.Get.return_value = False
        with self.assertRaisesRegex(SystemExit, "Missing dev.sumicar.Upload"):
            reader(self.root / "upload.p12", dbus)
        service.OpenSession.assert_not_called()

    def test_disposable_avd_checks_actual_temporary_volume(self):
        with patch.dict(os.environ, SUMICAR_TEST_TMPDIR=str(self.root)), \
                patch.object(emulator.shutil, "disk_usage") as usage:
            usage.return_value.free = (emulator.AVD_GIB * 1024**3) - 1
            with self.assertRaisesRegex(RuntimeError, "SUMICAR_TEST_TMPDIR"):
                emulator.check_release_avd()
            self.assertEqual(Path(usage.call_args.args[0]).parent, self.root.resolve())
            usage.return_value.free += 1
            emulator.check_release_avd()
            self.assertEqual(list(self.root.iterdir()), [])
