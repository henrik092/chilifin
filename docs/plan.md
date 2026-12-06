# Plan

Stand 2026-12-06. Vorgehen, Reihenfolge und Umfang hat Henrik am 2026-12-06 festgelegt; die Gründe
stehen in [`entscheidungen.md`](entscheidungen.md). Die Analyse der Grundlage steht in
[`wholphin-grundlage.md`](wholphin-grundlage.md), Bauen und Messen in
[`entwicklung.md`](entwicklung.md).

## Überblick

| Phase | Ergebnis | Stand |
|---|---|---|
| 0 Vorbereitung | Plan, Doku, Bauumgebung | erledigt (T3 Box und Haupt-PC) |
| 1 chillfin am Fernseher | Wholphin-Stand unter eigenem Namen, läuft neben Wholphin, gleich flüssig | erledigt bis auf Henriks Urteil (1.13) |
| 2 Handy-App | Touch-Oberfläche: zu Hause und unterwegs schauen, Fernseher fernsteuern, herunterladen | läuft: 2.1 erledigt, 2.2 im Emulator geprüft |
| 3 PC-Anwendung | Fenster-Anwendung für Linux Mint und Windows mit mpv | offen |
| 4 Browser | offen, bis dahin Jellyfin Web | offen |

Grundsatz: Nach jedem Schritt gibt es eine App, die läuft. Wir übernehmen Wholphin komplett und
bauen es um, statt neu zu schreiben.

## Phase 0: Vorbereitung

Erledigt und geprüft (2026-12-06):

- Entscheidungen, Plan und Analyse der Grundlage sind dokumentiert.
- Android-Bauwerkzeuge und TV-Emulator auf der T3 Box, eingerichtet mit
  `tools/android-sdk-einrichten.sh`.
- Wholphin `v1.1.2` baut auf der T3 Box unverändert und startet im Emulator.
- Gebaut wird auf der T3 Box gedrosselt (`tools/gradle-gedrosselt.sh`), damit andere Agents nicht
  ausgebremst werden.
- Henrik hat am 2026-12-06 freigegeben: die Vorbereitung nach `main`, das Testkonto in Jellyfin,
  den Start von Phase 1 samt Push des Wholphin-Imports ins private GitHub-Repo. GitHub Actions ist
  im Repo seitdem abgeschaltet.
- Haupt-PC (2026-12-06, sobald er an war): Das Repo kam von selbst (`repo-sync-remote@chillfin`),
  die Bauwerkzeuge mit dem Skript, dazu die fertigen Zusatzbausteine und die Kopie des
  Signierschlüssels. In T3 Code ist `~/git/chillfin` dort als Projekt „chillfin“ eingetragen.
  Einzelheiten: `entwicklung.md` → „Rechner“.

## Phase 1: chillfin am Fernseher

**Ziel:** Auf dem Stick läuft chillfin neben Wholphin, sieht aus und bedient sich wie Wholphin 1.1.2
und ist gleich flüssig. Sichtbar Neues bringt diese Phase noch nicht. Sie ist die Grundlage für
alles Weitere. Wholphin bleibt Henriks Haupt-App und wird nicht angefasst.

Die Einzelheiten zu jedem Schritt (welche Stelle, welcher Wert) stehen in
`wholphin-grundlage.md` → „Was für chillfin geändert wird“.

**Stand 2026-12-06.** Was geprüft wurde und wie, steht in `entwicklung.md` → „Phase 1, geprüft“.

| Schritt | Stand |
|---|---|
| 1.1 bis 1.5 | erledigt und geprüft |
| 1.6 | erledigt und geprüft: Schlüssel angelegt, Signieren und Update geprüft, Kopie liegt auf dem Haupt-PC (gleiche Prüfsumme, lässt sich dort öffnen) |
| 1.7 | erledigt und geprüft, im Emulator und am Stick: Ton in TrueHD und DTS läuft direkt statt über Umwandlung am Server, der MPV-Player spielt |
| 1.8 bis 1.10 | erledigt und geprüft |
| 1.11 | erledigt und geprüft: Am Stick liefert das Skript für Wholphin dieselben Werte wie am 2026-12-05 |
| 1.12 | erledigt und geprüft am 2026-12-06 mit Henriks Freigabe: installiert, vorkompiliert, gemessen. chillfin ist so flüssig wie Wholphin (Median 16,7 ms, 1 bis 2 % langsame Bilder, bei beiden gleich). Wholphin ist danach noch angemeldet und unverändert |
| 1.13 | läuft, bei Henrik: Er probiert seit dem 2026-12-06 mittags aus. Erster Eindruck: „sieht gut aus“. Das Urteil steht noch aus |

