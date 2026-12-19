# ChiliFin

Henrik's Jellyfin client for Fire TV, Android phones, PCs and browsers. Your server holds the library,
accounts and viewing history. ChiliFin provides the interface and player.

## Status on 2026-12-19

On first launch, choose the interface language before connecting to Jellyfin.
All four clients offer [the same 42 language and region choices](i18n/languages.json)
and suggest the closest match to your device. You can change this locally later
without changing which audio tracks or subtitles you get.

- **Fire TV** runs alongside Wholphin under `app.chilifin`. Earlier builds reached 60 frames per
  second when scrolling on the Stick. In builds after 2197, go to Settings → About →
  Check for updates and choose Install now. If Fire OS asks, allow ChiliFin under
  My Fire TV → Developer options → Install unknown apps. If Developer options is hidden,
  select the device name seven times under My Fire TV → About
  ([Amazon instructions](https://developer.amazon.com/docs/fire-tv/connecting-adb-to-device)).
  Return to ChiliFin and check again if the app restarted.
  Confirm the update in the system installer. Your accounts and settings stay in place.
  The [device checklist](docs/development.md#device-checklist) covers playback, progress and performance.
- **Android phones** use the same APK with a touch interface, offline
  downloads, playback quality by network and a remote for the TV. The local build keeps audio
  playing when the screen is locked. Galaxy S25 Ultra testing is open.
- **PC** uses Compose Desktop and mpv. It supports multiple accounts, a local PIN, Quick Connect,
  library filters, favorites, playlists, episode transitions, remote control and offline playback.
  Local playback and fullscreen
  controls were tested in a Windows 11 VM with software rendering. Windows hardware
  decoding and audio still need a device test.
- **Browser** runs as a [standalone web app](docs/browser.md). From a fresh checkout with
  Node.js 22 and JDK 21, run `cd browser && npm ci && npm run build && npm start` and open the local
  address printed by Vite. Enter the Jellyfin server address at sign-in.
- **Colors** follow the same Jellyfin account across phone, TV, PC and browser once you pick a theme.
  Choose it under Settings → Appearance on the phone, Settings → Interface → Application
  Theme on TV or Account → Color theme on PC.
- **Playback** uses [one set of rules](docs/player.md) across the four interfaces. Selecting
  a skip interval, shortcut, language or next-episode behavior updates that Jellyfin account.
  Volume, decoding, quality and data limits stay on each device. The
  [client comparison](docs/client-parity.md) lists which features each interface exposes.

For installable builds see the [latest release](https://github.com/henrik092/chilifin/releases/latest).

Version 1.2.0 adds folder browsing and chapter playback for home videos across all four
clients. Standalone recordings keep their wide thumbnails alongside movie posters.
In the browser, choose rows or a list on Home and clear a rewatch from Continue watching
without losing its watched status. On phones, swipe on the right side of the player to
adjust volume in five-percent steps. TV and phone keep repeated videos in playlist order.
All clients can use a second audio language when the first is unavailable.
Desktop and web support the Back and Forward mouse buttons.

Version 1.1.1 keeps saved sign-ins out of new Android backups, protects
PIN-locked accounts in recovery copies on desktop and in the browser,
and checks the source commit of all six release packages.

Version 1.1.0 shares player preferences across TV, phone, desktop and browser.
Desktop adds offline downloads, account switching, playlists and Seerr requests.
The browser remembers the audio language you select for a series and can save
external text subtitles with original downloads.

On Linux and Windows, set each skip to 5–60 seconds in Account → Playback.
A single click toggles playback. A double-click toggles fullscreen.
Use the minimize button in fullscreen or press Ctrl+M. A configured
[Linux menu launcher](docs/development.md#pc-application-steps-31-to-33) checks for updates
in the background and activates them on a later start.

In the browser, click the video to play or pause. Double-click to enter or leave
fullscreen without changing playback. After rapid seeks, the browser sends the
latest waiting position before reporting that playback stopped.

On Android, set forward and backward skips independently from 5 to 60 seconds.
In the phone player, swipe vertically on the left for brightness or on the right
for media volume. In a queue, Next sits between forward skip and playback speed.
If you pause a video and go Home, reopen ChiliFin on the same account within
12 hours and press Play to continue. Back closes an open panel, then leaves landscape
on the phone before it closes the player.

ARM64 phones can get [updates via F-Droid](docs/development.md#f-droid).
Once F-Droid installs ChiliFin or an update, it takes over automatic checks.
The manual GitHub check stays available.
See the [plan](docs/plan.md) for what has been tested on each platform.

## Logo

A red chili on the dark background `#0F1419` (decision: `docs/decisions.md`, 2026-12-06). App
icon and TV banner:

![ChiliFin app icon and TV banner](docs/images/logo/chilifin-overview.svg)

## Screenshots

Phone UI (design "Overview", dark, Material 3), from the Android emulator: home page, series
page, search, library:

![Phone UI: home page, series page, search results and library grid](docs/images/phone-overview.jpg)

In landscape the bottom bar moves to the left:

![Home page in landscape with side bar](docs/images/phone-landscape.jpg)

TV UI based on Wholphin, from the Android TV emulator:

![TV home page with hero and continue watching row](docs/images/tv-home.jpg)

Titles, posters and descriptions come from the own Jellyfin server; their language follows the
server's metadata settings.

## Documentation

| File | Content |
|---|---|
| [`docs/plan.md`](docs/plan.md) | Phases, steps, acceptance, risks, what is open on Henrik's side |
| [Player](docs/player.md) | Controls, synced settings, device settings and tests |
| [Current client comparison](docs/client-parity.md) | Feature coverage, code links and remaining differences |
| [Original inventory](docs/feature-inventory.md) | Starting point at `4c755367` |
| [`docs/decisions.md`](docs/decisions.md) | what has been decided and why |
| [`docs/wholphin-base.md`](docs/wholphin-base.md) | Analysis of Wholphin: structure, what changes, merging updates, licenses |
| [`docs/wholphin-review.md`](docs/wholphin-review.md) | Last upstream review, early fixes and changes to check before a release |
| [`docs/development.md`](docs/development.md) | Build environment, emulator, Fire TV, measuring, signing |
| [`docs/wishes.md`](docs/wishes.md) | Wish list |
| [`docs/jellyfin-connection.md`](docs/jellyfin-connection.md) | how an app talks to Jellyfin |

## Devices and order

| Phase | Device | Technology |
|---|---|---|
| 1 | Fire TV (bedroom, stick AFTKRT) | Wholphin 1.1.2 taken over completely: Kotlin, Compose for TV |
| 2 | Android phone (Samsung S25 Ultra) | Kotlin, Compose, touch; same logic as on the TV |
| 3 | PC application (Linux Mint, Windows) | Kotlin Multiplatform, Compose Desktop, player mpv |
| 4 | Browser | [React, TypeScript, Kotlin/JS, Jellyfin SDK, HTML video and HLS](docs/browser.md) |

## Base and license

[Wholphin](https://github.com/damontecres/Wholphin) (GPL-2.0) is taken over as a whole and
rebuilt. That is why the whole project is under the **GPL-2.0** (`LICENSE`). Private use comes
with no obligations; whoever passes the app on must include the source code.
The origin stays traceable through the Git history that came along.

## Repo

- GitHub: `henrik092/chilifin` (public since 2026-12-06)
- T3 Box: `~/git/chillfin`, T3 project "chillfin"
- Main PC: `~/git/chillfin`, T3 project "chillfin" (set up 2026-12-06)
- Updates arrive every 5 minutes via `repo-sync`. Submit changes through pull requests, see `AGENTS.md` → "Git"
