"""Publish stable, verified ChiliFin phone APKs to a dedicated F-Droid repository."""

import fcntl
import hashlib
import json
import os
import re
import subprocess
import tempfile
from pathlib import Path
from urllib.request import urlopen

from fdroidserver import common, index

ROOT = Path.home() / ".local/share/chilifin-fdroid"
SDK = Path.home() / "Android/Sdk/build-tools/36.0.0"
RELEASES = "https://github.com/henrik092/chilifin/releases/download"
SIGNER = "50034daa3fbbe20a552e161dab44841e1c5d6c8d56d16eeab4ba9ed4add267e2"
PACKAGE = "app.chilifin"


def digest(path):
    with path.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


def verify(apk, code, expected):
    if digest(apk) != expected:
        raise ValueError("Unexpected APK digest")
    certs = subprocess.check_output(
        [SDK / "apksigner", "verify", "--print-certs", apk], text=True
    )
    if re.findall(
        r"^Signer #\d+ certificate SHA-256 digest: (.+)$", certs, re.MULTILINE
    ) != [SIGNER]:
        raise ValueError("Unexpected release signer")
    info = subprocess.check_output([SDK / "aapt2", "dump", "badging", apk], text=True)
    match = re.match(
        rf"package: name='app\.chilifin' versionCode='{code}' versionName='(\d+\.\d+\.\d+)'",
        info,
    )
    if not match or "native-code: 'arm64-v8a'" not in info.splitlines():
        raise ValueError("Unexpected package, version or ABI")
    return match[1]


def sync():
    with urlopen(
        "https://api.github.com/repos/henrik092/chilifin/releases/latest", timeout=30
    ) as response:
        release = json.load(response)
    tag = release["tag_name"]
    if (
        release["draft"]
        or release["prerelease"]
        or not re.fullmatch(r"chilifin-[1-9]\d*", tag)
    ):
        raise ValueError("Expected stable ChiliFin release")
    code = int(tag.split("-")[1])
    name = f"{tag}-phone-arm64-v8a.apk"
    (asset,) = [a for a in release["assets"] if a["name"] == name]
    expected = asset["digest"].removeprefix("sha256:")
    public = ROOT / "public/fdroid/repo"
    public.mkdir(parents=True, exist_ok=True)
    repo = Path("repo")
    apk = repo / f"{PACKAGE}_{code}.apk"
    builds = [
        int(p.stem.split("_")[1])
        for folder in (public, repo)
        for p in folder.glob("app.chilifin_*.apk")
    ]
    if builds and max(builds) > code:
        raise ValueError("Refusing rollback")
    marker = ROOT / "published"
    if (
        marker.exists()
        and marker.read_text() == f"{code} {expected}"
        and (public / "entry.jar").is_file()
        and (public / "index-v2.json").is_file()
        and (public / apk.name).is_file()
        and digest(public / apk.name) == expected
    ):
        print(f"Already published {tag}")
        return
    if not apk.exists():
        with tempfile.TemporaryDirectory(dir=ROOT) as temp:
            path = Path(temp) / name
            subprocess.run(
                [
                    "curl",
                    "-fsSL",
                    "--proto",
                    "=https",
                    "--max-time",
                    "180",
                    "--max-filesize",
                    "200000000",
                    "-o",
                    path,
                    f"{RELEASES}/{tag}/{name}",
                ],
                check=True,
            )
            version = verify(path, code, expected)
            path.replace(apk)
    else:
        version = verify(apk, code, expected)

    metadata = Path("metadata/app.chilifin.yml")
    body = metadata.read_text().split("CurrentVersion:")[0]
    metadata.write_text(
        f"{body.rstrip()}\nCurrentVersion: {version}\nCurrentVersionCode: {code}\n"
    )
    subprocess.run([ROOT / "venv/bin/fdroid", "update"], check=True)
    common.read_config()
    entry, _, _ = index.get_index_from_jar(
        str(repo / "entry.jar"), (ROOT / "fingerprint").read_text().strip()
    )
    data = repo / "index-v2.json"
    if digest(data) != entry["index"]["sha256"]:
        raise ValueError("Invalid signed index")
    packages = json.loads(data.read_text())["packages"]
    versions = packages[PACKAGE]["versions"]
    if (
        set(packages) != {PACKAGE}
        or versions[expected]["file"]["name"] != "/" + apk.name
    ):
        raise ValueError("Unexpected index contents")
    files = [
        "entry.json",
        "index-v2.json",
        "index-v1.json",
        "index.xml",
        "index.html",
        "index.css",
        "index.png",
        "icons/icon.webp",
    ]
    files.extend(
        str(p.relative_to(repo))
        for pattern in ("diff/*.json", "app.chilifin/en-US/icon*.png", "icons*/*.png")
        for p in repo.glob(pattern)
    )
    for sha, item in versions.items():
        path = repo / f"{PACKAGE}_{item['manifest']['versionCode']}.apk"
        if item["manifest"]["signer"]["sha256"] != [SIGNER] or digest(path) != sha:
            raise ValueError("Invalid indexed APK")
        files.append(path.name)
    # Keep private build state out of the web root. Publish signed entry points last.
    for batch in (files, ["index.jar", "index-v1.jar", "entry.jar"]):
        subprocess.run(
            ["rsync", "-rtc", "--files-from=-", "repo/", public],
            input="\n".join(batch) + "\n",
            text=True,
            check=True,
        )
    marker.write_text(f"{code} {expected}")
    print(f"Published {tag}")


if __name__ == "__main__":
    os.umask(0o077)
    os.chdir(ROOT / "source")
    with (ROOT / "sync.lock").open("w") as lock:
        fcntl.flock(lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
        sync()
