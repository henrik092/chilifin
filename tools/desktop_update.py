#!/usr/bin/python3
"""Keep an opted-in Linux menu installation on the latest stable ChiliFin build."""

import fcntl
import hashlib
import json
import os
import re
import shutil
import subprocess
import sys
import tarfile
import tempfile
import zipfile
from pathlib import Path

REPO = "henrik092/chilifin"
LAUNCHER = "chilifin-desktop.sh"
JAR = "lib/chilifin-desktop.jar"
VERSION = r"[0-9]+\.[0-9]+\.[0-9]+"


def asset_name(build):
    return f"chilifin-desktop-{build}-linux-x64.tar.gz"


def release_info(metadata):
    if metadata.get("draft") is not False or metadata.get("prerelease") is not False:
        raise ValueError("Not a stable release")
    match = re.fullmatch(
        rf"ChiliFin ({VERSION}) \(Build ([1-9][0-9]*)\)", metadata.get("name", "")
    )
    if not match or metadata.get("tag_name") != "chilifin-" + match[2]:
        raise ValueError("Unexpected release name or tag")
    build = int(match[2])
    assets = [a for a in metadata["assets"] if a["name"] == asset_name(build)]
    if len(assets) != 1 or not re.fullmatch(
        r"sha256:[0-9a-f]{64}", assets[0].get("digest") or ""
    ):
        raise ValueError("Missing or ambiguous Linux download or SHA-256")
    return build, match[1], assets[0]["digest"][7:]


def installed(app):
    if not os.access(app / LAUNCHER, os.X_OK):
        raise ValueError("Missing launcher")
    with zipfile.ZipFile(app / JAR) as jar:
        properties = jar.read("chilifin-version.properties").decode()
    match = re.fullmatch(
        rf"version=({VERSION})\nbuildNumber=([1-9][0-9]*)\n?", properties
    )
    if not match:
        raise ValueError("Invalid application version")
    return int(match[2]), match[1]


def unpack(archive, destination, build, version, digest):
    with archive.open("rb") as source:
        if hashlib.file_digest(source, "sha256").hexdigest() != digest:
            raise ValueError("Linux archive SHA-256 mismatch")
    (destination / "lib").mkdir()
    size = 0
    with tarfile.open(archive, "r:gz") as package:
        for member in package:
            if member.isdir() and member.name in (
                "chilifin-desktop",
                "chilifin-desktop/lib",
            ):
                continue
            match = re.fullmatch(
                r"chilifin-desktop/(chilifin-desktop\.sh|lib/[\w.+-]+\.jar)",
                member.name,
            )
            size += member.size
            if not match or not member.isfile() or size > 512 * 1024**2:
                raise ValueError("Unexpected Linux archive member")
            target = destination / match[1]
            if target.exists():
                raise ValueError("Duplicate Linux archive member")
            with package.extractfile(member) as source, target.open("xb") as output:
                shutil.copyfileobj(source, output)
            target.chmod(0o700 if match[1] == LAUNCHER else 0o600)
    if installed(destination) != (build, version):
        raise ValueError("Application does not match the release")


def fetch(url, timeout, size, output=None):
    # Bound total wait time even on an offline network. Ignore user curl settings.
    return subprocess.run(
        [
            "/usr/bin/curl",
            "-q",
            "--proto",
            "=https",
            "--fail",
            "--silent",
            "--location",
            "--max-time",
            str(timeout),
            "--max-filesize",
            str(size),
            url,
        ],
        stdout=output or subprocess.PIPE,
        check=True,
        timeout=timeout + 1,
    ).stdout


def latest():
    raw = fetch(f"https://api.github.com/repos/{REPO}/releases/latest", 3, 1024**2)
    return release_info(json.loads(raw))


def verify_launch(app, scratch):
    # Use the same launcher and JVM as the menu, without opening a window or a profile.
    result = subprocess.run(
        [app / LAUNCHER, "--help"],
        cwd=scratch,
        capture_output=True,
        check=True,
        env={
            **os.environ,
            "CHILIFIN_CONFIG_DIR": str(scratch / "profile"),
            "CHILIFIN_MUTE": "1",
        },
        timeout=15,
    )
    if b"ChiliFin for the PC" not in result.stderr:
        raise ValueError("Unexpected launcher output")


def current(base):
    link = base / "current"
    original = base.parent / "chilifin-desktop"
    if link.is_symlink():
        target = link.readlink()
        if (
            re.fullmatch(r"build-[1-9][0-9]*-[a-z0-9_]+", str(target))
            and not (base / target).is_symlink()
            and os.access(base / target / LAUNCHER, os.X_OK)
            and (base / target / JAR).is_file()
        ):
            return base / target
    return original


def update(base, release, *, check_only=False):
    build, version, digest = release
    active = current(base)
    code, name = installed(active)
    if (code, name) == (build, version):
        return active
    if check_only or code >= build:
        raise ValueError(
            f"Installed {name} ({code}), latest stable {version} ({build})"
        )
    base.mkdir(mode=0o700, parents=True, exist_ok=True)
    with (base / "update.lock").open("a") as lock:
        fcntl.flock(lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
        link = base / "current"
        if link.exists() and not link.is_symlink():
            raise ValueError("The desktop release link is occupied")
        if current(base) != active:
            raise ValueError("Installation changed during the release check")
        # Never replace JARs used by an open player. Switch only future launches.
        with tempfile.TemporaryDirectory(dir=base) as temp:
            scratch = Path(temp)
            archive = scratch / "desktop.tar.gz"
            url = f"https://github.com/{REPO}/releases/download/chilifin-{build}/"
            sums = fetch(url + "SHA256SUMS", 5, 64 * 1024).decode().splitlines()
            if sums.count(f"{digest}  {asset_name(build)}") != 1:
                raise ValueError("Linux archive differs from SHA256SUMS")
            with archive.open("xb") as output:
                fetch(url + asset_name(build), 60, 256 * 1024**2, output)
            stage = scratch / "app"
            stage.mkdir()
            unpack(archive, stage, build, version, digest)
            verify_launch(stage, scratch)
            # A crash just before switching the link must not prevent a retry.
            target = base / f"build-{build}-{scratch.name}"
            new_link = scratch / "current"
            new_link.symlink_to(target.name)
            stage.rename(target)
            new_link.replace(link)
            return target


def main(args):
    base = Path.home() / ".local/share/chilifin-desktop-releases"
    launch = args[:1] == ["--launch"]
    if not launch and (
        len(args) not in (1, 2) or args[0] not in ("--check", "--update")
    ):
        sys.exit(
            "Usage: chilifin-update --check [build] | --update [build] | --launch [player options]"
        )
    try:
        release = latest()
        if not launch and len(args) == 2 and int(args[1]) != release[0]:
            raise ValueError("Latest release is not the requested build")
        app = update(base, release, check_only=args[0] == "--check")
    except Exception as error:  # noqa: BLE001 - fall back to local playback on any update failure
        print(f"ChiliFin update skipped: {error}", file=sys.stderr)
        if not launch:
            return 1
        app = current(base)
    if launch:
        os.execv(app / LAUNCHER, [str(app / LAUNCHER), *args[1:]])
    build, version = installed(app)
    print(f"ChiliFin {version} (Build {build}) at {app}")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
