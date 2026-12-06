# Wholphin als Grundlage

Was wir übernehmen, wie es aufgebaut ist und was daran für chillfin geändert werden muss.
Analyse vom 2026-12-06 am Quellcode, nicht an der Beschreibung.

| | |
|---|---|
| Quelle | <https://github.com/damontecres/Wholphin>, GPL-2.0 |
| Stand | Tag `v1.1.2`, Commit `c530f5c5f6092880fb21ab29b4f300a74aa66b3b` (2026-11-20) |
| Warum dieser Stand | Genau diese Fassung läuft auf Henriks Stick und ist dort gemessen (60 Bilder pro Sekunde). Der Entwicklungsstand `main` ist 26 Commits weiter und unveröffentlicht |
| Größe | 413 Kotlin-Dateien, rund 93.000 Zeilen, 59 Testdateien, 41 Sprachen (Deutsch dabei) |
| Aufbau | **ein** Android-Modul `app`, dazu ein Platzhalter `wholphin-mpv-stub` |

## Aufbau des Codes

Paket `com.github.damontecres.wholphin`, Stand `v1.1.2`:

| Paket | Dateien | Zeilen | Inhalt |
|---|---|---|---|
| `ui` | 278 | 69.900 | Oberfläche und ViewModels. 154 Dateien nutzen `androidx.tv` |
| `services` | 48 | 11.200 | Zugriff auf Jellyfin und Seerr, Wiedergabe-Logik, Hintergrundarbeiten |
| `data` | 42 | 4.500 | Datenbank (Room), Modelle, Filter |
| `util` | 31 | 4.100 | Hilfen, Geräteprofil (welche Formate das Gerät abspielt) |
| `preferences` | 9 | 2.400 | Einstellungen (DataStore mit Protobuf) |

Technik: Kotlin 2.4.21, Android Gradle Plugin 9.5.0, Gradle 9.8.2, `compileSdk` 37, `minSdk` 23.
Compose mit `androidx.tv` (tv-material 1.1.0-alpha01), Media3 1.11.1, Jellyfin-SDK 1.7.1, Hilt, Room,
DataStore, Navigation 3, Coil 3, OkHttp, WorkManager.

## Was sich teilen lässt (für Handy und PC)

- **Logik (`services`, `data`, `util`, `preferences`, rund 22.000 Zeilen):** eng an Android
  gebunden und nicht sauber von der Oberfläche getrennt. 47 von 48 Dateien in `services` hängen an
  Hilt, 31 an Android-Klassen (meist `Context`). 56 Dateien der Logik importieren Klassen aus `ui`,
  13 nutzen Compose- oder TV-Klassen. Vier Dienste setzen eine `AppCompatActivity` voraus
  (`ServerEventListener`, `UserSwitchListener`, `TvProviderSchedulerService`, `DatePlayedService`).
  Für das Handy ist das kein Hindernis (auch Android), für den PC schon.
- **ViewModels:** 35 von 53 importieren Klassen der TV- oder Compose-Oberfläche. Für eine zweite
  Oberfläche sind sie nicht alle unverändert nutzbar.
- **Fernsteuerung, Empfangsseite:** nur zum Teil da. `ServerEventListener` meldet die App beim
  Server als steuerbar an (`supportsMediaControl = true`), nennt als Befehle aber nur
  `DISPLAY_MESSAGE` und `SEND_STRING` und zeigt Nachrichten an. Pause, Stopp und Spulen
  (`PlaystateMessage`) verarbeitet nur der laufende Player (`PlaybackViewModel`, `MusicService`).
  Eine Wiedergabe von außen **starten** (`PlayMessage`) kann die App nicht. Die Verbindung zum
  Server besteht nur, solange die App offen ist.
- **Fernsteuerung, Sendeseite** („Wiedergabe auf …“): fehlt ganz.
- **Herunterladen für offline:** nichts vorhanden.
- **Serveradresse:** genau eine Adresse je Server (`JellyfinServer.url`), eine Bitraten-Grenze für
  alle Netze.

## Was die App nach außen tut

| Was | Ziel | Für chillfin |
|---|---|---|
| Update-Prüfung (`UpdateChecker`) | `api.github.com/repos/damontecres/Wholphin/releases` | **abschalten**, sonst bietet chillfin Wholphin-Updates an. Schalter `UPDATING_ENABLED` je Bauvariante; in der Variante `default` steht er auf an |
| Versionshinweise im Einstellungsdialog (`fetchReleaseNotes`) | dieselbe Adresse, **unabhängig** vom Schalter | abschalten oder auf eigene Hinweise umstellen |
| Einstellungen am Server (`DisplayPreferencesService`) | Jellyfin-Server, abgelegt unter dem festen Client-Namen „Wholphin“ | **eigenen Namen setzen**, sonst liest und schreibt chillfin Wholphins Startseiten-Einstellungen und „aus Next Up entfernt“ |
| Absturzberichte (ACRA) | fragt nach und schickt an den **eigenen** Jellyfin-Server (`clientLogApi`), nicht an Dritte | kann bleiben |
| Seerr-Anbindung | vom Nutzer eingetragener Seerr-Server, Bilder von `image.tmdb.org` | kann bleiben, Schalter `DISCOVER_ENABLED` |

