# Entwicklung: bauen, testen, messen

## Rechner

| | T3 Box | Haupt-PC `rik-MS-7C35` |
|---|---|---|
| Java | OpenJDK 21 | offen |
| Android SDK | `~/Android/Sdk`, eingerichtet 2026-12-06 | offen, sobald der PC an ist: `tools/android-sdk-einrichten.sh` |
| TV-Emulator | Gerät `chillfin-tv` (Android TV, Android 16, x86_64, 1920×1080) | nach Bedarf |
| ADB zum Fire TV | `adb` aus dem System, Stick `192.168.178.240:5555` | offen |

Auf der T3 Box liegt ein zweites Android SDK unter `~/t3-android/sdk`. Es gehört zum Nachtbau der
T3-Code-App und wird mit ihm irgendwann gelöscht (Homelab-Repo `prox-controll`,
`services/t3-box/README.md` → „Android-Nightly-Build“). chillfin benutzt es nicht mit, sondern hat
sein eigenes.

## Einrichten

```bash
tools/android-sdk-einrichten.sh              # Bauwerkzeuge, rund 0,5 GB
tools/android-sdk-einrichten.sh --emulator   # zusätzlich Emulator und TV-Abbild, zusammen rund 9,5 GB
```

Das Skript lädt Googles Kommandozeilenwerkzeuge (Prüfsumme wird verglichen), installiert die
Plattform und die Build-Tools, die der übernommene Wholphin-Stand braucht, und legt mit
`--emulator` das Gerät `chillfin-tv` an. Es braucht kein root. Bei der Installation nimmt Googles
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

**Ungeprüft:** Release-Bau (mit Verkleinerung durch R8), Anmeldung und Wiedergabe im Emulator,
Installation auf dem Stick, alles auf dem Haupt-PC.

## Bauen

```bash
tools/gradle-gedrosselt.sh :app:assembleDefaultDebug      # Debug, alle Architekturen
```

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

Die Fassungsnummer bildet Wholphins Build-Skript aus den Git-Tags (`git describe`, Anzahl der Tags
`v*` und `p*`). Tags überträgt `repo-sync` nicht. Deshalb stellt Phase 1 die Nummer auf die Zahl
der Commits um (`wholphin-grundlage.md` → „Fassungsnummer“). Bis dahin gilt: **Ohne den Tag
`v1.1.2` im Klon bricht jeder Gradle-Aufruf ab** („Process 'command 'git'' finished with non-zero
exit value 128“, geprüft). Den Tag holt man mit
`git fetch --no-tags wholphin refs/tags/v1.1.2:refs/tags/v1.1.2`.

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
- Für den Vergleich in chillfin denselben Hintergrundstil einstellen wie in Wholphin
  („Nur Bild“). Mit „Bild mit dynamischen Farben“ ruckelt schon Wholphin (99 % langsame Bilder,
  gemessen 2026-11-29).

### Messen

Verfahren aus dem Moonfin-Test (Homelab-Repo `prox-controll`, `services/jellyfin/README.md` →
„Fire TV: Moonfin im Test“): Startseite, 20-mal „Rechts“ in einer langen Reihe, Bildabstände aus
`dumpsys SurfaceFlinger --latency`. Wholphin und chillfin am selben Abend messen.

| | Wholphin 1.1.2 („Nur Bild“), gemessen 2026-12-05 |
|---|---|
| Bildabstand Median / 90 % | 16,7 ms / 16,7 ms (60 Bilder pro Sekunde) |
| Bilder über 25 ms | 2 % |

**Offen:** Ein Messskript gibt es noch nicht, das Verfahren ist bisher nur beschrieben. Es entsteht
in Phase 1 als `tools/firetv-messen.sh`.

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
- Für Fassungen, die Henrik wirklich nutzt, kommt in Phase 1 ein eigener Schlüssel. Er liegt
  außerhalb des Repos (`~/.config/chillfin/`, Rechte 600) und wird auf den Haupt-PC kopiert.
  Keystores stehen in der `.gitignore`.
- Das Passwort des Schlüssels liegt in einer eigenen Datei daneben (auch Rechte 600) und wird von
  der Build-Datei gelesen. Es steht nie im Repo, in der Doku oder im Chat.
- Geht der Schlüssel verloren, lässt sich chillfin nicht mehr aktualisieren: einmal deinstallieren,
  neu installieren, neu anmelden. Für die private Nutzung ist das lästig, mehr nicht. Die beiden
  Kopien (T3 Box, Haupt-PC) genügen dafür. Vor einer Veröffentlichung braucht der Schlüssel eine
  richtige Sicherung.
- Wholphins Build-Datei signiert Release-Fassungen nur in dessen eigener CI (Umgebungsvariablen
  `CI` und `KEY_ALIAS`). Für chillfin kommt eine eigene Signierkonfiguration dazu, die den
  Schlüssel von außerhalb des Repos liest.
