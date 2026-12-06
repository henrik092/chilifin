# Decisions

Newest at the top. Every decision with date, reason and rejected alternatives.

## 2026-12-06 – Renamed to "ChiliFin"

- Henrik's choice: the app is called **ChiliFin** (capital C and F). Play on "chill", "chili" and
  the "-fin" of Jellyfin clients. Replaces the name "chillfin" (decision further down).
- **Scope, Henrik's choice: everything.** Visible name, package ID `app.chilifin` (debug
  `app.chilifin.debug`), URL scheme `chilifin://`, action `app.chilifin.PLAYBACK`, client name on
  the server "ChiliFin", icon resources `ic_chilifin*`, GitHub repository `henrik092/chilifin`.
  Identifiers stay lowercase (`chilifin`), the visible name is "ChiliFin".
- Consequence of the new package ID: on the stick and the phone it is a new app. Accounts and
  app settings are set up again, the old `app.chillfin` is uninstalled afterwards. The device ID
  stays the same (Android derives it from the signing key, which does not change).
- Name check on 2026-12-06: no GitHub repository or user `chilifin`, no app of this name in the
  Play Store and the App Store (DE, US). Domains `chilifin.de`, `.app`, `.com`, `.org` not
  registered (RDAP). Close by: the Italian video-on-demand service "CHILI" (chili.com), same
  field. Not checked: trademark registers; before a store publication check by hand, including
  CHILI.
- **Not renamed yet (machine-local names):** the folders `~/git/chillfin`, the T3 projects
  "chillfin", the emulators `chillfin-tv`/`chillfin-handy`, `~/.config/chillfin/` (signing key),
  `~/.cache/chillfin/`, `~/.local/share/chillfin/`, the build lock `chillfin-gradle.lock`, the
  test account `chillfin-test` and `~/chillfin-public`. Reason: another thread was building with
  them at the time of the rename; renaming them under its feet would break its builds. They move
  in one go once no other thread uses them (`plan.md` → "Rename to ChiliFin").
