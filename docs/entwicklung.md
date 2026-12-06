# Entwicklung: bauen, testen, messen

## Rechner

| | T3 Box | Haupt-PC `rik-MS-7C35` |
|---|---|---|
| Java | OpenJDK 21 | OpenJDK 21 |
| Android SDK | `~/Android/Sdk`, eingerichtet 2026-12-06 | `~/Android/Sdk`. Das gab es schon von einem anderen Projekt (ältere Werkzeuge, Platform 34). Am 2026-12-06 kamen mit `tools/android-sdk-einrichten.sh` Platform 37.0, Build-Tools 36.0.0 und Platform-Tools dazu; das Alte blieb unberührt |
| Emulatoren | `chillfin-tv` (Android TV, Android 16, x86_64, 1920×1080), seit 2026-12-06 auch `chillfin-handy` (Pixel 7, Android 16, Google APIs) | nach Bedarf (`--emulator`) |
| ADB zum Fire TV | `adb` aus dem System, Stick `192.168.178.240:5555` | `~/Android/Sdk/platform-tools/adb` (nicht im Suchpfad). **Noch nie verbunden:** Beim ersten Mal fragt der Stick am Fernseher, ob er dem Rechner trauen soll |
| Für die nativen Zusatzbausteine | NDK `29.0.14206865`, dazu `meson`, `ninja`, `nasm`, `autoconf`, `automake`, `libtool`, `pkg-config`, `gettext` (seit 2026-12-06) | Die fertigen Dateien sind kopiert (`~/.local/share/chillfin/zusatzbausteine/0.2.4/`, gleiche Prüfsummen), `tools/zusatzbausteine-bauen.sh` spielt sie ein. Die Werkzeuge zum Neubauen fehlen dort und sind nur nötig, wenn dort aus den Quellen gebaut wird |
| Signierschlüssel | `~/.config/chillfin/` (seit 2026-12-06) | `~/.config/chillfin/`, Kopie vom 2026-12-06 (gleiche Prüfsummen, gleicher Fingerabdruck) |

Auf der T3 Box liegt ein zweites Android SDK unter `~/t3-android/sdk`. Es gehört zum Nachtbau der
T3-Code-App und wird mit ihm irgendwann gelöscht (Homelab-Repo `prox-controll`,
`services/t3-box/README.md` → „Android-Nightly-Build“). chillfin benutzt es nicht mit, sondern hat
sein eigenes.

## Einrichten

```bash
tools/android-sdk-einrichten.sh              # Bauwerkzeuge, rund 0,5 GB
tools/android-sdk-einrichten.sh --emulator   # zusätzlich Emulator, TV- und Handy-Abbild, zusammen rund 14 GB
```

Das Skript lädt Googles Kommandozeilenwerkzeuge (Prüfsumme wird verglichen), installiert die
Plattform und die Build-Tools, die der übernommene Wholphin-Stand braucht, und legt mit
`--emulator` die Geräte `chillfin-tv` und `chillfin-handy` an. Es braucht kein root. Liegt im SDK schon eine ältere
Fassung der Werkzeuge von einem anderen Projekt (so auf dem Haupt-PC), bleibt sie unter
`cmdline-tools/latest`, wie sie ist, und die neue kommt als `cmdline-tools/24.0` daneben. Bei der Installation nimmt Googles
Werkzeug `android` die Lizenzbedingungen des Android SDK an (`$ANDROID_HOME/licenses`).

Googles altes `sdkmanager` ist abgelöst: `sdkmanager --licenses` tut nichts mehr. Pakete installiert
man mit `android sdk install <paket>`. Fehlt die Lizenzdatei, bricht Gradle mit „licences have not
been accepted“ ab.

## Geprüft am 2026-12-06 auf der T3 Box

