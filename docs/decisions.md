# Decisions

Newest at the top. Every decision with date, reason and rejected alternatives.

## 2026-12-06 – Download for offline on the phone (step 2.7)

Henrik set: per download "Original" (file as on the server) or "Smaller" (server transcode,
about 4 Mbit/s, at most 1080p); storage in the app's external files folder, no upper limit, a
warning when space runs short. Decisions of the agent in step 2.7, reversible:

- **"Smaller" is a progressive MPEG-TS transcode** (`/Videos/{id}/stream.ts`, `static=false`,
  H.264 video 3.8 Mbit/s plus AAC 192 kbit/s, max 1920×1080), written to one file. Reason: Media3
  can seek in a TS file without an index (binary search over the timestamps), and the server
  delivers it in one request. Checked with the test account: a 4.1-minute episode came out as
  128 MB, 1280×720 H.264 + AAC 2.0 at 4.1 Mbit/s, in under 20 s. Rejected: fragmented MP4 or MKV
  from the transcoder (no index, not seekable in Media3); Media3's HLS `DownloadManager` (own
  database and cache format next to the JSON store, much more code); a server-side "sync/convert"
  job (the server's API has no such endpoint, checked in its OpenAPI on 2026-12-06). The size shown before the choice is bitrate × runtime
  (plus 4 % TS overhead); if the source has a lower bitrate, its bitrate is used.
- **"Smaller" cannot resume, "Original" can.** The transcode answers without `Range`; an
  interrupted "Smaller" download starts over. "Original" (`/Items/{id}/Download`) continues
  from the `.part` file with a `Range` request (server answers 206).
- **The transcode uses its own device id** (`<device id>-download`). Reason: Jellyfin ends the
  transcode jobs of a device when that device starts a new playback; with the same id, watching
  something online would cut off a running download.
- **Own JSON store, not Wholphin's Room database** (`filesDir/chillfin/downloads.json`, written
  atomically via a temp file). Holds title, series, season, episode number, description,
  runtime, files, subtitles, state and local progress; images are saved next to the video.
  Reason: no migration in Wholphin's schema, no conflict on Wholphin merges, a few hundred
  entries at most. Rejected: new Room entities in Wholphin's database (schema version and
  migrations in Wholphin files).
- **Wi-Fi only by default**, switchable in the phone settings ("Download over mobile data").
  WorkManager waits for an unmetered network; the Downloads page says "Waiting for Wi-Fi".
  Reason: an episode as "Original" is often 1–4 GB; on mobile data that is expensive and easy to
  trigger by mistake. Rejected: ask every time (annoying), always allowed.
- **Downloads run as WorkManager foreground work**, one after the other, with a progress
  notification (channel "Downloads", low importance). Network errors retry up to three times
  with exponential back-off, then the entry shows "Failed" with "Try again". Limits accepted:
  Android 12+ refuses a foreground start from the background (the work then runs without
  notification); Android 15 limits `dataSync` foreground services to 6 hours per day.
  Notification permission is asked on Android 13+ when the first download starts; without it the
  download still runs.
- **Subtitles:** external subtitles are downloaded as files for both choices. For "Smaller" also
  embedded text subtitles (SRT, ASS/SSA, WebVTT…) are extracted by the server as separate files,
  because the TS transcode does not carry them. Image subtitles (PGS, VobSub) are only in the
  "Original" file; for "Smaller" the dialog says so. Rejected: burning in one subtitle (fixes the
  choice at download time and needs a full video re-encode).
- **The offline player is separate from Wholphin's `PlaybackViewModel`** (Media3 from Wholphin's
  `PlayerFactory`, same decoders), with the phone player's look (shared `SpielerFlaeche`). Audio
  and subtitle choice via Media3 track selection; sideloaded subtitle files. Reason: Wholphin's
  ViewModel needs the server for every step (playback info, reporting). **No live session
  reporting while playing a local file**, only the position afterwards; Henrik's "now playing"
  on the server does not show offline playback.
- **A downloaded item is always played from the local file**, also when online. Reason: no
  traffic, no transcode, same behavior everywhere. The start position is the newer one of local
  and server position (`startPosition`).
