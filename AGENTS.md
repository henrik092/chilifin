# Regeln für Agents in diesem Ordner

chillfin ist Henriks eigener Jellyfin-Client (Fire TV, Android-Handy, später PC). Sprache ist
Deutsch, in Dateien wie im Chat. Ziel und Stand: `README.md`. Was als Nächstes dran ist:
`docs/plan.md`. Warum etwas so entschieden ist: `docs/entscheidungen.md`. Neue Entscheidungen
dort mit Datum und Grund nachtragen, Henriks Wünsche in `docs/wuensche.md`.

## Technik

- Grundlage ist Wholphin `v1.1.2`, als Ganzes mit Historie übernommen (`docs/wholphin-grundlage.md`).
  Neue Wholphin-Fassungen werden mit `git merge` eingespielt. Deshalb: Ordner `app/` und
  Kotlin-Paket `com.github.damontecres.wholphin` bleiben, Wholphin-Dateien nicht ohne Not
  verschieben, umbenennen oder umformatieren; eigener Code in eigene Dateien. Nach außen heißt die
  App `app.chillfin`.
- Kotlin Multiplatform mit Compose. Android-Oberfläche für TV mit `androidx.tv`
  (Compose for TV), Handy mit normalem Compose, PC mit Compose Desktop. Der gemeinsame Teil für
  den PC entsteht erst in Phase 3.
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
`services/jellyfin/README.md` → „Fire TV: Moonfin im Test“, die Kurzfassung in
`docs/entwicklung.md`.

Bedienung und Abläufe zuerst im Emulator prüfen (`docs/entwicklung.md`), damit der Stick nur zum
Messen und für die Wiedergabe gebraucht wird.

## Umgebung

| Was | Wo |
|---|---|
| Jellyfin-Server | CT 108, `http://192.168.178.108:8096`, Version 12.4.0 (Stand 2026-12-06) |
| API-Doku des Servers | `http://192.168.178.108:8096/api-docs/openapi.json` |
| Testgerät TV | Fire TV Stick Schlafzimmer (AFTKRT, Android 11, nur armeabi-v7a, 1,7 GB RAM), ADB `192.168.178.240:5555` |
| Testgerät Handy | Samsung Galaxy S25 Ultra |
| Android SDK | `~/Android/Sdk`, einrichten mit `tools/android-sdk-einrichten.sh` (T3 Box: erledigt 2026-12-06) |
| Bauen | auf der T3 Box immer gedrosselt mit `tools/gradle-gedrosselt.sh <Gradle-Aufgabe>`; die Box teilen sich mehrere Agents |
| Native Zusatzbausteine | `tools/zusatzbausteine-bauen.sh` legt sie nach `app/libs/` (nicht im Repo). Ohne sie fehlen MPV-Player und Zusatz-Decoder |
| Messen am Stick | `tools/firetv-messen.sh <paket>`; drückt nur bei wachem Stick, richtiger App im Vordergrund und ohne laufende Wiedergabe |
| TV-Emulator | Gerät `chillfin-tv` auf der T3 Box, ohne Fenster; nicht gleichzeitig mit einem Bau starten |
| Zugangsdaten für Tests | API-Schlüssel in `~/.config/jellyfin-agent/credentials` auf der T3 Box; nie ausgeben, nie committen |
| Testkonto | `chillfin-test` in Jellyfin (versteckt, kein Admin, seit 2026-12-06). Zugang in `~/.config/jellyfin-agent/chillfin-test` auf der T3 Box. Alles, was abspielt, läuft unter diesem Konto, nicht unter Henriks |

- Auf dem Fire TV ist Wholphin die Haupt-App und wird automatisch aktualisiert. Nicht
  deinstallieren und nicht anfassen. chillfin bekommt eine eigene Paket-ID und läuft daneben.
- chillfin ist seit 2026-12-06 auf dem Stick installiert. Angemeldet sind Henriks Konto und das
  Testkonto, aktiv bleibt Henriks. Für Wiedergabetests in der App auf das Testkonto wechseln und
  danach zurück.
- Vor Eingaben per ADB prüfen, ob gerade ein anderer Thread am Fire TV arbeitet.
- Test-Builds auf dem Stick nur installieren, wenn Henrik nicht gerade schaut
  (`dumpsys power` → `mWakefulness` nicht `Awake`, wie im Wholphin-Updater) oder er es freigegeben hat.

## Git

- Remote `origin` = `git@github.com:henrik092/chillfin.git` (privat), Hauptzweig `main`.
- Commit-Mail im Repo: `69328163+henrik092@users.noreply.github.com` (in jedem neuen Klon vor
  dem ersten Commit setzen, sonst lehnt GitHub den Push ab).
- **Automatischer Abgleich (seit 2026-12-06, Henriks Auftrag):** `repo-sync` gleicht den
  Hauptordner auf T3 Box und Haupt-PC alle 5 Minuten mit GitHub ab: Auto-Commit
  „auto: <host> <zeit>“, rebase, push. Eigene Commits mit sinnvoller Nachricht sind erwünscht;
  der Rest wird automatisch committet. Im Hauptordner bleibt `main` ausgecheckt, Branch-Arbeit
  gehört in einen T3-Worktree. Bei Konflikt oder Secret-Verdacht stoppt der Abgleich mit
  ntfy-Meldung. Betrieb: prox-controll `docs/workflows.md` → „Abgleich weiterer Repos (repo-sync)“.
- Branches pushen, Pull Requests und Veröffentlichungen nur mit Henriks Freigabe.
- Keine Secrets, Keystores (`*.jks`, `*.keystore`), `local.properties` oder `.env` committen.

## Rechner

| Rechner | Pfad | Stand |
|---|---|---|
| T3 Box | `~/git/chillfin` | angelegt 2026-12-06, T3-Projekt „chillfin“ |
| Haupt-PC `rik-MS-7C35` | `~/git/chillfin` | eingerichtet 2026-12-06 (Abgleich, Bauwerkzeuge, Signierschlüssel), T3-Projekt „chillfin“ |

Von Hand (falls die Automatik nicht greift), auf dem jeweiligen Rechner:

```bash
"$HOME/Schreibtisch/prox controll/tools/repo-sync-install.sh" chillfin \
    git@github.com:henrik092/chillfin.git git/chillfin main \
    69328163+henrik092@users.noreply.github.com
```

Das klont, setzt die Commit-Mail und schaltet den Abgleich ein. Danach den Ordner in T3 Code als
Projekt hinzufügen. Abgleich läuft über GitHub, nicht über Nextcloud.