- **Bau:** Wholphin `v1.1.2` unverändert mit `./gradlew :app:assembleDefaultDebug` gebaut. Erster
  Lauf 6 min 38 s (mit allen Downloads, noch ungedrosselt). Ergebnis: vier APKs (alle
  Architekturen 56 MB, `armeabi-v7a` für den Stick 42 MB, `arm64-v8a` 43 MB, `x86_64` für den
  Emulator 43 MB), ohne die nativen Zusatzbausteine (siehe `wholphin-grundlage.md`).
- **Gedrosselter Bau:** `tools/gradle-gedrosselt.sh clean :app:assembleDefaultDebug` baut alles neu
  in 3 min 22 s (Downloads schon vorhanden): 22 CPU-Minuten, Speicherspitze 6,7 GB, nichts
  ausgelagert, dieselben vier APKs. Die Grenzen waren am laufenden Bau wirksam (nachgesehen in
  dessen systemd-Gruppe). Nicht gemessen: wie stark andere Agents währenddessen gebremst werden.
- **Tests (Ausgangswert):** Wholphin `v1.1.2` unverändert, `:app:testDefaultDebugUnitTest`:
  470 Tests in 59 Klassen, alle grün, 2 min 57 s nach einem fertigen Bau.
- **Bau ohne Git-Tags:** bricht ab, siehe „Bauen“.
- **Emulator:** startet ohne Fenster in rund 20 Sekunden. Der Bau ließ sich installieren und zeigt
  die Serverauswahl.
- **Einrichtungsskript:** frisch in einem leeren Ordner gelaufen (ohne `--emulator`) und mit
  `--emulator` gegen das vorhandene SDK (Gerät neu angelegt).

### Phase 1, geprüft am 2026-12-06 auf der T3 Box

- **Import:** Nach dem Merge von Wholphin `v1.1.2` baut das Repo wie vorher, die Unit-Tests sind
  unverändert grün (470 von 470). Nach dem Umbenennen ebenso.
- **Fassungsnummer ohne Tags:** Ein frischer Klon ohne einen einzigen Tag baut die Release-Fassung
  und kommt auf dieselbe Nummer wie der Arbeitsordner (`1.1.2-0-g61061244`, `versionCode` 1973).
- **Release-Bau** (verkleinert durch R8, signiert mit dem chillfin-Schlüssel): 5 min 45 s.
  Vier APKs. Mit den nativen Zusatzbausteinen: alle Architekturen 127 MB, `armeabi-v7a` 42 MB,
  `arm64-v8a` 47 MB, `x86_64` 54 MB. Ohne sie: 29, 15, 17 und 17 MB.
- **Native Zusatzbausteine:** aus den Quellen gebaut (16 min 18 s), ein zweiter Lauf ergab
  dieselben Dateien. Im Emulator mit dem Film „Apollo 11“ (H.264, Ton DTS-HD)
  verglichen: Ohne die Bausteine wandelt der Server den Ton um (`AudioCodecNotSupported`), mit
  ihnen spielt chillfin direkt ab (`DirectPlay`, im Protokoll „Loaded FfmpegAudioRenderer“). Der
  MPV-Player (Einstellungen → Advanced Settings → Playback Backend) spielt eine Folge ab, `libmpv`
  wird geladen. Der AV1-Decoder ist eingebaut, aber nicht ausprobiert (auch am Stick nicht, siehe
  unten).
- **Aufruf von außen:** `app.chillfin.PLAYBACK` mit `itemId` startet die Wiedergabe (so liefen die
  Tests oben).
- **Rechte:** Das APK verlangt `REQUEST_INSTALL_PACKAGES` nicht mehr (mit `aapt2` nachgesehen).
- **Update:** Die neuere Release-Fassung (1973) ließ sich über die ältere (1972) installieren.
  Die Anmeldung blieb erhalten, die App meldet im Protokoll `1972=>1973`.
- **Emulator, Debug- und Release-Fassung, Testkonto:** Server eintragen, Anmelden per Quick
  Connect, Startseite, Serie mit Folgen, Wiedergabe mit Bedienleiste, Einstellungen. Keine
  Abstürze. Kein Aufruf zu GitHub, auch nicht hinter „Installierte Version“. Die Einstellungen
  zeigen keinen Update-Eintrag. chillfin legt im Startbildschirm keine Kacheln an.
