"""Report one F-Droid sync failure and recovery per incident without forwarding logs."""

import fcntl
import json
import os
import subprocess
import sys
from http.client import HTTPConnection, HTTPException
from pathlib import Path

TOPIC = "homelab-updates"
TOKEN = Path.home() / ".config/prox-sync/ntfy-token"
STATE = Path(
    os.environ.get(
        "STATE_DIRECTORY", Path.home() / ".local/state/chilifin-fdroid-alert"
    )
)
MESSAGES = {
    "failed": (
        "Abgleich fehlgeschlagen",
        (
            "Neue Handy-Updates könnten fehlen. Der Abgleich wird stündlich wiederholt. "
            "Auf der T3 Box prüfen mit journalctl --user -u chilifin-fdroid.service -n 30"
        ),
        "warning",
        "4",
    ),
    "recovered": (
        "Abgleich wieder erfolgreich",
        "Die F-Droid-Quelle wurde erfolgreich geprüft. Handy-Updates sind wieder verfügbar.",
        "white_check_mark",
        "3",
    ),
    "test": (
        "Test",
        "Testmeldung der Fehlerbenachrichtigung. Kein Eingriff erforderlich.",
        "test_tube",
        "3",
    ),
}


def notify(event):
    title, message, tag, priority = MESSAGES[event]
    token = TOKEN.read_text().strip()
    if (
        not token
        or not token.isascii()
        or not all(c.isalnum() or c in "_-." for c in token)
    ):
        raise ValueError
    connection = HTTPConnection("192.168.178.107", 8090, timeout=10)
    try:
        connection.request(
            "POST",
            "/" + TOPIC,
            body=message.encode(),
            headers={
                "Authorization": "Bearer " + token,
                "Title": "ChiliFin F-Droid - " + title,
                "Tags": tag,
                "Priority": priority,
            },
        )
        response = connection.getresponse()
        if response.status != 200 or json.load(response).get("topic") != TOPIC:
            raise ValueError
    finally:
        connection.close()


def sync_failed():
    # A retry may run after a newer sync. Read the current result on each attempt.
    values = subprocess.check_output(
        [
            "systemctl",
            "--user",
            "show",
            "chilifin-fdroid.service",
            "-p",
            "ActiveState",
            "-p",
            "Result",
        ],
        text=True,
        timeout=5,
    )
    status = dict(line.split("=", 1) for line in values.splitlines())
    if status.get("ActiveState") == "failed":
        return True
    if status.get("ActiveState") == "inactive" and status.get("Result") == "success":
        return False
    raise ValueError("No final sync result")


def report():
    STATE.mkdir(mode=0o700, parents=True, exist_ok=True)
    marker = STATE / "warned"
    with (STATE / "lock").open("a") as lock:
        fcntl.flock(lock, fcntl.LOCK_EX)
        failed = sync_failed()
        if failed == marker.exists():
            return
        notify("failed" if failed else "recovered")
        # Commit the transition only after ntfy acknowledged the correct topic.
        if failed:
            marker.touch(mode=0o600)
        else:
            marker.unlink()


if __name__ == "__main__":
    os.umask(0o077)
    try:
        if sys.argv[1:] == ["--test"]:
            notify("test")
        elif len(sys.argv) == 1:
            report()
        else:
            raise ValueError
    except (
        OSError,
        HTTPException,
        ValueError,
        AttributeError,
        subprocess.SubprocessError,
    ):
        raise SystemExit("ntfy delivery failed") from None
