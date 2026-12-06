# Entscheidungen

Neueste oben. Jede Entscheidung mit Datum, Grund und verworfenen Wegen.

## 2026-12-06 – Weiche Fernseher/Handy in einem Bau

Entscheidung des Agents in Schritt 2.2, umkehrbar:

- **Ein Bau für beide Geräte.** `MainActivity` fragt beim Start, ob das Gerät
  `android.software.leanback` meldet oder im UI-Modus Fernseher läuft. Dann TV-Oberfläche wie
  bisher, sonst die Handy-Oberfläche aus `ui/handy/`. Grund: Henrik muss nur eine APK verteilen,
  und Wholphin-Dateien bleiben bis auf eine Stelle in `MainActivity` unberührt. Verworfen: eine
  eigene Bauvariante oder eine zweite Activity für das Handy; vier Dienste setzen ohnehin
  dieselbe `AppCompatActivity` voraus.
- **Wholphins ViewModels und Navigation unverändert nutzen.** Die Handy-Seiten hängen an
  `SwitchServerViewModel`, `SwitchUserViewModel`, `HomeViewModel` und `SetupNavigationManager`.
  Grund: dieselbe Logik wie am Fernseher, weniger eigener Code, Wholphin-Updates kommen beiden
  Oberflächen zugute. Wo ein ViewModel TV-Eigenheiten hat, bekommt das Handy später ein eigenes.
- **Material 3 statt `tv-material`** für alle Handy-Seiten, weil `tv-material` nur auf Tasten
  hört. Farben aus Entwurf B.

## 2026-12-06 – Handy-Oberfläche: Entwurf „Übersicht“

Henrik hat aus drei Entwürfen „B · Übersicht“ gewählt (Bild: [`bilder/handy-entwurf-b.jpg`](bilder/handy-entwurf-b.jpg)):

- Oben Suchfeld und Knopf „Auf Fernseher abspielen“, darunter Filter-Chips (Alles, Serien, Filme, Anime).
- Startseite: oben eine große Karte für das zuletzt Angefangene, darunter „Weiterschauen“ als Liste
  mit Fortschrittsbalken, danach Raster mit Neuem.
- Serienseite: Poster und Titel nebeneinander, ein Knopf zum Abspielen, Staffeln als Reiter, alle
  Folgen der Staffel als Liste mit Vorschaubild und Download-Knopf an jeder Folge.
- Unten die Leiste Start, Suche, Bibliothek, Downloads. Dunkel, Akzent Türkis wie das Symbol.

Verworfen: „A · Kino“ (großes Bild oben, wie am Fernseher; meine Empfehlung) und „C · Ruhig“
(große Schrift, Folgen ohne Bild). Grund: Henriks Wahl. Ein Vorbild aus Moonfin oder anderen Apps
gibt es nicht („nichts Bestimmtes“).

## 2026-12-06 – Phase 1: wie chillfin sich von Wholphin unterscheidet

Entscheidungen des Agents beim Umsetzen von Phase 1, alle umkehrbar. Einzelheiten und Stellen im
Code: `wholphin-grundlage.md` → „Was für chillfin geändert wird“.

- **Fassungsnummer ohne Git-Tags.** `versionCode` ist die Zahl der Commits, `versionName` hat die
  Form `1.1.2-0-g<Commit>`. Grund: `repo-sync` überträgt keine Tags, mit Wholphins Verfahren baut
  ein Klon ohne Tags gar nicht. Verworfen: die Zahl der Commits in der Mitte des Namens
  (`1.1.2-1975-g…`). Wholphin liest diese Zahl aus, um nach einem Update Anpassungen
  nachzuziehen. Eine große Zahl ließe sie aus.
- **Update-Prüfung, Versionshinweise und Launcher-Kacheln sind aus, über Schalter im Bau.** Keine
  neue Einstellung in der App. Grund: Die Update-Prüfung zeigt auf Wholphins Veröffentlichungen
  und würde Wholphin über chillfin installieren wollen. Die Kacheln „Weiterschauen“ gäbe es sonst
  doppelt (Wholphin schreibt sie schon). Ein Schalter im Bau ändert zwei Zeilen in Wholphins
  Dateien, eine Einstellung viele.
- **Eigener Client-Name am Server („chillfin“).** Damit teilt chillfin keine serverseitigen
  Einstellungen mit Wholphin und kann dort nichts verstellen. Folge: Was am Server unter
  „Wholphin“ liegt, übernimmt chillfin nicht von selbst. Bei Henrik ist das nur die Liste der aus
  „Weiterschauen“ entfernten Serien; sie ist am 2026-12-06 einmal kopiert (`plan.md`,
  „Schritt 1.12, so gelaufen“).
