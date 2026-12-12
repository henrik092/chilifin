"""Offline checks for the manual Wholphin review."""

import contextlib
import datetime as dt
import importlib.util
import io
from pathlib import Path
import unittest
from unittest.mock import patch

spec = importlib.util.spec_from_file_location("check_wholphin", Path(__file__).resolve().parents[1] / "check-wholphin.py")
review = importlib.util.module_from_spec(spec)
spec.loader.exec_module(review)

BASE = "a" * 40
FIRST = "b" * 40
HEAD = "c" * 40


def page(*shas, total=2):
    return {
        "status": "ahead",
        "total_commits": total,
        "files": [],
        "commits": [{"sha": sha, "commit": {"message": "A fix\n\nBody"}} for sha in shas],
    }


class WholphinReviewTest(unittest.TestCase):
    def test_project_checkpoint_can_be_read(self):
        date, main, stable = review.read_review()
        self.assertIsInstance(date, dt.date)
        self.assertRegex(main, review.SHA)
        self.assertRegex(stable, review.TAG)
        self.assertRegex(review.integrated_release(), review.TAG)

    def test_new_release_without_new_main_commit_is_reported(self):
        responses = [{"object": {"sha": BASE}}, {"tag_name": "v1.2.0"}]
        out = io.StringIO()
        with patch.object(review, "read_review", return_value=(dt.date(2026, 12, 12), BASE, "v1.1.2")), \
                patch.object(review, "github", side_effect=responses), contextlib.redirect_stdout(out):
            review.report()
        self.assertIn("Review the release change from v1.1.2 to v1.2.0", out.getvalue())
        self.assertIn("0 commits since the last review", out.getvalue())
        self.assertIn("next due 2026-12-19", out.getvalue())

    def test_reviewing_a_release_does_not_count_as_integrating_it(self):
        responses = [{"object": {"sha": HEAD}}, {"tag_name": "v1.2.0"}, page(HEAD, total=1)]
        out = io.StringIO()
        with patch.object(review, "read_review", return_value=(dt.date(2026, 12, 12), HEAD, "v1.2.0")), \
                patch.object(review, "integrated_release", return_value="v1.1.2"), \
                patch.object(review, "local_changes", return_value=None), \
                patch.object(review, "recorded_backports", return_value=set()), \
                patch.object(review, "github", side_effect=responses) as api, contextlib.redirect_stdout(out):
            review.report(since_base=True)
        self.assertIn("integrated base differs from v1.2.0", out.getvalue())
        self.assertIn("Local file comparison unavailable", out.getvalue())
        self.assertIn("1 commit since v1.1.2", out.getvalue())
        api.assert_called_with(f"compare/v1.1.2...{HEAD}?per_page=100&page=1")

    def test_pins_both_pages_and_lists_commits_even_without_a_release(self):
        first = page(FIRST)
        first["files"] = [{"filename": "other.kt", "previous_filename": "app/ui/playback/Controller.kt"}]
        last = page(HEAD)
        del last["files"]
        responses = [{"object": {"sha": HEAD}}, {"tag_name": "v1.1.2"}, first, last]
        out = io.StringIO()
        with patch.object(review, "read_review", return_value=(dt.date(2026, 12, 12), BASE, "v1.1.2")), \
                patch.object(review, "local_changes", return_value={"app/ui/playback/Controller.kt", "local.kt"}), \
                patch.object(review, "recorded_backports", return_value={FIRST}), \
                patch.object(review, "github", side_effect=responses) as api, contextlib.redirect_stdout(out):
            review.report()
        self.assertEqual(
            [f"compare/{BASE}...{HEAD}?per_page=100&page={i}" for i in [1, 2]],
            [call.args[0] for call in api.call_args_list[2:]],
        )
        self.assertIn("2 commits since the last review", out.getvalue())
        self.assertIn("Playback and decoders", out.getvalue())
        self.assertIn("app/ui/playback/Controller.kt", out.getvalue())
        self.assertNotIn("local.kt", out.getvalue())
        self.assertNotIn("other.kt", out.getvalue())
        self.assertIn(f"/commit/{FIRST}  [backport recorded] A fix", out.getvalue())
        self.assertIn(f"/commit/{HEAD}  A fix", out.getvalue())
        self.assertNotIn("Body", out.getvalue())

    def test_never_reports_a_partial_or_rewritten_history_as_complete(self):
        cases = [
            [{"status": "diverged"}],
            [{"status": "behind"}],
            [page(FIRST), page()],
            [page(FIRST), page(FIRST)],
            [page(FIRST, total=1)],
            [page(FIRST), page(HEAD, total=3)],
            [dict(page(FIRST, HEAD), files=[{}])],
            [dict(page(HEAD, total=1), commits=[{"sha": HEAD, "commit": {"message": None}}])],
            [page(total=0)],
        ]
        for results in cases:
            with self.subTest(results=results), patch.object(review, "github", side_effect=results):
                with self.assertRaises(ValueError):
                    review.compare(BASE, HEAD)
