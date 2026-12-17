# Rules for agents in this folder

ChiliFin is Henrik's own Jellyfin client (Fire TV, Android phone, later PC). Chat with Henrik in
German. Everything in the repo (docs, comments in new code, commit messages, UI default strings)
is written in English; the phone UI has German translations in values-de. Goal and status:
`README.md`. What comes next: `docs/plan.md`. Why something was decided this way:
`docs/decisions.md`. Add new decisions there with date and reason, Henrik's wishes in
`docs/wishes.md`.

## Technology

- The base is Wholphin `v1.1.2`, taken over as a whole with its history (`docs/wholphin-base.md`).
  New Wholphin versions are merged in with `git merge`. Therefore: the folder `app/` and the
  Kotlin package `com.github.damontecres.wholphin` stay; do not move, rename or reformat Wholphin
  files without need; own code goes into own files. Externally the app is called `app.chilifin`.
- Review Wholphin as separate weekly maintenance during active development and before
  a ChiliFin release. If overdue during unrelated work, flag it briefly and continue.
  Follow `docs/wholphin-review.md` and run `python3 tools/check-wholphin.py`.
  Independent, tested fixes may be backported before a release. Record the source commit
  and preserve the full merge for released versions.
- Kotlin Multiplatform with Compose. Android UI for TV with `androidx.tv`
  (Compose for TV), phone with regular Compose, PC with Compose Desktop. Keep rules shared across TV, phone, PC
  and browser in `player-core/`. Change them once and test the behavior on JVM and JS.
  Keep input delivery, rendering and device capabilities in the adapters. See
  `docs/player.md` and update `docs/client-parity.md` when support changes.
  The PC uses the `shared/` module through the separate Gradle build in `desktop/`.
  Android compiles selected SDK adapters from `shared/` directly. The browser builds
  its Kotlin/JS bindings via the npm scripts. Never edit `browser/src/generated/`.
- Jellyfin access through the official Kotlin SDK `org.jellyfin.sdk` (runs on Android and
  JVM, not in the browser). No own HTTP calls where the SDK offers something.
- Player: Android Media3 (ExoPlayer), PC mpv.
- Code from Wholphin (GPL-2.0) may be taken over. Copyright and origin notices in the files
  stay; say in the commit what comes from where. Do not take over code from GPL-3.0 projects
  (e.g. Moonfin), only ideas.

## Performance

The benchmark is Wholphin on the Fire TV Stick: 60 frames per second when scrolling through a
row. Verify normal TV layout, labels, focus and navigation in the TV emulator.
Use the real stick when a change can affect scrolling or performance, playback,
decoders or device-specific behavior, and for TV release acceptance. This
includes visual changes that add work while scrolling, such as thumbnail
loading or dynamic background colors. Measure performance on the stick when relevant. The measuring method (SurfaceFlinger latency
per key press) and the reference values of Wholphin and
Moonfin are in the homelab repo `prox-controll` under
`services/jellyfin/README.md` → „Fire TV: Moonfin im Test“, the short version in
`docs/development.md`.

If a required hardware check is blocked, finish independent checks and report what
remains unverified. Emulator frame rates cannot establish stick performance.

## Environment

| What | Where |
|---|---|
| Jellyfin server | CT 108, `http://192.168.178.108:8096`, version 12.4.0 (as of 2026-12-06) |
| API docs of the server | `http://192.168.178.108:8096/api-docs/openapi.json` |
| Test device TV | Fire TV Stick bedroom (AFTKRT, Android 11, armeabi-v7a only, 1.7 GB RAM), ADB `192.168.178.240:5555` |
| Test device phone | Samsung Galaxy S25 Ultra |
| Android SDK | `~/Android/Sdk`, set up with `tools/android-sdk-einrichten.sh` (T3 Box: done 2026-12-06) |
| Building | on the T3 Box always throttled with `tools/gradle-gedrosselt.sh <Gradle task>`; several agents share the box |
| Native extensions | `tools/zusatzbausteine-bauen.sh` puts them into `app/libs/` (not in the repo). Without them the MPV player and the extra decoders are missing |
| Measuring on the stick | `tools/firetv-messen.sh <package>`; only presses keys when the stick is awake, the right app is in the foreground and nothing is playing |
| TV emulator | device `chillfin-tv` on the T3 Box, without a window; do not start it at the same time as a build |
| Credentials for tests | API key in `~/.config/jellyfin-agent/credentials` on the T3 Box; never print, never commit |
| Feedback from the app | Henrik's feedback and crash reports land in `~/chilifin-feedback/` on the T3 Box (`docs/development.md` → "Feedback and crash reports"); triage new entries during weekly maintenance or on request |
| Test account | `chillfin-test` in Jellyfin (hidden, no admin, since 2026-12-06). Credentials in `~/.config/jellyfin-agent/chillfin-test` on the T3 Box. Everything that plays runs under this account, not under Henrik's |

