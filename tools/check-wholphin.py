#!/usr/bin/env python3
"""Compare Wholphin with ChiliFin's last manual review. Read-only, no login required."""

import argparse
import datetime as dt
from fnmatch import fnmatchcase
import http.client
import json
from pathlib import Path
import re
import subprocess
import sys
import urllib.request

ROOT = Path(__file__).resolve().parents[1]
REVIEW = ROOT / "docs" / "wholphin-review.md"
REPO = "damontecres/Wholphin"
WEB = f"https://github.com/{REPO}"
SHA = r"[0-9a-f]{40}"
TAG = r"v[0-9]+\.[0-9]+\.[0-9]+"
REVIEW_AREAS = {
    "Build, SDK and CI": ("*.gradle.kts", "gradle/*", ".github/*"),
    "Permissions and upgrades": ("*/AndroidManifest.xml", "*/AppUpgradeHandler.kt", "*.proto", "*/schemas/*"),
    "Accounts and Seerr": ("*/ServerRepository.kt", "*/UserSwitchListener.kt", "*Seerr*", "*/seerr/*"),
    "Playback and decoders": ("*/playback/*", "*/util/profile/*", "*Playback*", "*Playlist*", "*/MusicService.kt"),
    "Home and browsing": ("*/Home*.kt", "*/CollectionFolder*.kt", "*/cards/*", "*/SortAndDirection.kt"),
}


def github(path):
    request = urllib.request.Request(
        f"https://api.github.com/repos/{REPO}/{path}",
        headers={"Accept": "application/vnd.github+json", "User-Agent": "ChiliFin-upstream-review"},
    )
    with urllib.request.urlopen(request, timeout=20) as response:
        return json.load(response)


def read_review():
    text = REVIEW.read_text(encoding="utf-8")
    rows = re.findall(rf"^\| (\d{{4}}-\d\d-\d\d) \| `({SHA})` \| `({TAG})` \|$", text, re.M)
    if len(rows) != 1:
        raise ValueError(f"Expected one dated main and stable release row in {REVIEW}")
    date, head, release = rows[0]
    return dt.date.fromisoformat(date), head, release


def integrated_release():
    gradle = (ROOT / "app/build.gradle.kts").read_text(encoding="utf-8")
    version = re.search(r'^val wholphinBase = "([0-9]+\.[0-9]+\.[0-9]+)"$', gradle, re.M)
    if not version:
        raise ValueError("Cannot determine the integrated wholphinBase")
    return "v" + version[1]


def recorded_backports():
    """A trailer records a previous decision. It does not prove that the patch is still active."""
    if not (ROOT / ".git").exists():
        return set()
    history = subprocess.check_output(
        [
            "git", "log", "--fixed-strings", "--grep=Wholphin-Commit:",
            "--format=%(trailers:key=Wholphin-Commit,valueonly)", "HEAD",
        ],
        cwd=ROOT, text=True,
    )
    return {line for line in history.splitlines() if re.fullmatch(SHA, line)}


def local_changes(integrated):
    """Include both names of a moved file. A source archive may lack Git history."""
    if not (ROOT / ".git").exists():
        return None
    tag = f"refs/tags/{integrated}"
    check = subprocess.run(["git", "rev-parse", "--verify", "--quiet", tag], cwd=ROOT, stdout=subprocess.DEVNULL)
    if check.returncode:
        return None
    paths = subprocess.check_output(
        ["git", "diff", "--no-ext-diff", "--no-renames", "--name-only", "-z", tag, "HEAD", "--"],
        cwd=ROOT, text=True, errors="replace",
    )
    return set(paths.split("\0")) - {""}


def compare(base, head):
    """Compare fixed revisions so a push between pages cannot shift the results."""
    if base == head:
        return [], []
    commits = {}
    page = 1
    expected = None
    while True:
        result = github(f"compare/{base}...{head}?per_page=100&page={page}")
        if page == 1 and result["status"] == "identical" and base.startswith("v") and result["total_commits"] == 0:
            return [], []
        if result["status"] != "ahead":
            raise ValueError(f"Check the upstream history at {WEB}/compare/{base}...{head}")
        total = result["total_commits"]
        if not isinstance(total, int) or total < 1 or (expected is not None and total != expected):
            raise ValueError("Inconsistent GitHub commit count")
        expected = total
        if page == 1:
            # GitHub includes changed files on the first page only, up to 300 for the full diff.
            files = result["files"]
            if not isinstance(files, list) or not all(isinstance(f, dict) and f.get("filename") for f in files):
                raise ValueError("Missing changed files")
        for commit in result["commits"]:
            sha = commit["sha"]
            if not re.fullmatch(SHA, sha) or sha in commits:
                raise ValueError("Invalid or repeated commit in the GitHub comparison")
            message = commit["commit"]["message"]
            if not isinstance(message, str):
                raise ValueError("Missing commit message")
            subject = message.partition("\n")[0]
            commits[sha] = "".join(c if c.isprintable() else " " for c in subject)
        if len(commits) == expected:
            if head not in commits:
                raise ValueError("GitHub omitted the requested head from the comparison")
            return list(commits.items()), files
        if not result["commits"] or len(commits) > expected:
            raise ValueError("Incomplete GitHub comparison")
        page += 1


def report(since_base=False):
    reviewed, previous, stable = read_review()
    integrated = integrated_release()
    head = github("git/ref/heads/main")["object"]["sha"]
    release = github("releases/latest")["tag_name"]
    if not re.fullmatch(SHA, head) or not re.fullmatch(TAG, release):
        raise ValueError("Unexpected Wholphin revision or release. Check GitHub manually.")
    base = integrated if since_base else previous
    print(f"Last review {reviewed}, next due {reviewed + dt.timedelta(days=7)}")
    print(f"ChiliFin uses Wholphin {integrated}")
    print(f"Main {WEB}/commit/{head}")
    print(f"Latest release {WEB}/releases/tag/{release}")
    if release != stable:
        print(f"Review the release change from {stable} to {release}.")
    if release != integrated:
        print(f"The integrated base differs from {release}. Rehearse the full merge separately.")
    commits, files = compare(base, head)
    if commits:
        print(f"Diff {WEB}/compare/{base}...{head}")
        paths = {f[key] for f in files for key in ("filename", "previous_filename") if key in f}
        for area, patterns in REVIEW_AREAS.items():
            if any(fnmatchcase(path, pattern) for path in paths for pattern in patterns):
                print(f"Review area – {area}")
        local = local_changes(integrated)
        if local is None:
            print(f"Local file comparison unavailable without Git history and tag {integrated}.")
        elif paths & local:
            print("Files changed on both sides, including possible backports")
            for path in sorted(paths & local):
                print("  " + "".join(c if c.isprintable() else " " for c in path))
        if len(files) >= 300:
            print("GitHub's file list may be truncated. Review the complete diff locally.")
    count = f"{len(commits)} commit" + ("" if len(commits) == 1 else "s")
    if since_base:
        print(f"{count} since {base}, including previously reviewed work.")
    else:
        print(f"{count} since the last review.")
    backports = recorded_backports() if commits else set()
    for sha, subject in commits:
        note = "[backport recorded] " if sha in backports else ""
        print(f"{WEB}/commit/{sha}  {note}{subject}")
    print("Record decisions in docs/wholphin-review.md after inspection. No files changed.")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--since-base", action="store_true", help="include all commits since the integrated release")
    try:
        report(parser.parse_args().since_base)
    except (OSError, http.client.HTTPException, subprocess.CalledProcessError, ValueError, KeyError, TypeError) as error:
        sys.exit(f"Review incomplete. Keep the existing checkpoint. {error}")