## Was für chillfin geändert wird (Phase 1)

Im Code:

| Stelle | Heute | chillfin |
|---|---|---|
| Paket-ID (`applicationId`) | `com.github.damontecres.wholphin` | `app.chillfin`, Debug-Fassung `app.chillfin.debug` |
| App-Name (`app_name` in `src/main` **und** `src/debug`) | „Wholphin“, „Wholphin (Debug)“ | „chillfin“, „chillfin (Debug)“. Daraus bildet die App auch den Client-Namen gegenüber Jellyfin (`AppModule.clientInfo`) |
| `DisplayPreferencesService.DEFAULT_CLIENT` | „Wholphin“, „Wholphin (Debug)“ | „chillfin“, „chillfin (Debug)“ |
| Symbol und TV-Banner | Wholphin | eigenes, vorläufig schlicht |
| Adress-Schema im Manifest | `wholphin://` | `chillfin://`, damit beide Apps nebeneinander nicht um dieselben Links streiten |
| Aktion `…wholphin.PLAYBACK` | fest im Manifest und in `IntentService` | auf die neue Paket-ID |
| Bauvariante | `default` mit Update-Prüfung an | `default` behalten (verlangt keinen Fernseher, nötig für das Handy), `UPDATING_ENABLED` auf aus |
| Versionshinweise | lädt Wholphins Hinweise von GitHub | aus |
| Kacheln „Weiterschauen“ im Launcher (`TvProviderWorker`) | immer an, kein Schalter | Schalter einbauen, Voreinstellung aus. Sonst schreiben Wholphin, die offizielle App und chillfin in dieselbe Reihe |
| Fassungsnummer | `versionCode` = Anzahl der Git-Tags `v*`/`p*`, `versionName` aus `git describe` | aus der Zahl der Commits, ohne Tags (siehe unten) |
| Signieren | nur für Wholphins CI vorgesehen | eigene Signierkonfiguration, Schlüssel außerhalb des Repos |

Beim Import selbst:

| Was mitkommt | Umgang |
|---|---|
| `.github/workflows/` (drei Abläufe: bei jedem Push auf `main`, bei jedem PR, bei jedem Tag `v*`) | **entfernen.** GitHub Actions ist im Repo `henrik092/chillfin` an (geprüft 2026-12-06), und `repo-sync` pusht alle 5 Minuten auf `main` |
| `renovate.json` | entfernen |
| `.gitignore` mit den Zeilen `docs/`, `app/libs/`, `local_scripts/` | zusammenführen, `docs/` **nicht** übernehmen. Sonst würden neue Doku-Dateien still ignoriert |
| 63 Tags `v*`/`p*`, 25 Tags `develop*` | nur den einen Tag holen, der eingespielt wird; nichts davon pushen |

**Bleibt absichtlich „Wholphin“**, weil es nichts stört und jede Änderung das Einspielen von
Updates erschwert: das Kotlin-Paket, der Projektname in Gradle, der Name der APK-Datei, der Text
des Absturzdialogs, einige Texte in den Übersetzungen (`app_name_long`, `display_preset_*`,
`updated_toast`), der Name der Datenbank im privaten App-Speicher.

**Fassungsnummer.** Wholphin zählt Tags. `repo-sync` überträgt keine Tags, auf dem Haupt-PC wäre
`versionCode` also 1 statt 63, und ein Bau von dort ließe sich nicht über einen von der T3 Box
installieren. Geplant: `versionCode` = Zahl der Commits (`git rev-list --count HEAD`, auf allen
Rechnern gleich und immer steigend), `versionName` = Wholphin-Stand plus Zähler und Commit, z. B.
`1.1.2-1975-gabc1234`. Das Muster muss bleiben: `Version.fromString` verlangt
`N.N.N` oder `N.N.N-n-ghash`, und `AppUpgradeHandler` richtet seine Anpassungen beim Update nach
Wholphins Fassungsnummern. Eigene Git-Tags dürfen nicht mit `v` oder `p` beginnen.
**Ungeprüft**, bis es in Phase 1 gebaut ist.

Die Geräte-ID kommt aus dem Jellyfin-SDK (`androidDevice`, liest `android_id`). chillfin hat eine
andere Signatur als Wholphin und bekommt deshalb eine eigene ID (folgt aus dem Verhalten von
Android ab Version 8; **am Stick ungeprüft**). Im Jellyfin-Dashboard erscheint chillfin als eigenes
Gerät. Der Aufruf per ADB ändert sich auf
`app.chillfin/com.github.damontecres.wholphin.MainActivity`.

