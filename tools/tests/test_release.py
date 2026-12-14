"""Run deployment and recovery checks against disposable files only."""

import io
import runpy
import tarfile
import tempfile
import unittest
import zipfile
from pathlib import Path
from unittest.mock import Mock, patch

TOOLS = Path(__file__).resolve().parents[1]
release = runpy.run_path(str(TOOLS / "release.py"))
backup = runpy.run_path(str(TOOLS / "signing-backup.py"))


class PackageTest(unittest.TestCase):
    def test_browser_must_load_the_approved_commit_even_when_the_version_was_not_bumped(self):
        commit = "b" * 40
        entry = "assets/index-X_2.js"
        files = {
            "index.html": b'<script type="module" crossorigin src="/assets/index-X_2.js"></script>',
            "assets/unused.js": f'const build="ChiliFin-build-1.0.6-{commit}"'.encode(),
        }
        check = release["check_browser_build"]
        for marker in ["1.0.6-local", "1.0.6-" + "a" * 40, "1.0.5-" + commit]:
            files[entry] = f'const build="ChiliFin-build-{marker}"'.encode()
            with self.assertRaisesRegex(ValueError, "Stale browser build"):
                check(files, "1.0.6", commit)
        files[entry] = files.pop("assets/unused.js")
        check(files, "1.0.6", commit)
        files.pop(entry)
        with self.assertRaisesRegex(ValueError, "Stale browser build"):
            check(files, "1.0.6", commit)

    def test_windows_installation_notes_cannot_expose_the_home_network(self):
        for encoding in ("utf-8", "utf-16le"):
            with (
                self.subTest(encoding=encoding),
                zipfile.ZipFile(io.BytesIO(), "w") as archive,
            ):
                archive.writestr(
                    "chilifin-desktop/README.txt",
                    "Server address (e.g. 192.168.178.42:8096)".encode(encoding),
                )
                with self.assertRaisesRegex(ValueError, "Private network"):
                    release["check_desktop_files"](archive)