- **Neben Wholphin:** chillfin (`app.chillfin`), die Debug-Fassung (`app.chillfin.debug`) und ein
  Wholphin-Probe-Bau liegen im Emulator nebeneinander. Am Server heißt der Client „chillfin“.
- **Wholphins Einstellungen am Server bleiben unberührt:** mit Henriks Konto im Emulator
  angemeldet und nur gestöbert. Die Einstellungen des Clients „Wholphin“ waren vorher und nachher
  gleich (Prüfsummen verglichen). Der Wiedergabe-Fortschritt der Tests steht nur beim Testkonto.
- **Messskript:** läuft im Emulator durch. Es drückt nicht bei falscher App im Vordergrund, bei
  laufender und bei pausierter Wiedergabe (ExoPlayer und MPV) und bei schlafendem Gerät (das
  Letzte auch am echten Stick geprüft, ohne Tastendruck). Wechselt mitten im Lauf die App, hört
  es beim nächsten Druck auf.
- **Unabhängige Prüfung** des Codes und der Skripte durch ein zweites Modell (Opus). Ein echter
  Fehler: Das Messskript hätte in einen pausierten Player hineingedrückt. Behoben und geprüft. Die
  übrigen Befunde waren Kleinigkeiten und sind eingearbeitet.

Am Fire TV Stick, mit Henriks Freigabe, Release-Fassung `1.1.2-0-gf1a6fa57` (1975):

- **Installation neben Wholphin:** installiert und mit `speed` vorkompiliert. Wholphin blieb
  unverändert (gleiche Fassung, gleiches Installationsdatum) und angemeldet. Im Startbildschirm
  (Projectivy Launcher) steht chillfin als eigene Kachel neben Wholphin.
- **Geräte-ID:** Der Server führt chillfin (ID endet auf `dac945`) und Wholphin (`79a9fd`) als
  zwei Geräte. Erst das Testkonto angemeldet, dann Henriks Konto, beide per Quick Connect.
- **Messung:** chillfin und Wholphin gleich flüssig, Werte unter „Messen“.
- **Wiedergabe, nur unter dem Testkonto:** „Get Rich or Die Tryin'“ (HEVC, Ton TrueHD) spielt
  direkt ab; der Ton kommt als PCM mit 6 Kanälen heraus, also vom Zusatz-Decoder (Android selbst
  kann kein TrueHD). „Apollo 11“ (DTS-HD) spielt direkt ab; der Stick reicht den DTS-Ton dabei
  an den Fernseher durch. Mit dem MPV-Player spielt „Apollo 11“ ebenfalls, im Protokoll
  „Switching player backend to MPV“, Ton als PCM mit 6 Kanälen. „Lone Survivor“ (AV1) spielt
  über den eingebauten Decoder des Sticks. Danach wieder ExoPlayer eingestellt und auf Henriks
  Konto gewechselt.
- **Wholphins Einstellungen am Server:** vorher und nachher gleich (Prüfsummen).

Auf dem Haupt-PC, im vom Abgleich angelegten Klon `~/git/chillfin` (ohne Tags):

- **Release-Bau:** läuft durch, beim ersten Mal mit allen Downloads in 4 min 52 s. Heraus kommt
  `1.1.2-0-g2f7ff61d` (1976), also dieselbe Zählung wie auf der T3 Box. Das APK trägt den
  Fingerabdruck des chillfin-Schlüssels und enthält die nativen Zusatzbausteine (`libmpv`,
  `libffmpegJNI`, `libdav1dJNI`). Der Arbeitsordner bleibt dabei sauber.
- **Nicht ausprobiert:** das dort gebaute APK auf einem Gerät, die Tests, ADB zum Stick.

