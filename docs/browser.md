# ChiliFin in the browser

The browser is a standalone application in [browser/](../browser/).
It needs a Jellyfin server. It has no application backend, embedded credentials or dependency
on a running Android or desktop app.

## Run locally

Use Node.js 22.12 or newer in the 22.x line, npm and JDK 21. The first build needs
access to the Gradle distribution and Kotlin dependencies. The repository wrapper builds
[the shared player](player.md) for JavaScript without the Android SDK. Start at the repository root.

```sh
cd browser
npm ci
npm run build
npm start -- --host 127.0.0.1 --port 4173 --strictPort
```

Open [the local app](http://127.0.0.1:4173/) in a current Chromium browser **on the same
machine**. Use the same hostname and port each time. Enter the Jellyfin base URL including
any path prefix. Sign in with a username and password or approve Quick Connect on an
already signed-in device. The top right account button opens settings and account switching.
Stop the local server with Ctrl+C. For development, `npm run dev` serves the sources without
installing an offline worker. Run it again after changing Kotlin sources. The build, dev
and test scripts regenerate the ignored module and TypeScript declarations in
`browser/src/generated/`. Use `npm run build` for distribution. A direct Vite build can
reuse outdated rules and carries the local build label.

The production build lives in `browser/dist/`. It targets the root of a dedicated origin.
`npm start` previews that build on the local machine. This repository change does not install
a persistent service. To use it on a separate phone, run the app on a trusted HTTPS origin
and use an HTTPS Jellyfin address. HTTP on a LAN address is not a secure context. An HTTPS
page cannot normally reach an HTTP Jellyfin server. The server or reverse proxy must allow
the app's origin, authorization headers, byte ranges and WebSocket upgrades. Browser policy
may also ask for local-network access. No public host, certificate or proxy was set up.

## Controls

Use the side rail on desktop and the bottom bar and **More** on phones. Home has library
chips, a featured title and a row editor. Choose **Rows** or **List** next to the editor.
The choice stays with this account in this browser. Swipe a row or use Left/Right on a
card. In a list use Up/Down. The **×** on a Continue watching entry resets its position
after confirmation, including under **See all**. It preserves the watched flag and the
media file. Jellyfin decides which positions qualify. For example, with server
thresholds of 5% and 90%, a five-hour recording needs 15 minutes of progress
to appear and can leave the list near the end. Select **All** to see entries
from every library.

Press `/` to search. Browser Back and Escape return to the previous page.
Click the picture to play or pause. Double-click to enter or leave fullscreen while
keeping the current playback state. On touchscreens tap for controls or double-tap
near either edge to seek. Use Space or K for play/pause. Left or J goes back 10 seconds
and Right or L goes forward 30 seconds by default. Change the steps and eight letter
keys in Settings. Page Up and Page Down navigate chapters. Escape closes one layer
at a time. Firefox can leave fullscreen before the menu receives Escape. See
[all controls](player.md#controls) for the other keys and touch behavior.

Home video libraries show one folder level at a time. Open a folder or mixed
photo album to browse its recordings. Searches and filters also reach inside
subfolders. Select a video to play or resume it, or use its **Details** button
to see chapters and choose a starting point. Chapter times work even without
preview images.

Choose an audio track during online playback to remember its language for that series
and account in this browser. If a dub is missing, the player tries it again on the next
episode. This requires a series ID and language tags. Changing **Audio language** in
Settings resets the saved series choices. Converted MP4 downloads preselect the saved
series language too. **Second audio language** covers files
without the first language. With **Server default** and no manual choice,
the queue keeps the language of the first episode that offers multiple languages
within the same series.

## Comparison with phone and Linux

The [current comparison](client-parity.md) details the four interfaces. The
[original inventory](feature-inventory.md) documents the starting point.

| Area | Browser behavior | Limits or differences |
|---|---|---|
| Identity | Saved server/account pairs, password, Quick Connect in both directions, optional PIN, switch, logout, expiry on HTTP 401 | Enter an address instead of native UDP discovery. Browser storage belongs to one profile and origin. |
| Home and browse | Continue watching, next up, latest by library, reorder or hide rows, see all, title search and recent searches, favorite and history pages, library filters, sorting, letters, genre and studio views | Home layout, recent queries and filter choices are local. No native home removal list or long-press action sheet. |
| Details | Movies, shows, seasons, episodes, watched state, favorites, people, collections, playlist creation/add/remove/filter/order, shuffle, versions, chapters, extras, local trailers and related titles | Actions live on details. No deletion of server media. No external player launch. |
| Playback | HTML media, HLS.js, audio and subtitle selection, selectable bitrate and resolution, media information, network preference, seek thumbnails where provided, chapter markers, skip controls, speed, zoom, volume, fullscreen, picture-in-picture and Media Session | Conservative direct-play profile for H.264/AAC MP4 and common audio files. Other codecs can need transcoding. Text delay applies to converted external cues. Burned-in captions cannot be restyled. No guarantee of background playback or PiP on a particular OS. |
| Episodes | Series lookup, previous/next, automatic countdown, cancel, and Still watching after 2, 3 or 5 episodes or off | Browsers can require a user gesture for autoplay or remote play. |
| Preferences | Interface language (all TV locales), preferred tracks, captions, skip behavior and duration, quality and automatic next episode. Nine account colors shared with phone, TV and desktop | Network-specific limits depend on the browser exposing a cellular connection. [Playback preferences](player.md#account-settings) and the theme follow the account. Quality, caption styling and network limits stay local. |
| Remote control | Play on another session, pause, resume, stop, seek and supported navigation commands. Browser receives Play and Playstate over Jellyfin WebSocket | Same-account sessions only. Run one active player tab per saved sign-in. A suspended tab may disconnect. |
| Downloads | Single titles or a whole season. Original or converted video up to 720p, audio selection and optional burned-in subtitles for MP4. Offline restart, series queue, progress reconciliation and removal | Keep the tab open. Original plays only with browser-compatible tracks. No background transfer service or partial download recovery. |
| Seerr | Account-specific URL, separate sign-in, trending, search, details, season and 4K requests, availability and link to request management | Requires an existing Seerr browser session, credentialed CORS and cookies for in-app requests. Otherwise use the Seerr links. No in-app administration or editing existing requests. |
| Support | Text feedback to Jellyfin's client log endpoint on explicit submit. A reload shows the current release when online. The worker keeps the latest shell for offline starts | No automatic crash uploads, screenshots, native update installer, TV launcher integration or display refresh switching. Live TV, books and photos are outside the phone baseline. |

### Changing home rows and playlists

Removing a title from Continue watching clears its playback position after
confirmation. Removing a series from Next up also hides it until you watch
an episode again. To move a playlist entry on the server, choose Original
order and clear the filter. The arrows appear for editable entries only.

## Storage and progress

- Use only a trusted browser and Jellyfin server. Passwords are never saved by the app.
  Saved sign-ins keep a device token in local storage. Setting a local PIN encrypts the saved
  token with a PIN-derived key. The PIN is a convenience lock. It does not protect the
  downloaded files or browsing history from someone with local profile access. Sign out
  before leaving a shared device. Logging out removes the local sign-in and attempts server
  revocation. If disconnected, revoke the session in Jellyfin as well.
- For the same account on two addresses, enter the current PIN to keep both
  sign-ins when changing or removing the PIN. If you skip it, confirm which
  other sign-ins will be removed. Downloads and positions stay on this device.
  Sign in again through the original address in this browser profile and
  enter the new PIN if prompted to regain access.
- Browser-managed video and WebSocket requests can carry a token in the URL. Keep proxy
  query strings and request headers out of logs. Never share network traces or raw stream
  addresses. The worker caches a build-time allowlist of shell assets only.
- Each update or rollback installs a separate shell. While old tabs are open
  they can still load their assets. Cleanup only removes older shells once
  all tabs have closed. The new cache prefix protects the first update from
  1.1.1, even if the last tab reopens during installation.
- A season download offers only the missing episodes. It downloads one at a time.
  Cancelling or closing the tab preserves completed episodes. Restart the season to
  continue with the missing ones. Track selection applies to conversion.
- New originals also save external text subtitles from the chosen version as WebVTT.
  The player can switch them offline. The browser tries up to 12 tracks, prioritizing
  defaults and forced subtitles. Each track has a 2 MiB and 20 second limit, with
  8 MiB and 60 seconds for all tracks combined. Missing or invalid tracks are skipped.
  A converted MP4 may have one permanent subtitle. Original files saved before this
  change still play. Save a fresh copy to get the external text tracks.
- Wait for a download to finish before going offline. Reopen the same origin and choose
  Downloads. IndexedDB stores metadata. Files use the origin-private file system, with a
  separate Cache API store under random local keys when file access is unavailable. The browser
  can decline persistent storage or evict data. Removing a download leaves pending progress
  intact. Clearing site data removes sign-ins, downloads and unsent changes.
- Download sizes update locally up to four times a second. Refreshing saved titles runs
  separately from playback. A late server read cannot replace a pending local position.
  A title whose stop is still being sent can show its local checkpoint until the next sync.
- Start, progress and stop are serialized. While a report is in flight, newer progress,
  pause and seek updates replace the waiting position and pause state for that playback.
  The browser saves each position locally before queuing it. A local checkpoint survives
  failed requests. The app retries on reconnect, returning to the foreground and while open.
  A newer server timestamp wins. A positive resume point is kept when rewatching a played
  item. The app samples server UTC time when available and stores a fallback clock offset.
  Concurrent writers have no server-side compare-and-set. Forced tab termination can lose
  time since the last checkpoint. A browser without an open tab cannot continuously sync.
- The playback profile lives in Jellyfin display preferences `ChiliFin.Playback`,
  ID `default`. The client preserves local choices until a value is set for the account.
  It saves offline edits and compares all fields again before uploading and confirming
  them. See [conflicts and retries](player.md#synchronization-and-recovery).
- Colors use Jellyfin display preferences `ChiliFin.Theme`, ID `default`, fields `theme` and
  `changedAt`. Choosing a color queues a write even when it matches the local default.
  Stored choices refresh at sign-in, on foreground, on reconnect and every minute while visible.

## Verification

Run the following inside `browser/` after `npm ci`. The browser tests use the production build,
a temporary Chromium profile, intercepted synthetic Jellyfin and Seerr responses and an
FFmpeg-generated H.264 test clip. Install FFmpeg with libx264 and the three Playwright engines.
No Jellyfin credentials or household devices are needed.

```sh
npx playwright install chromium firefox webkit
npm run build
npm test
npm run e2e
npm run engines
```

The unit suite covers negotiation, HLS origin checks, track selection, progress ordering,
offline conflict resolution, repeated queue entries and theme merging. Browser cases cover
1440 × 900 and 390 × 844 touch, playback and seeking, language and switching, PIN restart,
revocation, favorites and filters, offline restart and replay, fullscreen episode transition,
the unattended limit, Seerr account changes and remote seek isolation. The tests also
cover a slow track change followed by a quality change, captions after an HLS reload,
overlapping segments, held keys, player focus after a click and the credits countdown.
`npm run engines` runs the Firefox and WebKit checks.

Both Playwright Firefox and WebKit passed the playback test on Linux. It uses two loopback
HTTP servers, a restricted CORS header list and the same generated clip. It checks login,
decoded video, start/progress/stop reception and download. Then it stops **both** servers,
reloads the production app, plays the saved file and removes it. This caught an extra
User-Agent header on Firefox fetch requests and unavailable file storage in the WebKit
test profile. The complete Chromium suite relies on interception and network emulation
that did not work reliably on these engines. The two HTTP tests have narrower coverage.

### Live acceptance on the T3 Box

Used ephemeral, muted Chromium profiles and only the designated Jellyfin test account on
12.4.0. No API key, personal login, library title, trace or credential file is in this repo.
The live tests selected known compatible and incompatible files by metadata. For playback
they pinned the resume row to the selected real item in the isolated test tab. Media,
negotiation, reports and independent user-data reads went to the real server.

| Check | Observation |
|---|---|
| Login and browsing | Password login, home, five libraries, filters, a series with 12 episodes and 60 search results. Inspected 390, 1180 and 1240 pixel views. No page-width overflow in those checks. |
| Direct Play | H.264/AAC, 1280 × 720, advancing decoded frames. After seek, pause and exit, stop returned 204 and the server stored about 166 s. |
| Transcoding | HEVC source, HLS video at 1920 × 1080. A longer episode stored about 166 s after exit. Changed audio from stream 1 to 2 and subtitles from 3 to 4, with positions retained on reload. Confirmed track selection in server reports, without listening to the audio. |
| Remote | Two isolated sessions of the test account. The narrow browser selected only the test receiver. The other browser played, paused and stopped via Jellyfin. |
| Offline | Both original and converted MP4 played at 1280 × 720 after an offline reload. Repeated conversion with alternate audio and a subtitle selected. Reconnecting after an offline seek stored about 187 s on the real server. |
| Cleanup | Reset probe positions, watched flags and play counts. The first play dates on previously untouched test titles remain in test-account history. Closed test sessions and temporary previews. |

Open checks include physical phone browsers, Safari, Firefox and WebKit with live Jellyfin, the real TV as a remote target,
mobile-data handoff, PiP and screen lock, visual subtitle accuracy, cross-device color propagation,
Quick Connect on a second real device, external subtitle providers, Seerr and feedback delivery.
No real requests, feedback submissions, library deletions or playlist edits were sent. The
independent code review used local sources, SDK types and unit tests. Follow-up fixes and the
browser runs are local implementation checks.