- **Icon and banner (Henrik's choice, same day):** a red chili with green cap and stem, lying
  diagonally (stem top left, tip curling up to the right), on the dark background `#0F1419`;
  banner with the lettering "Chili" in white and "Fin" in red. Shape after a reference image
  Henrik found, coloured version preferred over a dark chili on a red tile. Rejected: about 80
  drafts in `docs/images/logo-drafts/` (abstract marks, wordmarks, thermostat, moon, fin and
  others); the earlier round shapes looked like a horn or a bottle with a lid.
- The logo is generated, not drawn by hand: `tools/logo-bauen.py` writes the SVG sources to
  `docs/images/logo/` and the launcher assets (`ic_chilifin*`, banner) to `app/src/main/res/`.
  Changes to the shape go there, then run the script again.

## 2026-12-06 – Phone UI: browsing (step 2.3)

Decisions of the agents in step 2.3, reversible:

- **One back stack for all tabs** of the bottom bar. Simple and predictable; "back" always goes
  to the page seen before. Rejected for now: one stack per tab.
- **Bar on the left in landscape**, so the content keeps its height.
- **Library grid sorted by name**, without the TV's sort and filter settings, and it does not
  write them. Reason: the TV settings stay untouched; sort/filter for the phone can follow later.
- **Unwatched series start with episode 1 of the first regular season.** Jellyfin's "next up"
  is empty or odd for unwatched series and would often land on Specials.
- **Search limited** to movies, shows, episodes, collections and videos. People, music,
  Live TV and Seerr are not shown on the phone yet.
- **Music and Live TV libraries are hidden** on the phone, because there is no player page for
  them yet.

## 2026-12-06 – Documentation in English

- Henrik's decision. All documentation in the repo is written in English.
- Reason: the GitHub project should be readable in English. The working language with Henrik
  stays German.
- The files under `docs/` got English names (`decisions.md`, `development.md`,
  `jellyfin-connection.md`, `wholphin-base.md`, `wishes.md`, folder `images/`).
- Script names under `tools/` (e.g. `gradle-gedrosselt.sh`, `firetv-messen.sh`) stay German,
  because they are referenced from outside this repo.

## 2026-12-06 – Phone UI bilingual

- Henrik's decision. The phone UI has English default strings and a German translation in
  `values-de`.
- Henrik's phone is set to German and keeps showing German.
- Screenshots for the README come from an emulator set to English.

## 2026-12-06 – TV/phone switch in one build

Decision of the agent in step 2.2, reversible:

- **One build for both devices.** At startup `MainActivity` asks whether the device reports
  `android.software.leanback` or runs in TV UI mode. Then the TV UI as before, otherwise the
  phone UI from `ui/handy/`. Reason: Henrik only has to distribute one APK, and Wholphin files
  stay untouched except for one spot in `MainActivity`. Rejected: a separate build variant or a
  second activity for the phone; four services require the same `AppCompatActivity` anyway.
- **Use Wholphin's ViewModels and navigation unchanged.** The phone pages hang on
  `SwitchServerViewModel`, `SwitchUserViewModel`, `HomeViewModel` and `SetupNavigationManager`.
  Reason: same logic as on the TV, less own code, Wholphin updates benefit both UIs. Where a
  ViewModel has TV specifics, the phone gets its own one later.
- **Material 3 instead of `tv-material`** for all phone pages, because `tv-material` only listens
  to keys. Colors from design B.

## 2026-12-06 – Phone UI: design "Overview"

Henrik chose "B · Overview" out of three designs (image: [`images/handy-entwurf-b.jpg`](images/handy-entwurf-b.jpg)):

- At the top a search field and a "Play on TV" button, below that filter chips (All, Series, Movies, Anime).
- Home page: at the top a large card for the most recently started item, below that "Continue
  watching" as a list with progress bars, then a grid of new items.
- Series page: poster and title side by side, one button to play, seasons as tabs, all episodes
  of the season as a list with a preview image and a download button on every episode.
- At the bottom the bar Home, Search, Library, Downloads. Dark, accent turquoise like the icon.

Rejected: "A · Cinema" (large image at the top, as on the TV; my recommendation) and "C · Calm"
(large type, episodes without images). Reason: Henrik's choice. There is no model from Moonfin or
other apps ("nothing specific").

## 2026-12-06 – Phase 1: how ChiliFin differs from Wholphin

Decisions of the agent while implementing Phase 1, all reversible. Details and places in the
code: `wholphin-base.md` → "What changes for ChiliFin".

- **Version number without Git tags.** `versionCode` is the number of commits, `versionName` has
  the form `1.1.2-0-g<commit>`. Reason: `repo-sync` does not transfer tags; with Wholphin's
  method a clone without tags does not build at all. Rejected: the number of commits in the
  middle of the name (`1.1.2-1975-g…`). Wholphin reads this number to apply adjustments after an
  update. A large number would skip them.
- **Update check, release notes and launcher tiles are off, via build switches.** No new setting
  in the app. Reason: the update check points to Wholphin's releases and would want to install
  Wholphin over ChiliFin. The "Continue watching" tiles would otherwise exist twice (Wholphin
  already writes them). A build switch changes two lines in Wholphin's files, a setting many.
- **Own client name on the server ("ChiliFin", until the rename on 2026-12-06 "chillfin").** This way ChiliFin shares no server-side
  settings with Wholphin and cannot change anything there. Consequence: what is stored on the
  server under "Wholphin" is not taken over by ChiliFin automatically. For Henrik that is only
  the list of series removed from "Continue watching"; it was copied once on 2026-12-06
  (`plan.md`, "Step 1.12, as it went").
- **Icon and banner were provisional** (replaced on 2026-12-06 by the chili, see above): dark background, turquoise open ring with a play triangle,
  lettering "chillfin". Only a placeholder so the app can be told apart from Wholphin. Henrik
  decides the real look later based on examples.
- **Own signing key, outside the repo** (`development.md` → "Signing").
- **Native extensions built from source**, not downloaded as prebuilt packages. Reason: no
  GitHub token needed, no dependency on a third-party package source. The finished files are
  outside the repo (about 45 MB, they can be rebuilt at any time).

## 2026-12-06 – Take over Wholphin completely, then rebuild

- Henrik's choice. Wholphin `v1.1.2` is brought into the repo as a whole with its Git history and
  first runs unchanged under its own name. Then it is rebuilt step by step.
- Reason: Wholphin is a single Android module with about 93,000 lines, logic and UI tightly
  interwoven (numbers in `wholphin-base.md`). This way the app runs on every day, and the player
  does not have to be solved anew.
- Version `v1.1.2` instead of the development state: this version runs on the stick and has been
  measured.
- With history instead of as a copy: new Wholphin versions can be merged in with `git merge`
  (1.2.0 for Jellyfin 12 is announced for December 2026), and the origin of every line stays
  traceable. Wholphin's files carry no copyright header lines.
- Consequence: the folder `app/` and the Kotlin package `com.github.damontecres.wholphin` stay,
  only the external package ID becomes `app.chilifin`. Wholphin files are moved as little as
  possible.
- Rejected: rewriting and only taking parts (nothing runnable for a long time, player bugs to be
  solved again).
- This refines "New project with Wholphin code instead of a fork" (below): own repo and own name
  stay. The split for the PC only comes in Phase 3, though, not from the start.

## 2026-12-06 – On the TV 1:1 first, wishes later

- Henrik's choice. ChiliFin starts on the TV as the Wholphin state. Change requests are collected
  in `wishes.md` as soon as Henrik notices something.
- After the TV base comes the phone app, because Wholphin is missing there entirely. TV wishes run
  alongside.

## 2026-12-06 – Scope of the phone app

- Henrik's choice: watch on the go, download for offline, remote-control the TV.
- Order by effort: browse and play at home, on the go, remote control, download last (Wholphin
  has no code for that).
- The phone UI is first built in the same Android module as the TV UI (one app for both, switch
  at startup). Reason: no Wholphin file has to be moved. To be confirmed with an experiment at the
  start of Phase 2.

## 2026-12-06 – Keep publishing possible

- Henrik's choice. ChiliFin is built for Henrik, but a later publication should not be blocked.
- Therefore: neutral package ID `app.chilifin`, own icon, no private data (addresses, names,
  keys) in the code.
- Needed before a publication: check trademark registers, secure domains, make the source code
  accessible to all recipients (GPL obligation when distributing), clarify the license question
  around the Jellyfin SDK (`wholphin-base.md` → "Licenses").

## 2026-12-06 – Name "chillfin"

- Henrik's choice out of several proposals.
- Checked on 2026-12-06: no GitHub repo of this name, no app in the Play Store and in the
  App Store (DE, US), web search only shows the fish "Chillfin Trout" from Zelda (game item,
  not an app). Domains `chillfin.de` and `chillfin.app` free, `.com` (since 2007) and `.org`
  (since 2023) registered by others.
- Not checked: trademark registers (DPMA, EUIPO). The TMview database rejects automated
  queries. Check by hand before a store publication.
- Rejected: "couchfin" (since 2026-12-02 a Jellyfin TV app with the same name on GitHub,
  `chengkangzai/couchfin`), "qualle" (project series "Quallenkino" in the same environment).

## 2026-12-06 – Kotlin Multiplatform with Compose

- An app runs smoothest in the language of its system. For Android and Fire TV that is Kotlin
  with Compose; Wholphin uses exactly that and runs on the stick at 60 frames per second.
- Kotlin Multiplatform additionally allows a PC application (Compose Desktop) from the same
  codebase, without losing performance on Android.
- **Refined on the same day:** until Phase 3, ChiliFin is a pure Android project (the
  Wholphin state taken over). Kotlin Multiplatform only comes with the PC application
  (`plan.md`, Phase 3).
- Rejected: Flutter (Moonfin, Fladder). Runs everywhere, but draws with its own engine;
  Moonfin ran on the stick at only 30 frames per second. Whether that is due to Flutter or to
  Moonfin's permanent animation has not been measured separately. React Native (Streamyfin): own
  TV variant, JavaScript bridge. A separate language per device: unnecessary as long as no Apple
  device is added.

## 2026-12-06 – New project with Wholphin code instead of a fork

- Wholphin is built for Android only. A fork would later have to be restructured for the PC; a
  new Multiplatform project into which Wholphin code is taken over is split correctly from the
  start.
- Consequence: Wholphin updates are not taken over automatically, but by hand when needed.
- **Refined on the same day** (above, "Take over Wholphin completely, then rebuild"): own repo
  and own name stay. But the code comes as a whole with history, and the split for the PC only
  follows in Phase 3. This way updates can be merged in with `git merge`.

## 2026-12-06 – Order Android, PC, browser

- First Fire TV and phone, then the PC application, browser last.
- Browser for now Jellyfin Web: according to JetBrains, Compose in the browser is still beta (as
  of Compose Multiplatform 1.13), video can only be embedded there through workarounds, Jellyfin's
  Kotlin SDK does not run in the browser, and browsers do not play many formats directly (the
  server has to transcode). On the PC an own application with mpv is therefore better.

## 2026-12-06 – License GPL-2.0

- Follows from taking over Wholphin code. Private use without obligations; when distributing,
  the source code must be included.

## Background

Henrik has been using Wholphin on the Fire TV since 2026-11 and finds it better than the official
Jellyfin app. Wholphin does not run on the phone (remote control only). Moonfin 3.1.1 (all
devices) was tested from 2026-12-05: okay, but Wholphin stays better. This led to the wish for
an own app with the parts Henrik likes, on all devices.
