# chillfin

Henriks eigener Jellyfin-Client. Ziel: eine App, die sich auf dem Fire TV so flüssig bedient
wie Wholphin, dazu eine Handy-Ansicht mit Touch und später eine PC-Anwendung. Inhalte, Konten
und Gesehen-Stand bleiben auf dem eigenen Jellyfin-Server; die App ist nur Oberfläche und Player.

**Stand 2026-12-06:** Projekt angelegt, noch kein App-Code. Entscheidungen stehen in
[`docs/entscheidungen.md`](docs/entscheidungen.md), wie eine App mit Jellyfin spricht in
[`docs/jellyfin-verbindung.md`](docs/jellyfin-verbindung.md).

## Geräte und Reihenfolge

| Schritt | Gerät | Technik |
|---|---|---|
| 1 | Fire TV (Schlafzimmer, Stick AFTKRT) | Kotlin, Compose for TV, Bedienung nach Vorbild Wholphin |
| 1 | Android-Handy (Samsung S25 Ultra) | Kotlin, Compose, Touch |
| 2 | PC-Anwendung (Linux Mint, Windows) | Kotlin, Compose Desktop, Player mpv |
| 3 | Browser | offen; bis dahin Jellyfin Web |

Alle Teile in einem Kotlin-Multiplatform-Projekt: gemeinsame Jellyfin-Logik, eigene
Oberfläche je Gerätefamilie.

## Grundlage und Lizenz

Code aus [Wholphin](https://github.com/damontecres/Wholphin) (GPL-2.0) wird übernommen und
umgebaut. Deshalb steht das ganze Projekt unter der **GPL-2.0** (`LICENSE`). Für die private
Nutzung gibt es keine Pflichten; wer die App weitergibt, muss den Quellcode mitgeben.
Herkunftshinweise übernommener Dateien bleiben erhalten.

## Repo

- GitHub: `henrik092/chillfin` (privat)
- T3 Box: `~/git/chillfin`, T3-Projekt „chillfin“
- Haupt-PC: `~/git/chillfin`, wird automatisch eingerichtet, sobald der PC an ist
- Abgleich: alle 5 Minuten automatisch über GitHub (`repo-sync`), siehe `AGENTS.md` → „Git“