## Was bewusst gleich bleibt

Damit sich neue Wholphin-Fassungen mit `git merge` einspielen lassen:

- der Ordner `app/` und alle Dateinamen,
- das Kotlin-Paket `com.github.damontecres.wholphin` (`namespace`). Die Paket-ID nach außen ist
  davon unabhängig,
- die Formatierung (ktlint wie bei Wholphin).

Eigener Code kommt in eigene Dateien und Pakete. Änderungen an Wholphin-Dateien bleiben so klein wie
möglich. Jede verschobene oder umformatierte Datei macht das nächste Einspielen teurer.

## Wholphin-Updates einspielen

Wholphin 1.2.0 ist für Dezember 2026 angekündigt und stellt auf das SDK für Jellyfin 12 um
([Diskussion #1640](https://github.com/damontecres/Wholphin/discussions/1640)). Henriks Server hat
12.4.0. Dieses Update wollen wir haben.

```bash
# nur diesen einen Tag holen, nicht die 25 Vorab-Tags „develop*“
git fetch --no-tags wholphin refs/tags/v1.2.0:refs/tags/v1.2.0
git merge v1.2.0          # Konflikte lösen, eigene Änderungen behalten
```

Danach den Wholphin-Stand in der Fassungsnummer anheben, bauen, im Emulator starten, auf dem Stick
messen (siehe `entwicklung.md`).

- **Immer als echter Merge.** Der Import und jedes Update müssen als Merge-Commit auf `main`
  ankommen. Ein Squash oder Rebase trennt die gemeinsame Historie mit Wholphin, danach geht
  `git merge` nicht mehr. `repo-sync` erhält Merges (`rebase --rebase-merges`).
- Erwartbare Konflikte: `README.md` und `.gitignore` (beide haben wir ersetzt), dazu jede
  Wholphin-Datei, die wir geändert haben. Mitgekommene Workflows wieder entfernen.
- **Ungeprüft:** wie aufwendig ein solches Einspielen wirklich ist. Das zeigt erst der erste Lauf.

## Native Zusatzbausteine

Wholphin bindet drei Bausteine mit nativem Code ein, die nicht im Wholphin-Repo liegen
([wholphin-extensions](https://github.com/damontecres/wholphin-extensions), GPL-2.0):

| Baustein | Wozu |
|---|---|
| Media3-Decoder ffmpeg | Tonformate, die das Gerät nicht selbst kann |
| Media3-Decoder AV1 | AV1 ohne Hardware-Unterstützung |
| `libmpv` | zweiter Player (MPV) |

Ohne sie baut und startet die App (geprüft, siehe `entwicklung.md`). Der MPV-Player wirft dann
aber einen Fehler, und was das Gerät nicht selbst abspielt, muss der Server umwandeln.

Zwei Wege:

1. **Aus den Quellen bauen** (braucht das Android NDK; Wholphins eigener Bau nutzt
   `ndk;29.0.14206865`). Unabhängig von fremden Paketquellen. Noch nicht versucht. Die fertigen
   Dateien gehören nach `app/libs/*.aar`. Der Ordner wird nicht mit abgeglichen, jeder Rechner
   braucht sie also selbst.
2. **Fertige Pakete** von GitHub Packages. Braucht ein klassisches GitHub-Token mit dem Recht
   `read:packages` in `~/.gradle/gradle.properties`. Das Token der `gh`-Anmeldung auf der T3 Box
   hat dieses Recht nicht (geprüft 2026-12-06).

## Lizenzen

| Projekt | Lizenz | Code übernehmen |
|---|---|---|
| Wholphin, wholphin-extensions | GPL-2.0 | ja |
| Jellyfin Android, Jellyfin Android TV (offiziell) | GPL-2.0 | ja, z. B. für das Herunterladen |
| Findroid, Moonfin | GPL-3.0 | nein, nur Ideen |
| Jellyfin-SDK für Kotlin | LGPL-3.0 | wird als Bibliothek genutzt |

- Wholphins Dateien haben bis auf drei keine Kopfzeilen mit Copyright (`TitleValueText.kt`,
  `SeekBar.kt`, `NavigationDrawerAndroid.kt` tragen Apache-Kopfzeilen; die bleiben stehen). Die
  Herkunft bleibt über die mitübernommene Git-Historie und die `LICENSE` nachvollziehbar.
- Einen Hinweis „oder spätere Version“ gibt es bei Wholphin nicht. Wir behandeln den Code als
  „nur GPL Version 2“.
- **Vor einer Veröffentlichung zu klären** (meine Lesart, rechtlich ungeprüft): Eine Bibliothek
  unter LGPL-3.0 in einem Programm „nur GPL-2.0“ gilt nach der Verträglichkeitstabelle der FSF
  als nicht vereinbar. Wholphin und die offizielle Android-TV-App tun genau das und stehen so in
  den Stores. Für die private Nutzung spielt es keine Rolle.
