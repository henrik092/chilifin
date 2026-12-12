"""Publish stable, verified ChiliFin phone APKs to a dedicated F-Droid repository."""

import ctypes
import fcntl
import hashlib
import json
import os
import re
import shutil
import subprocess
import tempfile
import zipfile
from pathlib import Path
from urllib.request import urlopen

ROOT = Path.home() / ".local/share/chilifin-fdroid"
SDK = Path.home() / "Android/Sdk/build-tools/36.0.0"
RELEASES = "https://github.com/henrik092/chilifin/releases/download"
SIGNER = "50034daa3fbbe20a552e161dab44841e1c5d6c8d56d16eeab4ba9ed4add267e2"
PACKAGE = "app.chilifin"
ADDRESS = "https://t3-box.tail04634c.ts.net:8443/fdroid/repo"
BASE_FILES = {
    "entry.jar",
    "entry.json",
    "index-v2.json",
    "index-v1.jar",
    "index-v1.json",
    "index.jar",
    "index.xml",
    "index.html",
    "index.css",
    "index.png",
    "icons/icon.webp",
    "app.chilifin/en-US/icon.png",
}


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


def latest(release):
    tag = release["tag_name"]
    if (
        release["draft"]
        or release["prerelease"]
        or not re.fullmatch(r"chilifin-[1-9][0-9]*", tag)
    ):
        raise ValueError("Expected stable ChiliFin release")
    name = f"{tag}-phone-arm64-v8a.apk"
    (asset,) = [a for a in release["assets"] if a["name"] == name]
    match = re.fullmatch(r"sha256:([a-f0-9]{64})", asset.get("digest") or "")
    if not match:
        raise ValueError("Missing or invalid GitHub SHA-256")
    return tag, int(tag.split("-")[1]), name, match[1]


def update_versions(body, version, code):
    for key, value in (("CurrentVersion", version), ("CurrentVersionCode", code)):
        body, changes = re.subn(
            rf"^{key}:.*$", f"{key}: {value}", body, flags=re.MULTILINE
        )
        if changes > 1:
            raise ValueError("Duplicate version field")
        if not changes:
            body = body.rstrip() + f"\n{key}: {value}\n"
    return body


def public_files(directory):
    files = {}
    if directory.is_symlink():
        raise ValueError("Unexpected repository link")
    for path in directory.rglob("*"):
        if path.is_symlink() or not (path.is_dir() or path.is_file()):
            raise ValueError("Unexpected file type")
        if path.is_file():
            files[path.relative_to(directory).as_posix()] = digest(path)
    return files


def valid_public(public, receipt, code, expected, fingerprint):
    try:
        record = json.loads(receipt.read_text())
        if (
            record["code"] != code
            or record["fingerprint"] != fingerprint
            or record["address"] != ADDRESS
            or record["signer"] != SIGNER
            or record["files"][f"{PACKAGE}_{code}.apk"] != expected
            or not BASE_FILES.issubset(record["files"])
        ):
            return False
        return record["files"] == public_files(public)
    except (FileNotFoundError, KeyError, TypeError, ValueError):
        return False


def verify_indexes(repo, fingerprint):
    from fdroidserver import common, index

    common.read_config()
    for jar, document in (
        ("entry.jar", "entry.json"),
        ("index-v1.jar", "index-v1.json"),
        ("index.jar", "index.xml"),
    ):
        path = str(repo / jar)
        # fdroidserver signs the two legacy formats with the older JAR algorithm.
        if jar == "entry.jar":
            common.verify_jar_signature(path)
        else:
            common.verify_deprecated_jar_signature(path)
        with zipfile.ZipFile(path) as archive:
            members = [n for n in archive.namelist() if not n.startswith("META-INF/")]
            if (
                members != [document]
                or index.get_public_key_from_jar(archive)[1] != fingerprint
                or archive.read(document) != (repo / document).read_bytes()
            ):
                raise ValueError("Unexpected signed document")


