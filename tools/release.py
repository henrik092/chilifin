"""Package a tested ChiliFin commit and deliver the exact stable release to existing sites."""

import argparse
import hashlib
import json
import os
import re
import runpy
import shutil
import subprocess
import tarfile
import tempfile
import zipfile
from pathlib import Path
from urllib.request import urlopen

HOME = Path.home()
DIST = Path("browser/dist")
WEB = HOME / "chilifin-web/web-2178"
PHONE = HOME / "chillfin-public"
SHELL = ("icon.svg", "manifest.webmanifest", "index.html", "sw.js")
ABIS = {
    "armeabi-v7a": "firetv-armeabi-v7a",
    "arm64-v8a": "phone-arm64-v8a",
    "": "universal",
}
FDROID = runpy.run_path(str(Path(__file__).with_name("fdroid-sync.py")))
DESKTOP = runpy.run_path(str(Path(__file__).with_name("desktop_update.py")))
GITHUB = "https://api.github.com/repos/henrik092/chilifin"


def check(ok, message):
    if not ok:
        raise ValueError(message)


def command(*args):
    return subprocess.check_output(args, text=True).strip()


def checksum(data):
    return hashlib.sha256(data).hexdigest()


def check_network(content):
    for encoding in ("utf-8", "utf-16le"):
        check(
            "192.168.178.".encode(encoding) not in content,
            "Private network in release",
        )


def check_desktop_files(archive):
    # Check our application JAR separately from the launchers and installation notes.
    for member in archive.infolist():
        if not member.is_dir() and not member.filename.endswith(".jar"):
            check_network(archive.read(member))


def browser_files(dist):
    files = {}
    for path in sorted(dist.rglob("*")):
        name = path.relative_to(dist).as_posix()
        check(not path.is_symlink(), "Unexpected link in browser build")
        if path.is_dir():
            continue
        check(
            name in SHELL or re.fullmatch(r"assets/[\w-]+\.(?:js|css|woff2)", name),
            "Unknown browser file",
        )
        files[name] = path.read_bytes()
        check_network(files[name])
    check(set(SHELL) < files.keys(), "Incomplete browser build")
    return files


def check_revision(archive, commit, prefix=""):
    marker = prefix + "chilifin-commit.txt"
    check(
        re.fullmatch(r"[a-f0-9]{40}", commit)
        and archive.namelist().count(marker) == 1
        and archive.read(marker) == commit.encode("ascii"),
        f"Missing or stale revision in {archive.filename or 'archive'}",
    )


def verify_apk(apk, code, version, abi, commit):
    sdk = FDROID["SDK"]
    certs = command(sdk / "apksigner", "verify", "--print-certs", apk)
    check(
        re.findall(
            r"^Signer #\d+ certificate SHA-256 digest: (.+)$", certs, re.MULTILINE
        )
        == [FDROID["SIGNER"]],
        "Wrong signer",
    )
    info = command(sdk / "aapt2", "dump", "badging", apk)
    check(
        info.startswith(
            f"package: name='app.chilifin' versionCode='{code}' versionName='{version}'"
        )
        and "application-debuggable" not in info,
        "Not a matching release APK",
    )
    with zipfile.ZipFile(apk) as archive:
        check_revision(archive, commit, "assets/")
        targets = {abi} if abi else {"armeabi-v7a", "arm64-v8a", "x86_64"}
        names = set(archive.namelist())
        # Some dependencies also ship x86 libraries in the universal APK.
        bundled = {n.split("/")[1] for n in names if n.startswith("lib/")}
        allowed = targets if abi else targets | {"x86"}
        check(targets <= bundled <= allowed, "Wrong ABI")
        for arch in targets:
            for lib in ("mpv", "ffmpegJNI", "dav1dJNI"):
                check(f"lib/{arch}/lib{lib}.so" in names, f"Missing {lib} for {arch}")
        for member in names:
            content = archive.read(member)
            if member.endswith(".so"):
                # Upstream libass embeds its public GitHub Actions checkout path.
                if member.endswith("/libass.so"):
                    content = content.replace(b"/home/runner/work/libass-android/", b"")
                check(b"/home/" not in content, "Home path in a native library")
            check_network(content)


def check_browser_build(files, version, commit):
    # Check the entry actually loaded by this page. Old assets left next to it do not count.
    entries = re.findall(
        rb'<script\b[^>]*\bsrc="/(assets/[\w-]+\.js)"', files["index.html"]
    )
    expected = f"ChiliFin-build-{version}-{commit}".encode()
    check(
        len(entries) == 1
        and re.fullmatch(r"[a-f0-9]{40}", commit)
        and expected in files.get(entries[0].decode("ascii"), b""),
        "Stale browser build: rebuild from the approved clean commit",
    )


