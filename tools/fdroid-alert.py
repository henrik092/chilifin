"""Notify the existing homelab ntfy topic without forwarding logs or credentials."""

import json
import sys
from http.client import HTTPConnection, HTTPException
from pathlib import Path

TOPIC = "homelab-updates"
TOKEN = Path.home() / ".config/prox-sync/ntfy-token"


def notify():
    test = sys.argv[1:] == ["--test"]
    if test:
        title = "ChiliFin F-Droid - Test"
        message = "Testmeldung der Fehlerbenachrichtigung. Kein Eingriff erforderlich."
    else:
        title = "ChiliFin F-Droid - Abgleich fehlgeschlagen"
        message = (
            "Neue Handy-Updates könnten fehlen. Nächster Versuch zur nächsten Stunde. "
            "Auf der T3 Box prüfen mit journalctl --user -u chilifin-fdroid.service -n 30"
        )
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
                "Title": title,
                "Tags": "test_tube" if test else "warning",
                "Priority": "3" if test else "4",
            },
        )
        response = connection.getresponse()
        if response.status != 200 or json.load(response).get("topic") != TOPIC:
            raise ValueError
    finally:
        connection.close()


if __name__ == "__main__":
    try:
        notify()
    except (OSError, HTTPException, ValueError, AttributeError):
        raise SystemExit("ntfy delivery failed") from None
