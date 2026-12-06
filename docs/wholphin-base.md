# Wholphin as the base

What we take over, how it is structured and what has to change about it for chillfin.
Analysis of 2026-12-06 based on the source code, not on the description.

| | |
|---|---|
| Source | <https://github.com/damontecres/Wholphin>, GPL-2.0 |
| Version | Tag `v1.1.2`, commit `c530f5c5f6092880fb21ab29b4f300a74aa66b3b` (2026-11-20) |
| Why this version | Exactly this version runs on Henrik's stick and has been measured there (60 frames per second). The development state `main` is 26 commits ahead and unreleased |
| Size | 413 Kotlin files, about 93,000 lines, 59 test files, 41 languages (German included) |
| Structure | **one** Android module `app`, plus a placeholder `wholphin-mpv-stub` |

## Code structure

Package `com.github.damontecres.wholphin`, version `v1.1.2`:

| Package | Files | Lines | Content |
|---|---|---|---|
| `ui` | 278 | 69,900 | UI and ViewModels. 154 files use `androidx.tv` |
| `services` | 48 | 11,200 | Access to Jellyfin and Seerr, playback logic, background work |
| `data` | 42 | 4,500 | Database (Room), models, filters |
| `util` | 31 | 4,100 | Helpers, device profile (which formats the device plays) |
| `preferences` | 9 | 2,400 | Settings (DataStore with Protobuf) |

Technology: Kotlin 2.4.21, Android Gradle Plugin 9.5.0, Gradle 9.8.2, `compileSdk` 37, `minSdk` 23.
Compose with `androidx.tv` (tv-material 1.1.0-alpha01), Media3 1.11.1, Jellyfin SDK 1.7.1, Hilt,
Room, DataStore, Navigation 3, Coil 3, OkHttp, WorkManager.

## What can be shared (for phone and PC)

- **Logic (`services`, `data`, `util`, `preferences`, about 22,000 lines):** closely tied to
  Android and not cleanly separated from the UI. 47 of 48 files in `services` depend on Hilt,
  31 on Android classes (mostly `Context`). 56 files of the logic import classes from `ui`,
  13 use Compose or TV classes. Four services require an `AppCompatActivity`
  (`ServerEventListener`, `UserSwitchListener`, `TvProviderSchedulerService`, `DatePlayedService`).
  For the phone that is not an obstacle (also Android), for the PC it is.
- **ViewModels:** 35 of 53 import classes of the TV or Compose UI. Not all of them can be used
  unchanged for a second UI.
- **Remote control, receiving side:** only partly there. `ServerEventListener` registers the app
  with the server as controllable (`supportsMediaControl = true`), but only lists
  `DISPLAY_MESSAGE` and `SEND_STRING` as commands and displays messages. Pause, stop and seek
  (`PlaystateMessage`) are only handled by the running player (`PlaybackViewModel`,
  `MusicService`). The app cannot **start** playback from outside (`PlayMessage`). The connection
  to the server only exists while the app is open.
- **Remote control, sending side** ("Play on …"): missing entirely.
- **Download for offline:** nothing there.
- **Server address:** exactly one address per server (`JellyfinServer.url`), one bitrate limit
  for all networks.

## What the app does externally

| What | Target | For chillfin |
|---|---|---|
| Update check (`UpdateChecker`) | `api.github.com/repos/damontecres/Wholphin/releases` | **turn off**, otherwise chillfin offers Wholphin updates. Switch `UPDATING_ENABLED` per build variant; in the variant `default` it is on |
| Release notes in the settings dialog (`fetchReleaseNotes`) | the same address, **independent** of the switch | turn off or switch to own notes |
| Settings on the server (`DisplayPreferencesService`) | Jellyfin server, stored under the fixed client name "Wholphin" | **set an own name**, otherwise chillfin reads and writes Wholphin's home page settings and "removed from Next Up" |
| Crash reports (ACRA) | asks first and sends to the **own** Jellyfin server (`clientLogApi`), not to third parties | can stay |
| Seerr integration | Seerr server entered by the user, images from `image.tmdb.org` | can stay, switch `DISCOVER_ENABLED` |

