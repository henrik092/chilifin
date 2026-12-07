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
