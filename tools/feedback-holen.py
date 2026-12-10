#!/usr/bin/env python3
"""Collects ChiliFin feedback and crash reports from the Jellyfin server.

The app uploads both as client log documents (POST /ClientLog/Document). The server keeps them in
its log folder for only a few days (LogFileRetentionDays), so this script runs regularly on the
T3 Box (user timer chilifin-feedback.timer, tools/systemd/), copies new documents to
~/chilifin-feedback/ and sends one ntfy message per document.

Every document starts with a marker line written by the app:
  "ChiliFin feedback"      ui/chili/ChiliFeedback.kt (text, screenshot, log)
  "ChiliFin crash report"  util/CrashReportSenderFactory.kt (ACRA JSON)

Usage: feedback-holen.py [--dry-run] [--notify]
"""

from __future__ import annotations

import argparse
import base64
import json
import os
import re
import sys
import urllib.parse
import urllib.request
from pathlib import Path

CREDENTIALS = Path(os.environ.get("CHILIFIN_JELLYFIN_CREDENTIALS", "~/.config/jellyfin-agent/credentials")).expanduser()
TARGET = Path(os.environ.get("CHILIFIN_FEEDBACK_DIR", "~/chilifin-feedback")).expanduser()
STATE_FILE = Path(os.environ.get("XDG_STATE_HOME") or "~/.local/state").expanduser() / "chilifin-feedback.json"
NTFY_URL = os.environ.get("CHILIFIN_NTFY_URL", "http://192.168.178.107:8090/homelab-updates")
NTFY_TOKEN_FILE = Path(os.environ.get("CHILIFIN_NTFY_TOKEN_FILE", "~/.config/prox-sync/ntfy-token")).expanduser()

FEEDBACK = "ChiliFin feedback"
CRASH = "ChiliFin crash report"
SECTION = re.compile(r"^=== (.+?) ===$")


def read_credentials(path: Path) -> tuple[str, str]:
    values = {}
    for line in path.read_text(encoding="utf-8").splitlines():
        if "=" in line and not line.lstrip().startswith("#"):
            key, _, value = line.partition("=")
            values[key.strip()] = value.strip().strip('"')
    return values["JELLYFIN_URL"].rstrip("/"), values["JELLYFIN_API_KEY"]


def api(url: str, key: str, path: str) -> bytes:
    req = urllib.request.Request(url + path, headers={"Authorization": f'MediaBrowser Token="{key}"'})
    with urllib.request.urlopen(req, timeout=30) as resp:
        return resp.read()


def parse_feedback(text: str) -> dict:
    """Splits a feedback document into header fields and its sections."""
    lines = text.splitlines()
    header: dict[str, str] = {}
    sections: dict[str, list[str]] = {}
    current = None
    for line in lines[1:]:
        match = SECTION.match(line)
        if match:
            current = match.group(1)
            sections[current] = []
        elif current is None:
            if "=" in line:
                key, _, value = line.partition("=")
                header[key] = value
        else:
            sections[current].append(line)
    screenshot = next((v for k, v in sections.items() if k.startswith("screenshot")), None)
    return {
        "header": header,
        "message": "\n".join(sections.get("message", [])).strip(),
        "screenshot": "".join(screenshot).strip() if screenshot else None,
        "log": "\n".join(sections.get("log", [])),
    }


def parse_crash(text: str) -> dict:
    """Reads the ACRA JSON after the marker and the date block."""
    start = text.find("{")
    data = json.loads(text[start:]) if start >= 0 else {}

    def text_field(key: str) -> str:
        value = data.get(key)
        if value is None:
            return ""
        if not isinstance(value, str):
            raise ValueError(f"{key} must be a string")
        return value

    trace = text_field("STACK_TRACE")
    first = next((line for line in trace.splitlines() if line.strip()), "unknown error")
    device = " ".join(str(data.get(k, "")) for k in ("BRAND", "PHONE_MODEL")).strip()
    return {
        "error": first,
        "device": device,
        "version": str(data.get("APP_VERSION_CODE", "?")),
        "trace": trace,
        "logcat": text_field("LOGCAT"),
    }


def safe(name: str) -> str:
    return re.sub(r"[^A-Za-z0-9._-]+", "_", name)[:80]


