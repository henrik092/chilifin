# Plan

Status on 2026-12-14. Henrik set the approach, order and scope on 2026-12-06. The reasons are in
[`decisions.md`](decisions.md). The analysis of the base is in
[`wholphin-base.md`](wholphin-base.md), building and measuring in
[`development.md`](development.md).

## Overview

| Phase | Result | Status |
|---|---|---|
| 0 Preparation | Plan, docs, build environment | done (T3 Box and main PC) |
| 1 ChiliFin on the TV | Wholphin state under its own name, runs next to Wholphin, equally smooth | done except Henrik's verdict (1.13) |
| 2 Phone app | Touch UI, remote control and offline playback | Built through 2.8. Earlier builds checked in emulators and remote control on the stick. Latest fixes covered by local tests. S25 acceptance open |
| 3 PC application | Window application for Linux Mint and Windows with mpv | 3.1 to 3.3 checked on Linux. Local playback and window controls tested in a Windows 11 VM. Windows GPU and audio tests remain open. Android and PC share playback rules and account sync. Broader SDK adoption is a separate step. |
| 4 Browser | Responsive web app for desktop and touch | Local production build and Chromium checks, [coverage and limitations](browser.md) |

## Next regular update after 1.1.0

The [home network decision](decisions.md#2026-12-14--security-for-home-networks)
sets the scope for these three open tasks.

- [ ] **Android backups.** Exclude saved sign-in tokens and PINs from cloud
  backups and device transfers. Check the rules for Android 11 and earlier
  and Android 12 and later. Verify that a restore requires a fresh sign-in.
- [ ] **Desktop and browser PINs.** Protect existing and new recovery copies
  of damaged account data. Check that setting a PIN leaves no plain token
  for that account in either the active store or a recovery copy. Preserve
  the other accounts and their recoverable data.
- [ ] **Release checks.** Embed the full Git commit in each APK and both
  desktop packages. Extend the browser's revision check to these artifacts.
  Verify that packaging rejects a different commit even when the version
  and build number match.

## Shared playback across phases 1–4

The [initial inventory](feature-inventory.md) records the starting point. The
[current comparison](client-parity.md) links each feature to the relevant client code.
The [player guide](player.md) lists the controls, account fields, device boundaries,
build path and verification steps. New playback behavior goes into the portable rules
first. Client-specific work covers rendering, input delivery, video engines and storage.
The browser consumes the Kotlin/JS build from the same commit as the Android and desktop
packages. A release still needs the checks and approval in [development](development.md).

Principle: after every step there is an app that runs. We take over Wholphin completely and
rebuild it instead of rewriting it.

### Changes since the first device tests

These are dated observations. The step reports below describe earlier builds.

- **December 13, follow-up after 1.0.4.** In a Windows 11 VM, a local test
  video played at 24 fps with the software renderer. Minimizing from fullscreen
  with the button or Ctrl+M and restoring the window kept playback paused at
  the same position. The VM had no audio device. Linux playback also covered
  custom skip intervals and switching to the next episode.
- **December 13, switching Jellyfin servers.** On phone and TV emulators,
  signing in from a collection opened the other server's home screen. Removing
  the active server or user left a working list. A separate test build on a
  Galaxy S23 Ultra also covered switching and removal. The new TV flow still
  needs a physical Stick check.
- **December 13, before upgrading build 2197.** After a phone emulator paused a
  stream at 0:02 and went Home, opening the app from its icon returned to the list.
  On the Fire TV Stick, Jellyfin still reported no remote or media control after
  100 seconds in the foreground. In a separate scrolling test on the Continue
  Watching row, the median and 90th percentile frame times were both 16.7 ms.
- **December 13, browser update from build 2197 to 1.0.4.** In Chromium, the
  old tab kept working while the new service worker waited. After closing the
  tab and reopening the app, the saved account and a downloaded episode were
  still available. The episode played offline and progress synchronized on
  reconnect. Two 1.0.4 browser sessions also tested pause, resume and stop
  after a ten-second seek. Both checks used generated videos on an isolated
  Jellyfin 12.4.0 server.
- **December 12–13, phone controls.** In the emulator, the speed picker showed all eight
  rates in portrait and landscape. At 2×, a stream advanced 19 seconds in 9.4 seconds.
  At 1.5×, the next episode advanced 14 seconds in 9.5 seconds. A download in airplane
  mode advanced 16 seconds in 9.1 seconds at 1.75× in landscape. The 30-second button
  still jumped exactly 30 seconds. Recordings of the back arrow and edge swipes show
  the page shrinking and fading to the center. The playing video and its controls
  shrank together in landscape. Reversing even a wide swipe kept the film open.
- **December 12, Fire TV Stick with 1.0.3 candidate 2193.** With the TV awake, Direct
  Play saved episode six at 5:16 through a paused switch, resumed seven at 7:00 and
  reopened six at 5:16. With the TV in standby the player stalled after ten seconds
  in both Direct Play and transcoding. The test account was restored afterwards.
- **December 12, 1.0.3 on Android.** An isolated Jellyfin 12.4.0 server served generated
  media to phone and TV emulators. F-Droid upgraded the signed 1.0.2 phone installation
  in place using a temporary signed x86_64 repository. Its original download survived
  the update. Offline playback continued in picture-in-picture and synced at 5:34.
  After the pause fix, a newer 10:00 server position survived closing the player and
  an offline cold start. A failed sync retried after one minute and accepted 12:00
  without an app restart. Both original and converted downloads played offline.
  Conversion reduced a 102 MB clip to 34 MB. A very low bitrate clip grew instead.
  An interrupted original download requested a range after 2 MiB. The test server
  answered with a new validator and HTTP 200. After an immediate app restart the
  next request began at zero. A second interruption resumed the new file at 4 MiB
  with HTTP 206. The complete file played and supported seeking offline.
- **December 12, TV emulator.** In Direct Play, ExoPlayer kept episode six at 5:05
  after switching while paused. Episode seven resumed at 7:00. The server session
  reported the changed audio track and disabled subtitles. MPV kept 5:04 on six,
  resumed seven and preserved progress on stop. At the natural end of six, the
  countdown started seven at its own saved position and Jellyfin marked six played.
  These tests used generated files and the test account. See the separate physical
  Stick check above. Samsung's background restrictions still need a device check.

- **December 12, joint release candidate.** The phone build 2167 changes (`6066d727`)
  and account themes from [PR #39](https://github.com/henrik092/chilifin/pull/39) are now
  together. On Linux, a test server supplied green. Selecting red uploaded that choice
  and preserved an unrelated server preference. After disabling auto-play and restarting,
  red appeared on the seek and volume sliders during muted local H.264 playback.
  The account page still showed auto-play off and the original 8 Mbit/s limit.
  Check a theme change during playback on Android, including a return from picture-in-picture.
  Physical device checks and publication are separate from building these packages.

- **December 9–11, through [build 2153](https://github.com/henrik092/chilifin/releases/tag/chilifin-2153).**
  CI runs tests and builds debug APKs. Android added the "Still watching?" prompt, a notice after
  an update, the "A · Klar" phone player, scrolling improvements and protection against an
  unintended jump to the beginning during subtitle loading. A failed start report no longer
  disables position updates.
- **December 12, local source changes.** Android now takes the final player position before
  switching items and orders the reports sent to Jellyfin. A slow report could previously write
  a different episode's position. Regression tests reproduced this failure. The original Direct
  Play incident on the Stick still needs a device log to establish its cause.
  The account, library, queue and touch fixes are listed under step 2.8. The PC changes are
  under step 3.3.
- **Early Wholphin fixes.** The [December 12 review](wholphin-review.md#verification)
  covers the Fire TV hardware decoder check, cancelling discarded home requests and the
  playlist tests against an isolated Jellyfin 12.4.0 server.
- **Direct Play check on Jellyfin 12.4.0.** The compiled Android listener ran on the JVM
  against the test account with simulated Media3 callbacks. Pause episode six at 5:06,
  switch immediately to seven and start six again with a zero reading. The server reported
  seven active and kept 5:06 on six across both transitions. Position, played flag, play count
  and last-played date were restored and checked for both items. This checks reporting only.
  The [PC test](#step-33-follow-up-on-2026-12-12) also played the video.
- **Next checks.** Use the [device checklist](development.md#device-checklist) with a build that
  contains these changes. The signed release, the code in this branch and the installed build
  on a particular device may differ.

## Rename to ChiliFin

Decided on 2026-12-06 (`decisions.md`). Results recorded earlier in this plan (phases 1 and 2)
ran with the old names (`app.chillfin`, `chillfin://`, `app.chillfin.PLAYBACK`, client
"chillfin"); the text now uses the new ones. Status:

| What | Status |
|---|---|
| Name, package ID, scheme, action, client name, icon resource names, docs in the repo | done on the branch, debug build checked |
| GitHub repository `henrik092/chilifin`, remotes on T3 Box and main PC, `remote-chillfin.env` | done and checked on 2026-12-06 (`git ls-remote` on both machines; GitHub forwards the old address) |
| Icon and banner | done on 2026-12-06: Henrik chose the coloured chili, assets built with `tools/logo-bauen.py`, debug build checked |
| Machine-local names (`~/git/chillfin`, T3 projects, emulators, `~/.config/chillfin/`, cache and data folders, build lock, test account `chillfin-test`, `~/chillfin-public`) | Kept for compatibility pending a coordinated maintenance window on both machines. See [development](development.md#machine-local-names) |
| Stick: install `app.chilifin`, sign in, copy the "Continue watching" removals, uninstall `app.chillfin` | done on 2026-12-06 after the merge: release 2029 installed, test account and Henrik's account signed in (Henrik's active), backdrop style "Image only" as before; the removal list was empty under "Wholphin", "chillfin" and "ChiliFin", so nothing to copy; `app.chillfin` uninstalled, Wholphin untouched. The settings of the old app could not be compared: signing Henrik in to `app.chilifin` ended his sign-in in `app.chillfin` (both apps send the same device ID, the server keeps one sign-in per user and device) |
| Phone installation | Use the signed arm64 APK from the [latest release](https://github.com/henrik092/chilifin/releases/latest) |

## Phase 0: Preparation

Done and checked (2026-12-06):

- Decisions, plan and analysis of the base are documented.
- Android build tools and TV emulator on the T3 Box, set up with
  `tools/android-sdk-einrichten.sh`.
- Wholphin `v1.1.2` builds unchanged on the T3 Box and starts in the emulator.
- On the T3 Box builds run throttled (`tools/gradle-gedrosselt.sh`) so other agents are not
  slowed down.
- Henrik approved on 2026-12-06: the preparation to `main`, the test account in Jellyfin, the
  start of Phase 1 including the push of the Wholphin import to the private GitHub repo. GitHub
  Actions was disabled for the import. The project added its own CI on December 9.
- Main PC (2026-12-06, as soon as it was on): the repo came by itself (`repo-sync-remote@chillfin`),
  the build tools with the script, plus the prebuilt native extensions and the copy of the
  signing key. In T3 Code, `~/git/chillfin` is registered there as project "chillfin".
  Details: `development.md` → "Machines".

## Phase 1: ChiliFin on the TV

**Goal:** on the stick, ChiliFin runs next to Wholphin, looks and operates like Wholphin 1.1.2
and is equally smooth. This phase does not bring anything visibly new yet. It is the base for
everything else. Wholphin stays Henrik's main app and is not touched.

The details of every step (which place, which value) are in
`wholphin-base.md` → "What changes for ChiliFin".

**Status 2026-12-06.** What was checked and how is in `development.md` → "Phase 1, checked".

| Step | Status |
|---|---|
| 1.1 to 1.5 | done and checked |
| 1.6 | done and checked: key created, signing and update checked, copy is on the main PC (same checksum, can be opened there) |
| 1.7 | done and checked, in the emulator and on the stick: audio in TrueHD and DTS plays directly instead of being transcoded on the server, the MPV player plays |
| 1.8 to 1.10 | done and checked |
| 1.11 | done and checked: on the stick the script gives the same values for Wholphin as on 2026-12-05 |
| 1.12 | done and checked on 2026-12-06 with Henrik's approval: installed, precompiled, measured. ChiliFin is as smooth as Wholphin (median 16.7 ms, 1 to 2 % slow frames, the same for both). Wholphin is still signed in afterwards and unchanged |
| 1.13 | running, on Henrik's side: he has been trying it out since 2026-12-06 around noon. First impression: "looks good". The verdict is still pending |

| No. | Step | Acceptance |
|---|---|---|
| 1.1 | Fetch Wholphin `v1.1.2` with history, **in a T3 worktree, never in the main folder**: `git remote add wholphin …`, fetch only this tag, `git merge --allow-unrelated-histories v1.1.2`. In the same merge: remove Wholphin's workflows and `renovate.json`, merge `.gitignore` (without the line `docs/`), keep our `README.md` | Repo builds as in Phase 0, Wholphin's unit tests run as before the import (baseline in `development.md`). `git status` shows a new file under `docs/` as untracked. No workflow in the repo |
| 1.2 | The import goes to `main` as a **real merge commit** (no squash, no rebase), through a worktree PR (procedure below the table). The main folder then picks it up by itself. **Needs Henrik's approval** for push, PR and merge | On GitHub, Wholphin's history is an ancestor of `main`, required CI passed, `repo-sync` keeps running in the main folder without a message |
| 1.3 | Rename externally: package ID `app.chilifin`, app name in the normal and debug version, `DEFAULT_CLIENT`, provisional icon and banner, URL scheme, action `PLAYBACK` | Installs next to Wholphin without conflict. Shows as "chillfin" in the Jellyfin dashboard. Wholphin's settings on the server stay unchanged: sign in in the emulator with **Henrik's account**, only browse, read the settings of the client "Wholphin" before and after. Unit tests green |
| 1.4 | Update check and release notes off. Launcher tiles off, via a build switch (like `UPDATING_ENABLED`), not via a new setting | No call to `api.github.com/repos/damontecres` in the app log. ChiliFin creates no tiles. Unit tests green |
| 1.5 | Version number from the number of commits instead of tags. Until then only a clone that has the tag `v1.1.2` builds | A build in a fresh clone without tags gives the same number as on the T3 Box, the app starts. Unit tests green |
| 1.6 | Create an own signing key (outside the repo, copy to the main PC) and add a signing configuration to the build file. Wholphin's build only signs in its CI | A release build can be installed over an older release build |
| 1.7 | Native extensions (version 0.2.4): first build from source, otherwise prebuilt packages (needs a token from Henrik). Building from source needs more than the NDK, see `wholphin-base.md` | MPV player starts, audio formats as in Wholphin |
| 1.8 | Test account in Jellyfin (hidden), so tests do not change Henrik's "Continue watching". **Done 2026-12-06** with Henrik's yes: account `chillfin-test`, no admin, all libraries, sign-in checked | Tests run under the test account |
| 1.9 | Walk through in the emulator (debug version, test account): sign in, home page, series, episode page, playback | Screenshots without errors |
| 1.10 | Build the release version (with shrinking by R8) and do the same round in the emulator | starts and plays |
| 1.11 | Write the measuring script `tools/firetv-messen.sh` | gives the values from 2026-12-05 for Wholphin |
| 1.12 | Install the **release version** on the stick (standby or Henrik's approval), precompile. First sign in with the **test account** and check the device ID (below the table). Then measure with **Henrik's account**, without playing anything: only this way is the home page the same as in Wholphin. The debug version is not comparable | Wholphin is still signed in afterwards. Frame interval median 16.7 ms, share of slow frames not worse than Wholphin on the same evening |
| 1.13 | Henrik tries it out on the TV | Henrik's verdict |

**The way to `main` (step 1.2 and every later Wholphin update).** `repo-sync` rebuilds merges
during sync (`rebase --rebase-merges`). A conflict resolved by hand gets lost in the process, and
the sync stops with a message (checked with an experiment on 2026-12-06). In the main folder an
open merge alone already stops the sync. Therefore:

```bash
# in the worktree, after Henrik's approval
git fetch origin main
git merge-base --is-ancestor origin/main HEAD || git merge origin/main   # never rebase
git push origin HEAD:refs/heads/wholphin-update-v1.2.0  # example branch for the new release
```

Open a PR from that branch to `main`. Keep the shared history by choosing
**Create a merge commit** after `All affected checks` passes. If the base
moves, merge it into the worktree branch and recheck before merging the PR.
The main folder on the T3 Box and the main PC get the state at the next sync. There the merge is
already part of `origin/main` and is not rebuilt.

**Accounts and device ID.** Everything that plays runs under the test account. Henrik's account
only where his data matters (steps 1.3 and 1.12), and then without playback. Android derives the
device ID from the signing key. ChiliFin has its own key and thus a different ID than Wholphin.
If it were the same after all, Jellyfin would sign out the other app when the same account signs
in (that is how I know the server's behavior, **unchecked here**). Therefore the test account
first on the stick: afterwards the server shows both IDs under "Devices". Only when they differ,
sign in with Henrik's account. Done this way on 2026-12-06: the IDs differ, Wholphin stayed
signed in. Two debug builds from the same machine (for example a Wholphin test build next to
ChiliFin in the emulator) share the ID.

**Step 1.12, as it went on 2026-12-06.** Values and details: `development.md` → "Measuring".

- The stick was awake, Henrik had approved it. Whether waking it via ADB turns on the TV
  (HDMI-CEC) is therefore still **unchecked**. Installing and precompiling work in standby,
  signing in and measuring do not.
- **Correction** to the earlier version of this section: it said Henrik's customized home page
  is stored on the server under the client name "Wholphin". That is not true. All that is stored
  there is the list of series Henrik removed from "Continue watching". The home page itself shows
  the same three rows in both apps: Continue watching, recently added movies, recently added
  series (compared row by row on the stick). That is the default home page. The list was copied
  once via the API from "Wholphin" to "chillfin"; Wholphin's entry stayed unchanged (checksum the
  same before and after). What Henrik removes from "Continue watching" in one of the two apps
  from now on only applies there.
- In ChiliFin on the stick the backdrop style is set to "Image only", as in Wholphin.
- On the stick two accounts are signed in to ChiliFin: Henrik's and the test account. For
  playback tests switch to the test account first, then back.

After that Henrik decides whether ChiliFin replaces Wholphin on the home screen. Only then is an
automatic update like the Wholphin updater worth it.

## Phase 2: Phone app

**Goal:** ChiliFin on the Samsung S25 Ultra with touch. Scope by Henrik's choice of 2026-12-06:
watch on the go, download for offline, remote-control the TV.

**Planned structure:** the phone UI is built as its own package in the same Android module and
uses the same logic (`services`, `data`). At startup the app decides whether it runs on a TV or a
phone. Reason: this way no Wholphin file is moved, and Wholphin updates can still be merged in.
Whether this holds up is shown by a small experiment at the start of the phase (step 2.2).

What speaks for it and where it gets stuck (checked against the code, none of it built):

- Favorable: the build variant `default` requires neither a TV nor a touchscreen, and the screen
  orientation is not fixed.
- The switch requires a change in `MainActivity` (the root there is the TV theme). No files are
  moved, but this one is changed.
- Four services require an `AppCompatActivity`. So the phone UI has to run in the same kind of
  activity.
- The screensaver is only reset by key presses; touch does not count so far.
- The TV UI does not react to taps. On 2026-12-06 Henrik loaded the TV version onto the phone:
  "Add Server" cannot be tapped. Reproduced in the emulator: tapping does nothing, the OK key
  opens the dialog. The buttons are `Surface` from `tv-material` and only listen to keys. That is
  Wholphin's state, not a bug in ChiliFin. The TV version is therefore not usable on the phone;
  only the own phone UI solves that.
- 35 of 53 ViewModels import classes of the TV or Compose UI. The phone screens partly need their
  own.
- Goal, but unproven: write phone screens so they can later move into the PC application. The
  logic underneath depends on Android; only Phase 3 solves that.

| No. | Step | Acceptance |
|---|---|---|
| 2.1 | Designs for the phone UI (plain, dark). Henrik chooses | done 2026-12-06: design "Overview" (`decisions.md`) |
| 2.2 | Experiment: one phone screen on the existing logic, TV/phone switch | runs on phone and stick from the same build. Checked in the emulator 2026-12-06 (below), open on S25 and stick |
| 2.3 | Browsing: home page, libraries, movie and series page, episode page with all episodes of the season, search | Checked in the emulator 2026-12-06 (below), open on the S25 |
| 2.4 | Playback with touch: seeking, audio and subtitle selection, skip intro, next episode, portrait and landscape | progress arrives on the server. Checked in the emulator 2026-12-06 (below), open on the S25 |
| 2.5 | Watch on the go: quality per network (Wi-Fi, mobile data) | episode plays over mobile data with Tailscale. Limit per network checked in the emulator 2026-12-06 (below); the real test over mobile data is open (Henrik, S25) |
| 2.6 | Remote-control the TV: on the phone "Play on …", on the TV starting playback from outside | start and pause an episode on the stick from the phone while ChiliFin is open there. Checked 2026-12-06 in emulators; on the stick start and stop checked, pause not proven there (TV in standby, below); open on the S25 |
| 2.7 | Download for offline | watch an episode in airplane mode, progress is synced later. Checked in the emulator 2026-12-06 (below), open on the S25 |
| 2.8 | Feature parity with the TV: everything Wholphin offers on the TV, arranged for touch | built 2026-12-07, checked in the emulator; S25 test by Henrik open (below) |

### Step 2.2, as it went on 2026-12-06

The structure holds. One build, two UIs: on devices without `android.software.leanback` and
without TV UI mode, `MainActivity` shows the phone pages from `ui/handy/`, otherwise Wholphin's
TV UI as before. In `MainActivity` only the call of `MainContent` changes. The phone pages use
Wholphin's ViewModels unchanged (server, sign-in, home page).

| Checked in the emulator | Result |
|---|---|
| Phone emulator `chillfin-handy` (Pixel 7, Android 16) | Phone UI appears |
| Add server by address, choose saved server, remove server (with confirmation) | works |
| Sign in with password (test account), wrong password shows "Wrong username or password" | works |
| Switch user, choose a signed-in user again without password | works |
| Home page: large "Continue watching" card, rows with posters, swipe sideways, restart stays signed in | works |
| Landscape | works, large card flatter there (first version filled the whole screen, fixed) |
| TV emulator `chillfin-tv`, same build | Wholphin's TV UI unchanged |
| Crashes (`logcat -b crash`) | none |
| Start Quick Connect, leave the app, return via the app icon | code stays, polling continues |
| Wrong password, then Quick Connect, then cancel | form usable again |
| "Switch user", then back | back to the home page, still signed in after restart |

A second check by a second model (Claude Fable, read-only) found two blockers, both fixed and
re-checked in the emulator: Wholphin re-initializes the sign-in every time you return to the app
(`onRestart`, `onNewIntent`), which discarded Quick Connect and half-filled sign-ins; on the phone
this no longer happens during sign-in. And the form stayed locked after an error, Quick Connect
and cancel. Minor items from the review are implemented as well. Still open: after "remove
server", servers found on the network disappear until the page is opened again; if "Sign in
automatically" is off, the phone does not hide the home page when leaving (Wholphin on the TV
does). Both fixed after the review ("Fixes after the review" below).

Not included yet (comes from 2.3 on): detail pages, playback, search, bottom bar, filter chips,
PIN entry (PIN users sign in with their Jellyfin password for now). Own texts were in German in
the code at first; since step 2.3 they are string resources (see below). Tapping a title only
shows a hint. Searching for servers on the network is built in, but cannot be checked in the
emulator (no multicast).

### Step 2.3, as it went on 2026-12-06

Implemented by a helper agent (Claude Opus), reviewed by a second model (Claude Fable, read-only),
fixes and emulator check by the main agent. All in `ui/handy/`, no Wholphin file changed.

- **Bottom bar** Home, Search, Library (in landscape a bar on the left). One back stack for all
  tabs.
- **Home page** with filter chips per library ("All", then one chip per library). A chip opens
  the library grid.
- **Library:** list of libraries, grid with paging (sorted by name; the TV's sort and filter
  settings are not used and not changed). Music and Live TV libraries are hidden.
- **Movie page** and **series page** with season tabs, episode list and a sheet with the episode
  description. For unwatched series the play button shows "Episode 1" of the first regular season
  (not Specials).
- **Search** for movies, shows, episodes, collections and videos, grouped.
- **Phone UI bilingual:** all texts are in `res/values/strings_handy.xml` (English) and
  `res/values-de/strings_handy.xml` (German). Which language shows depends on the device
  language, or on the UI language set for the Jellyfin user (Wholphin sets that on every sign-in).
- Tapping play still only shows a hint; playback comes with step 2.4.

| Checked in the emulator (`chillfin-handy`, English and German) | Result |
|---|---|
| Home page, chips, bottom bar, landscape with side bar | works |
| Library list, grid "Serien", grid of a home-video library and of folders | works, wide tiles fall back to the poster |
| Network off, open a library | "Connection failed" with "Try again"; network on, "Try again" loads the grid |
| Search: first letter | no false "Nothing found" any more; nonsense word shows "Nothing found for …" |
| Series page Gate and Slime (4 seasons), tap season 2 and 4 quickly | list shows season 4 |
| Double tap on a poster | page opens once, one "back" returns home |
| Device language German | all phone texts German ("Weiterschauen", "Folge 1 abspielen", "Bibliothek") |
| TV emulator, same build | Wholphin's TV UI, English, unchanged |
| Crashes (`logcat -b crash`) | none from ChiliFin |

Review (Claude Fable): no blocker, nine minor items. Fixed: endless spinner when a library fails
to load (now error with retry), false "Nothing found" in search, episode list of the wrong season
after fast tab taps, Specials as "first episode", a possible crash with series without season
IDs, grey wide tiles without thumb, double tap opening a page twice. Left open (small): the
refresh indicator shows briefly on every return to the home page; after a fast fling through a
large grid the visible page probably loads only after the skipped ones (not measured); search and movie page load a few
things the phone does not show. Fixed after the review except the fast fling (see "Fixes after
the review" below).

A second review round on the pull request (Claude Fable and the Codex review bot on GitHub)
found no blocker. Fixed from it: German code comments translated; search no longer says "Nothing
found" when the libraries arrive late; season of the next episode found also beyond 20 seasons;
"Try again" on the series page (also reloads the play button) and in the episode list; a
started episode is offered first ("Resume"); "Try again" on the movie page shows a spinner; own
error texts in English and German instead of raw exception texts. Checked again in the emulator:
movie and series page with network off show "Couldn't load …" with "Try again" and load after
the network is back; search works. Not reproducible with the test account: the "Resume" case
(nothing started).

Not checkable in the emulator: watched marks and progress bars (the test account has hardly
watched anything, and changing watched state on the server was not part of the test).
Open: Henrik on the S25.

### Step 2.4 and 2.5, as it went on 2026-12-06

Implemented and checked in the emulator by one agent (Claude Opus). New files in `ui/handy/`
(`HandySpieler.kt`, `HandyQualitaet.kt`, `HandyEinstellungenSeite.kt`), two marked lines in
Wholphin (`Destination.Playback.maxBitrate`, its use in `PlaybackViewModel.init`). Reasons in
`decisions.md`.

- **Player** on Wholphin's `PlaybackViewModel` (same reporting, segments, next up, track
  selection as on the TV). Top: back, title (series and "S1 · E2 · name"), audio and subtitle
  menus. Middle: −10 s, play/pause, +10 s. Bottom: time bar, played and remaining time, next
  episode (if there is one), fullscreen. Tap shows and hides the controls, they fade out after
  4 s; double tap left/right jumps ±10 s. "Skip intro" (also credits, recap, preview,
  commercial) appears per media segment and hides itself after 10 s; at the end a card "Next
  episode" with countdown, "Play now" and cancel.
- **Portrait and landscape:** in landscape the system bars are hidden; turning the phone does
  not restart playback. Subtitles move up above the time bar while the controls are shown.
- **Settings page** (account menu → Settings): "Max quality on Wi-Fi" (default unlimited) and
  "Max quality on mobile data" (default 8 Mbit/s), plus the network the phone is on now. The
  player reads the network once at the start (`ConnectivityManager`). The TV's bitrate setting is
  neither used nor changed by the phone.

| Checked in the emulator (`chillfin-handy`, test account) | Result |
|---|---|
| Apollo 11 over Wi-Fi | log "network WLAN, max bitrate 2147483647", server reports DirectPlay |
| Same film, mobile limit 1 Mbit/s, Wi-Fi off (cellular only) | log "network MOBIL, max bitrate 1048576", server transcodes to 960×540 at 1 Mbit/s, reason `ContainerBitrateExceedsLimit`; Wi-Fi on again → DirectPlay |
| Subtitles: choose external SRT in the menu | server shows the subtitle stream, text visible; in landscape above the time bar while the controls are shown |
| Turn to landscape during playback | no restart (no new stream request), position continues, system bars hidden |
| +10 s / −10 s buttons, double tap left and right, tap on the time bar | jumps as expected (e.g. 0:21 → 0:11, 0:51 → 0:41 paused) |
| Film to the end | player closes, film page again, server: played |
| Frieren S1E1: "Skip intro" | jumps from 0:37 to 1:33 (intro ends at 1:30); "Skip credits" in the credits |
| Audio menu (Japanese Opus / Portuguese AAC) | switch works, position stays, server shows the new audio stream |
| Back during an episode at 2:34 | server keeps the position, series page shows "Resume episode 1, 23 min left"; resume starts at 2:33 |
| End of episode 1 | card "Next episode … Starts in 12 s", episode 1 played, episode 2 starts by itself |
| Home button during playback, back into the app | playback stopped and reported (as on the TV), player closed |
| System back gesture in the player | player closes, session ends |
| Settings page, English and German, portrait and landscape | works; choice is kept |
| Player and "Intro überspringen" with device language German | German texts |
| Unit tests | 482 of 482 green (12 new for network rules, limits, time text) |
| Crashes (`logcat -b crash`) | none |

Observations, not fixed in this step:

- Jellyfin only stores a position after 5 % of the runtime (server setting); a film stopped at
  4:27 of 93 min is not "started" afterwards. Server behavior, not chillfin's.
- The film page does not reload after the player closes, so its button still says "Play" from
  the start. The series page reloads. Small, belongs to the leftovers of 2.3. Fixed after the
  review.
- The episode list shows no progress bars (leftover of 2.3). Checked after the review: it shows
  them (the test account had no started episodes before); it now also refreshes.
- In the emulator the server transcodes the Frieren episodes anyway (emulator decoders:
  `AudioCodecNotSupported`, `VideoProfileNotSupported`); on the S25 that should be direct play.
- Once, episode 2 stood still for a few seconds after the automatic start (transcode buffering in
  the emulator); started by hand it ran normally.

Open: Henrik on the S25 (touch feel, rotation with the real sensor, picture quality of the
limits), and the real test over mobile data with Tailscale (does the phone count Tailscale over
mobile data as "mobile", does the episode play). The TV is not affected by design: no TV page
changed; the TV never sets the new field, so it stays `null` and the TV's bitrate setting
applies as before. Not run
on the TV emulator or the stick in this step.

### Step 2.6, as it went on 2026-12-06

Implemented and checked by one agent (Claude Opus) on the branch `t3/remote-control`. Reasons in
`decisions.md` ("Remote control from the phone").

- **TV:** new class `services/FernsteuerungEmpfaenger.kt` listens for Jellyfin's remote "Play"
  command while the app is in the foreground and a user is signed in, and opens Wholphin's
  player like the `PLAYBACK` intent does (position from the command, `StartIndex` for lists,
  "shuffle" supported, "play next/last" and "instant mix" ignored). A running player is closed
  first; on the setup pages nothing happens. Pause, seek and stop stay Wholphin's own handling.
  The only Wholphin file changed is `MainActivity.kt` (one injected field, marked
  `// chillfin:`). The TV UI does not change.
- **Phone:** a cast button in the top bar of the home, movie and series pages opens "Play on TV"
  with the TVs that can be controlled right now (Jellyfin sessions with media control, not the
  phone itself, one per device, named "client – device") and "This phone". With a TV chosen,
  Play, Resume and episode taps start there, with the resume position. A panel above the bottom
  bar shows poster, title, "S1 · E3 · on <TV>", progress and play/pause; expanded it has a seek
  bar, −10 s/+10 s, stop and "Play on this phone again". The phone asks the server every 2 s;
  between answers the position runs on locally. The phone also accepts "Play" from outside.
- **Tests:** 23 new unit tests (command conversion, target list, position estimate, page key).

| Checked | Where | Result |
|---|---|---|
| Unit tests | T3 Box | 505 of 505 green (482 before, 23 new); debug and release build |
| Target list | phone and TV emulator (T3 Box), test account | only the TV is listed ("chillfin (Debug) – sdk_google_atv64_x86_64"), not the phone itself; with no TV: "No TV found" |
| Start an episode (Gate S1E1) from the phone | emulators | TV log "remote play request", player opens, server shows the episode on the TV |
| Resume a film (Apollo 11) | emulators | command carries 18,304,950,000 ticks, TV starts at 30:30, server 30:44 a few seconds later |
| Pause, −10 s, +10 s, +10 s, play | emulators | server paused; exact jumps 31:06.6 → 30:56.6 → 31:16.6; playing again |
| Seek bar to 72:09 | emulators | server position 72:09 |
| Second start while one plays | emulators | old player closes and reports its position (1:12:16), new one starts |
| Stop | emulators | TV back on the page before, server shows nothing playing |
| Episode sheet "Play" on the series page | emulators | toast "Starting “…” on …", episode plays on the TV |
| TV gone (emulator stopped) | emulators | panel shows "Not reachable" |
| "Play on this phone again" | emulators | target reset, next Play starts the local player |
| "Play" sent to the phone | phone emulator | phone player opens at 1:00 and replaces a running one |
| German texts | phone emulator, device language German | sheet, panel and toasts German |
| Release build on the stick, Wholphin untouched | stick | installed with `adb install -r`, precompiled; Wholphin still `1.1.2-0-gc530f5c5`, last update 2026-11-29 |
| Scrolling "Continue watching", Henrik's account, nothing playing | stick | run 1: median 16.7 ms, 90 % 16.7 ms, 3 % over 25 ms, 15 over 50 ms (1260 frames); run 2: median 16.7 ms, 90 % 16.7 ms, 1 % over 25 ms, 0 over 50 ms (1273 frames). Same as step 1.12 |
| Start Gate S1E1 and E2 from the phone (phone emulator on the main PC, test account) | stick | the stick is listed as "chillfin – Henrik's 2nd Fire TV"; log "remote play request", player opens (E2 at its resume position 1:12), server shows the episode, panel shows "Gate · S1 · E1 · on chillfin – Henrik's 2nd Fire TV" |
| Pause, play, stop from the phone (same API call the phone panel makes, sent right after a start from the phone) | stick | **stop works** (player closes, server shows nothing playing). **Pause has no effect on the stick in this state**, and neither has the remote's own pause key (`KEYCODE_MEDIA_PAUSE`) without any remote control: the TV was in standby (HDMI-CEC power status "standby"), Henrik was not watching. Pause and seek therefore count as checked in the emulators only |
| Remote start while the user selection is open | stick | log "remote play ignored, no user page open", nothing plays |
| Same episode started again after a playback error | stick | first build: the old error page came back. Fixed (page moved by 1 ms); afterwards every restart of the same episode opened a new player |
| Back to Henrik's account, home screen, standby | stick | done, `mWakefulness=Asleep` at the end |

Observations and open points:

- **Playback on the stick with the TV in standby:** most starts stopped after about 10 s with
  Media3's "Player stuck playing with no progress for 10000 ms"; Wholphin then falls back to a
  transcode, which stalls the same way. The same happens when the episode is started on the stick
  itself through the `PLAYBACK` intent, without remote control. The server was not the cause (it
  transcoded at 18× speed). Most likely the switched-off TV (no HDMI sink); to be checked once
  with the TV on, together with pause.
- **Restart after that error showed the old error page** (same title, same position = same page
  key while the old page was still fading out). Fixed in this step (page moved by 1 ms,
  `decisions.md`); checked on the stick with the fixed build.
- **The stick sometimes stays without remote control:** after switching the user in chillfin
  the session had no remote control until chillfin was restarted, and once (19:31, during the
  playback errors) the websocket dropped and did not come back for over 2 minutes (the SDK
  retries with growing pauses up to 5 minutes). A restart of chillfin fixed it both times. Not
  investigated whether this is Wholphin's behavior or comes from this step; the phone shows
  "Not reachable" meanwhile. Cause found and fixed after the review (B1 in "Fixes after the
  review" below).
- **The phone panel shows "Not reachable" when a request times out** (seen in the phone emulator
  on the main PC, whose network to the server dropped several times); it recovers with the next
  answer.
- Not checked: Jellyfin Web's cast menu sending to chillfin; the panel in landscape; pause and
  seek on the stick with the TV on; Henrik on the S25.

### Step 2.7, as it went on 2026-12-06

Implemented and checked in the emulator by one agent (Claude Opus), branch `t3/downloads`. New
files in `ui/handy/` (`HandyDownloads.kt` store and queue, `HandyDownloadArbeit.kt` workers,
`HandyDownloadLogik.kt` pure rules, `HandyDownloadKnopf.kt` button and dialog,
`HandyDownloadSeite.kt` Downloads page and offline area, `HandyOfflineSpieler.kt`), strings in
`strings_handy.xml` (English and German). One Wholphin file changed: `AndroidManifest.xml`
(foreground service permissions and WorkManager's `SystemForegroundService` with type
`dataSync`, marked `chillfin:`). Reasons in `decisions.md`.

- **Download button** on the movie page, per episode and per season. The dialog shows
  "Original" and "Smaller" with the expected sizes, the audio track for "Smaller", what happens
  to subtitles, and a warning when free space is below the size plus 500 MB.
- **Downloads** as a tab (portrait) and in the side rail (landscape): grouped by movies and
  series, progress, size, state with reason ("Waiting for Wi-Fi", "Waiting for a network",
  "Failed" with retry), delete with confirmation, total space used and free.
- **Offline player** in the phone player's look: resume, audio and subtitle menus, saved position
  on pause and close. A downloaded title also plays from the file when online.
- **Offline start:** without the server the app opens "Offline · your downloads" with "Connect".

| Checked in the emulator (`chillfin-handy-2` on the main PC, Android 16, test account) | Result |
|---|---|
| "Original" of High School DxD S1E1, airplane mode during the download | work stops cleanly, row "Waiting", `.part` kept; after airplane mode off the server answers 206 from byte 195,618,088; md5 of the finished file equals the server file |
| "Smaller" of DxD S1E1 with German audio | server log: VAAPI transcode `h264_vaapi` 1280×720 at 3.8 Mbit/s, `-map 0:2`, 13 s at 18.9×, process ended afterwards; 127.8 MB against 129 MB estimated |
| "Smaller" of Hunter x Hunter S4E6 (source 2.9 Mbit/s) | server only remuxes (copy), 221.6 MB against 217 MB estimated; dialog shows the "hardly gets smaller" hint; ASS subtitle saved as its own file |
| Cold start in airplane mode | offline area with the downloads at once, no server list |
| Offline player | seeking in the TS file, pause saves the position, landscape, ASS subtitles rendered, audio switch (DTS Japanese/German), PGS subtitles listed with unique names, a second title gets a fresh player |
| Progress sync after airplane mode | position arrives with the exact `lastPlayedDate`; watched to the end → played, play count 1; a newer server position (set on the server meanwhile) is taken over locally, not overwritten; a failed first attempt is retried |
| "Connect" from the offline area | home page, "Continue watching" shows the synced progress |
| Online, play a downloaded episode | local file, resumes at the saved position |
| Delete with confirmation | entry and files gone, store empty |
| Wi-Fi off, mobile data on, setting off | row "Wartet auf WLAN" (German UI); switching "Download over mobile data" on re-queues the work, download of 163 MB finishes over mobile data |
| English and German, portrait and landscape | Downloads page, dialog, settings |
| Notification while downloading | permission asked on the first download (granted by the user); `dumpsys`: `SystemForegroundService` in the foreground with type `dataSync`, channel `chillfin_downloads`; notification shows title and progress bar, goes away when done |
| Unit tests | 508 of 508 green (26 new in `HandyDownloadLogikTest`: download states, sizes, space, progress, sync rule, subtitles, list grouping, JSON store, time zone) |
| Crashes (`logcat -b crash`) | none |

Afterwards the test downloads were deleted and the test account's watched state of the three
episodes reset (unplayed, position 0).

Observations, not fixed in this step:

- In the emulator the download dialog once took about 60 s and a search once ran into a 6 s
  connect timeout; the main PC reaches the server in under 1 ms and neither could be repeated.
  Taken as emulator network hiccups.
- "Smaller" saves space only for sources above 4 Mbit/s (see `decisions.md`).
- Wholphin's `SuggestionsWorkerTest.returns_retry_on_network_error` failed twice under heavy load
  on the T3 Box (`UncompletedCoroutinesError`, load average about 28) and passed on the rerun; not
  touched by this step.

**Offline progress check on December 12.** The worker uses the elapsed time since playback
and a Jellyfin clock sample from the same boot. Tests cover a ten-minute clock error and
interrupted writes. A separate JVM check read an existing episode from the test account,
changed the process time zone to Kathmandu, wrote 5:06 with the app's offline update function,
then read the item again in Honolulu. Jellyfin 12.4.0 returned 5:06 with zero milliseconds of
timestamp drift. The original state was restored and verified. This did not exercise the
phone's background scheduler.

Open:

- Henrik on the S25: touch feel, download and offline playback with the real decoders (in the emulator some codecs are missing).
- Android 15+ limit of 6 hours per day for `dataSync` foreground work: only matters for very
  long queues, not tested.
- **Clock fallback.** A reboot, older downloads, Android 6 or an unavailable time source
  still leave conflict resolution dependent on the saved wall clock.
- Downloading on the go over Tailscale and real mobile data (the emulator's mobile network is
  simulated).
- TV: not affected by design (no TV page changed, the TV never starts the download service);
  not run on the TV emulator or the stick in this step.

#### Fixes after the review (2026-12-06)

A read-only review (Claude Fable) found three blockers and ten smaller points; one agent (Claude
Opus) fixed them on branch `t3/download-fixes`. Rules and reasons in `decisions.md` ("Downloads:
fixes after the review of step 2.7"). Own files changed in `ui/handy/`; outside the download files
only two small spots (`HandyApp.kt`: which downloads play locally; `HandyNavigation.kt`:
`offlineAbspielen` streams when the local file is not usable). One Wholphin file: the
`<application>` tag in `AndroidManifest.xml` references two new backup rule files (marked
`chillfin:`).

| Checked in the emulator (`chillfin-handy-2` on the main PC, test account, Season 1 of High School DxD) | Result |
|---|---|
| B1: season dialog opened before and again after three episodes finished | first 5, then "2 episodes not downloaded yet" with the new free space; starting it queued only E5 and E6 (in episode order); files of E1–E3 untouched (same time stamps) |
| B2: E1 watched offline to 55 %, deleted in airplane mode, then landed | remainder kept in the list without files; after landing the server had position 135,850 ms, the remainder was gone |
| B3: "Smaller" transcode stopped on the server after 4 s (`DELETE /Videos/ActiveEncodings`) | the stream ended normally (HTTP 200, curl exit 0, also seen with curl alone: 96 s of 288 s); the app logged "converted file 95762 ms, runtime 288288 ms", discarded it, retried 30 s later and finished (288,204 ms) |
| "Smaller" durations of real Jellyfin output | 317,317 / 317,359 ms, 366,366 / 366,409 ms, 356,356 / 356,398 ms (file / runtime) |
| "Original" interrupted with airplane mode, resumed | 206 from byte 126,537,040 with `If-Range`; md5 equals the server file |
| K2: complete `.part` and entry back to "waiting" (simulated crash before the rename) | finished without loading again (416 path), md5 unchanged |
| K6: "Download over mobile data" switched during an "Original" | the replacing worker continued 110 ms later with 206 from byte 180,517,552; one single "done" |
| K8: a download marked as another account's (random user id in the list) | played from the Downloads tab as a server stream (session "DirectPlay" of the test account), not from the file |
| K9: download whose video file was removed / replaced with random bytes | streamed instead of the error page / offline player shows "Couldn't play the downloaded file" instead of a black screen; stored position unchanged |
| K4: orphaned folder; unreadable list; later a valid empty list | orphan removed at start; broken list kept as `.bad`, all video folders kept, also after the valid empty list |
| Unit tests | 543 of 543 green (12 new in `HandyDownloadLogikTest`) |
| Crashes | none (`FATAL EXCEPTION` not in logcat) |

Observed on the way: the first "Smaller" of E2 hung after the server stopped its ffmpeg at 4:02 of
5:17 (ffmpeg log: `[q] command received`, reason not in the server log); the app hit the 90 s read
timeout, retried after 30 s and finished. curl got the same transcode complete in 28 s. Taken as a
network hiccup of the emulator, not reproduced.

Afterwards all test downloads were deleted in the app and E1–E3 of the test account reset on the
server (unplayed, position 0, no last-played date).

Not checked for real (unit tests or code only): the space floor of 200 MB (K5), five
interruptions of a "smaller" download (K7), "Try again" replacing a worker in back-off (K1), the
short look at a watched title (K10), the backup rules (no backup run), English/German texts of the
two new error messages on screen.

### Fixes after the review, as they went on 2026-12-06

A read-only review of steps 2.2 to 2.6 found one blocker and nine small points. Fixed by one agent
(Claude Opus) on the branch `t3/fixes`; reasons in `decisions.md` ("Fixes after the review of
steps 2.2 to 2.6").

- **B1, remote control dies after a user switch or a short pause/resume** (the stick in 2.6):
  cause in the Jellyfin SDK 1.7.1 (connection closed at 0 subscriptions, not reopened by a new
  subscription within 5 s). Fixed with one subscription for the whole app process
  (`services/FernsteuerungsVerbindung.kt`), a wrapper that turns a clean close by the server into
  a reconnect, and an immediate reconnect when the app comes back to the foreground. Errors while
  starting a remote command no longer end remote control (K5).
- **K1:** the phone player no longer starts in the background when the app is left while it
  loads; the player page closes on leaving the app.
- **K2:** `uiMode` in the activity's `configChanges` (Wholphin's manifest, one marked line).
- **K3:** the phone starts "Resume" from the server's current position; movie and series pages
  update after playback and after changes on another device (`UserDataChanged`).
- **K4:** every remote start gets its own player page (running number instead of the 1 ms rule).
- **K6:** "shuffle" from a remote command is passed on to the phone player as well. Note: Jellyfin
  12.4 shuffles on the server and sends "play now", so the flag does not arrive in practice.
- **K8:** after leaving full screen, auto-rotate works again.
- Not done: K7 (as agreed), K9 (not cheap enough for this round).
- **Leftovers of 2.2 and 2.3:** discovered servers stay listed after "remove server"; with "Sign
  in automatically" off the phone hides its pages when leaving the app; the refresh indicator on
  the home page only shows when pulled or after 800 ms of loading; the episode list shows
  progress and watched marks and refreshes; own small ViewModels for the movie page and search.
  Fast fling through a large grid: no change, not measured.

Wholphin files changed (marked `chillfin:`): `services/hilt/AppModule.kt` (the SDK gets the
wrapped websocket connections), `AndroidManifest.xml` (`uiMode`). The TV UI does not change.

| Checked | Where | Result |
|---|---|---|
| Unit tests | T3 Box | 546 of 546 green (new: 11 for the connection, 4 for the phone player; page key tests rewritten); the SDK bug reproduced against the real `DefaultSocketApi` |
| Remote "Play" | TV emulator (main PC), test account | starts, plays, stops; `SupportsRemoteControl` true throughout |
| Same user selected again, then Play | TV emulator | plays |
| Home and back after 2 s, after 12 s, then Play | TV emulator | plays both times (the 2 s case is the one the SDK bug hits; not reproduced with the old build) |
| In the background | TV emulator | subscription count stays 1, a "Play" arrives and is ignored |
| New sign-in (token change) via Quick Connect | TV emulator | count 3 → 2 → 1 → 2 → 3, never 0; a server close "code=1000, System Shutdown" during the change was followed by a reconnect; Play works afterwards |
| Same title at the same position three times in a row | TV emulator | pages 30005, 30006, 30007 ms, each a new running player, no old page |
| TV home page after the fixes | TV emulator | looks as before |
| Play, then Home while it loads (K1) | phone emulator (main PC) | player never got past buffering, released on stop, stop reported at the old position (1:19:37); nothing plays on the server; back in the app the start page shows |
| Resume, play, back, Resume again (K3) | phone emulator | first start at 1:19:37.5 (server position), second at 1:19:52.6 (the new one), not the old |
| Position changed from outside while the movie page is open | phone emulator | "13 min left" → "1 h 3 min left" without touching the phone |
| Episode marked watched from outside while the episode list is open | phone emulator | "Watched" appears within a second; reset afterwards |
| Remote "shuffle" for a series to the phone (K6) | phone emulator | the server sends "play now" with a shuffled list; a random episode plays |
| Full screen, then back (K8) | phone emulator | `SENSOR_LANDSCAPE` and rotation 90°, afterwards `UNSPECIFIED` and 0°; turning the emulator's sensor to 270° then rotates the app |
| Search "gate" | phone emulator | "Shows (4)", "Episodes (9)" etc.; 5 requests, one per type, none twice |
| Network lost in the background, back after about 8 minutes | phone emulator, new build | Android froze the app in the background (no more retries after 25 s pauses); on return the overdue retry ran at once, connected 0.5 s after the return |
| Remote Play and Stop with the new build | phone emulator | plays, stops, position 0 |
| Home page: return to the app, then pull down | phone emulator | no indicator on return, indicator while pulled (one screenshot each) |
| Crashes (`logcat -b crash`) | phone emulator | none |

Not checked:

- The stick (not part of this round): whether B1 is gone there for good is shown only by use.
- Hiding the pages with "Sign in automatically" off on the phone: the phone UI has no switch for
  it (default on), so it was not reachable in the test; the code follows Wholphin's TV logic.
- The immediate reconnect on resume when the process stayed awake (a download running, the Fire
  TV): could not be triggered in the emulator (it freezes the app in the background, and an
  open connection survives switching mobile data off), so it is checked by unit tests only.
- Observation: after switching the emulator's mobile data off and on in the foreground, the old
  connection stayed open on the phone's side for about 4 minutes while the server had dropped it
  ("Connection reset", then reconnected in 1 s). Same as before the fixes; on a real phone
  Android closes the sockets when the network goes away.
- Fast fling through a large grid (leftover of 2.3).
- Henrik on the S25.

### Combined review of both fix branches, 2026-12-06

After merging `t3/download-fixes` and `t3/fixes`, a read-only review (Claude Opus, 7/10) of both
together found one blocker, fixed in commit `811194a4`:

- **Unsent progress could land in another account:** the remainder of a deleted download was
  keyed by item only; a new download of the same item by another account (Henrik's and the test
  account on one phone) took the remainder's progress over and sent it as its own. Remainders
  are now keyed by item, server and user, taken over only by the same account, and a sync result
  is applied only to the entry of the account it was sent for.

Also fixed from it: an unreadable list (I/O error, not only broken JSON) is marked with `.bad`
too, and copying it can no longer crash the store; re-adding a failed download through the
dialog deletes its part file instead of continuing it without a check; a clean websocket close
within 10 s of a connect waits up to 45 s for a message of the new socket before it counts
(the late close of the replaced socket would otherwise make the SDK tear down the healthy new
one); cinema mode on the TV starts below 1 s instead of exactly 0, because remote starts add a
running number of 1 to 999 ms (one marked line in Wholphin's `PlaybackViewModel`). Unit tests:
561 green.

Left as notes: delete and re-add while the worker still runs gives one wrong progress value and
one failed attempt that heals itself; a download of another server plays from the Downloads tab
only if that server is the current one; process kills of a "smaller" download do not count
towards the limit of five interruptions; two retry chains of the SDK can run side by side after
an own reconnect (bounded, no loop).

### Real runs after the combined review, 2026-12-06

| What | Where | Result |
|---|---|---|
| Progress of a download deleted while offline (watched 40 s offline, jumped to 6:16, left the player, deleted it, network back) | phone emulator on the main PC, test account, release state `811194a4` | the list was empty at once, only the remainder stayed in `downloads.json`; 2 s after the network came back the server had 376.9 s with the offline time as "last played", then the remainder was gone |
| The same episode downloaded again, played offline | phone emulator | finished with all bytes, plays, no error |
| Crashes (`logcat -b crash`) | phone emulator | none |
| B1 on the stick: remote Play, Pause, Resume, Stop | Fire TV, release 2028 (`app.chilifin`), test account | all arrive; the server shows the playing state |
| B1: app in the background for 8 s and for 90 s, then remote Play | Fire TV | plays both times (before the fixes, remote control was gone until a restart) |
| B1: user switch in the app, then remote Play | Fire TV | plays |

Found in the emulator run and fixed: a new download took over the server's position only at
the next app start, so offline playback right after the download started at 0:00. The sync now
runs as soon as a download is finished (`HandyDownloadWorker`, one line). Checked in the phone
emulator: server position set to 6:16, download finished, 33 ms later the position was taken
over without an app restart; offline playback started at about 6:16.

What already exists for this and what is missing:

- **Getting it onto the phone:** for the T3 Code app there is already a way that can be reused:
  the T3 Box provides the APK on a page that is only reachable in the tailnet, and the phone
  installs from there (homelab repo, `services/t3-box/README.md` →
  „Android-Nightly-Build“).
- **On the go:** Henrik's phone is in the tailnet, `titan` forwards into the home network (since
  2026-11-07). So the same server address should work on the go, **unchecked for Jellyfin**.
  Wholphin only knows one bitrate limit for all networks; the phone has one for Wi-Fi and one
  for mobile data since step 2.5.
- **Remote control:** built in step 2.6 (above). It works only while ChiliFin is open on the
  stick: since the fixes after the review the connection to the server stays open in the
  background too, but a "Play" is only acted on in the foreground.
- **Downloading:** built in step 2.7 (own code in `ui/handy/`, nothing taken over from other
  apps); Henrik's choices and the agent's decisions are in `decisions.md`.

Wishes for the TV run alongside as soon as Henrik names any
([`wishes.md`](wishes.md)).

### Step 2.8, feature parity with the TV (started 2026-12-06)

Henrik on 2026-12-06 while testing the phone app: it works, but it is rudimentary; he wants the
same functions as Wholphin on the Fire TV, arranged sensibly for a phone.

A code read (Claude Opus) listed what the TV has and the phone lacks. Built in five parallel
lanes (Claude Opus each, own worktree and branch `t3/mfp-<lane>`) on a shared frame (commit
`420b8d77`: pages in own files via `HandyZiel.EigeneSeite`, queue player
`HandyZiel.AbspielenListe`, "play with", item menu frame `HandyAktionen` opened by a long press
on any tile, Discover tab only while Seerr is set up, playlists library shown):

| Lane | Content |
|---|---|
| details | item menu (watched, favorite, playlist, play from start, shuffle, play with, media info, delete, remove from continue watching, version/audio/subtitle choice), movie and series pages with cast, trailers, extras, chapters, similar items, person page |
| browse | sort, filter, letter jump, tabs (recommended, collections, genres, studios), favorites, collection, playlist, genre and studio pages, "view all" per home row, watched marks on tiles |
| player | speed, zoom, subtitle delay, quality in the player, subtitle search, trickplay, chapters, queue with previous/next, skip amounts and next up from the settings, playback info |
| settings | grouped settings (playback, segments, subtitles and audio, player, home rows, account and PIN, Quick Connect for another device, media management, Seerr, cache, about), PIN entry and removing a user on sign-in |
| discover | Seerr setup, Discover tab (rows, details, requests), search with people, playlists and Seerr results |

Left out on purpose: music, live TV, photos and books. Henrik's server has no such library
(checked 2026-12-06: libraries Twitch VODs, Filme, Sammlungen, Serien; no live TV channels), so
they would be untestable and unused. TV-only features stay TV-only (screensaver, launcher
tiles, refresh-rate switching, D-pad options).

State on 2026-12-07:

- **Review:** two rounds by Claude Fable (high effort) on the merged branch. Round 1 found 19
  points (7/10), fixed in `1972a0b5`; round 2 (8/10) found that a season's watched state still
  came from the season item, which the series view loads without user data, and that a failed
  Seerr server change was only undone in memory. Both fixed in `6e27e83f` (watched state from the
  season's episodes, database rows restored).
- **Checked in the phone emulator** (`chillfin-handy`, test account): sign-in, home, item menu by
  long press, media info, library tabs, sort and filter, play all and shuffle keeping filter and
  sort, queue sheet, player menus (speed, zoom, quality, playback info), movie, series and person
  pages, marking a season watched with confirmation and undoing it, the settings hub, Seerr setup
  with the agent's Seerr user, Discover rows and details (request sheet opened and cancelled, no
  request sent), search with people and Seerr results, landscape with the side rail.
- **Small fixes after that check:** the library toolbar wraps onto a second line instead of
  scrolling (the grid/list toggle was off-screen on a phone in portrait); the age rating shows
  "FSK 12" instead of the server's whole field "DE:FSK 12 / DE:FSK-12 / …"; download and "play
  from start" on the detail pages have the same round look as their neighbours.
- **Review by GPT Sol (sol-loop, 2026-12-07)** on the whole PR 7: fixed were "cancel request"
  offering admins someone else's request, the item menu marking a whole series or season watched
  without asking, `RequestPager.refresh` refetching only the first cached page (Wholphin file,
  marked `chillfin:`), a Seerr server change that leaving the page could cut in half, and a
  request sheet reopening by itself. Not a bug: playlist move/remove with the media id (on
  Jellyfin 12.4.0 `PlaylistItemId` equals the item id; tried on a test playlist, deleted again).

### Step 2.8 follow-up on 2026-12-12

- The phone keeps a started video across screen lock in the full player and picture-in-picture.
  This includes downloads. Test audible continuity, lock screen controls and unlocking on the S25.
- Rapid sort or filter changes on TV and phone keep only the latest result or error. Selecting
  a repeated title in either queue uses the selected occurrence. Leaving "Customize home" via
  another tab offers to save, discard or stay.
- The phone uses the TV chapter image helper, including trickplay when no chapter image is
  tagged. A title with 21 chapters and no tags returned a JPEG sheet on the test server.
  Discover uses the same 1280 × 720 genre image preset on both devices. For each of two
  public TMDB images the phone's previous 780 × 439 URL returned HTTP 400. The new URL
  returned HTTP 200 with a JPEG. The Seerr proxy path has a separate unit test.
- Seerr sign-in on both devices validates a separate client before replacing the account's
  login. A stale phone request page cannot send a request through a newly selected login.
- The phone's skip button clears the controls, the time bar keeps its width during a seek and
  the next episode card has a cancel button. Compose tests exercise two screen orientations
  with enlarged text. The [episode examples](wishes.md#episode-status-in-the-current-ui)
  show the phone and TV components with synthetic data. The emulator agent failed to start
  on both hosts for this round.
- **Open on devices.** Verify the cards, dialogs, player controls and TalkBack on the S25 and
  repeat the TV flows on the Stick. A live Seerr request can start a download and requires an
  intended title and approval.

## Phase 3: PC application

**Goal:** a window application for Linux Mint and Windows.

| No. | Step | Status |
|---|---|---|
| 3.1 | Experiment first: mpv video in a Compose window on Linux Mint and Windows. Biggest technical risk of the whole plan | checked on Linux on 2026-12-06 (below); local playback also checked in a Windows 11 VM on December 13 |
| 3.2 | Shared part for Android and PC (Kotlin Multiplatform). Done differently than first planned: no Wholphin file is moved; a new module `shared/` holds the Jellyfin logic, written new on the official SDK (`decisions.md`, 2026-12-06 "shared module next to Wholphin") | PC since 2026-12-06. Android now uses the common profile and theme sources alongside player-core. |
| 3.3 | PC application on the shared module: sign-in, home, libraries, series and movie pages, search, account, mpv player with tracks, skip intro, next episode and progress | checked on Linux on 2026-12-06 (below); Windows 11 VM playback checked on December 13, physical Windows tests open |
| 3.4 | Expand Android use of `shared/` beyond profile, theme, subtitle and quality adapters | after the Wholphin 1.2.0 merge, so the merge is not blocked |

### Step 3.1, as it went on 2026-12-06

Result: **mpv video in a Compose Desktop window with Compose UI on top works on Linux.** The
way: mpv's render API delivers every frame into memory, and Compose draws it in an ordinary
`Canvas`; the controls are normal Compose code above it. The prototype is in `desktop/`, a
separate Gradle build next to the Android app (`development.md` → "PC application"). Decision and
rejected ways: `decisions.md`, 2026-12-06 "PC player: mpv render API".

Three ways were built and tried on the T3 Box (Ubuntu 24.04, AMD Radeon 680M, libmpv 0.37,
Compose Multiplatform 1.13, Java 21), in an own invisible agent display, audio muted:

| Way | Video | Compose UI over the video | CPU (one core = 100 %) |
|---|---|---|---|
| (a) OpenGL render API: mpv renders on the GPU into an own offscreen framebuffer, read back with `glReadPixels`, Compose draws the frame | plays | yes, translucent bar shows the video through it | 1080p30: 25–28 %, 1080p60: 40–50 % |
| (c) Software render API: mpv scales and converts on the CPU into the frame memory, Compose draws it | plays | yes | 1080p30: 66–78 %, 1080p60: 135–141 % |
| (b) `wid`: mpv draws into a heavyweight AWT `Canvas` (`SwingPanel`) | plays | **no**: the controls are completely hidden, also with `compose.interop.blending=true` | not measured |

Numbers without UI (`BenchKt`, 10 s each, frame scaled to 1920×1080, whole process incl. mpv;
the box was shared with other agents, load 4 to 14, so ±10 % is noise):

| Video | (c) sw, decode CPU | (c) sw, decode GPU (`vaapi-copy`) | (a) GPU, decode CPU | (a) GPU, decode GPU |
|---|---|---|---|---|
| H.264 1080p 30 fps | 30 fps, 66 % | 30 fps, 78 % | 30 fps, 28 % | 30 fps, 25 % |
| H.264 1080p 60 fps | 59 fps, 135 % | 60 fps, 141 % | 60 fps, 50 % | 60 fps, 40 % |
| HEVC 10-bit 4K 30 fps | 30 fps, 199 % | 30 fps, 233 % | 30 fps, 148 % | **9 to 15 fps**, 70 % |

With the window (1270×690, Compose on Skia's software renderer, see below), H.264 1080p30:
(c) 132 %, (a) 75 % for the whole process. Real stream from Jellyfin (test account, "8 Mile",
VC-1 1080p 24 fps, decoded on the CPU because the GPU cannot do VC-1 profile 3): 24 fps,
(c) 128 %, (a) 92 %. Start until the first video frame: 2.2 s (local file), 2.3 to 2.8 s
(Jellyfin stream), counted from the start of the JVM.

Checked with screenshots: play, pause (button and video stop), seek by clicking the time bar
while paused and while playing (local file to 0:22, stream to 55:26), the translucent controls
over the moving video, for (a) and (c). Way (b) shows the video without any controls.

Found on the way:

- The first try let mpv render directly into the memory of a Skia bitmap; libmpv then corrupted
  the heap and the JVM crashed. With own memory aligned to 64 bytes (as mpv's documentation asks)
  it runs. Cause not proven.
- `vo=libmpv` needs the render context before `loadfile`, otherwise mpv gives up on the video.
- The agent display has no GPU access for windows (Xwayland without DRI3): Skia falls back to
  its software renderer, and the GLFW variant of (a) only gets Mesa's software OpenGL (9 cores
  busy, 9 to 30 fps). Way (a) was therefore measured with an EGL context without any window
  ("surfaceless"), which gets the real GPU. On a normal desktop (Linux Mint, Windows) GLFW gets
  the GPU; **unchecked**.
- 4K HEVC 10-bit with GPU decoding (`vaapi-copy`) plus the OpenGL path only reached 9 to 15 fps,
  with software decoding 30 fps. Not investigated; the better fix is real hardware interop
  without copying (open, below).
- Ubuntu's Java on the box is "headless" (no AWT windows). For running, a Temurin 21 JRE was
  unpacked to `~/.local/share/chillfin/jdk-21.0.13.1+2-jre` (checksum compared) instead of
  installing a package. Installed as a system package: only `libmpv2` (`development.md`).

Open:

- **Windows:** `tools/gradle-gedrosselt.sh windowsZip` builds a zip (76 MB) with start script
  and instructions (`desktop/dist/windows/README.txt`); Java 21 and `libmpv-2.dll` have to be
  added on the PC. Nothing of it has run on Windows yet. Henrik tests it himself.
- **Linux Mint with a monitor:** (a) with GLFW on a real GPU, and Compose with Skia on OpenGL
  instead of software. Expected to be cheaper than measured here; unchecked.
- For the real player: read back asynchronously (PBO) instead of waiting in `glReadPixels`;
  hardware decoding without the copy (VA-API/D3D11 interop needs mpv to know the display);
  audio (muted in the prototype), subtitles, track selection, progress reporting to Jellyfin.

### Steps 3.2 and 3.3, as they went on 2026-12-06

Result: **a PC application that signs in, browses and plays with progress on the server, on
Linux.** Code in `shared/` (Jellyfin logic, Kotlin Multiplatform, about 2,000 lines) and
`desktop/` (Compose Desktop UI and mpv player, about 4,200 lines). Building and running:
`development.md` → "PC application". Decisions: `decisions.md`, the two entries of 2026-12-06
"PC application".

Checked on the T3 Box in an own invisible agent display (1280×800, no GPU, so Compose and mpv
ran on the software renderer), mpv muted, only with the test account `chillfin-test`:

| What | How checked | Result |
|---|---|---|
| Sign-in with password | wrong and right password | error text, then home |
| Quick Connect | code shown in the app, authorized through the server's admin API | signed in |
| Session after restart | app closed and started | home without sign-in |
| Sign-out | button on the account page | `session.json` deleted; the server lists no session and no device for the app |
| Home | 1280 px wide | large continue-watching card with side list, rows below |
| Series page | 1280 and 800 px | season tabs, all episodes of the season as a list |
| Movie page, library grid, search, account | screenshots | as intended; paging past 60 items in the grid only in the tests, not live |
| Playback | HEVC 10-bit 1080p with ASS subtitles (direct play) | plays, controls over the video, hide after 3 s |
| Progress | server read during and after playback | 633 s while playing, 646 s at stop; resume at 10:46 and 12:01 |
| Audio and subtitle choice, external SRT | menu, then server's session info | server reports the chosen audio and subtitle stream; SRT shown (Apollo 11) |
| Keys | Space, →, ↓, F, Esc, M, S, N, double-click (← and ↑ not tried) | each did what it should; leaving fullscreen restores the window size |
| Skip intro | episode with an intro segment 0:00–1:30 on the server | button shown during the intro, click jumps to 1:30 |
| Next episode | countdown at the end, and N | next episode starts playing with the same subtitle language; the previous one is marked played |
| Languages | system locale and `--lang` | German at 800×600, English at 1280×800 |
| Tests | `tools/gradle-gedrosselt.sh test` in `desktop/` | 36 green (33 in `shared/`, 3 in `desktop/`); 39 after the review fixes |
| Build without Android SDK | `clean stage` with an empty `ANDROID_HOME` | builds |
| Windows zip | `windowsZip` | builds (about 83 MB); not run on Windows |

Screenshots with neutral content (movie page, player, search):

![PC application: movie page](images/pc-movie.jpg)

![PC application: player](images/pc-player.jpg)

![PC application: search](images/pc-search.jpg)

Found and fixed on the way: controls that never hid (Compose sends move events without a real
mouse move), the skip button jumping under the pointer onto the seek bar, German words from the
server in the English track menu, the next episode starting paused and without the chosen
subtitles, leaving fullscreen with a wrong window size, subtitles hidden under the bar, rating
texts like "DE:FSK 0 / DE:FSK-0", library names shown twice.

Open at the end of the December 6 run, with later results below:

- **Windows and Linux Mint on a real desktop** still need a run with a monitor and audio.
- **Transcoding** could not be forced in that build. The December 12 run used a bitrate limit.
- **Closing the app** hung the JVM 4 times in 8 tries (20 s to more than a minute) before the
  review fixes below; cause not proven. After them it ended in under a second in 6 of 6 tries
  (see "Review of the PC application"); the 5 s watchdog stays as a safety net.
- Positioned ASS subtitles can overlap the control bar. An optional setting now reserves space.
- Android compiles shared account, theme, subtitle and quality adapters alongside `player-core`. Broader replacement of Wholphin SDK calls remains open (step 3.4).

### Review of the PC application, 2026-12-06

A read-only review (Claude Fable, grade 7/10) found three blockers, all in the teardown of mpv
and the renderer, all checked against the code and fixed:

- Closing the player while it was still loading could call mpv on a destroyed handle (the
  segment request swallowed the cancellation, the load went on). Now `MpvPlayer` guards its
  handle with a lock and a closed flag, and cancellation passes through
  (`runCatchingCancellable` in `shared/`).
- Every player called `glfwTerminate`, which can destroy the hidden window of the next player
  (GPU path only, so never seen on the box). GLFW is now initialised once per process and never
  terminated; the same for `eglTerminate`.
- mpv kept playing until the stop report was answered. Now `PlayerController.shutdown()` pauses,
  frees renderer and mpv, and only then reports (at most 5 s, 3 s when the window closes).

Smaller fixes from the same review: the pages reload only after the stop report (they showed
the old position), the player fetches the item fresh before resuming, a stale position of the
previous file is ignored until the new one is loaded, a replaced load no longer flashes
"Playback failed", mpv failing to start shows an error page instead of ending the app, mpv's
callback threads are daemons, JNA uses UTF-8 (Windows), the `.bat` keeps its window open after
an error, the token is also hidden in the header form of log lines.

Real run on the T3 Box afterwards (agent display, test account, `--renderer=gl` so GLFW ran):
five players opened and closed in quick succession, the last one showed video; the home page
showed the new position after closing ("19 min left" → "13 min left"); the server listed no
running playback afterwards; closing the window during playback ended the process in under a
second, 6 of 6 times (1 with the server, 5 with `--play`). Desktop and shared tests: 39 green.
Closing while the server is still answering the load was later tested with a six-second delay.

A second review of these fixes (Claude Opus, 7/10) found one more blocker, also fixed: the exit
watchdog started only after the now synchronous native teardown, so a hanging teardown would
have hung the process for good. The watchdog now starts first (10 s). Also fixed from it: the
window close waits for the teardown of a player page closed just before (otherwise its stop
report could be cut off), the stop of a replaced playback (next episode, reload for a track
change) is no longer cancelled by closing the player, start and stop of the progress reporter
are atomic and the stop waits for a start still being sent, Esc works on the "player failed to
start" page, and a failed mpv start no longer leaks the mpv instance. Checked again on the box:
error page with a wrong `--mpv-` option and Esc, player page closed and the window right after
(the server got the stop 0.35 s before the process ended).

Fixed on 2026-12-10: authenticated SDK requests now invalidate the current session on HTTP 401,
forget the stored token and return the PC app to sign-in. HTTP 403 keeps the session; an old
session's late response cannot sign out a newer one. Covered by JVM tests. Checked in the app
on the T3 Box on 2026-12-10 (agent display, test account): after `POST /Sessions/Logout` with
the app's token, the next click returns to sign-in and `session.json` is gone; signing in again
works. The December 12 run also covered HTTP 403 in the GUI.

Fixed on 2026-12-10: external subtitles load through mpv's asynchronous command API; a
cancelled selection cannot override the latest choice. Shutdown rejects new native work before
freeing the renderer, so a late load cannot unpause playback. JVM tests cover the native command
boundary without a GUI. Transcoded subtitle changes always reload, including external tracks,
so a previously burned-in subtitle is removed. Checked in the app on the T3 Box on 2026-12-10
(Direct Play, two series with external German and English SRT files): both external subtitles
render with the server's text, "off" hides them, two quick changes end on the last choice, Esc
right after a selection closes the player without restarting playback, and the controls stay
responsive.

### Step 3.3 follow-up on 2026-12-12

The PC app now offers library sorting by name, date added and rating, watched and favorite
filters and a toggle on movie and series pages. Account settings cover auto-play, the episode
limit for "Still watching?", skip button duration, bitrate and space for positioned subtitles.
The speed menu reads the current mpv value. The unused native version binding was removed.

| Check on the T3 Box | Result |
|---|---|
| Isolated Linux window with a local test library | In a narrow window, changing filters during loading and going back immediately after removing a favorite left the correct three results. The speed display kept 1.5× after the controls reappeared. |
| English window at 1360 × 868, simulated HTTP 403 | The session remained on disk. "Try again" loaded the library of 150 items without signing in again. |
| Closing during requests | With a six-second delay on playback info the window closed before the response, without starting a stream. With a 1.1 s delay on pause the final stop arrived last at the same position. |
| Generated episodes with positioned ASS subtitles | At a limit of two, episode two started automatically and the question stopped episode three. Cancelling the countdown also stopped the transition. Reserving space kept text above both the skip button and next episode card. |
| Jellyfin 12.4.0, test account, muted mpv | Direct Play from 5:00 in episode six, pause at 5:06, switch to episode seven and close. The server retained 5:06. A failed stop without a position kept the same value. The original test positions were restored. |
| Bitrate and subtitle switch on the same server | A 34 Mbit/s source played at 1280 × 720 with the 2 Mbit/s limit. Reloading with an external subtitle selected the track in mpv. After closing, no encoding remained at the 15 s check. |
| GPU without a window | A generated 3840 × 2160 H.264 clip at 24 fps rendered at 24 fps with EGL and VA-API copy over eight measured seconds. This covers the renderer only. |
| Windows distribution built on Linux | ZIP integrity, main class, shared module, JNA, LWJGL and Skiko Windows x64 libraries checked. |
| Windows ZIP under Wine 9 in an isolated Linux display | Windows Temurin 21.0.13.1 and libmpv from the December 10 x64 build. Ran the batch file in a path containing spaces, played a generated H.264 file with an umlaut in its name and checked pause, seek, fullscreen, 1.5× after the controls reappeared, return to sign-in and exit during playback. Software rendering, audio muted and network disabled. Native Windows, its graphics drivers and audio still need a test. |

After the December 10 review the 500 ms volume save (about 1 KB) remains on the UI thread.
The separate progress issue now has a regression test. The final stop waits for a pending
progress report within the existing shutdown budget. Losing the network can still prevent a save.

## Henrik's findings of 2026-12-07 (all three apps)

Henrik listed seven findings after trying the PC app; he wants PC, phone and TV to look alike and
offer the same functions. Branch `t3/desktop-server-discovery`. Reasons in `decisions.md`
("2026-12-07 – Same player, server search and history on PC, phone and TV"), rows in `wishes.md`.

| Finding | PC | Phone | TV |
|---|---|---|---|
| Servers found in the network on the sign-in page | built, checked (with a temporary ufw rule on the box, see `decisions.md`) | had it already | had it already (Wholphin) |
| Placeholder of the address field on two lines | fixed, checked (one line) | – | – |
| Sign-in page shifted to the right | not reproduced: centered at 1100×720 and maximized | – | – |
| Volume slider too big, seek thumb too big | thin slider (4 dp line, 10 dp thumb), checked | thin slider (4 dp, 12 dp thumb), checked | seek bar 4 dp, 6 dp focused, smaller thumb, checked in the emulator and on the stick (2026-12-08) |
| Player buttons in the middle of the picture | moved to the bottom left, checked | moved to the bottom left (tap and double tap unchanged), checked portrait and landscape | stays at the bottom (Henrik's choice) |
| History page: everything played, by date | side rail "History", checked | Library → History, checked | nav drawer below Favorites, one row per day, checked in the emulator and on the stick (2026-12-08). An account with an own drawer order (Henrik's) gets the entry at the end, as Wholphin does with every new entry; it can be moved in the settings |

Checked: desktop in an own agent display (test account), phone and TV in the emulators on the
T3 Box (test account), unit tests (Android, desktop, shared).

On the stick on 2026-12-08 (Henrik's approval), release `1.1.2-0-gc674dc96` (2075), precompiled
with `speed`: home page as fast as Wholphin on the same morning, history page scrolls at 60 frames
per second (values in `development.md` → "Measuring"). Playback only under the test account,
Henrik's account active again and the stick in standby afterwards.

Open: Henrik on the S25 and on his PC (if `ufw` is active there, discovery needs the rule from
`decisions.md`).

## Phase 4: Browser

Henrik requested the standalone browser client on 2026-12-12. It runs from `browser/` and
connects directly to Jellyfin. [Build, comparison with phone and Linux, acceptance and
remaining device checks](browser.md). No public hosting or deployment is part of this phase.

## Feedback, self-update and crash reports (2026-12-08)

Henrik's choice of 2026-12-08 (`decisions.md`). Status:

| What | Status |
|---|---|
| Feedback dialog on the phone (shake, Settings → About → "Send feedback") | checked in the emulator 2026-12-08 (test account): shake opens it with a screenshot, sending arrives on the server with text, screenshot, page and 39 log lines |
| Feedback dialog on the TV (menu key) | checked in the TV emulator 2026-12-08: menu key opens it, D-pad down leaves the text field to "Send", the keyboard's send key sends, an error text shows without a server. Not yet on the stick |
| Upload format and size against the real server, collector `tools/feedback-holen.py` | checked 2026-12-08 with the test account: feedback (541 KB) and crash document accepted, collected into a folder, screenshot byte-identical, no second pickup |
| Phone self-update from GitHub releases | checked in the emulator 2026-12-08: a release build 2000 offers `chilifin-2083`, downloads it, checks the SHA-256, Android asks once for "Install unknown apps", then installs; afterwards 2083 is installed. Not yet on the S25 |
| Crash reports without the question | checked in the emulator 2026-12-08: a forced crash (`am crash`) sends the report without a dialog within a second, the collector files it as a crash |
| Collector timer on the T3 Box (`tools/systemd/`) | active since 2026-12-08 18:43, every 15 minutes; first run found nothing new (the test documents were marked as seen) |
| TV update over ADB at night | Active since December 8. The journal confirms an installation from 2075 to 2088. The Stick reported 2149 on the evening of December 11. |
| Release | Use the [latest stable release](https://github.com/henrik092/chilifin/releases/latest) and the [release checklist](development.md#releases) to compare GitHub, F-Droid and both web origins. Check the separate APK page when included in the rollout. |

## Ongoing

- **[Review Wholphin weekly](wholphin-review.md)** during active development and before
  releases. The December 13 check found no new commits after the December 12
  review of 30 commits through `9a63c016`. Early fixes
  cover decoder limits, discarded home loads, playlist order and Android URL handling.
- **Merge Wholphin 1.2.0 when released.** Its tag was absent on December 13. The
  [merge rehearsal](wholphin-base.md#rehearsal-on-2026-12-12) with the early fixes resolved
  seven conflicts against development commit `3a51d229` in isolation, built four debug APKs
  and passed 781 Android tests.
  A [second run](wholphin-base.md#first-shared-query-in-the-isolated-copy) used one history
  query on all three platforms. This covers the first part of step 3.4 in an isolated copy.
  Recheck against the actual release before adopting it in the Android app.
- **Measure** on every visible change to the TV UI, on the stick.
- Maintain the **wish list**.

## Risks

| Risk | Consequence | Handling |
|---|---|---|
| mpv in the Compose window on the PC | Phase 3 gets expensive or needs another player | 3.1 to 3.3 done 2026-12-06: the PC application plays on Linux with Compose UI over the video. Still open: Windows, and the GPU path on a real desktop |
| Distance to Wholphin grows | Merging updates gets tedious | Move Wholphin files as little as possible, own code in own files |
| Offline playback | Long background transfers and clock changes can affect downloads and sync | See step 2.7 and the device checklist |
| Google's TV components are partly pre-releases (`tv-material` 1.1.0-alpha01) | Behavior can change with updates | Only raise versions together with Wholphin |
| Native extensions from a third-party package source | Build depends on a third-party account | build from source (1.7) |
| The import brings foreign things along (workflows, `.gitignore`, tags) | unwanted Actions runs, silently ignored docs | Steps 1.1 and 1.2 |
| Emulator has Android 16, the stick Android 11 | The emulator does not show bugs that only occur on the old system | Acceptance always on the stick too |
| Stick has only 1.7 GB RAM | ChiliFin can feel slower than measured when a lot else is running | always measure against Wholphin on the same evening |

## Open on Henrik's side

| What | When needed |
|---|---|
| Try it out on the TV and give a verdict | Step 1.13 |
| Check the [signed F-Droid source](development.md#f-droid) on the S25. The ARM64 APK from the [latest stable release](https://github.com/henrik092/chilifin/releases/latest) uses the same app signature. | Phase 2 |
| Try the phone app on the S25: browsing, player, remote control of the stick, downloads (Original and Smaller), also on mobile data over Tailscale (unchecked for Jellyfin so far) | Phase 2 |
| Try the PC application on Linux Mint (installed on the main PC on 2026-12-06: start menu → "ChiliFin") and on Windows (`development.md` → "PC application") | Phase 3 |
| Decide whether to secure `chilifin.app` and `chilifin.de` and check trademark registers | Before a public product launch |
