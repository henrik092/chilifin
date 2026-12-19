# Wish list

What ChiliFin should do differently from Wholphin. Henrik decided on 2026-12-06: on the TV,
start 1:1 first and collect wishes as soon as he notices something.

New wish: one row in the table, with date and Henrik's words. It is only implemented after
Henrik's yes; for visible changes he sees drafts first.

## Henrik's wishes

| Date | Device | Wish | Status |
|---|---|---|---|
| 2026-12-19 | All clients | Show preview images above the seek bar by default, including on Fire TV. | [Seek previews](decisions.md#2026-12-19--seek-previews) also appear during TV remote skips when Jellyfin provides trickplay images. |
| 2026-12-19 | All clients | Offer the TV languages everywhere, suggest the device language before sign-in and remember the choice. | [First launch](decisions.md#2026-12-19--interface-language-before-sign-in) and the language settings share the same list. |
| 2026-12-19 | Releases | Make the rules for choosing major, minor and patch versions explicit. | The [release guide](development.md#choosing-the-next-version) applies the highest matching change across all four clients. |
| 2026-12-18 | PC, browser | Navigate back and forward with the mouse buttons like in a browser. | [Back and Forward](decisions.md#2026-12-18--back-and-forward-on-desktop-and-web) work across tabs, details and playback. |
| 2026-12-18 | All clients | I want every video in the same language on all devices. Prioritize, for example, German, then English, then the rest. | A [second audio language](decisions.md#2026-12-18--second-audio-language) follows the first one in the account settings. |
| 2026-12-18 | All clients | Give home videos their own folder and recording views, including chapters. Support future libraries too. | [Home videos](decisions.md#2026-12-18--home-videos) follow the library and item types. |
| 2026-12-17 | Phone | Change the volume swipe to always jump by 5% instead of 7%. | The right-hand swipe uses [five-percent steps](decisions.md#2026-12-17--five-percent-volume-steps-on-phones). |
| 2026-12-16 | All clients | Show videos like the recording in my screenshot in landscape. Keep actual movie posters upright. | [Video thumbnails](decisions.md#2026-12-16--video-thumbnails) use 16:9 in place of a poster frame. |
| 2026-12-15 | Browser | Offer a list below the banner and make it easy to remove videos from Continue watching. Check whether switching tabs can leave the row out of date. | [Home](browser.md#controls) supports both layouts and resetting a position. Other open tabs refresh after sync. |
| 2026-12-15 | All clients | Compare the two reviews after #68, address the findings and test on the bedroom Fire TV. | [Device checks and client support](client-parity.md#runtime-checks) cover dynamic colors, browser recovery and library actions. [Seerr and Wholphin](wholphin-review.md#december-15-2026) are prepared for the next merge. |
| 2026-12-14 | All clients | Save the security follow-up for the next regular update. | [Changes in 1.1.1](plan.md#security-in-111) cover Android backups, PIN protection and release checks. |
| 2026-12-13 | All clients | I want shortcuts, settings, clicking to play or pause and fullscreen to work consistently. Make one update for all the apps. | [Shared playback rules and account settings](player.md) are wired into the browser, desktop, phone and TV. See the [original inventory](feature-inventory.md) and [remaining differences](client-parity.md#remaining-gaps). |
| 2026-12-13 | Browser | "It randomly switches to Japanese instead of staying in English when I watch a new episode." | [Keep the audio language across episodes](browser.md#controls). |
| 2026-12-13 | Browser | Clicking into the video to pause should be fixed, but it still does not work. | The fix was live, but an open tab kept the previous build even after a reload. A reload now shows the current release. |
| 2026-12-13 | Releases | Check all pull requests and ship 1.0.5 after the browser progress fix merges. | The [release workflow](development.md#releases) covers Android, both desktop packages and the browser from the same commit. |
| 2026-12-13 | Development | Check the affected components and avoid repeating routine delivery tests. | [CI selection](development.md#continuous-integration) and [F-Droid verification](development.md#f-droid) distinguish publication from installation. |
| 2026-12-13 | TV and phone | Finish the server-switch checks left open after 1.0.4. | Start at Home after a successful server switch and keep the server list usable after removing the active server. |
| 2026-12-13 | Browser | Keep old progress updates from delaying the stop report after rapid skips. | Each playback keeps only the latest waiting position and pause state. |
| 2026-12-13 | Linux and Windows | Bring the new player controls to the PC and let me minimize in fullscreen. | Choose separate jumps in Playback, use Next before speed and minimize from the top bar or with Ctrl+M. |
| 2026-12-13 | PC | Keep the PC version up to date with every release. | Check both desktop packages and the installed Linux build. The Linux menu can catch up on launch. |
| 2026-12-13 | Browser | Click the video to play or pause and keep double-click for entering and leaving fullscreen. | Mouse controls work with the toolbar hidden. Touch gestures stay separate. |
| 2026-12-13 | Releases | Ship the new player features together. F-Droid is enough for the phone, keep the separate APK page unchanged. | Use the [release workflow](development.md#releases) with `--skip-phone-page` for 1.0.4. |
| 2026-12-13 | Phone | Return from Home through the app icon and press Play in the same video | Keep automatic picture-in-picture and return paused on exit. |
| 2026-12-13 | Phone and TV | The TV is missing from the phone’s device picker | The TV checks remote availability while visible and the open picker refreshes automatically. |
| 2026-12-13 | Phone and TV | Limit manual forward and backward skips to 5–60 seconds. | Both settings use five-second steps. Older longer skips play as 60 seconds. |
| 2026-12-13 | Phone | Swipe to change brightness and volume as in VLC | Swipe vertically on the left for player brightness or on the right for media volume. |
| 2026-12-13 | Phone | Swap playback speed and the next video button | Forward skip, next video, then speed in portrait and landscape. |
| 2026-12-13 | Fire TV | Check for updates in the app and install one directly with the remote | Settings → About → Check for updates. The nightly updater stays active. |
| 2026-12-13 | TV | The video timer kept moving while I saw only a spinner. Explain long waits, improve logs, protect my place and try recovering. | TV ExoPlayer tracks rendered frames and can reopen a stalled video once. |
| 2026-12-13 | Phone | Swipe across the video like in Samsung Video Player. A longer swipe should skip more seconds. | Implemented for streams and downloads. Sensitivity on the S25 is still open. |
| 2026-12-12 | Phone | Let the page shrink away completely when going back, without the abrupt cutoff | The back gesture and back arrow use the same shrinking and fading transition. |
| 2026-12-12 | Phone | Show playback speed directly to the right of the forward skip button | Tap the speed in the controls to choose a rate for a stream or a download. The More menu shows the same choice. |
| 2026-12-12 | Releases | Publish 1.0.3 across the existing channels after successful checks | [Release workflow](development.md#releases) checks all packages and both browser origins. |
| 2026-12-12 | Operations | Back up both signing keys and test recovery | Encrypted copies stored separately from the recovery identity. Both restored keys signed successfully. |
| 2026-12-12 | Android | Remove the home server address and the build username from distributed APKs | Updated the server example and native build directory for 1.0.2. |
| 2026-12-12 | Operations | Notify me via ntfy when F-Droid sync fails | One warning per incident and one recovery. Tested transitions with a simulated recipient. |
| 2026-12-12 | Phone | Get updates through F-Droid without repeated browser downloads | [Public repository](development.md#f-droid) live. Checked an in-place F-Droid update in the phone emulator. Samsung device verification remains open. |
| 2026-12-06 | Phone | Watch on the go | Network quality settings implemented in step 2.5. Mobile data over Tailscale on the S25 is open |
| 2026-12-12 | Phone | Keep listening without a cut when locking the screen with the power button, in the player or in picture-in-picture | Implemented for streams, queues and downloads. Check audible continuity and the lock screen controls on the S25. |
| 2026-12-06 | Phone | Download for offline | Implemented in step 2.7. Pending progress now accounts for a fast or slow phone clock within the same boot. S25 acceptance open |
| 2026-12-06 | Phone | Remote-control the TV | Step 2.6 and later remote fixes checked with emulators and earlier Stick builds. Real Wi-Fi and MPV on the Stick still need a run |
| 2026-12-06 | Phone | "The same functions as on the Fire TV, only organized, arranged and usable for the phone"; the phone app works but is rudimentary | Step 2.8 implemented. See the [December follow-up](plan.md#step-28-follow-up-on-2026-12-12) for the review fixes and open device checks |
| 2026-12-06 | Phone and TV | Pop-out playback: "Pop-out-Wiedergabe, wenn ich die App raustappe" (picture-in-picture when leaving the app) | Phone: built 2026-12-07 and checked in the emulator (`decisions.md`). TV: does not work on the Fire TV Stick. Fire OS kills the app as soon as it goes into the background ("mem pressure detected"), so no window appears; behavior there is unchanged. The TV emulator has no picture-in-picture at all |
| 2026-12-06 | Phone and TV | "Ich würde ganz gerne sehen, welche Folgen gesehen wurden und welche noch nicht" | The phone episode row and TV card both show watched and partially played states. See the [rendered examples](#episode-status-in-the-current-ui). Henrik still needs to identify the view or indication he misses. |
| 2026-12-06 | Phone | "Wenn ich in einem Serien-Submenü bin und auf Zurück gehe, dass ich erstmal zu der Hauptseite komme" (on the phone home page: back from a library chip goes to "All" first) | Henrik explained on 2026-12-07: on the phone home page with a library chip ("Serien") back closed the app; he wants "All" first. Built 2026-12-07 and checked in the phone emulator |
| 2026-12-06 | Phone and TV | "Sortieren, wie die einzelnen Verzeichnisse angezeigt werden auf der Hauptseite" (order of the home rows) | TV: exists in Wholphin (Settings → Home). Phone: exists since build 2058 ("Customize home" with up/down); the recording was made before that. Henrik checks whether it is enough |
| 2026-12-07 | PC | Server search: "Gefundene Server im Netz werden nicht angezeigt. Die Handy-App zeigt sie direkt an." | Built 2026-12-07 (`decisions.md`), checked in the PC app |
| 2026-12-07 | PC | The hint in the address field wraps to two lines, the field is too high | Built 2026-12-07: shorter hint on one line, checked |
| 2026-12-07 | PC | Sign-in page looks shifted to the right | Not reproduced: in an own window (1100 × 720) the page is centered, also maximized (1280 × 764). Probably the screenshot showed only part of the window |
| 2026-12-07 | PC, phone, TV | Volume slider and time bar thumb too large ("dicker weißer Balken mit großem Griff") | Built 2026-12-07: thin sliders on PC and phone, TV seek bar with the same proportions |
| 2026-12-07 | PC, phone | Back 10 s, pause, forward 10 s in the middle of the picture: "nach unten links, damit das Bild frei bleibt" | Built 2026-12-07 on PC and phone; the TV had them at the bottom already |
| 2026-12-07 | PC, phone, TV | Page "Verlauf": everything watched recently, also finished titles, sorted by date | Built 2026-12-07 on all three |
| 2026-12-08 | Phone, TV | "Bei der APK sollte der Intro-Skipper bis 15 s anpassbar sein, ist grade noch fix" | Built 2026-12-08: setting 3–15 s, default 5 s (Henrik's follow-up wish) (`decisions.md`) |
| 2026-12-08 | Phone, TV | "Wie können wir die App hundertmal besser machen?" Chose from the agent's levers: feedback button, self-update, crash reports, Wholphin 1.2.0 | Built 2026-12-08 except Wholphin 1.2.0 (not released yet; trial merge done) (`decisions.md`) |
| 2026-12-08 | Phone, TV | Theme music on series pages is too loud: "Standardmäßig soll die Musik ausgeschaltet sein in der App, wenn man das Ganze neu installiert" (noticed on the Fire TV) | Built 2026-12-08: "Play theme music" defaults to off on a fresh install, checked in the TV emulator; existing installs keep their setting (`decisions.md`) |
| 2026-12-10 | Phone, TV | After a night on the Fire TV (11 episodes from 21:59 to 01:58, last key press around 23:50) Henrik wants playback to stop after e.g. 2 episodes without a key press, like "Still watching" in Jellyfin for Android TV | Built 2026-12-10: setting "Ask \"Still watching?\"" (off, 2, 3, 5 episodes, default 3) next to pass out protection; at the limit the next up card asks "Still watching?" instead of counting down (`decisions.md`) |
| 2026-12-12 | Phone, TV, PC | Personalize player colors as in Wholphin and apply one change across all my apps | Implemented for the same Jellyfin account, including the app interface (see `decisions.md`) |
| 2026-12-12 | Browser | Build a complete browser app with the functionality of the mobile and Linux apps. Native Windows testing is not a priority. | [Local production build, coverage and open checks](browser.md) |
| 2026-12-12 | Browser | "I don't really like the thumbnails shown for individual episodes in History." | Draft shown. Included in the cross-platform change below. |
| 2026-12-12 | Browser, phone, TV, PC | "I'd like History and Library to look like the series or movie view, with good thumbnails, the same in every app." | Use series posters for episodes and keep wide library artwork intact. See [decisions](decisions.md). |
| 2026-12-12 | Phone, TV, PC | Give ChiliFin its own version, starting at 1.0.0, with the build number in parentheses | Implemented, see `decisions.md` |
| 2026-12-12 | Android, project maintenance | Review Wholphin regularly for useful improvements and important changes, including before a release. | [First review and three early fixes](wholphin-review.md). Manual weekly and pre-release check. No background schedule. |

## Episode status in the current UI

These examples use the phone row and TV card from the app. A local Compose test rendered
them on December 12, 2026 with three fictional 24-minute episodes and no artwork.
Episode 1 has been watched, episode 2 is halfway through and episode 3 is untouched.

The phone shows a check mark for the first episode. The second has a progress bar and
12 minutes left. The third shows the full duration without a check mark or progress bar.

![Phone episode list with a watched check mark, remaining time and an unplayed episode](images/phone-episode-status.png)

TV cards use the upper right for the watched icon and the bottom edge for progress.

![TV cards with a watched check mark, a half-filled progress bar and an unplayed episode](images/tv-episode-status.png)

## What Henrik likes about Wholphin (must stay)

- The episode page shows **all** episodes of the season in one row, with season tabs at the top.
  That was the reason for switching from the official app to Wholphin (2026-11-29).
- "Skip Intro" works (checked by Henrik on the TV, 2026-11-30).
- Runs on the stick at 60 frames per second.

## Candidates from the docs (not wishes yet)

Observations from the homelab repo (`services/jellyfin/README.md`). Henrik has not named them as
wishes; they are here so they do not get lost.

| Observation | Possible change in ChiliFin |
|---|---|
| Backdrop style "Image with dynamic color" stutters on the stick, Henrik switched to "Image only" | "Image only" as the default |
| Three apps write "Continue watching" tiles into the same launcher row | In Phase 1 the tiles are hard-off in ChiliFin (build switch). A visible setting for it would be possible later |
| Moonfin: "okay" according to Henrik, but has weaknesses | Asked on 2026-12-06: nothing specific to take over |