## What changes for chillfin (Phase 1)

In the code:

| Place | Today | chillfin |
|---|---|---|
| Package ID (`applicationId`) | `com.github.damontecres.wholphin` | `app.chillfin`, debug version `app.chillfin.debug` |
| App name (`app_name` in `src/main` **and** `src/debug`) | "Wholphin", "Wholphin (Debug)" | "chillfin", "chillfin (Debug)". The app also derives the client name towards Jellyfin from it (`AppModule.clientInfo`) |
| `DisplayPreferencesService.DEFAULT_CLIENT` | "Wholphin", "Wholphin (Debug)" | "chillfin", "chillfin (Debug)" |
| Icon and TV banner | Wholphin | own, provisionally plain: new files `ic_chillfin*` under `res/mipmap-*`, the manifest points to them. Wholphin's image files stay unchanged |
| URL scheme in the manifest | `wholphin://` | `chillfin://`, so both apps side by side do not fight over the same links |
| Action `…wholphin.PLAYBACK` | hard-coded in the manifest and in `IntentService` | to the new package ID |
| Build variant | `default` with update check on | keep `default` (does not require a TV, needed for the phone), `UPDATING_ENABLED` off |
| Release notes | loads Wholphin's notes from GitHub | off: the dialog behind "Installed version" only opens when the update check is on |
| "Continue watching" tiles in the launcher (`TvProviderWorker`) | always on, no switch | off, via a build switch like `UPDATING_ENABLED`. Otherwise Wholphin, the official app and chillfin write into the same row. A visible setting for it would mean changing Wholphin's settings files and is listed as a candidate in `wishes.md` |
| Version number | `versionCode` = number of Git tags `v*`/`p*`, `versionName` from `git describe` | from the number of commits, without tags (see below) |
| Signing | only intended for Wholphin's CI | own signing configuration `chillfin` for release builds. It applies when `~/.config/chillfin/keystore.properties` exists |
| Permission `REQUEST_INSTALL_PACKAGES` | present in the variant `default` (for Wholphin's self-update) | removed, via the own file `app/src/default/AndroidManifest.xml`, as Wholphin does in `firetv` and `appstore` |

During the import itself:

| What comes along | Handling |
|---|---|
| `.github/workflows/` (three workflows: on every push to `main`, on every PR, on every tag `v*`) | **remove.** GitHub Actions is on in the repo `henrik092/chillfin` (checked 2026-12-06), and `repo-sync` pushes to `main` every 5 minutes |
| `renovate.json` | remove |
| `.gitignore` with the lines `docs/`, `app/libs/`, `local_scripts/` | merge, do **not** take over `docs/`. Otherwise new doc files would be silently ignored |
| 63 tags `v*`/`p*`, 25 tags `develop*` | only fetch the one tag being merged; push none of them |

**Deliberately stays "Wholphin"**, because it does not get in the way and every change makes
merging updates harder: the Kotlin package, the project name in Gradle, the name of the APK file,
the text of the crash dialog, some texts in the translations (`app_name_long`, `display_preset_*`,
`updated_toast`), the name of the database in the private app storage.

**Version number.** Wholphin derives it from Git tags (`app/build.gradle.kts`): `versionCode` is
the number of tags `v*` and `p*`, `versionName` comes from `git describe`. `repo-sync` does not
transfer tags. That has two consequences as long as step 1.5 is not done:

- A clone **without** tags does not build at all. Gradle already aborts during configuration,
  because `git describe` fails (checked 2026-12-06 in a clone without tags). That would hit the
  main PC. With step 1.5 this is solved: the clone on the main PC has no tags and builds (checked
  2026-12-06).
- With only the one fetched tag `v1.1.2`, `versionCode` is 1. Wholphin's own version has 63.
  That does not matter, because chillfin has a different package ID.

Implemented on 2026-12-06 in `app/build.gradle.kts` (step 1.5):

- `versionCode` = number of commits (`git rev-list --count HEAD`). The same on all machines and
  always increasing on `main`. Android thus lets every newer version be installed over an older
  one (checked). Two limits: a build from a branch with more commits has a higher number than a
  later build from `main`. Android then rejects it (`VERSION_DOWNGRADE`); nothing breaks
  silently. And a shallow clone (`--depth`) counts too few commits.
- `versionName` = `<Wholphin version>-0-g<commit>`, e.g. `1.1.2-0-gc53e4911`. The Wholphin version
  is in the build file as `wholphinBase` and is raised with every merged update.
- The middle number stays **0**. Reason: `AppUpgradeHandler` uses this number to decide which
  adjustments run after an update (thresholds like `1.0.2-8-g0`). With 0, chillfin behaves exactly
  like the Wholphin version it is based on. A large number would skip adjustments that Wholphin
  added after the tag.
- The pattern must stay: `Version.fromString` requires `N.N.N` or `N.N.N-n-ghash`.

Correction to the first plan: it gave `1.1.2-1975-gabc1234` as an example, i.e. the number of
commits in the middle. That would have skipped adjustments when merging Wholphin 1.2.0.

**Device ID.** It comes from the Jellyfin SDK (`androidDevice`, reads `android_id`). Since
version 8, Android assigns this ID per signing key, not per app. chillfin has its own key and
therefore gets a different ID than Wholphin (checked on the stick on 2026-12-06: different,
Wholphin stayed signed in). In the Jellyfin dashboard chillfin appears as its own device. Two
apps with the same key share the ID, for example two debug builds from the same machine.

The ADB launch call changes to `app.chillfin/com.github.damontecres.wholphin.MainActivity`.

## What deliberately stays the same

So that new Wholphin versions can be merged in with `git merge`:

- the folder `app/` and all file names,
- the Kotlin package `com.github.damontecres.wholphin` (`namespace`). The external package ID is
  independent of it,
- the formatting (ktlint as in Wholphin).

Own code goes into own files and packages. Changes to Wholphin files stay as small as possible.
Every moved or reformatted file makes the next merge more expensive.

## Merging Wholphin updates

Wholphin 1.2.0 is announced for December 2026 and switches to the SDK for Jellyfin 12
([discussion #1640](https://github.com/damontecres/Wholphin/discussions/1640)). Henrik's server
runs 12.4.0. We want this update.

```bash
# fetch only this one tag, not the 25 pre-release tags "develop*"
git fetch --no-tags wholphin refs/tags/v1.2.0:refs/tags/v1.2.0
git merge v1.2.0          # resolve conflicts, keep own changes
```

Then raise the Wholphin version in the version number (`wholphinBase`), build, start in the
emulator, measure on the stick (see `development.md`). Each time, also check:

- **New thresholds in `AppUpgradeHandler`.** If there is a threshold with exactly the new version
  and a zero in the middle (pattern `X.Y.Z-0-g0`, Wholphin uses it), this adjustment would run
  again on every chillfin update. Then raise the middle number in `versionName` for this version.
- **New version of the native extensions** (`gradle/libs.versions.toml`): enter the commit of the
  new tag in `tools/zusatzbausteine-bauen.sh` and rebuild.
- **New external calls and new places that bypass the switch `UPDATING_ENABLED`.**

- **Always as a real merge, always in the worktree, directly to GitHub.** The import and every
  update must arrive on `main` as a merge commit. A squash or rebase cuts the shared history with
  Wholphin, after that `git merge` no longer works. `repo-sync` is not suitable for this: it
  rebuilds merges during sync (`rebase --rebase-merges`), and conflicts resolved by hand get lost
  in the process (checked with an experiment). The procedure is in `plan.md` below the table of
  Phase 1.
- Expected conflicts: `README.md` and `.gitignore` (we replaced both), plus every Wholphin file we
  changed. Remove workflows that came along again.
- **Unchecked:** how much effort such a merge really is. Only the first run will show.

## Native extensions

Wholphin includes three components with native code that are not in the Wholphin repo
([wholphin-extensions](https://github.com/damontecres/wholphin-extensions), GPL-2.0):

| Component | Purpose |
|---|---|
| Media3 decoder ffmpeg | Audio formats the device cannot handle itself |
| Media3 decoder AV1 | AV1 without hardware support |
| `libmpv` | second player (MPV) |

Without them the app builds and starts (checked, see `development.md`). But the MPV player then
throws an error, and whatever the device does not play itself has to be transcoded by the server.

**Status 2026-12-06: built from source.** `tools/zusatzbausteine-bauen.sh` fetches the tag of the
version Wholphin expects (`gradle/libs.versions.toml`, for `v1.1.2` that is `0.2.4`), checks it
against a commit entered in the script, builds everything and puts three AAR files into
`app/libs/`. The chillfin build picks them up from there by itself (`app/build.gradle.kts`,
"Using local …").

| File | Size | Content |
|---|---|---|
| `lib-decoder-ffmpeg-release.aar` | 2.5 MB | Audio decoder: DTS, AC-3, E-AC-3, TrueHD, MLP, FLAC, ALAC, MP3, µ-law, A-law |
| `lib-decoder-av1-release.aar` | 2.3 MB | AV1 (dav1d) |
| `wholphin-mpv-release.aar` | 40 MB | `libmpv` with its own ffmpeg, each for `armeabi-v7a`, `arm64-v8a`, `x86_64` |

- A full run takes about 16 minutes throttled on the T3 Box. Requirements and invocation:
  `development.md` → "Native extensions".
- The files are **not in the repo** (`app/libs/` is in the `.gitignore`, the folder is not
  synced). They are stored permanently on the T3 Box under
  `~/.local/share/chillfin/zusatzbausteine/<fassung>/`, with checksums. Every further machine
  that is to build either builds them itself or gets this folder copied.
- The sources for them (ffmpeg, dav1d, mpv, libass and others, about 4.5 GB with intermediate
  files) are under `~/.cache/chillfin/` and may be deleted.
- The second way, prebuilt packages from GitHub Packages, is therefore not needed. It would need
  a classic GitHub token with the permission `read:packages`.

## Licenses

| Project | License | Take over code |
|---|---|---|
| Wholphin, wholphin-extensions | GPL-2.0 | yes |
| Jellyfin Android, Jellyfin Android TV (official) | GPL-2.0 | yes, e.g. for downloading |
| Findroid, Moonfin | GPL-3.0 | no, only ideas |
| Jellyfin SDK for Kotlin | LGPL-3.0 | used as a library |

- Except for three, Wholphin's files have no copyright header lines (`TitleValueText.kt`,
  `SeekBar.kt`, `NavigationDrawerAndroid.kt` carry Apache headers; they stay). The origin stays
  traceable through the Git history that came along and the `LICENSE`.
- Wholphin has no "or any later version" notice. We treat the code as "GPL version 2 only".
- **To be clarified before a publication** (my reading, not legally checked): according to the
  FSF's compatibility table, a library under LGPL-3.0 in a "GPL-2.0 only" program counts as
  incompatible. The FSF says the same about the Apache License 2.0, under which the three files
  above and Google's libraries (AndroidX, Media3) are. Wholphin and the official Android TV app do
  exactly that and are in the stores this way. For private use it does not matter.
- Also before a publication: `libmpv` brings an ffmpeg that is built with
  `--enable-gpl --enable-version3` (that is what the build scripts of wholphin-extensions say),
  i.e. under GPL version 3. For private use this does not matter either.