**Ungeprüft:** der AV1-Decoder aus den Zusatzbausteinen (in den Einstellungen abgeschaltet, der
Stick nimmt seinen eigenen), ob Aufwecken per ADB den Fernseher einschaltet.

## Bauen

```bash
tools/gradle-gedrosselt.sh :app:assembleDefaultDebug      # Debug, alle Architekturen
tools/gradle-gedrosselt.sh :app:assembleDefaultRelease    # Release: verkleinert und signiert
```

Die APKs liegen danach unter `app/build/outputs/apk/default/<debug|release>/`. Die Dateinamen
beginnen weiter mit `Wholphin-` (Wholphins Build-Datei, bewusst nicht angefasst), die App darin ist
chillfin. Für den Stick die Datei mit `armeabi-v7a`, für den Emulator `x86_64`.

**Auf der T3 Box immer über dieses Skript bauen**, nie mit `./gradlew` direkt. Die Box teilen sich
mehrere Agents. Ein ungedrosselter Android-Bau hat sie beim T3-Code-Nachtbau schon einmal
ausgebremst (über 10 GB RAM, 3,4 GB ausgelagert; Homelab-Repo, `services/t3-box/README.md` →
„Android-Nightly-Build“). Das Skript setzt `ANDROID_HOME`, wenn es fehlt, und begrenzt den Bau:

- CPU nur, wenn sonst niemand sie braucht (`CPUWeight=idle`, `nice 19`)
- höchstens 9 GB RAM und 1 GB Swap, darüber bricht der Bau ab, statt die Box mitzureißen
- 4 Gradle-Worker, kein Daemon (nach dem Bau bleibt kein Speicher belegt)
- immer nur ein Bau je Rechner: Ein zweiter Aufruf, auch aus einem anderen Worktree, wartet, bis
  der erste fertig ist (geprüft)

Auf dem Haupt-PC schadet das Skript nicht. Dort geht auch `./gradlew` direkt, dann vorher
`export ANDROID_HOME=~/Android/Sdk`.

Die Fassungsnummer kommt aus der Zahl der Commits und dem Commit selbst, nicht mehr aus Git-Tags
(`wholphin-grundlage.md` → „Fassungsnummer“). Ein Klon ohne Tags baut deshalb (geprüft). Nötig ist
nur die vollständige Historie: Ein flacher Klon (`--depth`) zählt zu wenige Commits.

### Native Zusatzbausteine

```bash
tools/zusatzbausteine-bauen.sh        # baut oder holt die drei AAR-Dateien nach app/libs/
```

Ohne sie baut und läuft chillfin, aber ohne MPV-Player und ohne die zusätzlichen Ton- und
AV1-Decoder (`wholphin-grundlage.md` → „Native Zusatzbausteine“). `app/libs/` steht in der
`.gitignore`. Das Skript baut die Fassung aus `gradle/libs.versions.toml` aus den Quellen, legt
das Ergebnis dauerhaft unter `~/.local/share/chillfin/zusatzbausteine/<fassung>/` ab und kopiert es
nach `app/libs/`. Ist die Ablage schon gefüllt, kopiert es nur. Es läuft gedrosselt und unter
derselben Sperre wie der App-Bau.

Voraussetzungen (auf der T3 Box seit 2026-12-06 vorhanden):

```bash
sudo apt install --no-install-recommends autoconf automake libtool pkg-config ninja-build meson nasm gettext
"$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager" --install 'ndk;29.0.14206865'    # 2,4 GB
```

## Tests

```bash
tools/gradle-gedrosselt.sh :app:testDefaultDebugUnitTest
```

Wholphin bringt 59 Testdateien mit. Sie laufen ohne Gerät und ohne Emulator. Nach jeder Änderung
an übernommenem Code laufen lassen und mit dem Ausgangswert vergleichen (oben unter „Geprüft“).