class SiteTest(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.root = Path(temp.name).resolve()
        self.web = self.root / "web"
        (self.web / "assets").mkdir(parents=True)
        self.phone = self.root / "phone"
        self.phone.mkdir()
        self.page = self.phone / "index.html"
        self.page.write_text(
            "<p><b>ChiliFin 1.0.2 (Build 50)</b></p>\n"
            '<a class="k" href="chilifin-50-phone-arm64-v8a.apk" download>APK</a>\n'
            "<p>Öffne die APK</p><details><summary>History</summary></details>"
        )
        self.old = self.page.read_bytes()
        files = [*release["SHELL"], "assets/old.js"]
        lines = []
        for name in files:
            (self.web / name).write_bytes(b"old")
            lines.append(f"{release['checksum'](b'old')}  ./{name}\n")
        (self.root / "release-50.sha256").write_text("".join(lines))
        (self.root / "README.md").write_text("release-50.sha256\nOn the home LAN")
        self.files = {name: b"new" for name in [*release["SHELL"], "assets/new.js"]}
        self.apk = "chilifin-51-phone-arm64-v8a.apk"

    def deploy(self, verify, *, include_phone=True):
        with patch("builtins.print"):
            release["deliver"](
                self.web,
                self.phone if include_phone else None,
                self.files,
                self.apk,
                b"apk" if include_phone else None,
                51,
                "1.0.3",
                "a" * 40,
                verify,
            )

    def test_private_download_stays_intact_during_web_rollout_and_rollback(self):
        def verify():
            self.assertEqual((self.web / "sw.js").read_bytes(), b"new")
            self.assertEqual(self.page.read_bytes(), self.old)
            self.assertFalse((self.phone / self.apk).exists())

        def fail():
            verify()
            raise RuntimeError("Origin mismatch")

        with self.assertRaisesRegex(RuntimeError, "Origin mismatch"):
            self.deploy(fail, include_phone=False)
        self.assertEqual((self.web / "sw.js").read_bytes(), b"old")
        self.assertEqual(self.page.read_bytes(), self.old)
        self.deploy(verify, include_phone=False)
        self.deploy(verify, include_phone=False)
        self.assertFalse(list(self.root.glob("backup-*/phone-index.html")))
        self.assertNotIn("phone page", (self.root / "README.md").read_text())
        self.deploy(lambda: None)
        self.assertTrue(
            release["current_phone"](self.page.read_text(), self.apk, "1.0.3", 51)
        )

    def test_verification_failure_restores_both_pages_and_all_entry_points(self):
        def fail():
            self.assertEqual(self.page.read_bytes().count(self.apk.encode()), 1)
            self.assertEqual((self.web / "sw.js").read_bytes(), b"new")
            raise RuntimeError("Origin mismatch")

        with self.assertRaisesRegex(RuntimeError, "Origin mismatch"):
            self.deploy(fail)
        self.assertEqual(self.page.read_bytes(), self.old)
        self.assertTrue((self.root / "README.md").read_text().startswith("release-50."))
        for name in release["SHELL"]:
            self.assertEqual((self.web / name).read_bytes(), b"old")
        verify = Mock()
        self.deploy(verify)
        stored = self.page.read_text()
        self.deploy(verify)
        self.assertEqual(verify.call_count, 2)
        self.assertEqual(self.page.read_text(), stored)
        self.assertEqual(stored.count("chilifin-50-"), 1)
        self.assertEqual((self.web / "assets/old.js").read_bytes(), b"old")
        self.assertTrue(release["current_phone"](stored, self.apk, "1.0.3", 51))
        self.assertFalse(
            release["current_phone"](
                stored, "chilifin-50-phone-arm64-v8a.apk", "1.0.2", 50
            )
        )

    def test_wrong_primary_download_fails_even_with_correct_history(self):
        self.deploy(lambda: None)
        page = self.page.read_text().replace(
            self.apk, "chilifin-50-phone-arm64-v8a.apk"
        )
        page = page.replace(
            "</summary>", f'</summary><a class="k" href="{self.apk}">51</a>'
        )
        self.assertFalse(release["current_phone"](page, self.apk, "1.0.3", 51))

    def test_local_changes_and_conflicting_assets_stop_before_page_changes(self):
        for path in [
            self.web / "index.html",
            self.web / "assets/new.js",
            self.phone / self.apk,
        ]:
            with self.subTest(path=path):
                path.write_bytes(b"other")
                with self.assertRaises(ValueError):
                    self.deploy(lambda: self.fail("unexpected deployment"))
                self.assertEqual(path.read_bytes(), b"other")
                self.assertEqual(self.page.read_bytes(), self.old)
                if path.name == "index.html":
                    path.write_bytes(b"old")
                else:
                    path.unlink()


class RecoveryTest(unittest.TestCase):
    def fixture(self, members, mode=0o600, link=False):
        data = io.BytesIO()
        with tarfile.open(fileobj=data, mode="w") as archive:
            for name in members:
                item = tarfile.TarInfo(name)
                item.size = 1
                item.mode = mode
                if link:
                    item.type = tarfile.SYMTYPE
                    item.linkname = "unexpected"
                archive.addfile(item, io.BytesIO(b"x"))
        data.seek(0)
        return data

    def test_reject_unsafe_incomplete_and_duplicate_members(self):
        names = backup["FILES"]
        for stream in (
            self.fixture(names[1:]),
            self.fixture(names + names[:1]),
            self.fixture(("../outside",) + names[1:]),
            self.fixture(names, mode=0o644),
            self.fixture(names, link=True),
            io.BytesIO(b"x" * (backup["LIMIT"] + 1)),
        ):
            with tempfile.TemporaryDirectory() as root:
                with self.assertRaises(ValueError):
                    backup["unpack"](stream, Path(root))
                self.assertEqual(list(Path(root).iterdir()), [])

    def test_recovery_refuses_to_replace_existing_file(self):
        names = backup["FILES"]
        with tempfile.TemporaryDirectory() as root:
            backup["unpack"](self.fixture(names), Path(root))
            path = Path(root) / names[0]
            path.write_bytes(b"existing")
            with self.assertRaises(FileExistsError):
                backup["unpack"](self.fixture(names), Path(root))
            self.assertEqual(path.read_bytes(), b"existing")
