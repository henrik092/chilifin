"""Local collector contract tests; no server or credential files are read."""

import contextlib
import importlib.util
import io
import json
import os
from pathlib import Path
import stat
import tempfile
import unittest
from unittest.mock import patch

spec = importlib.util.spec_from_file_location("feedback_holen", Path(__file__).resolve().parents[1] / "feedback-holen.py")
collector = importlib.util.module_from_spec(spec)
spec.loader.exec_module(collector)


class FeedbackCollectorTest(unittest.TestCase):
    def run_collector(self, folder, documents, *, notify=False):
        logs = [{"Name": name, "DateModified": "2026-12-10T12:00:00Z"} for name in documents]

        def api(_url, _key, path):
            if path == "/System/Logs":
                return json.dumps(logs).encode()
            name = path.split("name=", 1)[1]
            return documents[name].encode()

        with patch.object(collector, "TARGET", folder / "reports"), \
             patch.object(collector, "STATE_FILE", folder / "state.json"), \
             patch.object(collector, "read_credentials", return_value=("http://example.invalid", "fictional")), \
             patch.object(collector, "api", side_effect=api), \
             patch("sys.argv", ["feedback-holen.py"] + (["--notify"] if notify else [])), \
             contextlib.redirect_stdout(io.StringIO()), contextlib.redirect_stderr(io.StringIO()):
            self.assertEqual(0, collector.main())
        return json.loads((folder / "state.json").read_text())["seen"]

    def test_bad_crash_fields_do_not_block_later_documents(self):
        good = "upload_good.log"
        documents = {
            "upload_badtrace.log": collector.CRASH + '\n{"STACK_TRACE": ["bad"]}',
            "upload_badlogcat.log": collector.CRASH + '\n{"LOGCAT": {"bad": true}}',
            good: collector.FEEDBACK + "\n=== message ===\nWorks\n=== log ===\nline",
        }
        with tempfile.TemporaryDirectory() as tmp:
            folder = Path(tmp)
            self.assertEqual(sorted(documents), self.run_collector(folder, documents))
            reports = list((folder / "reports").glob("*/feedback.md"))
            self.assertEqual(1, len(reports))
            self.assertIn("Works", reports[0].read_text())

    def test_optional_crash_text_may_be_null(self):
        crash = collector.parse_crash(collector.CRASH + '\n{"STACK_TRACE":null,"LOGCAT":null}')
        self.assertEqual("unknown error", crash["error"])
        self.assertEqual("", crash["trace"])
        self.assertEqual("", crash["logcat"])

    def test_failed_local_write_is_retried_and_other_documents_are_collected(self):
        failed, good = "upload_retry.log", "upload_good.log"
        documents = {name: collector.FEEDBACK + "\n=== message ===\nTest" for name in (failed, good)}
        store = collector.store

        def write(name, *args):
            if name == failed:
                raise OSError("temporary storage error")
            return store(name, *args)

        with tempfile.TemporaryDirectory() as tmp:
            folder = Path(tmp)
            with patch.object(collector, "store", side_effect=write):
                self.assertEqual([good], self.run_collector(folder, documents))
            self.assertEqual(sorted(documents), self.run_collector(folder, documents))
            self.assertEqual(2, len(list((folder / "reports").glob("*/feedback.md"))))

    def test_failed_notification_is_retried_once_without_repeating_completed_reports(self):
        name = "upload_retry.log"
        documents = {name: collector.FEEDBACK + "\n=== message ===\nTest"}
        with tempfile.TemporaryDirectory() as tmp:
            folder = Path(tmp)
            with patch.object(collector, "notify", side_effect=[False, True]) as notify:
                self.assertEqual([], self.run_collector(folder, documents, notify=True))
                self.assertEqual([name], self.run_collector(folder, documents, notify=True))
                self.assertEqual([name], self.run_collector(folder, documents, notify=True))
                self.assertEqual(2, notify.call_count)

    def test_failed_state_write_preserves_the_previous_completed_documents(self):
        with tempfile.TemporaryDirectory() as tmp:
            state = Path(tmp) / "state.json"
            state.write_text('{"seen":["upload_old.log"]}')
            def failing_dump(_data, stream, **_kwargs):
                stream.write("{")
                stream.flush()
                raise OSError("interrupted write")

            with patch.object(collector, "STATE_FILE", state), patch.object(json, "dump", side_effect=failing_dump):
                with self.assertRaises(OSError):
                    collector.save_state({"upload_new.log"}, [{"Name": "upload_new.log"}])
            self.assertEqual(["upload_old.log"], json.loads(state.read_text())["seen"])

    def test_state_is_flushed_and_synced_before_replace_then_directory_is_synced(self):
        with tempfile.TemporaryDirectory() as tmp:
            state = Path(tmp) / "state.json"
            expected = {"seen": ["upload_new.log"]}
            events = []
            fsync = os.fsync
            replace = Path.replace

            def sync(fd):
                is_directory = stat.S_ISDIR(os.fstat(fd).st_mode)
                if not is_directory:
                    # A second reader sees the full JSON only after the writer's buffer is flushed.
                    self.assertEqual(expected, json.loads(state.with_suffix(".tmp").read_text()))
                events.append("directory sync" if is_directory else "file sync")
                fsync(fd)

            def replace_state(path, target):
                events.append("replace")
                return replace(path, target)

            with patch.object(collector, "STATE_FILE", state), \
                 patch.object(os, "fsync", side_effect=sync), \
                 patch.object(Path, "replace", replace_state):
                collector.save_state({"upload_new.log"}, [{"Name": "upload_new.log"}])
            self.assertEqual(["file sync", "replace", "directory sync"], events)
            self.assertEqual(expected, json.loads(state.read_text()))


if __name__ == "__main__":
    unittest.main()