| Nr. | Schritt | Abnahme |
|---|---|---|
| 1.1 | Wholphin `v1.1.2` mit Historie holen, **in einem T3-Worktree, nie im Hauptordner**: `git remote add wholphin …`, nur diesen Tag holen, `git merge --allow-unrelated-histories v1.1.2`. Im selben Merge: Wholphins Workflows und `renovate.json` entfernen, `.gitignore` zusammenführen (ohne die Zeile `docs/`), unsere `README.md` behalten | Repo baut wie in Phase 0, Wholphins Unit-Tests laufen wie vor dem Import (Ausgangswert in `entwicklung.md`). `git status` zeigt eine neue Datei unter `docs/` als unverfolgt. Kein Workflow im Repo |
| 1.2 | Der Import kommt als **echter Merge-Commit** nach `main` (kein Squash, kein Rebase), und zwar **direkt aus dem Worktree** zu GitHub (Ablauf unter der Tabelle). Der Hauptordner holt ihn sich danach von selbst. **Braucht Henriks Freigabe**, weil es ein Push ist. Vorher GitHub Actions im Repo abschalten (chillfin hat keine eigenen Abläufe) | Auf GitHub ist Wholphins Historie Vorfahr von `main`, kein Actions-Lauf wurde gestartet, `repo-sync` läuft im Hauptordner ohne Meldung weiter |
| 1.3 | Nach außen umbenennen: Paket-ID `app.chillfin`, App-Name in Normal- und Debug-Fassung, `DEFAULT_CLIENT`, vorläufiges Symbol und Banner, Adress-Schema, Aktion `PLAYBACK` | Installation neben Wholphin ohne Konflikt. Im Jellyfin-Dashboard als „chillfin“. Wholphins Einstellungen am Server bleiben unverändert: im Emulator mit **Henriks Konto** anmelden, nur stöbern, die Einstellungen des Clients „Wholphin“ vorher und nachher lesen. Unit-Tests grün |
| 1.4 | Update-Prüfung und Versionshinweise aus. Launcher-Kacheln aus, über einen Schalter im Bau (wie `UPDATING_ENABLED`), nicht über eine neue Einstellung | Im Protokoll der App kein Aufruf von `api.github.com/repos/damontecres`. chillfin legt keine Kacheln an. Unit-Tests grün |
| 1.5 | Fassungsnummer aus der Zahl der Commits statt aus Tags. Bis dahin baut nur ein Klon, der den Tag `v1.1.2` hat | Bau in einem frischen Klon ohne Tags ergibt dieselbe Nummer wie auf der T3 Box, die App startet. Unit-Tests grün |
| 1.6 | Eigenen Signierschlüssel anlegen (außerhalb des Repos, Kopie auf den Haupt-PC) und eine Signierkonfiguration in die Build-Datei einbauen. Wholphins Build signiert nur in dessen CI | Release-Bau lässt sich über einen älteren Release-Bau installieren |
| 1.7 | Native Zusatzbausteine (Fassung 0.2.4): zuerst aus den Quellen bauen, sonst fertige Pakete (braucht ein Token von Henrik). Der Bau aus den Quellen braucht mehr als das NDK, siehe `wholphin-grundlage.md` | MPV-Player startet, Tonformate wie in Wholphin |
| 1.8 | Testkonto in Jellyfin (versteckt), damit Tests Henriks „Weiterschauen“ nicht verändern. **Erledigt 2026-12-06** mit Henriks Ja: Konto `chillfin-test`, kein Admin, alle Bibliotheken, Anmeldung geprüft | Tests laufen unter dem Testkonto |
| 1.9 | Im Emulator durchgehen (Debug-Fassung, Testkonto): Anmelden, Startseite, Serie, Folgenseite, Abspielen | Bildschirmfotos ohne Fehler |
| 1.10 | Release-Fassung bauen (mit Verkleinerung durch R8) und im Emulator dieselbe Runde gehen | startet und spielt ab |
| 1.11 | Messskript `tools/firetv-messen.sh` schreiben | liefert für Wholphin die Werte vom 2026-12-05 |
| 1.12 | **Release-Fassung** auf dem Stick installieren (Standby oder Henriks Freigabe), vorkompilieren. Zuerst mit dem **Testkonto** anmelden und die Geräte-ID prüfen (unter der Tabelle). Dann mit **Henriks Konto** messen, ohne etwas abzuspielen: Nur so ist die Startseite dieselbe wie in Wholphin. Die Debug-Fassung ist nicht vergleichbar | Wholphin ist danach noch angemeldet. Bildabstand im Median 16,7 ms, Anteil langsamer Bilder nicht schlechter als Wholphin am selben Abend |
| 1.13 | Henrik probiert es am Fernseher aus | Henriks Urteil |

