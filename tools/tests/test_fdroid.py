"""Offline publication and notification regressions. Never read or send real credentials."""

import io
import json
import runpy
import tempfile
import unittest
from pathlib import Path
from unittest.mock import Mock, patch

TOOLS = Path(__file__).resolve().parents[1]


def script(name):
    entry = {"fdroid-sync.py": "sync", "fdroid-alert.py": "report"}[name]
    return runpy.run_path(str(TOOLS / name))[entry].__globals__


class TemporaryTest(unittest.TestCase):
    def setUp(self):
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.root = Path(directory.name)


class AlertTest(TemporaryTest):
    def setUp(self):
        super().setUp()
        self.alert = script("fdroid-alert.py")
        self.alert["STATE"] = self.root
        self.alert["TOKEN"] = self.root / "token"
        self.alert["TOKEN"].write_text("local-test")
        self.http = self.alert["HTTPConnection"] = Mock()
        self.reply(200)
        self.failed = self.alert["sync_failed"] = Mock(return_value=False)

    def reply(self, status, topic="homelab-updates"):
        def response():
            stream = io.BytesIO(json.dumps({"topic": topic}).encode())
            stream.status = status
            return stream

        self.http.return_value.getresponse.side_effect = response

    def test_once_per_outage_and_recovery(self):
        for state in [False, True, True, False, False, True]:
            self.failed.return_value = state
            self.alert["report"]()
        calls = self.http.return_value.request.call_args_list
        self.assertEqual(
            ["warning", "white_check_mark", "warning"],
            [c.kwargs["headers"]["Tags"] for c in calls],
        )
        self.assertTrue(all(b"local-test" not in c.kwargs["body"] for c in calls))

    def test_retry_after_rejected_message_or_wrong_topic(self):
        self.failed.return_value = True
        self.reply(503)
        with self.assertRaises(ValueError):
            self.alert["report"]()
        self.assertFalse((self.root / "warned").exists())
        self.reply(200)
        self.alert["report"]()
        self.failed.return_value = False
        self.reply(200, topic="unrelated")
        with self.assertRaises(ValueError):
            self.alert["report"]()
        self.assertTrue((self.root / "warned").exists())
        self.reply(200)
        self.alert["report"]()
        self.assertFalse((self.root / "warned").exists())

    def test_skip_recovery_if_alarm_never_delivered(self):
        self.failed.return_value = True
        self.alert["TOKEN"].write_text("illegal\nheader")
        with self.assertRaises(ValueError):
            self.alert["report"]()
        self.failed.return_value = False
        self.alert["report"]()
        self.http.assert_not_called()


class PublicationTest(TemporaryTest):
    def setUp(self):
        super().setUp()
        self.sync = script("fdroid-sync.py")
        self.sync["ROOT"] = self.root
        self.public = self.root / "public/fdroid/repo"
        self.repo = self.root / "repo"
        self.apk = "app.chilifin_51.apk"
        self.files = self.sync["BASE_FILES"] | {self.apk}
        for name in self.files:
            path = self.repo / name
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_bytes(name.encode())
        self.sha = self.sync["digest"](self.repo / self.apk)
        self.pin = "B" * 64
        (self.root / "fingerprint").write_text(self.pin)
        self.release = {
            "tag_name": "chilifin-51",
            "draft": False,
            "prerelease": False,
            "assets": [
                {
                    "name": "chilifin-51-phone-arm64-v8a.apk",
                    "digest": "sha256:" + self.sha,
                }
            ],
        }

    def test_read_release(self):
        self.assertEqual(
            ("chilifin-51", 51, self.release["assets"][0]["name"], self.sha),
            self.sync["latest"](self.release),
        )
        for change in (
            {"draft": True},
            {"prerelease": True},
            {"tag_name": "chilifin-051"},
            {"assets": []},
        ):
            with self.assertRaises(ValueError):
                self.sync["latest"](self.release | change)
        for digest in (None, "sha256:123", self.sha):
            self.release["assets"][0]["digest"] = digest
            with self.assertRaises(ValueError):
                self.sync["latest"](self.release)

    def test_ignore_unrelated_metadata(self):
        original = "Summary: Test\nCurrentVersion: 1.0.2\nCurrentVersionCode: 50\nLicense: GPL-2.0-only\n"
        self.assertEqual(
            original.replace("1.0.2", "1.0.3").replace("50", "51"),
            self.sync["update_versions"](original, "1.0.3", 51),
        )

    def test_refuse_rollback_and_replaced_build_even_if_apks_are_missing(self):
        for marker in ("52 " + self.sha, "51 " + "1" * 64):
            (self.root / "published").write_text(marker)
            self.sync["urlopen"] = Mock(
                return_value=io.BytesIO(json.dumps(self.release).encode())
            )
            with self.assertRaisesRegex(ValueError, "Refusing"):
                self.sync["sync"]()

    def publish(self):
        self.sync["publish"](self.repo, self.public, self.files, 51, self.sha, self.pin)

    def valid(self):
        return self.sync["valid_public"](
            self.public, self.root / "published-files.json", 51, self.sha, self.pin
        )

    def test_damaged_and_unexpected_files_invalidate_receipt(self):
        self.sync["verify_indexes"] = Mock()
        self.sync["publication"] = Mock(return_value=self.files)
        self.publish()
        self.assertTrue(self.valid())
        for name in self.files:
            path = self.public / name
            path.write_bytes(b"corrupt")
            self.assertFalse(self.valid(), name)
            path.write_bytes(name.encode())
        (self.public / "unexpected").write_bytes(b"unlisted")
        self.assertFalse(self.valid())
        self.publish()
        self.assertTrue(self.valid())
        (self.public / "icons/icon.webp").unlink()
        self.assertFalse(self.valid())

    def test_bad_signature_or_failed_swap_leaves_old_generation(self):
        self.public.mkdir(parents=True)
        old = self.public / "entry.jar"
        old.write_bytes(b"old")
        self.sync["verify_indexes"] = Mock(side_effect=ValueError("Invalid signature"))
        with self.assertRaisesRegex(ValueError, "Invalid signature"):
            self.publish()
        self.assertEqual(b"old", old.read_bytes())
        self.sync["verify_indexes"] = Mock()
        self.sync["publication"] = Mock(return_value=self.files)
        with (
            patch.dict(self.sync, switch_directory=Mock(side_effect=OSError)),
            self.assertRaises(OSError),
        ):
            self.publish()
        self.assertEqual([old], list(self.public.iterdir()))
        self.assertEqual(b"old", old.read_bytes())
        self.assertFalse((self.root / "published").exists())

    def test_refuse_link_before_copy(self):
        file = self.repo / self.apk
        file.unlink()
        file.symlink_to(self.repo / "index.xml")
        with self.assertRaisesRegex(ValueError, "ordinary repository file"):
            self.publish()
        self.assertFalse(self.public.exists())


if __name__ == "__main__":
    unittest.main()
