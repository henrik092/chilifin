"""Check desktop release metadata and extraction using synthetic files."""

import hashlib
import io
import os
import sys
import tarfile
import unittest
import zipfile
from pathlib import Path
from tempfile import TemporaryDirectory
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import desktop_update as updater
from desktop_update import release_info, unpack

BUILD = 2206
VERSION = "1.0.4"
DIGEST = "abc12345" * 8
LAUNCHER = b"#!/bin/sh\nexit 0\n"


class ReleaseInfoTest(unittest.TestCase):
    def setUp(self):
        self.asset = {
            "name": f"chilifin-desktop-{BUILD}-linux-x64.tar.gz",
            "digest": f"sha256:{DIGEST}",
        }
        self.release = {
            "draft": False,
            "prerelease": False,
            "name": f"ChiliFin {VERSION} (Build {BUILD})",
            "tag_name": f"chilifin-{BUILD}",
            "assets": [self.asset, {"name": "another-platform.zip"}],
        }

    def test_selects_stable_linux_release(self):
        self.assertEqual(release_info(self.release), (BUILD, VERSION, DIGEST))

    def test_rejects_draft_and_prerelease(self):
        for flag in ("draft", "prerelease"):
            with self.subTest(flag=flag), self.assertRaises(ValueError):
                release_info({**self.release, flag: True})

    def test_rejects_invalid_title_and_tag(self):
        for change in (
            {"name": f"Release {VERSION} (Build {BUILD})"},
            {"name": f"ChiliFin ../{VERSION} (Build {BUILD})"},
            {"tag_name": f"v{VERSION}"},
            {"tag_name": f"chilifin-{BUILD + 1}"},
        ):
            with self.subTest(change=change), self.assertRaises(ValueError):
                release_info({**self.release, **change})

    def test_rejects_wrong_build_asset_and_duplicate_linux_assets(self):
        wrong_name = f"chilifin-desktop-{BUILD + 1}-linux-x64.tar.gz"
        for assets in ([{**self.asset, "name": wrong_name}], [self.asset] * 2):
            with self.subTest(assets=assets), self.assertRaises(ValueError):
                release_info({**self.release, "assets": assets})

    def test_rejects_invalid_sha256(self):
        for digest in (
            DIGEST,
            f"sha512:{DIGEST}",
            "sha256:abc",
            f"sha256:{DIGEST.upper()}",
        ):
            with self.subTest(digest=digest), self.assertRaises(ValueError):
                release_info(
                    {**self.release, "assets": [{**self.asset, "digest": digest}]}
                )