**Der Weg nach `main` (Schritt 1.2 und jedes spätere Wholphin-Update).** `repo-sync` baut Merges
beim Abgleich neu auf (`rebase --rebase-merges`). Eine von Hand gelöste Konfliktstelle geht dabei
verloren, der Abgleich bleibt mit einer Meldung stehen (geprüft mit einem Versuch am 2026-12-06).
Im Hauptordner hält schon der offene Merge den Abgleich an. Deshalb:

```bash
# im Worktree, nach Henriks Freigabe
git fetch origin main
git merge-base --is-ancestor origin/main HEAD || git merge origin/main   # nie rebase
git push origin HEAD:main        # abgelehnt? Die beiden Zeilen davor wiederholen. Nie --force
```

Der Hauptordner auf der T3 Box und der Haupt-PC bekommen den Stand beim nächsten Abgleich. Dort
ist der Merge dann schon Teil von `origin/main` und wird nicht neu aufgebaut.

**Konten und Geräte-ID.** Alles, was abspielt, läuft unter dem Testkonto. Henriks Konto nur dort,
wo es auf seine Daten ankommt (Schritte 1.3 und 1.12), und dann ohne Wiedergabe. Die Geräte-ID
bildet Android aus dem Signierschlüssel. chillfin hat einen eigenen Schlüssel und damit eine andere
ID als Wholphin. Wäre sie doch gleich, würde Jellyfin bei der Anmeldung desselben Kontos die
andere App abmelden (so kenne ich das Verhalten des Servers, **hier ungeprüft**). Deshalb am Stick
zuerst das Testkonto: Danach zeigt der Server unter „Geräte“ beide IDs. Erst wenn sie verschieden
sind, mit Henriks Konto anmelden. So gemacht am 2026-12-06: Die IDs sind verschieden, Wholphin
blieb angemeldet. Zwei Debug-Bauten vom selben Rechner (etwa ein Wholphin-Probe-Bau
neben chillfin im Emulator) teilen sich die ID.

**Schritt 1.12, so gelaufen am 2026-12-06.** Werte und Einzelheiten: `entwicklung.md` → „Messen“.

- Der Stick war wach, Henrik hatte ihn freigegeben. Ob ein Aufwecken per ADB den Fernseher
  einschaltet (HDMI-CEC), ist deshalb weiter **ungeprüft**. Installieren und Vorkompilieren gehen
  im Standby, Anmelden und Messen nicht.
- **Korrektur** zur früheren Fassung dieses Abschnitts: Dort stand, Henriks angepasste Startseite
  liege am Server unter dem Client-Namen „Wholphin“. Das stimmt nicht. Am Server liegt dort nur
  die Liste der Serien, die Henrik aus „Weiterschauen“ entfernt hat. Die Startseite selbst zeigt
  in beiden Apps dieselben drei Reihen: Weiterschauen, zuletzt hinzugefügte Filme, zuletzt
  hinzugefügte Serien (am Stick Reihe für Reihe verglichen). Das ist die Standard-Startseite.
  Die Liste ist einmal per API von „Wholphin“ nach „chillfin“ kopiert, Wholphins Eintrag blieb
  unverändert (Prüfsumme vorher und nachher gleich). Was Henrik künftig in einer der beiden Apps
  aus „Weiterschauen“ entfernt, gilt nur dort.