**Bau und Emulator nicht gleichzeitig.** Die T3 Box hat 15 GB RAM, der Bau braucht davon knapp
7 GB. Lief der Emulator während des Baus an, brach er ab („hanging thread 'QEMU2 main loop'“).
Nach dem Bau startete er sauber.

## Emulator

```bash
export ANDROID_HOME=~/Android/Sdk
"$ANDROID_HOME/emulator/emulator" -avd chillfin-tv -port 5584 -no-window -no-audio \
    -no-boot-anim -no-snapshot -gpu swiftshader_indirect -memory 2048 &
adb -s emulator-5584 wait-for-device
adb -s emulator-5584 shell getprop sys.boot_completed      # 1 = fertig
adb -s emulator-5584 install -r app/build/outputs/apk/default/debug/<…>-x86_64.apk
adb -s emulator-5584 exec-out screencap -p > bild.png
adb -s emulator-5584 emu kill                               # beenden
```

- **Wofür:** Bildschirme, Bedienung mit Pfeiltasten (`adb shell input keyevent …`), Abläufe.
  So muss der Stick nicht belegt werden.
- **Handy:** dasselbe mit `-avd chillfin-handy` und einem anderen Port (z. B. `-port 5586`). In
  T3 Code lassen sich beide Geräte über das Geräte-Panel öffnen und mit dem dort ausgegebenen
  `agent-device` bedienen (Tippen, Text, Bildschirmfotos); Henrik kann dabei zusehen. Drehen kann
  `agent-device` nicht, dafür `adb shell settings put system accelerometer_rotation 0` und
  `… user_rotation 1` (Querformat) bzw. `0` (Hochformat). Der Emulator findet keine Server im
  Netz (kein Multicast), die Adresse von Hand eingeben.
- Einen Titel ohne Klickerei abspielen:
  `adb -s emulator-5584 shell am start -a app.chillfin.PLAYBACK -n app.chillfin/com.github.damontecres.wholphin.MainActivity --es itemId <ID>`
- Die Listen in den Einstellungen laufen im Kreis: „Runter“ am Ende springt an den Anfang. Wer
  blind viele Tasten schickt, landet irgendwo. Lieber in kleinen Schritten mit Bildschirmfoto.
- **Wofür nicht:** Leistung (der Emulator zeichnet per Software) und Wiedergabe-Formate (andere
  Decoder als der Stick). Beides zählt nur auf dem echten Stick.
- Der Emulator hat Android 16, der Stick Android 11. Ein TV-Abbild für `x86_64` gibt es erst ab
  Android 16; die älteren (auch Android 11) sind 32 Bit (`x86`), dafür baut Wholphin keine nativen
  Bibliotheken. Was nur auf dem alten System schiefgeht, zeigt sich erst am Stick.
- Vor dem Start mit `adb devices` nachsehen, ob schon ein Emulator eines anderen Threads läuft.
  Nach der Arbeit beenden.
- Das `adb` aus dem System (34.0.4) und das aus dem SDK (37.0.3) vertragen sich: Beide nutzen
  denselben Server (geprüft).

## Fire TV Stick

Regeln stehen in `AGENTS.md`: Wholphin nicht anfassen, vor Eingaben nach anderen Threads sehen,
Test-Builds nur im Standby des Sticks oder mit Henriks Freigabe.

- Gemessen wird die **Release-Fassung** (`app.chillfin`). Die Debug-Fassung (`app.chillfin.debug`)
  ist ohne Verkleinerung gebaut und nicht mit Wholphin vergleichbar.
- Installieren: `adb -s 192.168.178.240:5555 install -r <…>-armeabi-v7a.apk`
- Danach vollständig vorkompilieren, sonst ist der Vergleich mit Wholphin unfair:
  `adb shell cmd package compile -m speed -f app.chillfin`
- Starten per ADB: `am start -n app.chillfin/com.github.damontecres.wholphin.MainActivity`. Die
  Paket-ID ist neu, der Klassenname bleibt der von Wholphin.
