"""Select GitHub Actions targets from two full commit SHAs."""

import re
import subprocess
import sys


TARGETS = ("android", "desktop", "browser", "tools", "docs", "cancellation")
ALL_TARGETS = frozenset(TARGETS)
SHA = re.compile(r"[0-9a-fA-F]{40}(?:[0-9a-fA-F]{24})?")
DIRECTORY_TARGETS = {
    b"app": ("android",),
    b"browser": ("browser",),
    b"desktop": ("desktop",),
    b"docs": ("docs",),
    b"player-core": ("android", "desktop", "browser"),
    b"shared": ("android", "desktop"),
    b"tools": ("tools",),
    b"wholphin-mpv-stub": ("android",),
}
REPOSITORY_WIDE_TOOLS = {
    b"tools/ci_targets.py",
    b"tools/release.py",
    b"tools/gradle-gedrosselt.sh",
    b"tools/tests/test_ci_targets.py",
}


def select_targets(base: str, head: str) -> frozenset[str]:
    if not all(SHA.fullmatch(sha) and sha.strip("0") for sha in (base, head)):
        return ALL_TARGETS

    try:
        diff = subprocess.run(
            [
                "git", "diff", "--no-renames", "--name-only", "-z",
                f"{base}^{{commit}}", f"{head}^{{commit}}", "--",
            ],
            stdout=subprocess.PIPE,
            stderr=subprocess.DEVNULL,
            check=True,
        ).stdout
    except (OSError, subprocess.CalledProcessError):
        return ALL_TARGETS

    if not diff or not diff.endswith(b"\0"):
        return ALL_TARGETS

    selected = set()
    for path in diff[:-1].split(b"\0"):
        directory, separator, _ = path.partition(b"/")
        if path in REPOSITORY_WIDE_TOOLS:
            return ALL_TARGETS
        if separator and directory in DIRECTORY_TARGETS:
            selected.update(DIRECTORY_TARGETS[directory])
            if path.startswith(b"app/src/main/"):
                selected.add("cancellation")
        elif not separator and path.endswith(b".md"):
            selected.add("docs")
        else:
            return ALL_TARGETS
    return frozenset(selected)


if __name__ == "__main__":
    args = sys.argv[1:]
    selected = select_targets(*args) if len(args) == 2 else ALL_TARGETS
    for target in TARGETS:
        print(f"{target}={str(target in selected).lower()}")