- **Progress sync: last write wins by timestamp, a newer server position is never overwritten.**
  Each local change stores position, watched flag and time, and marks it as "to send". The sync
  (WorkManager, needs a network) reads the server's `lastPlayedDate` first: if it is newer than
  the local change, the server state is taken over locally; otherwise the local state is sent
  (`updateItemUserData` with position and `lastPlayedDate`, or `markPlayed` at ≥ 90 %).
  Positions under 5 % count as 0. Risk: the rule compares the phone's clock with the server's; a
  phone clock running several minutes wrong can decide wrongly. Rejected: always send (would
  overwrite progress made on the TV in the meantime), always keep the server (offline progress
  would be lost).
- **App start without server:** if the server is not reachable at start and there are finished
  downloads, the phone shows the Downloads page with "Connect" instead of Wholphin's server list.
  Before sign-in there is a "Downloads (offline)" button. Reason: Wholphin's start sends an
  offline app to the server list, which would hide the downloads. Implemented in the phone UI
  only; Wholphin's start logic is unchanged.
- **One Wholphin file changed: `AndroidManifest.xml`** (marked `chillfin:`): permissions
  `FOREGROUND_SERVICE` and `FOREGROUND_SERVICE_DATA_SYNC`, and WorkManager's
  `SystemForegroundService` with `foregroundServiceType="dataSync"`. Android 14+ requires the type
  for a foreground service. The TV never starts this service.
- **Season download** is a button above the episode list; it queues all episodes of the season
  that are not virtual and not downloaded yet, with one choice (Original/Smaller) for all.
- **Times from and to the SDK are converted in the phone's time zone.** The Jellyfin SDK (1.7.1)
  models `DateTime` as `LocalDateTime` and its serializer reads and writes it in
  `ZoneId.systemDefault()`, not in UTC. The first version converted with `ZoneOffset.UTC`; in
  the emulator (Europe/Berlin) the `lastPlayedDate` sent arrived one hour too early, so a newer
  local position could lose against the server. Fixed with `sdkZeitInMs`/`msInSdkZeit`, a unit
  test serializes with the SDK's own `DateTimeSerializer` and checks both directions.
- **"Smaller" often gains little.** The server only re-encodes when the source is above the
  target bitrate; a source below 4 Mbit/s is remuxed (`-codec:v copy`) and comes out about as
  large as the original (checked: 221 MB against 217 MB estimated for a 2.9 Mbit/s episode). The
  dialog then says "This file is already below 4 Mbit/s, so it hardly gets smaller" instead of
  the usual hint (rule: "Smaller" is less than 90 % of "Original"). Rejected: hide "Smaller" in
  that case (the TS file still has the extracted text subtitles and a single audio track, which
  can be wanted).
- **The offline player gets its own ViewModel store per title** inside the offline area
  (`EigenerViewModelSpeicher` in `HandyDownloadSeite.kt`). Reason: the offline area runs before
  sign-in, outside Navigation3, so `hiltViewModel()` would hand the second title the first
  title's ViewModel (and its released player). Rejected: a `key` on the ViewModel (the old
  players would stay in memory until the activity ends).
- **The waiting row names the reason:** "Waiting for Wi-Fi" when mobile data is not allowed and
  the phone is on mobile data, "Waiting for a network" without any network. The page listens to
  network changes (`registerDefaultNetworkCallback`) while it is shown. Changing the setting
  "Download over mobile data" re-queues the work with the new constraint (`REPLACE`), so it
  starts at once; a download already running is restarted by that ("Original" continues from
  its `.part` file, "Smaller" starts over).

## 2026-12-06 – Phone player and quality per network (steps 2.4 and 2.5)

Decisions of the agent in steps 2.4 and 2.5, reversible:

- **The player is a page of the phone navigation** (`HandyZiel.Abspielen`) and reuses Wholphin's
  `PlaybackViewModel` unchanged in its logic. While it is open, the phone page also puts a
  `Destination.Playback` onto Wholphin's `NavigationManager` and removes it again; the phone
  player closes as soon as that entry is no longer on top. Reason: the ViewModel calls
  `navigationManager.goBack()` at the end without a next episode, on a STOP command from the
  server and when the app returns (`MainActivity.onRestart`); this way all three close the phone
  player without changing Wholphin. Rejected: a second, own playback ViewModel (duplicates
  reporting, segments, next up, track selection); a separate activity (the services need the same
  `AppCompatActivity`).