- In chillfin auf dem Stick ist der Hintergrundstil auf „Nur Bild“ gestellt, wie in Wholphin.
- Auf dem Stick sind in chillfin zwei Konten angemeldet: Henriks und das Testkonto. Für
  Wiedergabetests erst auf das Testkonto wechseln, danach zurück.

Danach entscheidet Henrik, ob chillfin Wholphin auf dem Startbildschirm ersetzt. Erst dann lohnt
ein automatisches Update wie beim Wholphin-Updater.

## Phase 2: Handy-App

**Ziel:** chillfin auf dem Samsung S25 Ultra mit Touch. Umfang nach Henriks Wahl vom 2026-12-06:
unterwegs schauen, herunterladen für offline, Fernseher fernsteuern.

**Geplanter Aufbau:** Die Handy-Oberfläche entsteht als eigenes Paket im selben Android-Modul und
nutzt dieselbe Logik (`services`, `data`). Beim Start entscheidet die App, ob sie auf einem
Fernseher oder einem Handy läuft. Grund: So wird keine Wholphin-Datei verschoben, und
Wholphin-Updates bleiben einspielbar. Ob das trägt, zeigt ein kleiner Versuch am Anfang der Phase
(Schritt 2.2).

Was dafür spricht und wo es hakt (am Code geprüft, nichts davon gebaut):

- Günstig: Die Bauvariante `default` verlangt weder Fernseher noch Touchscreen, und die Ausrichtung
  des Bildschirms ist nicht festgelegt.
- Die Weiche verlangt einen Eingriff in `MainActivity` (die Wurzel ist dort das TV-Thema). Dateien
  werden nicht verschoben, aber diese eine wird geändert.
- Vier Dienste setzen eine `AppCompatActivity` voraus. Die Handy-Oberfläche muss also in derselben
  Art von Activity laufen.
- Der Bildschirmschoner wird nur durch Tastendrücke zurückgesetzt, Touch zählt bisher nicht.
- Die TV-Oberfläche reagiert nicht auf Antippen. Henrik hat am 2026-12-06 die TV-Fassung aufs
  Handy geladen: „Server hinzufügen“ lässt sich nicht antippen. Im Emulator nachgestellt:
  Tippen tut nichts, die OK-Taste öffnet den Dialog. Die Knöpfe sind `Surface` aus `tv-material`
  und hören nur auf Tasten. Das ist Wholphins Stand, kein Fehler von chillfin. Die TV-Fassung ist
  auf dem Handy deshalb nicht bedienbar, erst die eigene Handy-Oberfläche löst das.
- 35 von 53 ViewModels importieren Klassen der TV- oder Compose-Oberfläche. Die Handy-Bildschirme
  brauchen zum Teil eigene.
- Ziel, aber unbelegt: Handy-Bildschirme so schreiben, dass sie später in die PC-Anwendung wandern
  können. Die Logik darunter hängt an Android, das löst erst Phase 3.

| Nr. | Schritt | Abnahme |
|---|---|---|
| 2.1 | Entwürfe für die Handy-Oberfläche (schlicht, dunkel). Henrik wählt aus | erledigt 2026-12-06: Entwurf „Übersicht“ (`entscheidungen.md`) |
| 2.2 | Versuch: ein Handy-Bildschirm auf der vorhandenen Logik, Weiche Fernseher/Handy | läuft auf Handy und Stick aus demselben Bau. Im Emulator geprüft 2026-12-06 (unten), auf S25 und Stick offen |
| 2.3 | Stöbern: Startseite, Bibliotheken, Film- und Serienseite, Folgenseite mit allen Folgen der Staffel, Suche | im Handy-Emulator und auf dem S25 |
| 2.4 | Abspielen mit Touch: Spulen, Ton- und Untertitelwahl, Intro überspringen, nächste Folge, Hoch- und Querformat | Fortschritt kommt am Server an |
| 2.5 | Unterwegs schauen: Qualität je Netz (WLAN, Mobilfunk) | Folge läuft über Mobilfunk mit Tailscale |
| 2.6 | Fernseher fernsteuern: am Handy „Wiedergabe auf …“, am Fernseher das Starten von außen | Folge vom Handy am Stick starten und pausieren, während chillfin dort offen ist |
| 2.7 | Herunterladen für offline | Folge im Flugmodus schauen, Fortschritt wird später abgeglichen |