- **Stand am Stick (2026-12-06):** chillfin `1.1.2-0-gf1a6fa57` (1975) ist installiert.
  Angemeldet sind Henriks Konto und das Testkonto, aktiv ist Henriks. Alles, was abspielt, läuft
  unter dem Testkonto: vorher in chillfin wechseln (Seitenleiste ganz oben → Konto wählen), am
  Server nachsehen, welches Konto aktiv ist, danach zurückwechseln.
- Für den Vergleich in chillfin denselben Hintergrundstil einstellen wie in Wholphin
  („Nur Bild“, auf dem Stick so eingestellt). Mit „Bild mit dynamischen Farben“ ruckelt schon Wholphin (99 % langsame Bilder,
  gemessen 2026-11-29).

### Messen

Verfahren aus dem Moonfin-Test (Homelab-Repo `prox-controll`, `services/jellyfin/README.md` →
„Fire TV: Moonfin im Test“): Startseite, 20-mal „Rechts“ in einer langen Reihe, Bildabstände aus
`dumpsys SurfaceFlinger --latency`. Wholphin und chillfin am selben Abend messen.

| | Wholphin 1.1.2 („Nur Bild“), gemessen 2026-12-05 |
|---|---|
| Bildabstand Median / 90 % | 16,7 ms / 16,7 ms (60 Bilder pro Sekunde) |
| Bilder über 25 ms | 2 % |

Vergleich am 2026-12-06 zwischen 11:25 und 11:30 Uhr, mit `tools/firetv-messen.sh`: Henriks
Konto, Startseite, Reihe „Weiterschauen“, Hintergrundstil „Nur Bild“, beide Apps mit `speed`
vorkompiliert. Zweite Runde in umgekehrter Reihenfolge. Je Lauf rund 1250 Bildabstände.

| Lauf | Wholphin 1.1.2 | chillfin `1.1.2-0-gf1a6fa57` |
|---|---|---|
| Runde 1: Median / 90 % | 16,7 ms / 16,7 ms | 16,7 ms / 16,7 ms |
| Runde 1: über 25 ms / über 50 ms | 2 % / 11 Bilder | 2 % / 11 Bilder |
| Runde 2: Median / 90 % | 16,7 ms / 16,7 ms | 16,7 ms / 16,7 ms |
| Runde 2: über 25 ms / über 50 ms | 1 % / 0 Bilder | 1 % / 2 Bilder |

Ergebnis: kein Unterschied. Die Schwankung zwischen den Runden ist größer als die zwischen den
Apps.

```bash
tools/firetv-messen.sh com.github.damontecres.wholphin     # Wholphin auf dem Stick
tools/firetv-messen.sh app.chillfin                        # chillfin auf dem Stick
tools/firetv-messen.sh app.chillfin emulator-5584          # nur zum Testen des Skripts
```

Vorher von Hand die App öffnen und den Fokus an den Anfang einer langen Reihe setzen. Das Skript
startet nichts und navigiert nicht. Es drückt 20-mal „Rechts“, liest die Bildabstände und drückt
gleich oft „Links“. Vor jedem einzelnen Tastendruck prüft es neu und hört sofort auf, wenn

- das Gerät schläft (es weckt den Stick nie auf, sonst ginge womöglich der Fernseher an),
- eine andere App im Vordergrund ist,
- irgendwo etwas abgespielt wird oder in der gemessenen App ein Player offen ist, auch pausiert
  („Rechts“ hieße dort Vorspulen),
- sich einer dieser Zustände nicht sicher lesen lässt.

**Stand:** Im Emulator geprüft (dort sind die Werte selbst nichts wert, der Emulator zeichnet per
Software) und am 2026-12-06 am Stick: Für Wholphin kommen dieselben Werte heraus wie am
2026-12-05. Messen geht nur bei wachem Stick, also mit Henrik abgestimmt.

## Jellyfin im Test