- **Limit per network as a field `maxBitrate` in `Destination.Playback`** (default `null` = the
  TV setting, as before). Two marked lines in Wholphin (`Destination.kt`,
  `PlaybackViewModel.init`). Rejected: writing the limit into the TV's playback preference
  before every start (changes the TV setting and races with it); `changeMaxBitrate` after the
  start (first loads the stream with the wrong limit, then restarts it).
- **The two limits are global per device** in Wholphin's key-value store
  (`chillfin_handy_max_bitrate_wifi`, `_mobile`), not per user. Henrik is the only real user of
  the phone. Rejected: per user in the user preferences (proto change in Wholphin code).
- **Network rules** (`netzArt`): no network or cellular → mobile; unmetered → Wi-Fi; a VPN on
  top of Wi-Fi or Ethernet → Wi-Fi (to be safe in case the VPN network does not carry the
  unmetered flag; not checked with Tailscale on the S25);
  everything else, e.g. a metered Wi-Fi hotspot of another phone, → mobile. The network is read
  once at the start of playback; switching networks during playback keeps the limit. Rejected:
  only `TRANSPORT_WIFI` (a phone hotspot would count as Wi-Fi); following network changes during
  playback (restarts the stream, can come later if needed).
- **"Unlimited" is sent as `Int.MAX_VALUE`**, because 0 or no value would make the
  `PlaybackViewModel` fall back to the TV setting (Wholphin default 100 Mbit/s). The list of choices is Wholphin's bitrate list plus "Unlimited".
- **Leaving the app stops playback**, as on the TV (`LifecycleStartEffect` → `release`, progress
  is reported). Background audio and picture-in-picture are not part of this step.
- **Controls:** fade out after 4 s while the video runs (not while a menu is open or the time bar
  is dragged); double tap left/right jumps ±10 s; the fullscreen button switches orientation;
  in landscape the system bars are hidden. Rejected: always-visible controls, gestures for
  volume and brightness (not asked for).
- **Icons as vector drawables** copied from Material Symbols (Apache-2.0) instead of the
  `material-icons-extended` library (large, only five icons needed).

## 2026-12-06 – PC player: mpv render API, Compose draws the frame (step 3.1)

Decision of the agent from the experiment in step 3.1 (numbers: `plan.md`,
"Step 3.1, as it went"). Reversible, the real player comes with steps 3.2/3.3.

- **mpv's render API hands every frame over as pixels in memory; Compose draws it in a normal
  `Canvas`.** Controls, menus and dialogs are ordinary Compose UI on top. Checked on Linux:
  translucent controls over the running video, play/pause and seeking work, also with a
  Jellyfin stream.
- **Main path: OpenGL render API (a)** in an own offscreen OpenGL context (hidden GLFW window on
  Windows and Linux/X11; EGL without a window as a Linux option), read back with
  `glReadPixels`. Reason: about a third of the CPU of the software path (1080p30: 25–28 % instead
  of 66–78 % of one core, 1080p60: 40–50 % instead of 135–141 %).
- **Fallback: software render API (c).** No OpenGL at all, so it runs wherever libmpv runs
  (driver trouble, remote desktop, VMs). Both paths share the same hand-over to Compose, so the
  switch is one setting.
- **Skia's own context is not used** (true zero copy). Compose has no public API for it, and on
  Windows Skia draws with Direct3D, not OpenGL. The copy costs one read-back per frame; an
  asynchronous read-back (PBO) is the next optimization if needed.
- **Bindings with JNA** (LGPL-2.1/Apache-2.0), written from mpv's client API headers (ISC).
  OpenGL calls through LWJGL (BSD-3). No code from other players taken over. Rejected for now: Java's
  FFM API (Panama); in Java 21 it is still a preview (`--enable-preview`), final only from
  Java 22. Can replace JNA later without changing the design.
- **libmpv licenses:** Ubuntu's build and, as far as known, the usual Windows builds (shinchiro
  on SourceForge) are built with GPL parts (GPLv2 or later). That fits chillfin's GPL-2.0. An LGPL libmpv (`-Dgpl=false`)
  is only needed if chillfin should ever not be GPL.