### Schritt 2.2, so gelaufen am 2026-12-06

Der Aufbau trägt. Ein Bau, zwei Oberflächen: Auf Geräten ohne `android.software.leanback` und
ohne UI-Modus Fernseher zeigt `MainActivity` die Handy-Seiten aus `ui/handy/`, sonst wie bisher
Wholphins TV-Oberfläche. In `MainActivity` ändert sich nur der Aufruf von `MainContent`. Die
Handy-Seiten nutzen Wholphins ViewModels unverändert (Server, Anmeldung, Startseite).

| Geprüft im Emulator | Ergebnis |
|---|---|
| Handy-Emulator `chillfin-handy` (Pixel 7, Android 16) | Handy-Oberfläche erscheint |
| Server per Adresse hinzufügen, gespeicherten Server wählen, Server entfernen (mit Rückfrage) | geht |
| Anmelden mit Passwort (Testkonto), falsches Passwort zeigt „Benutzername oder Passwort falsch“ | geht |
| Benutzer wechseln, angemeldeten Benutzer ohne Passwort wieder wählen | geht |
| Startseite: große Karte „Weiterschauen“, Reihen mit Postern, quer wischen, Neustart bleibt angemeldet | geht |
| Querformat | geht, große Karte dort flacher (erster Stand füllte den ganzen Bildschirm, behoben) |
| TV-Emulator `chillfin-tv`, derselbe Bau | Wholphins TV-Oberfläche unverändert |
| Abstürze (`logcat -b crash`) | keine |
| Quick Connect starten, App verlassen, übers App-Symbol zurück | Code bleibt stehen, Abfrage läuft weiter |
| Falsches Passwort, dann Quick Connect, dann Abbrechen | Formular wieder bedienbar |
| „Benutzer wechseln“, dann Zurück | zurück zur Startseite, nach Neustart weiter angemeldet |

Zweitprüfung durch ein zweites Modell (Claude Fable, nur lesend) fand zwei Blocker, beide behoben
und im Emulator nachgeprüft: Wholphin setzt die Anmeldung bei jeder Rückkehr in die App neu auf
(`onRestart`, `onNewIntent`), was Quick Connect und halb ausgefüllte Anmeldungen verwarf; auf dem
Handy passiert das während der Anmeldung jetzt nicht mehr. Und das Formular blieb nach Fehler,
Quick Connect und Abbrechen gesperrt. Kleinigkeiten daraus sind ebenfalls umgesetzt. Offen
geblieben: Nach „Server entfernen“ verschwinden im Netz gefundene Server bis zum nächsten Öffnen
der Seite; ist „Automatisch anmelden“ aus, versteckt das Handy die Startseite beim Verlassen nicht
(Wholphin am Fernseher tut das).

Noch nicht dabei (kommt ab 2.3): Detailseiten, Abspielen, Suche, Leiste unten, Filter-Chips,
PIN-Eingabe (PIN-Benutzer melden sich vorerst mit dem Jellyfin-Passwort an). Eigene Texte stehen
deutsch im Code; Reihentitel kommen aus Wholphin und folgen der Gerätesprache. Tippen auf einen
Titel zeigt nur einen Hinweis. Suche nach Servern im Netz ist eingebaut, im Emulator aber nicht
prüfbar (kein Multicast).

Was dafür schon da ist und was fehlt:

- **Aufs Handy bringen:** Für die T3-Code-App gibt es schon einen Weg, der sich übernehmen lässt:
  Die T3 Box stellt die APK auf einer Seite bereit, die nur im Tailnet erreichbar ist, und das
  Handy installiert von dort (Homelab-Repo, `services/t3-box/README.md` →
  „Android-Nightly-Build“).
- **Unterwegs:** Henriks Handy ist im Tailnet, `titan` leitet ins Heimnetz weiter (seit 2026-11-07).
  Damit sollte dieselbe Serveradresse unterwegs gehen, **für Jellyfin ungeprüft**. Wholphin kennt
  nur eine Bitraten-Grenze für alle Netze.