def check_desktop_build(lib, windows, code, version, commit):
    # Check the two JARs built from this repository in the actual Linux and Windows packages.
    main = lib / "chilifin-desktop.jar"
    (shared,) = lib.glob("app.chilifin-shared-jvm-*.jar")
    check(
        [
            n
            for n in windows.namelist()
            if re.fullmatch(r"chilifin-desktop/lib/app\.chilifin-shared-jvm-.*\.jar", n)
        ]
        == ["chilifin-desktop/lib/" + shared.name],
        "Unexpected Windows shared library",
    )
    for jar in (main, shared):
        with zipfile.ZipFile(jar) as app:
            check_revision(app, commit)
            check_desktop_files(app)
            if jar == main:
                meta = app.read("chilifin-version.properties").decode().splitlines()
                check(
                    meta == [f"version={version}", f"buildNumber={code}"],
                    "Wrong desktop version",
                )
        member = "chilifin-desktop/lib/" + jar.name
        check(
            windows.namelist().count(member) == 1
            and windows.read(member) == jar.read_bytes(),
            f"Windows JAR differs: {jar.name}",
        )


def check_desktop_packages(output, code, version, commit, *, launch=False):
    linux = output / DESKTOP["asset_name"](code)
    win = output / f"chilifin-desktop-{code}-windows-x64.zip"
    # Check what the existing updater will actually install.
    with tempfile.TemporaryDirectory() as temp, zipfile.ZipFile(win) as windows:
        app = Path(temp) / "app"
        app.mkdir()
        DESKTOP["unpack"](linux, app, code, version, FDROID["digest"](linux))
        check_desktop_build(app / "lib", windows, code, version, commit)
        if launch:
            DESKTOP["verify_launch"](app, Path(temp))


def package(output, code, version, commit):
    check(not output.exists(), "Use a fresh output directory")
    output.parent.mkdir(exist_ok=True)
    with tempfile.TemporaryDirectory(dir=output.parent) as temp:
        stage = Path(temp) / "release"
        stage.mkdir(mode=0o700)
        for abi, label in ABIS.items():
            suffix = "-" + abi if abi else ""
            (apk,) = Path("app/build/outputs/apk/default/release").glob(
                f"*-{version}-{code}{suffix}.apk"
            )
            copy = stage / f"chilifin-{code}-{label}.apk"
            shutil.copyfile(apk, copy)
            verify_apk(copy, code, version, abi, commit)

        desktop = Path("desktop/build")
        win = stage / f"chilifin-desktop-{code}-windows-x64.zip"
        shutil.copyfile(desktop / "distributions/chilifin-desktop-windows-x64.zip", win)
        with zipfile.ZipFile(win) as archive:
            check_desktop_files(archive)
            check(
                not archive.testzip()
                and "chilifin-desktop/chilifin-desktop.bat" in archive.namelist(),
                "Invalid Windows ZIP",
            )
        check(
            os.access(desktop / "stage/chilifin-desktop.sh", os.X_OK),
            "Linux launcher not executable",
        )
        for path in (desktop / "stage").rglob("*"):
            if path.is_file() and path.suffix != ".jar":
                check_network(path.read_bytes())
        linux = stage / DESKTOP["asset_name"](code)
        with tarfile.open(linux, "w:gz", compresslevel=3) as archive:
            archive.add(desktop / "stage", arcname="chilifin-desktop")
        check_desktop_packages(stage, code, version, commit, launch=True)
        files = browser_files(DIST)
        check_browser_build(files, version, commit)
        with zipfile.ZipFile(
            stage / f"chilifin-browser-{code}.zip", "w", zipfile.ZIP_DEFLATED
        ) as archive:
            for name, data in files.items():
                archive.writestr(name, data)
        sums = "".join(
            f"{FDROID['digest'](p)}  {p.name}\n" for p in sorted(stage.iterdir())
        )
        (stage / "SHA256SUMS").write_text(sums)
        stage.rename(output)
    print("Verified packages in", output)


def fetch(url):
    check(url.startswith("https://"), "HTTPS required")
    with urlopen(url, timeout=40) as response:
        check(response.geturl().startswith("https://"), "Unexpected redirect")
        return response.read()