- **Rejected: mpv draws into its own native window (`wid`, b).** Easiest to build, but Compose
  UI cannot be drawn over a heavyweight window: the controls were completely hidden, also with
  `compose.interop.blending`. Workarounds (a second transparent window for the controls) cost
  more than (a).
- **Separate Gradle build in `desktop/`** for the prototype, so the Android build stays
  untouched until step 3.2 decides on the shared module.

## 2026-12-06 – Repository public, scope of the remaining work

Henrik's choices at the start of the run "work through all open items":

- **The GitHub repository is public** since 2026-12-06 (before: private). Checked before the
  switch: no secrets in the history (`gitleaks` over all commits). Henrik accepted that the docs
  name LAN addresses, the tailnet host name and the main PC's name, and that the README
  screenshots show titles of his library; all of that stays in the history. New screenshots for
  the repo use neutral content. GitHub Actions stay off.
- **Scope:** Phase 2 completely (2.4 to 2.7 plus the small leftovers of 2.2/2.3) and Phase 3
  completely (3.1 to 3.3), Windows only as a build; Henrik tests it on his Windows himself.
- **Download for offline (2.7):** the user chooses per download between "Original" and a smaller
  version transcoded by the server. Stored in the app's own storage (removed on uninstall), no
  fixed upper limit, a warning when space runs short. Rejected: always original (4K files of
  20 to 60 GB), always transcoded (load on the server every time).
- **Quality per network (2.5):** adjustable in the settings. Defaults chosen by the agent: Wi-Fi
  without limit (direct play), mobile data at most 8 Mbit/s.
- **Phone player (2.4):** built right away with the usual layout (play/pause and ±10 s in the
  middle, time bar at the bottom, audio and subtitles at the top, "Skip intro" and "Next
  episode" buttons). No draft round; Henrik judges the finished player.
- **Fire TV Stick:** may be woken for installing, testing and measuring while it is in standby
  (Henrik not watching), even if the TV turns on via HDMI-CEC. Tests under the test account,
  afterwards back to Henrik's account and back to standby.
- **GitHub:** branch push and pull request are approved for this run; merging only after
  Henrik's yes.
- **Test builds for the S25** go onto the download page in the tailnet (`~/chillfin-public`),
  always the newest state.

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

## 2026-12-06 – Phase 1: how chillfin differs from Wholphin

Decisions of the agent while implementing Phase 1, all reversible. Details and places in the
code: `wholphin-base.md` → "What changes for chillfin".

- **Version number without Git tags.** `versionCode` is the number of commits, `versionName` has
  the form `1.1.2-0-g<commit>`. Reason: `repo-sync` does not transfer tags; with Wholphin's
  method a clone without tags does not build at all. Rejected: the number of commits in the
  middle of the name (`1.1.2-1975-g…`). Wholphin reads this number to apply adjustments after an
  update. A large number would skip them.
- **Update check, release notes and launcher tiles are off, via build switches.** No new setting
  in the app. Reason: the update check points to Wholphin's releases and would want to install
  Wholphin over chillfin. The "Continue watching" tiles would otherwise exist twice (Wholphin
  already writes them). A build switch changes two lines in Wholphin's files, a setting many.
- **Own client name on the server ("chillfin").** This way chillfin shares no server-side
  settings with Wholphin and cannot change anything there. Consequence: what is stored on the
  server under "Wholphin" is not taken over by chillfin automatically. For Henrik that is only
  the list of series removed from "Continue watching"; it was copied once on 2026-12-06
  (`plan.md`, "Step 1.12, as it went").
- **Icon and banner are provisional:** dark background, turquoise open ring with a play triangle,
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
  only the external package ID becomes `app.chillfin`. Wholphin files are moved as little as
  possible.
- Rejected: rewriting and only taking parts (nothing runnable for a long time, player bugs to be
  solved again).
- This refines "New project with Wholphin code instead of a fork" (below): own repo and own name
  stay. The split for the PC only comes in Phase 3, though, not from the start.

## 2026-12-06 – On the TV 1:1 first, wishes later

- Henrik's choice. chillfin starts on the TV as the Wholphin state. Change requests are collected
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

- Henrik's choice. chillfin is built for Henrik, but a later publication should not be blocked.
- Therefore: neutral package ID `app.chillfin`, own icon, no private data (addresses, names,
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
- **Refined on the same day:** until Phase 3, chillfin is a pure Android project (the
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