- **Fernsteuern:** Braucht neuen Code auf **beiden** Seiten. Am Fernseher kann Wholphin eine
  laufende Wiedergabe pausieren, stoppen und spulen lassen, aber keine von außen starten. Die
  Verbindung steht nur, solange die App am Stick offen ist. Die Handy-Seite fehlt ganz.
- **Herunterladen:** Im Wholphin-Code gibt es dafür nichts. Das ist der größte Brocken und kommt
  zuletzt. Als Quelle für Code kommt die offizielle Jellyfin-Android-App in Frage (GPL-2.0).
  Vorher zu entscheiden: Originaldatei oder vom Server verkleinerte Fassung, Speicherort,
  Obergrenze.

Wünsche für den Fernseher laufen nebenher mit, sobald Henrik welche nennt
([`wuensche.md`](wuensche.md)).

## Phase 3: PC-Anwendung

**Ziel:** eine Fenster-Anwendung für Linux Mint und Windows.

| Nr. | Schritt |
|---|---|
| 3.1 | Versuch zuerst: mpv-Video in einem Compose-Fenster unter Linux Mint und Windows. Größtes technisches Risiko des ganzen Plans |
| 3.2 | Logik in einen gemeinsamen Teil für Android und PC herauslösen (Kotlin Multiplatform). Erst hier werden Wholphin-Dateien verschoben; Hilt, Room und DataStore brauchen dabei eine Lösung, die auch am PC läuft |
| 3.3 | Handy-Oberfläche als Grundlage, dazu Maus, Tastatur und Fenstergrößen |

## Phase 4: Browser

Offen. Bis dahin Jellyfin Web (Gründe in `entscheidungen.md`).

## Laufend

- **Wholphin-Updates einspielen**, zuerst 1.2.0 (angekündigt für Dezember 2026, Umstellung auf
  Jellyfin 12). Verfahren in `wholphin-grundlage.md`.
- **Messen** bei jeder sichtbaren Änderung an der TV-Oberfläche, auf dem Stick.
- **Wunschliste** pflegen.

## Risiken

| Risiko | Folge | Umgang |
|---|---|---|
| mpv im Compose-Fenster am PC | Phase 3 wird teuer oder braucht einen anderen Player | Versuch vor allem anderen (3.1) |
| Abstand zu Wholphin wächst | Updates einspielen wird mühsam | Wholphin-Dateien möglichst nicht verschieben, eigener Code in eigenen Dateien |
| Herunterladen für offline | großer Aufwand ohne Vorlage in Wholphin | zuletzt in Phase 2, vorher Umfang festlegen |
| TV-Bausteine von Google sind teils Vorabfassungen (`tv-material` 1.1.0-alpha01) | Verhalten kann sich mit Updates ändern | Fassungen nur mit Wholphin zusammen anheben |
| Native Zusatzbausteine aus fremder Paketquelle | Bau hängt an einem fremden Konto | aus den Quellen bauen (1.7) |
| Der Import bringt Fremdes mit (Workflows, `.gitignore`, Tags) | ungewollte Actions-Läufe, still ignorierte Doku | Schritte 1.1 und 1.2 |
| Emulator hat Android 16, der Stick Android 11 | Fehler, die nur auf dem alten System auftreten, zeigt der Emulator nicht | Abnahme immer auch auf dem Stick |
| Stick hat nur 1,7 GB RAM | chillfin kann langsamer wirken als gemessen, wenn viel anderes läuft | immer gegen Wholphin am selben Abend messen |

## Offen bei Henrik

| Was | Wann nötig |
|---|---|
| Am Fernseher ausprobieren und urteilen | Schritt 1.13 |
| App aufs Handy holen: Download-Seite im Tailnet steht seit 2026-12-06 (`https://t3-box.tail04634c.ts.net:10006/`, Ordner `~/chillfin-public` auf der T3 Box). Seit Schritt 2.2 mit der Handy-Oberfläche. ADB-Kopplung (Code vom Handy) nur für die Fehlersuche | Phase 2 |
| Domains `chillfin.app` und `chillfin.de` sichern, Markenregister prüfen | nur falls veröffentlicht werden soll |