- **Symbol und Banner sind vorläufig:** dunkler Grund, türkiser offener Ring mit Wiedergabe-Dreieck,
  Schriftzug „chillfin“. Nur ein Platzhalter, damit die App neben Wholphin zu erkennen ist. Das
  richtige Aussehen entscheidet Henrik später anhand von Beispielen.
- **Eigener Signierschlüssel, außerhalb des Repos** (`entwicklung.md` → „Signieren“).
- **Native Zusatzbausteine aus den Quellen gebaut**, nicht als fertige Pakete geladen. Grund: kein
  GitHub-Token nötig, keine Abhängigkeit von einer fremden Paketquelle. Die fertigen Dateien
  liegen außerhalb des Repos (rund 45 MB, sie lassen sich jederzeit neu bauen).

## 2026-12-06 – Wholphin komplett übernehmen, dann umbauen

- Henriks Wahl. Wholphin `v1.1.2` wird als Ganzes mit seiner Git-Historie ins Repo geholt und
  läuft zuerst unverändert unter eigenem Namen. Danach wird schrittweise umgebaut.
- Grund: Wholphin ist ein einziges Android-Modul mit rund 93.000 Zeilen, Logik und Oberfläche eng
  verzahnt (Zahlen in `wholphin-grundlage.md`). So läuft die App an jedem Tag, und der Player muss
  nicht neu gelöst werden.
- Stand `v1.1.2` statt des Entwicklungsstands: Diese Fassung läuft auf dem Stick und ist gemessen.
- Mit Historie statt als Kopie: Neue Wholphin-Fassungen lassen sich mit `git merge` einspielen
  (1.2.0 für Jellyfin 12 ist für Dezember 2026 angekündigt), und die Herkunft jeder Zeile bleibt
  nachvollziehbar. Wholphins Dateien tragen keine Copyright-Kopfzeilen.
- Folge: Ordner `app/` und Kotlin-Paket `com.github.damontecres.wholphin` bleiben, nur die Paket-ID
  nach außen wird `app.chillfin`. Wholphin-Dateien werden möglichst nicht verschoben.
- Verworfen: neu schreiben und nur Teile holen (lange nichts Lauffähiges, Player-Fehler neu lösen).
- Das verfeinert „Neues Projekt mit Wholphin-Code statt Fork“ (unten): eigenes Repo und eigener
  Name bleiben. Die Aufteilung für den PC kommt aber erst in Phase 3 und nicht von Anfang an.

## 2026-12-06 – Am Fernseher erst 1:1, Wünsche später

- Henriks Wahl. chillfin startet am Fernseher als Wholphin-Stand. Änderungswünsche sammelt
  `wuensche.md`, sobald Henrik etwas auffällt.
- Nach der TV-Grundlage kommt die Handy-App, weil Wholphin dort ganz fehlt. TV-Wünsche laufen
  nebenher.

## 2026-12-06 – Umfang der Handy-App

- Henriks Wahl: unterwegs schauen, herunterladen für offline, Fernseher fernsteuern.
- Reihenfolge nach Aufwand: zu Hause stöbern und abspielen, unterwegs, fernsteuern, zuletzt
  herunterladen (dafür gibt es in Wholphin keinen Code).
- Die Handy-Oberfläche entsteht zunächst im selben Android-Modul wie die TV-Oberfläche (eine App
  für beide, Weiche beim Start). Grund: keine Wholphin-Datei muss verschoben werden. Wird am Anfang
  von Phase 2 mit einem Versuch bestätigt.

## 2026-12-06 – Veröffentlichung offenhalten

- Henriks Wahl. chillfin wird für Henrik gebaut, eine spätere Veröffentlichung soll aber nicht
  verbaut sein.
- Deshalb: neutrale Paket-ID `app.chillfin`, eigenes Symbol, keine privaten Daten (Adressen,
  Namen, Schlüssel) im Code.
- Vor einer Veröffentlichung nötig: Markenregister prüfen, Domains sichern, den Quellcode für alle
  Empfänger zugänglich machen (Pflicht der GPL bei Weitergabe), Lizenzfrage zum Jellyfin-SDK klären
  (`wholphin-grundlage.md` → „Lizenzen“).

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
- **Verfeinert am selben Tag:** Bis Phase 3 ist chillfin ein reines Android-Projekt (der
  übernommene Wholphin-Stand). Kotlin Multiplatform kommt erst mit der PC-Anwendung
  (`plan.md`, Phase 3).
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
- **Verfeinert am selben Tag** (oben, „Wholphin komplett übernehmen, dann umbauen“): Eigenes Repo
  und eigener Name bleiben. Der Code kommt aber als Ganzes mit Historie, und die Aufteilung für den
  PC folgt erst in Phase 3. Updates lassen sich dadurch mit `git merge` einspielen.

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