def store(name: str, kind: str, text: str, folder: Path) -> tuple[str, str]:
    """Writes one document to [folder]; returns the ntfy title and message."""
    folder.mkdir(parents=True, exist_ok=True)
    if kind == FEEDBACK:
        fb = parse_feedback(text)
        if fb["screenshot"]:
            try:
                (folder / "screenshot.jpg").write_bytes(base64.b64decode(fb["screenshot"]))
            except ValueError:
                pass
        h = fb["header"]
        summary = (
            f"# Feedback\n\n{fb['message']}\n\n"
            f"- User: {h.get('user', '?')}\n- Page: {h.get('page', '?')}\n"
            f"- Device: {h.get('manufacturer', '?')} {h.get('model', '?')} (API {h.get('apiLevel', '?')})\n"
            f"- App: {h.get('clientInfo', '?')}\n- Server document: {name}\n"
        )
        (folder / "feedback.md").write_text(summary, encoding="utf-8")
        (folder / "log.txt").write_text(fb["log"], encoding="utf-8")
        return "ChiliFin: Feedback", f"{fb['message'][:300]}\n({h.get('user', '?')}, {h.get('model', '?')})"
    crash = parse_crash(text)
    summary = (
        f"# Crash\n\n`{crash['error']}`\n\n- Device: {crash['device']}\n- versionCode: {crash['version']}\n"
        f"- Server document: {name}\n\n```\n{crash['trace']}\n```\n"
    )
    (folder / "crash.md").write_text(summary, encoding="utf-8")
    (folder / "log.txt").write_text(crash["logcat"], encoding="utf-8")
    return "ChiliFin: Absturz", f"{crash['error'][:300]}\n({crash['device']}, {crash['version']})"


def notify(title: str, message: str) -> bool:
    try:
        req = urllib.request.Request(NTFY_URL, data=message.encode(), method="POST")
        req.add_header("Authorization", f"Bearer {NTFY_TOKEN_FILE.read_text(encoding='utf-8').strip()}")
        req.add_header("Title", title)
        req.add_header("Tags", "hot_pepper")
        urllib.request.urlopen(req, timeout=10).close()
        return True
    except Exception as exc:  # noqa: BLE001 - a failed message must not stop the run
        print(f"ntfy not delivered: {type(exc).__name__}", file=sys.stderr)
        return False


def save_state(seen: set[str], logs: list[dict]) -> None:
    """Saved after each completed document; a failed write preserves the previous state."""
    STATE_FILE.parent.mkdir(parents=True, exist_ok=True)
    # Keep only names the server still has, so the state does not grow forever.
    current = {entry["Name"] for entry in logs}
    pending = STATE_FILE.with_suffix(".tmp")
    with pending.open("w", encoding="utf-8") as stream:
        json.dump({"seen": sorted(seen & current)}, stream, indent=1)
        stream.flush()
        os.fsync(stream.fileno())
    pending.replace(STATE_FILE)
    directory_fd = os.open(STATE_FILE.parent, os.O_RDONLY | os.O_DIRECTORY)
    try:
        os.fsync(directory_fd)
    finally:
        os.close(directory_fd)


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--dry-run", action="store_true", help="only list new documents, write nothing")
    parser.add_argument("--notify", action="store_true", help="one ntfy message per new document")
    args = parser.parse_args()

    url, key = read_credentials(CREDENTIALS)
    state = json.loads(STATE_FILE.read_text()) if STATE_FILE.exists() else {"seen": []}
    seen = set(state["seen"])
    logs = json.loads(api(url, key, "/System/Logs"))
    uploads = sorted((entry for entry in logs if entry["Name"].startswith("upload_")), key=lambda e: e["DateModified"])
    new = 0
    for entry in uploads:
        name = entry["Name"]
        if name in seen:
            continue
        text = api(url, key, "/System/Logs/Log?name=" + urllib.parse.quote(name)).decode("utf-8", "replace")
        first = text.split("\n", 1)[0].strip()
        if first not in (FEEDBACK, CRASH):
            seen.add(name)  # another client's log, not ours
            continue
        stamp = entry["DateModified"][:16].replace(":", "").replace("T", "_")
        folder = TARGET / safe(f"{stamp}-{'feedback' if first == FEEDBACK else 'crash'}-{Path(name).stem[-8:]}")
        print(f"new: {first} {name} -> {folder}")
        new += 1
        if args.dry_run:
            continue
        try:
            title, message = store(name, first, text, folder)
        except (ValueError, KeyError) as exc:
            # Any Jellyfin user can upload documents; a broken one must not block the others.
            print(f"skipped {name}: {type(exc).__name__}: {exc}", file=sys.stderr)
            title, message = "ChiliFin: unreadable document", f"{name} ({type(exc).__name__})"
        except OSError as exc:
            # A local write failure is not a malformed upload. Retry it on the next run.
            print(f"not stored {name}: {type(exc).__name__}", file=sys.stderr)
            continue
        if args.notify and not notify(title, message):
            # Files already saved can be overwritten safely while retrying the notification.
            continue
        seen.add(name)
        save_state(seen, logs)
    if not args.dry_run:
        save_state(seen, logs)
    print(f"{new} new document(s)")
    return 0


if __name__ == "__main__":
    sys.exit(main())