- On the Fire TV, Wholphin is the main app and is updated automatically. Do not uninstall it
  and do not touch it. ChiliFin gets its own package ID and runs next to it.
- ChiliFin (`app.chilifin`) has been installed on the stick since 2026-12-06; the old build
  `app.chillfin` is uninstalled. Henrik's account and the test account are signed in, Henrik's
  stays active. For playback tests switch to the test account in the app and switch back
  afterwards.
- Before sending input via ADB, check whether another thread is currently working on the Fire TV.
- Install test builds on the stick only when Henrik is not watching
  (`dumpsys power` → `mWakefulness` not `Awake`, as in the Wholphin updater) or he has approved it.

## Rules and what enforces them

| Rule | Enforced by |
|---|---|
| A cancelled coroutine stays cancelled: `runCatchingCancellable`, or `catch (e: CancellationException) { throw e }` before a broad catch, or `// not a coroutine: <reason>` on the catch line (PC app, `shared/`, ChiliFin's own files in `app/`) | `desktop/src/test/kotlin/app/chilifin/desktop/CancellationRuleTest.kt` (`gradle test` in `desktop/`) |
| Docs embed images as `![Description](path relative to the .md file)`, no HTML (T3 Code's preview does not render it) | `desktop/src/test/kotlin/app/chilifin/desktop/DocsMarkdownTest.kt` (`gradle test` in `desktop/`) |

## Images in the docs

- Show images where they are discussed (logo, designs, screenshots), not only as a link.
- Several portrait screenshots side by side: combine them into one image file
  (as `docs/images/phone-overview.jpg`).

## Git

- Remote `origin` = `git@github.com:henrik092/chilifin.git` (public since 2026-12-06), main branch `main`.
- Commit email in the repo: `69328163+henrik092@users.noreply.github.com` (set it in every new
  clone before the first commit, otherwise GitHub rejects the push).
- All changes to `main` go through a PR with the GitHub Actions check
  `All affected checks` on the current base, including changes by admins.
  Keep both main folders clean. Work in a T3 worktree and push only your PR branch.
  The five-minute `repo-sync` timer picks up merged changes on the T3 Box and main PC.
  Its generic auto-commit and push path cannot publish changes to protected `main`.
  If local work appears there, preserve it and move it to a branch for review.
  See prox-controll `docs/workflows.md` → „Abgleich weiterer Repos (repo-sync)“.
- Push branches, open pull requests and publish only with Henrik's approval.
- Do not commit secrets, keystores (`*.jks`, `*.keystore`), `local.properties` or `.env`.

## Machines

| Machine | Path | Status |
|---|---|---|
| T3 Box | `~/git/chillfin` | created 2026-12-06, T3 project "chillfin" |
| Main PC `rik-MS-7C35` | `~/git/chillfin` | set up 2026-12-06 (sync, build tools, signing key), T3 project "chillfin" |

By hand (if the automation does not kick in), on the respective machine:

```bash
"$HOME/Schreibtisch/prox controll/tools/repo-sync-install.sh" ChiliFin \
    git@github.com:henrik092/chilifin.git git/chillfin main \
    69328163+henrik092@users.noreply.github.com
```

This clones, sets the commit email and turns on the sync. Then add the folder as a project in
T3 Code. The sync runs via GitHub, not via Nextcloud.
