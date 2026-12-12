"""Encrypt the signing files or test a decrypted tar stream in an isolated account."""

import argparse
import hashlib
import io
import os
import re
import secrets
import stat
import subprocess
import sys
import tarfile
import tempfile
import zipfile
from pathlib import Path

ANDROID = ".config/chillfin/"
FDROID = ".local/share/chilifin-fdroid/source/"
FILES = (
    ANDROID + "chillfin-release.jks",
    ANDROID + "keystore.properties",
    FDROID + "keystore.p12",
    FDROID + "config.yml",
)
APK_CERT = "50034daa3fbbe20a552e161dab44841e1c5d6c8d56d16eeab4ba9ed4add267e2"
REPO_CERT = "646ca3e9acf96aec7b843be5d11b6d606b50f7d3a49c723de8e26858897114eb"
LIMIT = 1024 * 1024


def create(home, recipient, output):
    if not re.fullmatch("age1[a-z0-9]{58}", recipient):
        raise ValueError("Invalid age recipient")
    data = io.BytesIO()
    with tarfile.open(fileobj=data, mode="w") as archive:
        for name in FILES:
            path = home / name
            info = path.lstat()
            if (
                not stat.S_ISREG(info.st_mode)
                or info.st_uid != os.getuid()
                or info.st_mode & 0o077
                or not 0 < info.st_size < LIMIT // 8
                or path.resolve() != path
            ):
                raise ValueError("Check signing file permissions")
            archive.add(path, arcname=name, recursive=False)
    # No plaintext tar file on disk. A failed encryption cannot replace a backup.
    encrypted = subprocess.run(
        ["age", "--encrypt", "-r", recipient],
        input=data.getvalue(),
        capture_output=True,
        check=True,
    ).stdout
    if not encrypted.startswith(b"age-encryption.org/v1\n"):
        raise ValueError("Invalid age output")
    with output.open("xb") as stream:
        stream.write(encrypted)
        stream.flush()
        os.fsync(stream.fileno())
    print("Encrypted backup SHA-256", hashlib.sha256(encrypted).hexdigest())


def unpack(stream, root):
    data = stream.read(LIMIT + 1)
    if len(data) > LIMIT:
        raise ValueError("Unexpected archive size")
    with tarfile.open(fileobj=io.BytesIO(data), mode="r:") as archive:
        if sorted(archive.getnames()) != sorted(FILES):
            raise ValueError("Unexpected archive members")
        for item in archive:
            if not item.isreg() or item.mode & 0o077 or not 0 < item.size < LIMIT // 8:
                raise ValueError("Unexpected member")
            out = root / item.name
            out.parent.mkdir(mode=0o700, parents=True, exist_ok=True)
            with out.open("xb") as dest:
                dest.write(archive.extractfile(item).read())


def run(*command):
    return subprocess.run(command, capture_output=True, check=True).stdout


def test_restore(stream, sdk, apk):
    import yaml

    # Execute in a separate account with private temporary storage. The production
    # keystore paths in the restored configs are never passed to signing programs.
    with tempfile.TemporaryDirectory(dir="/dev/shm") as directory:
        root = Path(directory)
        unpack(stream, root)
        android = root / ANDROID
        repo = root / FDROID
        props = dict(
            line.split("=", 1)
            for line in (android / "keystore.properties").read_text().splitlines()
            if line and not line.startswith(("#", "!"))
        )
        if props["storeFile"] != "chillfin-release.jks":
            raise ValueError("Unexpected keystore")
        conf = yaml.safe_load((repo / "config.yml").read_text())

        def password(name, value):
            if not isinstance(value, str) or not value or "\n" in value:
                raise ValueError("Missing password")
            path = root / name
            path.write_text(value + "\n")
            return str(path)

        tools = ["java", "-jar", sdk / "lib/apksigner.jar"]
        signed = root / "proof.apk"
        run(
            *tools,
            "sign",
            "--ks",
            android / props["storeFile"],
            "--ks-pass",
            "file:" + password("android.store", props["storePassword"]),
            "--key-pass",
            "file:" + password("android.key", props["keyPassword"]),
            "--ks-key-alias",
            props["keyAlias"],
            "--out",
            signed,
            apk,
        )
        certs = run(*tools, "verify", "--print-certs", signed).decode()
        package = run(sdk / "aapt2", "dump", "badging", signed)
        if re.findall(
            r"^Signer #\d+ certificate SHA-256 digest: (.+)$", certs, re.MULTILINE
        ) != [APK_CERT]:
            raise ValueError("Wrong APK certificate")
        if not package.startswith(b"package: name='app.chilifin' "):
            raise ValueError("Wrong package")
        print("Restored Android key signed app.chilifin and matched its certificate")

        jar = root / "proof.jar"
        with zipfile.ZipFile(jar, "w") as archive:
            archive.writestr("challenge", secrets.token_bytes(64))
        run(
            "jarsigner",
            "-keystore",
            repo / "keystore.p12",
            "-storepass:file",
            password("repo.store", conf["keystorepass"]),
            "-keypass:file",
            password("repo.key", conf["keypass"]),
            jar,
            conf["repo_keyalias"],
        )
        result = run("jarsigner", "-J-Duser.language=en", "-verify", jar)
        pem = run("keytool", "-printcert", "-rfc", "-jarfile", jar)
        der = subprocess.run(
            ["openssl", "x509", "-outform", "DER"],
            input=pem,
            capture_output=True,
            check=True,
        ).stdout
        if (
            b"jar verified." not in result
            or hashlib.sha256(der).hexdigest() != REPO_CERT
        ):
            raise ValueError("Wrong repository certificate")
        print("Restored F-Droid key signed a fresh JAR and matched its certificate")


def main():
    os.umask(0o077)
    parser = argparse.ArgumentParser(description=__doc__)
    modes = parser.add_subparsers(dest="action", required=True)
    backup = modes.add_parser("create")
    backup.add_argument("--recipient", required=True)
    backup.add_argument("output", type=Path)
    test = modes.add_parser("test")
    test.add_argument("--build-tools", type=Path, required=True)
    test.add_argument("apk", type=Path)
    args = parser.parse_args()
    try:
        if args.action == "create":
            create(Path.home(), args.recipient, args.output)
        else:
            test_restore(sys.stdin.buffer, args.build_tools, args.apk)
    except Exception as exc:  # noqa: BLE001 - never emit key material from parser errors
        # A parser or signing tool can include credentials in exception details.
        sys.exit(f"Signing backup {args.action} failed ({type(exc).__name__})")


if __name__ == "__main__":
    main()
