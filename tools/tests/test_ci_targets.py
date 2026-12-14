"""Exercise the CI selector against disposable Git repositories."""

import os
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest


SELECTOR = Path(__file__).resolve().parents[1] / "ci_targets.py"
TARGETS = ("android", "desktop", "browser", "tools", "docs", "cancellation")


class CiTargetsTest(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.root = Path(temp.name)
        self.env = {
            **{name: value for name, value in os.environ.items() if not name.startswith("GIT_")},
            "GIT_CONFIG_GLOBAL": os.devnull,
            "GIT_CONFIG_NOSYSTEM": "1",
            "GIT_CEILING_DIRECTORIES": str(self.root),
            "GIT_AUTHOR_NAME": "CI Test",
            "GIT_AUTHOR_EMAIL": "test@example.invalid",
            "GIT_COMMITTER_NAME": "CI Test",
            "GIT_COMMITTER_EMAIL": "test@example.invalid",
        }
        self.repo = self.root / "checkout"
        self.repo.mkdir()
        self.git("init", "--quiet", "--object-format=sha1")
        self.write("browser/source.ts")
        self.base = self.commit()

    def git(self, *args):
        return subprocess.run(
            ["git", *args], cwd=self.repo, env=self.env, check=True,
            capture_output=True, text=True,
        ).stdout.strip()

    def write(self, name):
        path = self.repo / name
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text("test content\n", encoding="utf-8")

    def commit(self):
        self.git("add", "--all")
        self.git("commit", "--quiet", "--allow-empty", "-m", "Test change")
        return self.git("rev-parse", "HEAD")

    def assert_targets(self, *args, enabled, cwd=None):
        result = subprocess.run(
            [sys.executable, str(SELECTOR), *args], cwd=cwd or self.repo,
            env=self.env, check=True, capture_output=True, text=True,
        )
        self.assertEqual(result.stderr, "")
        expected = "".join(f"{name}={str(name in enabled).lower()}\n" for name in TARGETS)
        self.assertEqual(result.stdout, expected)

    def test_scoped_changes(self):
        cases = {
            "app/src/main/java/App.kt": {"android", "cancellation"},
            "app/src/test/AppTest.kt": {"android"},
            "app/build.gradle.kts": {"android"},
            "wholphin-mpv-stub/build.gradle.kts": {"android"},
            "desktop/src/Main.kt": {"desktop"},
            "shared/src/Common.kt": {"android", "desktop"},
            "browser/package.json": {"browser"},
            "player-core/src/commonMain/kotlin/PlayerPolicy.kt": {"android", "desktop", "browser"},
            "player-core/scenarios.json": {"android", "desktop", "browser"},
            "docs/images/phone.png": {"docs"},
            "README.md": {"docs"},
            "tools/fdroid-sync.py": {"tools"},
        }
        previous = self.base
        for path, enabled in cases.items():
            with self.subTest(path=path):
                self.write(path)
                head = self.commit()
                self.assert_targets(previous, head, enabled=enabled)
                previous = head

    def test_repository_wide_and_unknown_changes(self):
        previous = self.base
        for path in (
            ".github/workflows/ci.yml",
            "tools/release.py",
            "tools/gradle-gedrosselt.sh",
            "tools/ci_targets.py",
            "tools/tests/test_ci_targets.py",
            "gradle/chilifin-version.txt",
            "gradle/libs.versions.toml",
            "settings.gradle.kts",
            "package.json",
            "browser-extra/README.md",
        ):
            with self.subTest(path=path):
                self.write(path)
                head = self.commit()
                self.assert_targets(previous, head, enabled=TARGETS)
                previous = head

    def test_rename_between_targets_checks_both_paths(self):
        self.write("app/src/main/.keep")
        base = self.commit()
        self.git("config", "diff.renames", "true")
        self.git("mv", "browser/source.ts", "app/src/main/source.ts")
        self.assert_targets(base, self.commit(), enabled={"android", "browser", "cancellation"})

    def test_deletion_checks_the_old_path(self):
        self.git("rm", "browser/source.ts")
        self.assert_targets(self.base, self.commit(), enabled={"browser"})

    def test_paths_with_newlines_and_late_diff_entries(self):
        for index in range(350):
            self.write(f"browser/{index}.ts")
        self.write("browser/new\nname-ä.ts")
        self.write("tools/fdroid-sync.py")
        self.assert_targets(self.base, self.commit(), enabled={"browser", "tools"})

    def test_compares_the_supplied_commits(self):
        self.write("docs/guide.md")
        head = self.commit()
        self.write("app/build.gradle.kts")
        self.commit()
        self.write("tools/release.py")
        self.assert_targets(self.base, head, enabled={"docs"})

    def test_invalid_missing_and_non_commit_base(self):
        self.write("docs/guide.md")
        head = self.commit()
        tree = self.git("rev-parse", f"{self.base}^{{tree}}")
        for base in ("", "HEAD", "--no-index", "0" * 40, "f" * 40, tree):
            with self.subTest(base=base):
                self.assert_targets(base, head, enabled=TARGETS)
        self.assert_targets(head, enabled=TARGETS)
        self.assert_targets(self.base, "f" * 40, enabled=TARGETS)

    def test_empty_diff_enables_every_target(self):
        self.assert_targets(self.base, self.commit(), enabled=TARGETS)

    def test_git_diff_failure_enables_every_target(self):
        outside = self.root / "outside"
        outside.mkdir()
        self.assert_targets(self.base, self.base, cwd=outside, enabled=TARGETS)


if __name__ == "__main__":
    unittest.main()