- Server und API-Schlüssel: siehe `AGENTS.md` → „Umgebung“.
- Eine App meldet man ohne Henriks Zutun per Quick Connect an: Code in der App anzeigen lassen,
  mit dem API-Schlüssel bestätigen (`/QuickConnect/Authorize?code=…&userId=…`).
- **Wiedergabe-Tests verändern den Gesehen-Stand des angemeldeten Kontos.** Dafür gibt es seit
  2026-12-06 das Testkonto `chillfin-test` (versteckt, kein Admin, sieht alle Bibliotheken, darf
  nichts löschen). Name, ID und Passwort stehen in `~/.config/jellyfin-agent/chillfin-test` auf der
  T3 Box. Anmelden per Quick Connect mit der ID des Testkontos oder mit Name und Passwort. Auf der
  Anmeldeseite erscheint es nicht, den Namen muss man eintippen.
- Henriks Konto nur dort, wo es auf seine Daten ankommt (`plan.md`, „Konten und Geräte-ID“), und
  dann ohne Wiedergabe. Falls doch einmal etwas abgespielt wurde: „zuletzt gespielt“ verschwindet
  nur über „als ungesehen markieren“ (`DELETE /UserPlayedItems/{id}`).
- Wiedergabe-Tests bei ausgeschaltetem Fernseher sind nicht aussagekräftig (kein HDMI-Empfänger,
  der Ton fällt auf Umwandlung zurück). Einzelheiten im Homelab-Repo.

## Signieren

Android aktualisiert eine App nur, wenn die neue Fassung mit demselben Schlüssel signiert ist.
Sonst muss man sie deinstallieren und neu anmelden.

- Debug-Fassungen signiert Gradle mit dem Debug-Schlüssel des Rechners (`~/.android/debug.keystore`).
  T3 Box und Haupt-PC haben verschiedene. Eine Debug-Fassung vom einen Rechner lässt sich nicht über
  die vom anderen installieren.
- Release-Fassungen signiert seit 2026-12-06 ein eigener Schlüssel. Er liegt außerhalb des Repos
  auf der T3 Box: `~/.config/chillfin/chillfin-release.jks` (Rechte 600, Alias `chillfin`,
  RSA 4096, gültig bis 2056). Fingerabdruck des Zertifikats (SHA-256), zum Vergleichen mit
  `apksigner verify --print-certs <apk>`:
  `50:03:4D:AA:3F:BB:E2:0A:55:2E:16:1D:AB:44:84:1E:1C:5D:6C:8D:56:D1:6E:EA:B4:BA:9E:D4:AD:D2:67:E2`
- Eine zweite Kopie beider Dateien liegt seit dem 2026-12-06 auf dem Haupt-PC am selben Ort
  (`~/.config/chillfin/`, Rechte 600). Geprüft: gleiche Prüfsummen, der Schlüssel lässt sich dort
  mit dem Passwort öffnen und zeigt denselben Fingerabdruck. Keystores stehen in der `.gitignore`.
- Das Passwort des Schlüssels liegt in `keystore.properties` daneben (auch Rechte 600) und wird
  von der Build-Datei gelesen. Es steht nie im Repo, in der Doku oder im Chat. Fehlt die Datei,
  bleibt die Release-Fassung nach der Build-Datei unsigniert und lässt sich dann nicht
  installieren (so gelesen, nicht ausprobiert).
- Geht der Schlüssel verloren, lässt sich chillfin nicht mehr aktualisieren: einmal deinstallieren,
  neu installieren, neu anmelden. Für die private Nutzung ist das lästig, mehr nicht. Die beiden
  Kopien (T3 Box, Haupt-PC) genügen dafür. Vor einer Veröffentlichung braucht der Schlüssel eine
  richtige Sicherung.
- Wholphins Build-Datei signiert Release-Fassungen nur in dessen eigener CI (Umgebungsvariablen
  `CI` und `KEY_ALIAS`). Für chillfin gibt es dazu die Signierkonfiguration `chillfin` in
  `app/build.gradle.kts`, die den Schlüssel von außerhalb des Repos liest.