class UnpackTest(unittest.TestCase):
    def setUp(self):
        temporary = TemporaryDirectory()
        self.addCleanup(temporary.cleanup)
        self.root = Path(temporary.name)
        self.destination = self.root / "staging" / "app"
        self.destination.mkdir(parents=True)
        self.archive = self.root / "desktop.tar.gz"

    def write_archive(self, *, build=BUILD, version=VERSION, extra=None):
        jar = io.BytesIO()
        with zipfile.ZipFile(jar, "w") as archive:
            archive.writestr(
                "chilifin-version.properties",
                f"version={version}\nbuildNumber={build}\n",
            )
        with tarfile.open(self.archive, "w:gz") as archive:
            for name, mode, contents in (
                ("chilifin-desktop.sh", 0o755, LAUNCHER),
                ("lib/chilifin-desktop.jar", 0o644, jar.getvalue()),
            ):
                member = tarfile.TarInfo(f"chilifin-desktop/{name}")
                member.mode = mode
                member.size = len(contents)
                archive.addfile(member, io.BytesIO(contents))
            if extra is not None:
                archive.addfile(extra)
        return hashlib.sha256(self.archive.read_bytes()).hexdigest()

    def unpack(self, digest):
        unpack(self.archive, self.destination, BUILD, VERSION, digest)

    def test_extracts_launcher_and_jar(self):
        self.unpack(self.write_archive())
        launcher = self.destination / "chilifin-desktop.sh"
        self.assertEqual(launcher.read_bytes(), LAUNCHER)
        self.assertTrue(launcher.stat().st_mode & 0o100)
        with zipfile.ZipFile(self.destination / "lib/chilifin-desktop.jar") as jar:
            self.assertEqual(
                jar.read("chilifin-version.properties"),
                f"version={VERSION}\nbuildNumber={BUILD}\n".encode(),
            )

    def test_rejects_archive_digest_mismatch(self):
        digest = self.write_archive()
        first_digit = "0" if digest[0] != "0" else "1"
        with self.assertRaises(ValueError):
            self.unpack(first_digit + digest[1:])

    def test_rejects_wrong_embedded_build_and_version(self):
        for properties in ({"build": BUILD + 1}, {"version": "1.0.5"}):
            with (
                self.subTest(properties=properties),
                TemporaryDirectory(dir=self.root) as dest,
            ):
                digest = self.write_archive(**properties)
                with self.assertRaises(ValueError):
                    unpack(self.archive, Path(dest), BUILD, VERSION, digest)

    def test_rejects_path_escape(self):
        digest = self.write_archive(
            extra=tarfile.TarInfo("chilifin-desktop/../../escaped")
        )
        with self.assertRaises(ValueError):
            self.unpack(digest)
        self.assertFalse(list(self.root.rglob("escaped")))

    def test_rejects_symlink(self):
        link = tarfile.TarInfo("chilifin-desktop/lib/linked.jar")
        link.type = tarfile.SYMTYPE
        link.linkname = "chilifin-desktop.jar"
        with self.assertRaises(ValueError):
            self.unpack(self.write_archive(extra=link))

    def prepare_update(self):
        self.seed = self.root / "chilifin-desktop"
        self.base = self.root / "chilifin-desktop-releases"
        self.seed.mkdir()
        old = self.write_archive(build=BUILD - 1)
        unpack(self.archive, self.seed, BUILD - 1, VERSION, old)
        digest = self.write_archive()
        self.release = (BUILD, VERSION, digest)

        def download(url, timeout, size, output=None):
            if url.endswith("/SHA256SUMS"):
                return f"{digest}  {updater.asset_name(BUILD)}\n".encode()
            self.assertTrue(url.endswith("/" + updater.asset_name(BUILD)))
            output.write(self.archive.read_bytes())

        self.fetch = self.enterContext(
            patch.object(updater, "fetch", side_effect=download)
        )

    def test_updating_preserves_running_installation_and_skips_repeat_download(self):
        self.prepare_update()
        with patch.object(updater, "verify_launch") as verify:
            app = updater.update(self.base, self.release)
        verify.assert_called_once()
        self.assertEqual(updater.current(self.base), app)
        self.assertEqual(updater.installed(app), (BUILD, VERSION))
        self.assertEqual(updater.installed(self.seed), (BUILD - 1, VERSION))
        self.fetch.reset_mock()
        self.assertEqual(updater.update(self.base, self.release), app)
        self.fetch.assert_not_called()

    def test_updating_an_unversioned_menu_installation_leaves_it_available(self):
        self.prepare_update()
        old_jar = self.seed / "lib/desktop-0.2.0.jar"
        (self.seed / updater.JAR).rename(old_jar)
        with self.assertRaises(ValueError):
            updater.update(self.base, self.release, check_only=True)
        with patch.object(updater, "verify_launch"):
            app = updater.update(self.base, self.release)
        self.assertEqual(updater.installed(app), (BUILD, VERSION))
        self.assertTrue(old_jar.is_file())

    def test_help_only_does_not_prove_a_new_runtime_works(self):
        self.prepare_update()
        launcher = self.seed / updater.LAUNCHER
        launcher.write_text("#!/bin/sh\necho 'ChiliFin for the PC' >&2\n")
        # The previous public version only supports --help.
        updater.verify_launch(self.seed, self.root)
        self.unpack(self.release[2])
        launcher = self.destination / updater.LAUNCHER
        launcher.write_text("#!/bin/sh\necho 'ChiliFin for the PC' >&2\n")
        with self.assertRaises(ValueError):
            updater.verify_launch(self.destination, self.root)
        launcher.write_text(
            '#!/bin/sh\n[ "$1" = --check-runtime ] || exit 1\n'
            f"echo 'ChiliFin {VERSION} (Build {BUILD}) ready'\n"
        )
        updater.verify_launch(self.destination, self.root)

    def test_check_and_downgrade_do_not_modify_the_installation(self):
        self.prepare_update()
        with self.assertRaises(ValueError):
            updater.update(self.base, self.release, check_only=True)
        with self.assertRaises(ValueError):
            updater.update(self.base, (BUILD - 2, VERSION, DIGEST))
        self.fetch.assert_not_called()
        self.assertFalse(self.base.exists())

    def test_failed_checks_leave_the_previous_launcher_selected(self):
        self.prepare_update()
        with (
            patch.object(updater, "fetch", return_value=b"wrong"),
            self.assertRaises(ValueError),
        ):
            updater.update(self.base, self.release)
        with (
            patch.object(updater, "verify_launch", side_effect=OSError),
            self.assertRaises(OSError),
        ):
            updater.update(self.base, self.release)
        self.assertEqual(updater.current(self.base), self.seed)
        self.assertFalse(list(self.base.glob("build-*")))

    def test_launch_does_not_wait_for_network_or_pass_playback_arguments_to_update(
        self,
    ):
        with (
            patch.object(Path, "home", return_value=self.root),
            patch.object(updater, "latest") as latest,
            patch.object(updater.subprocess, "Popen") as start,
            patch.object(os, "execv", side_effect=SystemExit) as execute,
            self.assertRaises(SystemExit),
        ):
            updater.main(["--launch", "--mute", "--play=test video.mp4"])
        latest.assert_not_called()
        start.assert_called_once()
        self.assertEqual(
            start.call_args.args[0],
            [sys.executable, str(Path(updater.__file__).resolve()), "--update"],
        )
        self.assertTrue(start.call_args.kwargs["start_new_session"])
        start.return_value.wait.assert_not_called()
        start.return_value.communicate.assert_not_called()
        launcher = self.root / ".local/share/chilifin-desktop" / updater.LAUNCHER
        execute.assert_called_once_with(
            launcher, [str(launcher), "--mute", "--play=test video.mp4"]
        )

    def test_launch_still_works_if_the_update_process_cannot_start(self):
        with (
            patch.object(Path, "home", return_value=self.root),
            patch.object(updater.subprocess, "Popen", side_effect=OSError),
            patch.object(os, "execv", side_effect=SystemExit) as execute,
            patch("sys.stderr", new_callable=io.StringIO),
            self.assertRaises(SystemExit),
        ):
            updater.main(["--launch"])
        execute.assert_called_once()
