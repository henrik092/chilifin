# chillfin

Henriks eigener Jellyfin-Client. Ziel: eine App, die sich auf dem Fire TV so flüssig bedient
wie Wholphin, dazu eine Handy-Ansicht mit Touch und später eine PC-Anwendung. Inhalte, Konten
und Gesehen-Stand bleiben auf dem eigenen Jellyfin-Server; die App ist nur Oberfläche und Player.

**Stand 2026-12-06:** Wholphin 1.1.2 ist mit seiner Historie übernommen und läuft unter dem Namen
chillfin (Paket `app.chillfin`) im Emulator und auf dem Fire TV Stick neben Wholphin: anmelden,
stöbern, abspielen. Am Stick gemessen ist chillfin so flüssig wie Wholphin (60 Bilder pro
Sekunde). Als Nächstes: Henriks Urteil am Fernseher (`docs/plan.md`, Schritt 1.13), danach
Phase 2. Gebaut wird auf der T3 Box und auf dem Haupt-PC.

## Doku

| Datei | Inhalt |
|---|---|
| [`docs/plan.md`](docs/plan.md) | Phasen, Schritte, Abnahme, Risiken, was bei Henrik offen ist |
| [`docs/entscheidungen.md`](docs/entscheidungen.md) | was entschieden ist und warum |
| [`docs/wholphin-grundlage.md`](docs/wholphin-grundlage.md) | Analyse von Wholphin: Aufbau, was sich ändert, Updates einspielen, Lizenzen |
| [`docs/entwicklung.md`](docs/entwicklung.md) | Bauumgebung, Emulator, Fire TV, Messen, Signieren |
| [`docs/wuensche.md`](docs/wuensche.md) | Wunschliste |
| [`docs/jellyfin-verbindung.md`](docs/jellyfin-verbindung.md) | wie eine App mit Jellyfin spricht |

## Geräte und Reihenfolge

| Phase | Gerät | Technik |
|---|---|---|
| 1 | Fire TV (Schlafzimmer, Stick AFTKRT) | Wholphin 1.1.2 komplett übernommen: Kotlin, Compose for TV |
| 2 | Android-Handy (Samsung S25 Ultra) | Kotlin, Compose, Touch; dieselbe Logik wie am Fernseher |
| 3 | PC-Anwendung (Linux Mint, Windows) | Kotlin Multiplatform, Compose Desktop, Player mpv |
| 4 | Browser | offen; bis dahin Jellyfin Web |

## Grundlage und Lizenz

[Wholphin](https://github.com/damontecres/Wholphin) (GPL-2.0) wird als Ganzes übernommen und
umgebaut. Deshalb steht das ganze Projekt unter der **GPL-2.0** (`LICENSE`). Für die private
Nutzung gibt es keine Pflichten; wer die App weitergibt, muss den Quellcode mitgeben.
Die Herkunft bleibt über die mitübernommene Git-Historie nachvollziehbar.

## Repo

- GitHub: `henrik092/chillfin` (privat)
- T3 Box: `~/git/chillfin`, T3-Projekt „chillfin“
- Haupt-PC: `~/git/chillfin`, T3-Projekt „chillfin“ (eingerichtet 2026-12-06)
- Abgleich: alle 5 Minuten automatisch über GitHub (`repo-sync`), siehe `AGENTS.md` → „Git“
