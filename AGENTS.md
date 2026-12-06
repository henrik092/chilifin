# Regeln für Agents in diesem Ordner

chillfin ist Henriks eigener Jellyfin-Client (Fire TV, Android-Handy, später PC). Sprache ist
Deutsch, in Dateien wie im Chat. Ziel und Stand: `README.md`. Warum etwas so entschieden ist:
`docs/entscheidungen.md`. Neue Entscheidungen dort mit Datum und Grund nachtragen.

## Technik

- Kotlin Multiplatform mit Compose. Android-Oberfläche für TV mit `androidx.tv`
  (Compose for TV), Handy mit normalem Compose, PC mit Compose Desktop.
- Jellyfin-Zugriff über das offizielle Kotlin-SDK `org.jellyfin.sdk` (läuft auf Android und
  JVM, nicht im Browser). Keine eigenen HTTP-Aufrufe, wo das SDK etwas anbietet.
- Player: Android Media3 (ExoPlayer), PC mpv.
- Code aus Wholphin (GPL-2.0) darf übernommen werden. Copyright- und Herkunftshinweise der
  Dateien bleiben stehen; im Commit sagen, was woher kommt. Code aus GPL-3.0-Projekten
  (z. B. Moonfin) nicht übernehmen, nur Ideen.

## Leistung

Maßstab ist Wholphin auf dem Fire TV Stick: 60 Bilder pro Sekunde beim Scrollen durch eine
Reihe. Jede sichtbare Änderung an der TV-Oberfläche auf dem echten Stick prüfen, nicht nur im
Emulator. Messverfahren (SurfaceFlinger-Latenz je Tastendruck) und die Vergleichswerte von
Wholphin und Moonfin stehen im Homelab-Repo `prox-controll` unter
`services/jellyfin/README.md` → „Fire TV: Moonfin im Test“.

## Umgebung

| Was | Wo |
|---|---|
| Jellyfin-Server | CT 108, `http://192.168.178.108:8096`, Version 12.4.0 (Stand 2026-12-06) |
| API-Doku des Servers | `http://192.168.178.108:8096/api-docs/openapi.json` |
| Testgerät TV | Fire TV Stick Schlafzimmer (AFTKRT, Android 11, nur armeabi-v7a, 1,7 GB RAM), ADB `192.168.178.240:5555` |
| Testgerät Handy | Samsung Galaxy S25 Ultra |
| Zugangsdaten für Tests | API-Schlüssel in `~/.config/jellyfin-agent/credentials` auf der T3 Box; nie ausgeben, nie committen |

- Auf dem Fire TV ist Wholphin die Haupt-App und wird automatisch aktualisiert. Nicht
  deinstallieren und nicht anfassen. chillfin bekommt eine eigene Paket-ID und läuft daneben.
- Vor Eingaben per ADB prüfen, ob gerade ein anderer Thread am Fire TV arbeitet.
- Test-Builds auf dem Stick nur installieren, wenn Henrik nicht gerade schaut
  (`dumpsys power` → `mWakefulness` nicht `Awake`, wie im Wholphin-Updater) oder er es freigegeben hat.

## Git

- Remote `origin` = `git@github.com:henrik092/chillfin.git` (privat), Hauptzweig `main`.
- Commit-Mail im Repo: `69328163+henrik092@users.noreply.github.com` (in jedem neuen Klon vor
  dem ersten Commit setzen, sonst lehnt GitHub den Push ab).
- Push und Veröffentlichung nach Henriks globalen Regeln: nur mit Freigabe.
- Keine Secrets, Keystores (`*.jks`, `*.keystore`), `local.properties` oder `.env` committen.

## Rechner

| Rechner | Pfad | Stand |
|---|---|---|
| T3 Box | `~/git/chillfin` | angelegt 2026-12-06, T3-Projekt „chillfin“ |
| Haupt-PC `rik-MS-7C35` | `~/git/chillfin` | noch nicht geklont |

Klonen auf dem Haupt-PC:

```bash
git clone git@github.com:henrik092/chillfin.git ~/git/chillfin
git -C ~/git/chillfin config user.email 69328163+henrik092@users.noreply.github.com
```

Danach in T3 Code als Projekt hinzufügen. Abgleich zwischen den Rechnern läuft über GitHub
(push/pull), nicht über Nextcloud.
