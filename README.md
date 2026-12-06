# ChiliFin

Henrik's own Jellyfin client. Goal: an app that feels as smooth on the Fire TV as Wholphin, plus
a touch view for the phone and later a PC application. Content, accounts and watched state stay
on the own Jellyfin server; the app is only the interface and the player.

**Status 2026-12-06:** Wholphin 1.1.2 has been taken over with its history and runs under its
own name (since 2026-12-06 ChiliFin, package `app.chilifin`) in the emulator and on the Fire TV
Stick next to Wholphin: sign in, browse, play. Measured on the stick, ChiliFin is as smooth as
Wholphin (60 frames per second). Phase 2 is built: the same build shows its own touch UI on
phones (sign in, home page, libraries, movie and series pages, search, player, remote control of
the TV, downloads for offline; English and German), checked in the emulator and, for remote
control, on the stick; the test on Henrik's phone is open. Builds run on the T3 Box and on the
main PC. Phase 3: a PC application (Compose Desktop, mpv) signs in, browses and plays with
progress on Linux; Windows and a real desktop are not tried yet (`docs/plan.md`, phase 3).

## Screenshots

Phone UI (design "Overview", dark, Material 3), from the Android emulator:

<p>
  <img src="docs/images/phone-home.jpg" width="200" alt="Home page with continue watching card, library chips and rows">
  <img src="docs/images/phone-series.jpg" width="200" alt="Series page with season tabs and episode list">
  <img src="docs/images/phone-search.jpg" width="200" alt="Search results grouped by shows and episodes">
  <img src="docs/images/phone-library.jpg" width="200" alt="Library grid with posters">
</p>

In landscape the bottom bar moves to the left:

<img src="docs/images/phone-landscape.jpg" width="600" alt="Home page in landscape with side bar">

TV UI (Wholphin's interface, unchanged), from the Android TV emulator:

<img src="docs/images/tv-home.jpg" width="600" alt="TV home page with hero and continue watching row">

Titles, posters and descriptions come from the own Jellyfin server; their language follows the
server's metadata settings.

## Documentation

| File | Content |
|---|---|
| [`docs/plan.md`](docs/plan.md) | Phases, steps, acceptance, risks, what is open on Henrik's side |
| [`docs/decisions.md`](docs/decisions.md) | what has been decided and why |
| [`docs/wholphin-base.md`](docs/wholphin-base.md) | Analysis of Wholphin: structure, what changes, merging updates, licenses |
| [`docs/development.md`](docs/development.md) | Build environment, emulator, Fire TV, measuring, signing |
| [`docs/wishes.md`](docs/wishes.md) | Wish list |
| [`docs/jellyfin-connection.md`](docs/jellyfin-connection.md) | how an app talks to Jellyfin |

## Devices and order

| Phase | Device | Technology |
|---|---|---|
| 1 | Fire TV (bedroom, stick AFTKRT) | Wholphin 1.1.2 taken over completely: Kotlin, Compose for TV |
| 2 | Android phone (Samsung S25 Ultra) | Kotlin, Compose, touch; same logic as on the TV |
| 3 | PC application (Linux Mint, Windows) | Kotlin Multiplatform, Compose Desktop, player mpv |
| 4 | Browser | open; until then Jellyfin Web |

## Base and license

[Wholphin](https://github.com/damontecres/Wholphin) (GPL-2.0) is taken over as a whole and
rebuilt. That is why the whole project is under the **GPL-2.0** (`LICENSE`). Private use comes
with no obligations; whoever passes the app on must include the source code.
The origin stays traceable through the Git history that came along.

## Repo

- GitHub: `henrik092/chilifin` (public since 2026-12-06)
- T3 Box: `~/git/chillfin`, T3 project "chillfin"
- Main PC: `~/git/chillfin`, T3 project "chillfin" (set up 2026-12-06)
- Sync: automatically every 5 minutes via GitHub (`repo-sync`), see `AGENTS.md` → "Git"