def released(output, code, version, commit):
    tag = f"chilifin-{code}"
    remote = command(
        "git", "ls-remote", "origin", f"refs/tags/{tag}", f"refs/tags/{tag}^{{}}"
    )
    check(
        remote and remote.splitlines()[-1].split()[0] == commit,
        "Tag does not point to this commit",
    )
    release = json.loads(fetch(GITHUB + "/releases/latest"))
    DESKTOP["release_info"](release)
    found, _, apk, sha = FDROID["latest"](release)
    check(
        tag == found and release["name"] == f"ChiliFin {version} (Build {code})",
        "Different latest release",
    )
    hashes = {a["name"]: a["digest"] for a in release["assets"]}
    names = {
        *(f"chilifin-{code}-{label}.apk" for label in ABIS.values()),
        f"chilifin-browser-{code}.zip",
        f"chilifin-desktop-{code}-linux-x64.tar.gz",
        f"chilifin-desktop-{code}-windows-x64.zip",
        "SHA256SUMS",
    }
    local = {p.name: "sha256:" + FDROID["digest"](p) for p in output.iterdir()}
    check(
        local == hashes
        and set(local) == names
        and len(release["assets"]) == len(names),
        "Release assets differ from local packages",
    )
    for abi, label in ABIS.items():
        verify_apk(output / f"chilifin-{code}-{label}.apk", code, version, abi, commit)
    check_desktop_packages(output, code, version, commit)
    files = browser_files(DIST)
    check_browser_build(files, version, commit)
    with zipfile.ZipFile(output / f"chilifin-browser-{code}.zip") as archive:
        check(
            sorted(archive.namelist()) == sorted(files),
            "Browser archive contents differ",
        )
        check(
            all(archive.read(name) == data for name, data in files.items()),
            "Browser files differ",
        )
    return files, apk, sha


def phone_link(page):
    primary = page.partition("<details")[0]
    return re.search(
        r'<a class="k" href="(chilifin-([0-9]+)-phone-arm64-v8a\.apk)"', primary
    )


def current_phone(page, apk, version, code):
    link = phone_link(page)
    return (
        link is not None
        and link[1] == apk
        and f"<p><b>ChiliFin {version} (Build {code})" in page.partition("<details")[0]
    )


def phone_page(old, apk, size, version, code):
    previous = phone_link(old)
    check(
        previous and int(previous[2]) <= code, "Unexpected phone download or rollback"
    )
    if previous[1] == apk:
        check(
            current_phone(old, apk, version, code),
            "Phone page has a different version",
        )
        return old
    prefix = old[: old.index("<p><b>ChiliFin ")]
    suffix = old[old.index("<p>Öffne die APK") :]
    history = f'<p><a href="{previous[1]}">Handyversion {previous[2]}</a></p>'
    check("</summary>" in suffix, "Missing phone download history")
    return (
        prefix + f"<p><b>ChiliFin {version} (Build {code}) für Android</b></p>\n"
        "<p>Für das Galaxy S25 Ultra und andere ARM64-Handys. Wenn du ChiliFin über F-Droid aktualisierst, "
        "brauchst du die APK hier nicht herunterzuladen.</p>\n"
        f'<a class="k" href="{apk}" download>ChiliFin {version} herunterladen ({size / 1e6:.1f} MB)</a>\n'
        + suffix.replace("</summary>", "</summary>\n" + history, 1)
    )


def replace(path, data, private):
    check(not path.is_symlink(), "Refusing to overwrite a link")
    with tempfile.NamedTemporaryFile(dir=private, delete=False) as tmp:
        tmp.write(data)
        os.fchmod(tmp.fileno(), 0o644)
        tmp.flush()
        os.fsync(tmp.fileno())
    Path(tmp.name).replace(path)


