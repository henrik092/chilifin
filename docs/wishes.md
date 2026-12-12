# Wish list

What ChiliFin should do differently from Wholphin. Henrik decided on 2026-12-06: on the TV,
start 1:1 first and collect wishes as soon as he notices something.

New wish: one row in the table, with date and Henrik's words. It is only implemented after
Henrik's yes; for visible changes he sees drafts first.

## Henrik's wishes

| Date | Device | Wish | Status |
|---|---|---|---|
| 2026-12-06 | Phone | Watch on the go | Plan, step 2.5 |
| 2026-12-06 | Phone | Download for offline | Plan, step 2.7 |
| 2026-12-06 | Phone | Remote-control the TV | Plan, step 2.6 |
| 2026-12-06 | Phone | "The same functions as on the Fire TV, only organized, arranged and usable for the phone"; the phone app works but is rudimentary | Plan, step 2.8 |
| 2026-12-06 | Phone and TV | Pop-out playback: "Pop-out-Wiedergabe, wenn ich die App raustappe" (picture-in-picture when leaving the app) | Phone: built 2026-12-07 and checked in the emulator (`decisions.md`). TV: does not work on the Fire TV Stick. Fire OS kills the app as soon as it goes into the background ("mem pressure detected"), so no window appears; behavior there is unchanged. The TV emulator has no picture-in-picture at all |
| 2026-12-06 | Phone and TV | "Ich würde ganz gerne sehen, welche Folgen gesehen wurden und welche noch nicht" | Per the code already there: on the phone a check mark on watched episodes since step 2.3, on the TV Wholphin's watched icon on the cards. Unclear what Henrik is missing; ask him with a screenshot of the place |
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