def publication(repo, code, expected):
    files = set(BASE_FILES)

    def include(info, pattern):
        name = info["name"]
        if not re.fullmatch(pattern, name):
            raise ValueError("Invalid index file name")
        path = repo / name[1:]
        if path.stat().st_size != info["size"] or digest(path) != info["sha256"]:
            raise ValueError("File does not match signed index")
        files.add(name[1:])

    entry = json.loads((repo / "entry.json").read_text())
    include(entry["index"], r"/index-v2\.json")
    for timestamp, diff in entry.get("diffs", {}).items():
        if not timestamp.isdecimal() or diff["name"] != f"/diff/{timestamp}.json":
            raise ValueError("Unexpected diff")
        include(diff, r"/diff/[0-9]+\.json")
    data = json.loads((repo / "index-v2.json").read_text())
    packages = data["packages"]
    if data["repo"]["address"] != ADDRESS or set(packages) != {PACKAGE}:
        raise ValueError("Unexpected repository address or package")
    for icon in data["repo"]["icon"].values():
        include(icon, r"/icons/icon\.webp")
    for icon in packages[PACKAGE]["metadata"]["icon"].values():
        include(icon, r"/app\.chilifin/en-US/icon[_a-zA-Z0-9=-]*\.png")
    versions = packages[PACKAGE]["versions"]
    builds = {}
    for sha, item in versions.items():
        manifest = item["manifest"]
        build = manifest["versionCode"]
        if (
            type(build) is not int
            or build in builds
            or not 0 < build <= code
            or manifest["signer"]["sha256"] != [SIGNER]
            or manifest["nativecode"] != ["arm64-v8a"]
            or item["file"]["name"] != f"/{PACKAGE}_{build}.apk"
            or item["file"]["sha256"] != sha
        ):
            raise ValueError("Invalid indexed APK")
        include(item["file"], r"/app\.chilifin_[0-9]+\.apk")
        builds[build] = sha
    legacy = json.loads((repo / "index-v1.json").read_text())
    if (
        builds.get(code) != expected
        or legacy["repo"]["address"] != ADDRESS
        or set(legacy["packages"]) != {PACKAGE}
        or sorted((v["versionCode"], v["hash"]) for v in legacy["packages"][PACKAGE])
        != sorted(builds.items())
    ):
        raise ValueError("Unexpected index contents")
    for icon in repo.glob("icons*/*.png"):
        name = icon.relative_to(repo).as_posix()
        if re.fullmatch(r"icons(?:-[0-9]+)?/app\.chilifin\.[0-9]+\.png", name):
            files.add(name)
    return files


def switch_directory(stage, public):
    """Linux renameat2 swaps directories without exposing a half-copied generation."""
    if not public.exists():
        stage.rename(public)
        return
    if public.is_symlink() or not public.is_dir():
        raise ValueError("Invalid publication directory")
    exchange = ctypes.CDLL(None, use_errno=True).renameat2
    exchange.argtypes = [
        ctypes.c_int,
        ctypes.c_char_p,
        ctypes.c_int,
        ctypes.c_char_p,
        ctypes.c_uint,
    ]
    exchange.restype = ctypes.c_int
    if exchange(-100, os.fsencode(stage), -100, os.fsencode(public), 2) != 0:
        err = ctypes.get_errno()
        raise OSError(err, os.strerror(err))


def publish(repo, public, files, code, expected, fingerprint):
    public.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=ROOT) as temp:
        stage = Path(temp) / "repo"
        for name in sorted(files):
            src = repo / name
            if src.resolve() != src.absolute() or not src.is_file():
                raise ValueError("Expected an ordinary repository file")
            dest = stage / name
            dest.parent.mkdir(parents=True, exist_ok=True)
            shutil.copyfile(src, dest)
        verify_indexes(stage, fingerprint)
        if publication(stage, code, expected) != files:
            raise ValueError("Incomplete publication")
        receipt = Path(temp) / "receipt"
        receipt.write_text(
            json.dumps(
                {
                    "code": code,
                    "files": public_files(stage),
                    "address": ADDRESS,
                    "fingerprint": fingerprint,
                    "signer": SIGNER,
                },
                sort_keys=True,
            )
        )
        marker = Path(temp) / "published"
        marker.write_text(f"{code} {expected}")
        switch_directory(stage, public)
        receipt.replace(ROOT / "published-files.json")
        marker.replace(ROOT / "published")


def sync():
    with urlopen(
        "https://api.github.com/repos/henrik092/chilifin/releases/latest", timeout=30
    ) as response:
        tag, code, name, expected = latest(json.load(response))
    public = ROOT / "public/fdroid/repo"
    repo = Path("repo")
    apk = repo / f"{PACKAGE}_{code}.apk"
    marker = ROOT / "published"
    previous = marker.read_text().split() if marker.exists() else []
    builds = [
        int(p.stem.split("_")[1])
        for folder in (public, repo)
        for p in folder.glob("app.chilifin_*.apk")
    ]
    if previous:
        builds.append(int(previous[0]))
        if int(previous[0]) == code and previous[1] != expected:
            raise ValueError("Refusing replacement of a published build")
    if builds and max(builds) > code:
        raise ValueError("Refusing rollback")
    fingerprint = (ROOT / "fingerprint").read_text().strip().upper()
    if not re.fullmatch(r"[A-F0-9]{64}", fingerprint):
        raise ValueError("Bad repository fingerprint")
    receipt = ROOT / "published-files.json"
    if previous and valid_public(public, receipt, code, expected, fingerprint):
        print(f"Already published {tag}")
        return
    if not apk.exists() or digest(apk) != expected:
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
    body = update_versions(metadata.read_text(), version, code)
    with tempfile.TemporaryDirectory(dir=ROOT) as temp:
        updated = Path(temp) / metadata.name
        updated.write_text(body)
        updated.replace(metadata)
    subprocess.run([ROOT / "venv/bin/fdroid", "update"], check=True)
    files = publication(repo, code, expected)
    publish(repo, public, files, code, expected, fingerprint)
    print(f"Published {tag}")


if __name__ == "__main__":
    os.umask(0o077)
    os.chdir(ROOT / "source")
    with (ROOT / "sync.lock").open("w") as lock:
        fcntl.flock(lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
        sync()
