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
| Symbol und TV-Banner | Wholphin | eigenes, vorläufig schlicht: neue Dateien `ic_chillfin*` unter `res/mipmap-*`, das Manifest zeigt darauf. Wholphins Bilddateien bleiben unverändert liegen |
| Adress-Schema im Manifest | `wholphin://` | `chillfin://`, damit beide Apps nebeneinander nicht um dieselben Links streiten |
| Aktion `…wholphin.PLAYBACK` | fest im Manifest und in `IntentService` | auf die neue Paket-ID |
| Bauvariante | `default` mit Update-Prüfung an | `default` behalten (verlangt keinen Fernseher, nötig für das Handy), `UPDATING_ENABLED` auf aus |
| Versionshinweise | lädt Wholphins Hinweise von GitHub | aus: Der Dialog hinter „Installierte Version“ öffnet nur, wenn die Update-Prüfung an ist |
| Kacheln „Weiterschauen“ im Launcher (`TvProviderWorker`) | immer an, kein Schalter | aus, über einen Schalter im Bau wie `UPDATING_ENABLED`. Sonst schreiben Wholphin, die offizielle App und chillfin in dieselbe Reihe. Eine sichtbare Einstellung dafür wäre ein Eingriff in Wholphins Einstellungs-Dateien und steht als Kandidat in `wuensche.md` |
| Fassungsnummer | `versionCode` = Anzahl der Git-Tags `v*`/`p*`, `versionName` aus `git describe` | aus der Zahl der Commits, ohne Tags (siehe unten) |
| Signieren | nur für Wholphins CI vorgesehen | eigene Signierkonfiguration `chillfin` für Release-Bauten. Sie greift, wenn `~/.config/chillfin/keystore.properties` da ist |
| Recht `REQUEST_INSTALL_PACKAGES` | in der Variante `default` vorhanden (für Wholphins Selbst-Update) | entfernt, über die eigene Datei `app/src/default/AndroidManifest.xml`, wie Wholphin es in `firetv` und `appstore` tut |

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

**Fassungsnummer.** Wholphin bildet sie aus Git-Tags (`app/build.gradle.kts`): `versionCode` ist
die Zahl der Tags `v*` und `p*`, `versionName` kommt aus `git describe`. `repo-sync` überträgt
keine Tags. Das hat zwei Folgen, solange Schritt 1.5 nicht gemacht ist:

- Ein Klon **ohne** Tags baut gar nicht. Gradle bricht schon beim Einlesen ab, weil
  `git describe` scheitert (geprüft 2026-12-06 in einem Klon ohne Tags). Das träfe den Haupt-PC.
  Mit Schritt 1.5 ist es erledigt: Der Klon auf dem Haupt-PC hat keine Tags und baut (geprüft
  2026-12-06).
- Mit nur dem einen geholten Tag `v1.1.2` ist `versionCode` 1. Wholphins eigene Fassung hat 63.
  Das stört nicht, weil chillfin eine andere Paket-ID hat.

Umgesetzt am 2026-12-06 in `app/build.gradle.kts` (Schritt 1.5):

- `versionCode` = Zahl der Commits (`git rev-list --count HEAD`). Auf allen Rechnern gleich und
  auf `main` immer steigend. Android lässt damit jede neuere Fassung über eine ältere installieren
  (geprüft). Zwei Grenzen: Ein Bau von einem Zweig mit mehr Commits hat eine höhere Nummer als ein
  späterer Bau von `main`. Android lehnt den dann ab (`VERSION_DOWNGRADE`), es geht nichts still
  kaputt. Und ein flacher Klon (`--depth`) zählt zu wenige Commits.
- `versionName` = `<Wholphin-Stand>-0-g<Commit>`, z. B. `1.1.2-0-gc53e4911`. Der Wholphin-Stand
  steht als `wholphinBase` in der Build-Datei und wird bei jedem eingespielten Update angehoben.
- Die mittlere Zahl bleibt **0**. Grund: `AppUpgradeHandler` entscheidet anhand dieser Zahl, welche
  Anpassungen nach einem Update laufen (Schwellen wie `1.0.2-8-g0`). Mit 0 verhält sich chillfin
  genau wie die Wholphin-Fassung, auf der es aufbaut. Eine große Zahl ließe Anpassungen aus, die
  Wholphin nach dem Tag eingebaut hat.
- Das Muster muss bleiben: `Version.fromString` verlangt `N.N.N` oder `N.N.N-n-ghash`.

Korrektur zum ersten Plan: Dort stand als Beispiel `1.1.2-1975-gabc1234`, also die Zahl der
Commits in der Mitte. Das hätte beim Einspielen von Wholphin 1.2.0 Anpassungen übersprungen.

