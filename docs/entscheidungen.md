# Entscheidungen

Neueste oben. Jede Entscheidung mit Datum, Grund und verworfenen Wegen.

## 2026-12-06 – Name „chillfin“

- Henriks Wahl aus mehreren Vorschlägen.
- Geprüft am 2026-12-06: kein GitHub-Repo dieses Namens, keine App im Play Store und im
  App Store (DE, US), Websuche nur der Fisch „Chillfin Trout“ aus Zelda (Spielgegenstand,
  keine App). Domains `chillfin.de` und `chillfin.app` frei, `.com` (seit 2007) und `.org`
  (seit 2023) von anderen registriert.
- Nicht geprüft: Markenregister (DPMA, EUIPO). Die Datenbank TMview lehnt automatische
  Abfragen ab. Vor einer Veröffentlichung im Store von Hand nachsehen.
- Verworfen: „couchfin“ (seit 2026-12-02 eine Jellyfin-TV-App gleichen Namens auf GitHub,
  `chengkangzai/couchfin`), „qualle“ (Projektreihe „Quallenkino“ im selben Umfeld).

## 2026-12-06 – Kotlin Multiplatform mit Compose

- Am flüssigsten läuft eine App in der Sprache ihres Systems. Für Android und Fire TV ist das
  Kotlin mit Compose; Wholphin nutzt genau das und läuft auf dem Stick mit 60 Bildern pro
  Sekunde.
- Kotlin Multiplatform erlaubt dazu eine PC-Anwendung (Compose Desktop) aus derselben
  Codebasis, ohne auf Android Leistung zu verlieren.
- Verworfen: Flutter (Moonfin, Fladder). Läuft überall, zeichnet aber mit eigener Engine;
  Moonfin lief auf dem Stick nur mit 30 Bildern pro Sekunde. Ob das an Flutter oder an Moonfins
  Dauer-Animation liegt, ist nicht getrennt gemessen. React Native (Streamyfin): eigene
  TV-Variante, JavaScript-Brücke. Je Gerät eine eigene Sprache: unnötig, solange kein Apple-Gerät
  dazukommt.

## 2026-12-06 – Neues Projekt mit Wholphin-Code statt Fork

- Wholphin ist nur für Android gebaut. Ein Fork müsste für den PC später umgebaut werden; ein
  neues Multiplatform-Projekt, in das Wholphin-Code übernommen wird, ist von Anfang an richtig
  aufgeteilt.
- Folge: Wholphin-Updates werden nicht automatisch übernommen, sondern bei Bedarf von Hand.

## 2026-12-06 – Reihenfolge Android, PC, Browser

- Zuerst Fire TV und Handy, dann PC-Anwendung, zuletzt Browser.
- Browser vorerst Jellyfin Web: Compose im Browser ist laut JetBrains noch Beta (Stand
  Compose Multiplatform 1.13), Video lässt sich dort nur über Umwege einbetten, das Kotlin-SDK
  von Jellyfin läuft nicht im Browser, und Browser spielen viele Formate nicht direkt ab (der
  Server muss umwandeln). Am PC ist eine eigene Anwendung mit mpv deshalb besser.

## 2026-12-06 – Lizenz GPL-2.0

- Folgt aus der Übernahme von Wholphin-Code. Private Nutzung ohne Pflichten; bei Weitergabe
  muss der Quellcode mit.

## Vorgeschichte

Henrik nutzt seit 2026-11 Wholphin auf dem Fire TV und findet es besser als die offizielle
Jellyfin-App. Wholphin läuft nicht auf dem Handy (nur Fernbedienung). Moonfin 3.1.1 (alle
Geräte) wurde ab 2026-12-05 getestet: in Ordnung, aber Wholphin bleibt besser. Daraus entstand
der Wunsch nach einer eigenen App mit den Teilen, die Henrik gefallen, auf allen Geräten.