def deliver(web, phone, files, apk, blob, code, version, commit, verify):
    # The server bind-mounts the web directory. Keep old hashed assets for existing tabs.
    base = web.parent
    check(
        all(p.resolve() == p for p in (web, web / "assets", phone) if p is not None),
        "Unexpected site link",
    )
    manifest = base / f"release-{code}.sha256"
    readme = base / "README.md"
    intro, separator, details = readme.read_text().partition("On the home LAN")
    current = re.search(r"release-([0-9]+)\.sha256", intro)
    check(
        separator and current and int(current[1]) <= code,
        "Unknown deployment or rollback",
    )
    for line in (base / current[0]).read_text().splitlines():
        sha, name = line.split("  ./")
        check(
            name in SHELL or re.fullmatch(r"assets/[\w.-]+", name),
            "Invalid deployed file name",
        )
        check(FDROID["digest"](web / name) == sha, "Browser files have local changes")
    immutable = [(web / n, b) for n, b in files.items() if n not in SHELL]
    phone_current = True
    if phone is not None:
        old = (phone / "index.html").read_text()
        page = phone_page(old, apk, len(blob), version, code).encode()
        immutable.append((phone / apk, blob))
        phone_current = old.encode() == page
    for path, data in immutable:
        check(
            not path.is_symlink() and (not path.exists() or path.read_bytes() == data),
            "Immutable file changed",
        )
    if current[0] == manifest.name and phone_current:
        verify()
        return
    backup = Path(tempfile.mkdtemp(prefix=f"backup-before-{code}-", dir=base))
    shutil.copytree(web, backup / web.name)
    shutil.copy2(readme, backup / readme.name)
    if phone is not None:
        shutil.copy2(phone / "index.html", backup / "phone-index.html")
    saved = "browser files and phone page" if phone is not None else "browser files"
    note = (
        f"# ChiliFin browser service\n\nChiliFin {version} ({code}, {commit[:8]}). "
        f"Run `(cd {web.name} && sha256sum -c ../{manifest.name})` to check the active files.\n"
        f"Previous {saved} are in `{backup.name}`. Restore assets first, index.html and sw.js last. "
        "Retain older assets for open tabs. Reload the web app to show the update. "
        "Browsers still running a worker from 1.0.6 or earlier need a second reload.\n\n"
    )
    sums = "".join(f"{checksum(b)}  ./{n}\n" for n, b in sorted(files.items()))
    with tempfile.TemporaryDirectory(dir=base) as temp:
        private = Path(temp)
        for path, data in immutable:
            if not path.exists():
                replace(path, data, private)
        try:
            for name in SHELL:
                replace(web / name, files[name], private)
            if phone is not None:
                replace(phone / "index.html", page, private)
            replace(manifest, sums.encode(), private)
            replace(readme, (note + separator + details).encode(), private)
            verify()
        except BaseException:
            for name in SHELL:
                replace(web / name, (backup / web.name / name).read_bytes(), private)
            if phone is not None:
                replace(
                    phone / "index.html",
                    (backup / "phone-index.html").read_bytes(),
                    private,
                )
            replace(readme, (backup / readme.name).read_bytes(), private)
            raise
    print("Rollback files in", backup)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("action", choices=["package", "check", "deploy", "fdroid"])
    parser.add_argument("--commit", required=True, help="Full approved commit ID")
    parser.add_argument("--site", action="append", default=[])
    phone = parser.add_mutually_exclusive_group()
    phone.add_argument("--phone", help="Private APK download page URL")
    phone.add_argument(
        "--skip-phone-page",
        action="store_true",
        help="Leave the private APK page untouched. Still verify GitHub and F-Droid.",
    )
    args = parser.parse_args()
    check(
        command("git", "rev-parse", "HEAD") == args.commit
        and not command("git", "status", "--porcelain"),
        "Expected the approved clean checkout",
    )
    version = Path("gradle/chilifin-version.txt").read_text().strip()
    check(
        version == json.loads(Path("browser/package.json").read_text())["version"]
        and re.fullmatch(r"[0-9]+\.[0-9]+\.[0-9]+", version),
        "Versions disagree",
    )
    code = int(command("git", "rev-list", "--count", "HEAD"))
    output = HOME / "Downloads" / f"ChiliFin-{code}-{args.commit[:8]}"
    if args.action == "package":
        package(output, code, version, args.commit)
        return
    if args.action == "fdroid":
        check(
            not (args.site or args.phone or args.skip_phone_page),
            "The fdroid action does not deploy sites",
        )
    else:
        check(
            len(set(args.site)) == 2 and (args.phone or args.skip_phone_page),
            "Supply both browser origins and either --phone URL or --skip-phone-page",
        )
    files, apk, sha = released(output, code, version, args.commit)
    if args.action in ("deploy", "fdroid"):
        subprocess.run(
            ["systemctl", "--user", "start", "chilifin-fdroid.service"], check=True
        )
    receipt = json.loads((FDROID["ROOT"] / "published-files.json").read_text())
    check(
        receipt["code"] == code and receipt["files"][f"app.chilifin_{code}.apk"] == sha,
        "F-Droid did not publish this release",
    )
    for name in ("entry.jar", "index-v2.json", f"app.chilifin_{code}.apk"):
        check(
            checksum(fetch(FDROID["ADDRESS"] + "/" + name)) == receipt["files"][name],
            "Public F-Droid mismatch",
        )

    if args.action == "fdroid":
        print(f"Verified GitHub and F-Droid for {version} ({code})")
        return

    def verify():
        for site in args.site:
            base = site.rstrip("/") + "/"
            for name, data in files.items():
                check(fetch(base + name) == data, "Browser asset mismatch")
            check(
                fetch(base) == files["index.html"]
                and fetch(base + "System/Ping").strip(b'"\r\n') == b"Jellyfin Server",
                "Browser or Jellyfin unavailable",
            )
        if args.phone:
            base = args.phone.rstrip("/") + "/"
            check(
                current_phone(fetch(base).decode(), apk, version, code)
                and checksum(fetch(base + apk)) == sha,
                "Phone download mismatch",
            )

    if args.action == "deploy":
        deliver(
            WEB,
            PHONE if args.phone else None,
            files,
            apk,
            (output / apk).read_bytes() if args.phone else None,
            code,
            version,
            args.commit,
            verify,
        )
    else:
        verify()
    phone_status = ", private phone page" if args.phone else ""
    print(
        f"Verified GitHub, F-Droid{phone_status} and both browser origins for {version} ({code})"
    )


if __name__ == "__main__":
    main()