**Geräte-ID.** Sie kommt aus dem Jellyfin-SDK (`androidDevice`, liest `android_id`). Android
vergibt diese ID ab Version 8 je Signierschlüssel, nicht je App. chillfin hat einen eigenen
Schlüssel und bekommt deshalb eine andere ID als Wholphin (am Stick geprüft am 2026-12-06:
verschieden, Wholphin blieb angemeldet). Im Jellyfin-Dashboard erscheint chillfin als eigenes Gerät.
Zwei Apps mit demselben Schlüssel teilen sich die ID, etwa zwei Debug-Bauten vom selben Rechner.

Der Aufruf per ADB ändert sich auf `app.chillfin/com.github.damontecres.wholphin.MainActivity`.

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

Danach den Wholphin-Stand in der Fassungsnummer anheben (`wholphinBase`), bauen, im Emulator
starten, auf dem Stick messen (siehe `entwicklung.md`). Dazu jedes Mal nachsehen:

- **Neue Schwellen in `AppUpgradeHandler`.** Steht dort eine Schwelle mit genau dem neuen Stand und
  einer Null in der Mitte (Muster `X.Y.Z-0-g0`, Wholphin benutzt es), liefe diese Anpassung bei
  jedem chillfin-Update erneut. Dann die mittlere Zahl in `versionName` für diesen Stand anheben.
- **Neue Fassung der Zusatzbausteine** (`gradle/libs.versions.toml`): in
  `tools/zusatzbausteine-bauen.sh` den Commit des neuen Tags eintragen und neu bauen.
- **Neue Aufrufe nach außen und neue Stellen, die am Schalter `UPDATING_ENABLED` vorbeigehen.**

- **Immer als echter Merge, immer im Worktree, direkt zu GitHub.** Der Import und jedes Update
  müssen als Merge-Commit auf `main` ankommen. Ein Squash oder Rebase trennt die gemeinsame
  Historie mit Wholphin, danach geht `git merge` nicht mehr. `repo-sync` taugt dafür nicht: Es baut
  Merges beim Abgleich neu auf (`rebase --rebase-merges`), und dabei gehen von Hand gelöste
  Konflikte verloren (geprüft mit einem Versuch). Der Ablauf steht in `plan.md` unter der Tabelle
  von Phase 1.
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

**Stand 2026-12-06: aus den Quellen gebaut.** `tools/zusatzbausteine-bauen.sh` holt den Tag der
Fassung, die Wholphin erwartet (`gradle/libs.versions.toml`, für `v1.1.2` ist das `0.2.4`), prüft
ihn gegen einen im Skript eingetragenen Commit, baut alles und legt drei AAR-Dateien nach
`app/libs/`. Dort nimmt sie der chillfin-Bau von selbst (`app/build.gradle.kts`, „Using local …“).

| Datei | Größe | Inhalt |
|---|---|---|
| `lib-decoder-ffmpeg-release.aar` | 2,5 MB | Ton-Decoder: DTS, AC-3, E-AC-3, TrueHD, MLP, FLAC, ALAC, MP3, µ-law, A-law |
| `lib-decoder-av1-release.aar` | 2,3 MB | AV1 (dav1d) |
| `wholphin-mpv-release.aar` | 40 MB | `libmpv` mit eigenem ffmpeg, je für `armeabi-v7a`, `arm64-v8a`, `x86_64` |

- Ein voller Lauf dauert auf der T3 Box gedrosselt rund 16 Minuten. Voraussetzungen und Aufruf:
  `entwicklung.md` → „Native Zusatzbausteine“.
- Die Dateien liegen **nicht im Repo** (`app/libs/` steht in der `.gitignore`, der Ordner wird nicht
  abgeglichen). Dauerhaft liegen sie auf der T3 Box unter
  `~/.local/share/chillfin/zusatzbausteine/<fassung>/`, mit Prüfsummen. Jeder weitere Rechner, der
  bauen soll, baut sie selbst oder bekommt diesen Ordner kopiert.
- Die Quellen dazu (ffmpeg, dav1d, mpv, libass und weitere, rund 4,5 GB mit Zwischenständen)
  liegen unter `~/.cache/chillfin/` und dürfen gelöscht werden.
- Der zweite Weg, fertige Pakete von GitHub Packages, ist damit nicht nötig. Er bräuchte ein
  klassisches GitHub-Token mit dem Recht `read:packages`.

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
  als nicht vereinbar. Dasselbe sagt die FSF über die Apache-Lizenz 2.0, unter der die drei Dateien
  oben und Googles Bibliotheken (AndroidX, Media3) stehen. Wholphin und die offizielle
  Android-TV-App tun genau das und stehen so in den Stores. Für die private Nutzung spielt es
  keine Rolle.
- Ebenfalls vor einer Veröffentlichung: `libmpv` bringt ein ffmpeg mit, das mit
  `--enable-gpl --enable-version3` gebaut wird (so steht es in den Bauskripten von
  wholphin-extensions), also unter GPL Version 3. Für die private Nutzung spielt auch das keine
  Rolle.
