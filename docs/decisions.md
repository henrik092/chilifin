# Decisions

Newest at the top. Every decision with date, reason and rejected alternatives.

## 2026-12-19 – Allow index reads while resuming TV video

On Fire TV, a progressive MP4 resume restarted at 20 seconds despite a
recent transfer. Its index was at the end of the file. Media3 can read
that index and seek while the playable buffer still shows zero.

While buffering at a nonzero position before the first picture, give a
positive byte sample up to 20 seconds to produce playable data. Limit
this extension to 40 seconds from the start of the wait because bandwidth
samples can include unrelated traffic. A growing playable buffer still
gets the full inactivity timeout. Raising the timeout for all stalls would
also delay recovery when no data arrives or a ready decoder stops rendering.

## 2026-12-19 – Seek previews

The full seek bar on all clients already uses Jellyfin trickplay images. Enable
trickplay generation for each video library, including home videos. The TV's
compact remote overlay now defaults to the same previews. Until the server
has generated images, it shows the target time.

Keep immediate keyframe skips for the remote. Sending these keys through the
full seek bar would delay each jump by 750 ms. The overlay choice only affects
what appears on screen.

Older Android versions of the app stored both the default and an explicit
Minimal choice as an absent protobuf field. Treat that absence as the new
default. Track presence on the same field so choosing Minimal again persists.
Existing Trickplay and None choices survive the update.

## 2026-12-19 – Preserve Android playlist occurrences

Jellyfin returned A, B, C for a parent query on a playlist containing A, B, A, C.
Use the playlist endpoint for the TV and phone grid and playback. The ordinary
view requests just the current page. For custom sorting and filtering, use the
library query for rank and membership, then apply those to the playlist entries
before taking the selected range. A media ID alone cannot identify a position.

The server can also return the same playlist entry ID twice. Before removing
or moving an entry, check its ID against the entire playlist, including hidden
rows. Use the existing shared uniqueness and move rules. A move requires the
original order and a matching current position. Never substitute the media ID.

## 2026-12-19 – Interface language before sign-in

Suggest the device language and show each choice in its own language so a new
user can read the connection and sign-in instructions. Keep existing installations
out of setup. Store the choice locally because it must work before the server
and user are known. On Android it seeds new profiles. Existing profiles keep
their own preference, including an explicit system default. Signing out restores
the installation language. Desktop and browser use one choice per installation
or browser profile. Playback preferences stay independent.

Use a [shared catalog](../i18n/languages.json) for the additional locales. Android
builds the missing resources from it, keeping existing Wholphin translations
and plural forms intact for upstream merges. Desktop loads the matching JSON
resource and the browser caches the language files for offline use. Retain the
existing English and German labels in the clients to preserve their wording
and to allow English fallback when new strings are introduced.

## 2026-12-19 – Choose release versions by user impact

Henrik chose [one version for all four clients](development.md#choosing-the-next-version).
The highest applicable change determines the release. A fundamental change or a
compatibility break takes precedence over a new feature, and a feature on one
client takes precedence over fixes. This lets users tell what to expect from
an update. Counting changes would give a batch of fixes the same weight as a
new capability. The separate build number already distinguishes individual builds.

## 2026-12-18 – Back and Forward on desktop and web

Keep one history per session across tab changes. Desktop retains up to 50
page visits so returning to a grid preserves its position without holding
every loaded page indefinitely. Listen on the Compose window itself because
Compose pointer events miss the side buttons under X11. The browser handles
these buttons natively, so a second mouse handler could skip a page.
Reselecting a browser tab scrolls to the top without adding a visit.
While browsing on desktop, Escape follows the same history as Back, even
when Home is the current page. In the player, Escape dismisses one layer
at a time while the mouse Back button leaves playback directly.

The player occupies a single entry even as its queue advances. Forward
reopens the last title until a new destination replaces it. Keep playback
requests in memory so the queue and track choices stay out of browser history
and disappear when the session changes.

## 2026-12-18 – Second audio language

The account had one audio language. A file without it played the server's
choice, usually the file's default track. In a sample of 500 episodes on
Henrik's server, 92 of the 249 with English but no German audio would have
started in another language, mostly Japanese.

Add `audioFallback` to `ChiliFin.Playback` as a second language. The order is:
a choice for the title or series, the audio language, the second language,
then the server's choice. It only follows a language. Server default, any
language and original already name their own fallback, so the setting is
hidden for them.

Rejected: a list inside `audio`. Installed clients reject an unknown value and
keep whatever they used before, so they would ignore the first language too.
A separate field keeps the first language working on every client that has
not been updated. Also rejected: a Room column on
Android. Wholphin owns that schema and its migrations. The value is read from
the cached account profile instead.

Jellyfin's own profile cannot express this. It has one audio language, and
"Play default audio track regardless of language" lets the file's default
track win over it.

## 2026-12-18 – Browser home layout and resume updates

Keep the featured title above both layouts. Store the choice of rows or
a list per account in a separate browser key so a settings change in another
tab cannot overwrite the layout.
On Continue watching, reset just the position after confirmation. A repeat
viewing can be both watched and resumable. On an isolated Jellyfin 12.4
server, setting only the position to zero preserved the watched flag,
play count and favorite. Next up keeps its existing series removal policy.

Another tab may become visible before the player finishes reporting its
stop. Refresh a visible home or shelf after a confirmed position changes
in the same account. Coalesce changes and skip pending playback updates.
Jellyfin still decides which items qualify for Continue watching.

## 2026-12-18 – Home videos

Use Jellyfin's home video library type for browsing and the standalone video
type for recording details. Names and folder depth vary across personal archives.
A folder can also be a photo album if a recording sits alongside a photo.
Show one level at a time so the same recording does not appear alongside its
parent. Keep sorting within the level and let searches reach nested videos.

Jellyfin can supply chapter times without images, or no chapters at all.
Use the supplied start times as jump targets even without artwork. Leave
recordings without chapters playable without inventing timestamps or
requiring a server-side extraction job.

## 2026-12-17 – Five-percent volume steps on phones

A phone with 15 media volume steps alternates between six and seven percentage
points per step. Rounding the label alone would leave some steps at the same volume. Use
20 steps for the right-hand swipe. Set Android media volume to the next
available level at or above the target and use player gain for the fraction
in between. This fine adjustment belongs to one Android level. Clear it on
volume-up so the buttons can reach full volume, and check the system level
again at the start of each swipe to pick up external changes.

## 2026-12-17 – Match TV checks and maintenance to the task

The TV emulator shows layout and focus changes without taking over the household TV.
Its software renderer cannot predict scroll performance or decoder behavior. Keep the
[hardware checks](../AGENTS.md#performance) for those risks and TV releases.
Weekly upstream reviews and general feedback triage belong in separate maintenance
work so unrelated fixes stay focused. The pre-release upstream review still applies.

## 2026-12-16 – Video thumbnails

A 16:9 recording in a 2:3 poster frame used less than half the frame for the actual
picture. Use a landscape card for standalone Jellyfin `Video` items, including in
mixed rows. The [shared rule](../player-core/src/commonMain/kotlin/app/chilifin/player/VideoThumbnails.kt)
uses the item type so it works before the image loads and when its dimensions are
missing. Checking the media type would also change movie and episode posters.
On desktop, Continue watching keeps its wide cards. When a movie has only
a portrait poster, fit the whole poster inside that card so the title and
artwork remain visible. Regular movie cards keep their 2:3 shape.
The browser shows a plain heading for folders without artwork so two empty
placeholders no longer push the first video down the page.

## 2026-12-15 – Make library changes explicit on desktop and web

Keep playlist moves in the unfiltered server order. A locally sorted index
can point at a different entry. Share the adjacent move and unique entry
rules in `player-core` and send Jellyfin the occurrence ID so repeated
titles stay distinct. Refresh the list after each write. Jellyfin 12.4.0
can assign the same entry ID to two occurrences. Removing one by that ID
removed both in an isolated test. Keep both playable and withhold remove
and move actions for every ambiguous ID. A truncated desktop list cannot
establish uniqueness, so it also withholds those actions.

Confirm removal from Continue watching and Next up. Clear the resume point
before reading and changing Android's `removeNextUp` preference. A new
episode often has no playback date, so check the most recently played
episode of a hidden series before excluding it. This lets a series return
without a background task on another device. Desktop and web use the same
rule in `player-core`. If multiple spellings of a series UUID occur in
the preferences, only playback strictly after the latest removal counts.
Compare local times at their original precision to match Android.

On desktop, confirm the scope before marking a season or series. Keep
individual episode writes out of that operation and invalidate cached
seasons afterwards. Preserve a new offline checkpoint written while the
request was in flight. Show media details for the selected version before
playback using the same stream information as the player.

## 2026-12-15 – Keep access to offline titles across browser PIN changes

A saved server address owns its downloads and progress. When the same user
has saved the same server under several addresses, the current PIN allows
the browser to re-encrypt all their sign-ins together. Without it, warn
before dropping other locked sign-ins. Otherwise an old PIN could still
open them. Keep the offline data. Signing in at that address again with the
new PIN restores access under the original key.

Remember the locked sign-ins when asking for a PIN and check them again
after encryption. An older prompt must never replace a newer login in
another tab. Reject a changed account and end only the pending session.

## 2026-12-15 – Protect a browser update while it installs

The last tab can close and reopen during installation. A navigation through
the previous worker then sees no clients and can delete the incoming cache.
Give each installation a fresh cache, even when rolling back. Use a new
prefix so the cleanup shipped in 1.1.1 cannot delete it. Once all tabs close,
delete only earlier shells in cache creation order. Reading an asset must
never recreate an old cache. Keep the online entry network-first so an
ordinary reload still picks up the latest release.

## 2026-12-15 – Keep dynamic colors while scrolling on Fire TV

Drawing four full-screen gradients on every frame cost about half the
display refresh rate on the bedroom stick. Draw the soft colors into one
reusable bitmap with a 128-pixel long edge when colors change. Scale that
layer behind the original artwork and text. This keeps the animation and
the existing user setting. Switching everyone to Image only would lose both
the colors and the choice. See the [device measurements](client-parity.md#dynamic-colors-on-fire-tv-2026-12-15).

## 2026-12-15 – Respect Seerr's setting for special episodes

Read the public setting when loading a series with season zero. A login-time
snapshot could leave an editor stuck after an administrator changed it.
Hide disabled specials for regular and 4K requests on TV and phone. Preserve
a hidden season in a full update only if it still belongs to the same editable
request. Reject ambiguous seasons and compare the server's reply with the
selection because Seerr can accept only part of an edit even on HTTP 200.

This adapts the season rule and four schema fields from Wholphin [#2335](https://github.com/damontecres/Wholphin/pull/2335).
The [merge rehearsal](wholphin-base.md#rehearsal-on-2026-12-15) keeps the
remaining changes open until the next upstream release.

## 2026-12-14 – Make a Seerr change apply to the selected request

Seerr can return several requests for one title in any order. Keep the title,
account and server with the list. Before cancelling or editing a request,
read the title again and compare the ID, author, quality, status, seasons
and destination. Recheck the login, request rights, 4K availability and
selectable seasons before submitting. Preserve the existing server, profile
and folder when only the seasons change. A server can still change between
the last read and the write.

An approval takes precedence over past declines. Completed seasons in an
approved request keep their actual availability. If a season is requested
again after deletion, the active request takes priority over its history so
that adding another season keeps the existing selection. A PUT replaces the
entire list. Only send it if the original and selected seasons were editable
both in the form and at the final check. If one person has two
pending requests for the same quality, editing either by guessing which one
they meant could drop seasons. They can cancel a specific request by ID or
edit it in Seerr before continuing here.

On the phone, cancellation stays limited to personal pending requests. On TV,
managers retain the ability to select another person's request. Show the
specific ID and quality, and put Back first. A failed TV profile lookup must
stop the form because an empty form can submit a movie immediately.

## 2026-12-14 – Keep refreshes local to the data that changed

An Android season selection owns its episode list and extras, including
failures. A cancelled call can still return, so check the selection again
when applying its answer. The phone reuses the series already fetched for
the episode list and observes download changes for each visible title.

Desktop keeps cast and playback choices with each page and its login. A
favorite or watched change refreshes the title. Reuse complete extra rows
until playback or a relevant change, and retry incomplete rows. Recheck
versions on each visit so Back cannot keep a selection whose file disappeared.
One queue determines both adjacent titles, including repeated playlist items.
Local playback reads device defaults once and still follows live account settings.

Each desktop download session owns its progress sync. Combine pending wakeups
while retaining every affected title and the completion point for each caller.
In the browser, each player menu renders its options while the player keeps
one place for focus, Escape and changes to playback.

The documentation and cancellation checks inspect files. A separate Gradle
task runs those same tests in isolation when CI can skip the desktop build.
The regular suite still runs them, and both tasks read the current files.

## 2026-12-14 – Keep account choices when removing credentials

Android backs up a cleaned copy of the account database so a restore can
keep the server list and playback choices. A plain database copy would
include Jellyfin and Seerr credentials. If cleaning fails, omit the copy.
The device must sign in again after a restore.

Desktop and browser clean saved recovery copies before committing a PIN.
An unreadable or unwritable copy can prevent setting the PIN. This avoids
reporting success while a readable sign-in survives elsewhere. Preserve
identifiable unrelated accounts. In damaged data a token with no reliable
owner may also have to be cleared. The browser protects existing sign-ins
through other addresses of the same server and user. A subsequent change
or removal of the PIN retires those alternate saved sign-ins because the
old PIN is unavailable to re-encrypt them.

Keep the commit in a separate resource because installed desktop updaters
read the existing two-line version file. The release tool can verify GitHub
and sync F-Droid independently of any hosted browser or APK pages.

## 2026-12-14 – Show artwork while phone downloads wait

The download worker saves images one video at a time. Waiting for that step
left the rest of a season blank. The Downloads tab now asks Coil for missing
previews as rows appear, using the signed-in account only for its own entries
and respecting the tab's network restrictions. Saved files take priority and
the offline screen stays local. This keeps preview loading independent of the
video queue without starting a second background job for a whole season.

## 2026-12-14 – Share definitions across clients and tests

Keep fixed desktop labels in English and German side by side in each
feature's Kotlin class. This lets a new label declare both translations once.
Keep formatting and plural rules in the language objects. Two languages do
not yet justify a separate resource generator.

Use Wholphin's movie and series recommendation rows on both Android layouts.
The phone had copied the same queries and could miss future fixes to the TV
rows. Check both callers when merging changes to these two factories.

The browser CI job runs the unit suite against the Kotlin/JS module generated
by the preceding build. Standalone `npm test` still generates the module so a
clean checkout works and local tests cannot silently reuse an old build.

## 2026-12-14 – Security for home networks

Henrik chose the [next regular update after 1.1.0](plan.md#security-in-111)
for the security work. No separate security release is planned. Backups can
leave the home network, recovery copies can outlive a PIN change, and every
release package should identify the approved source revision.

Keep HTTP available for Jellyfin servers on trusted home networks. Requiring
HTTPS would exclude local servers without certificates. On personal devices,
leave encryption of downloaded videos to the operating system. Keep the
app PIN focused on saved sign-ins.

## 2026-12-14 – One playback policy for four interfaces

Henrik wants to change a shortcut or playback rule once. After the
[initial inventory](feature-inventory.md) we put the rules in [player-core](player.md).
The two Android interfaces and desktop compile the Kotlin sources directly.
A small Kotlin/JS build generates the browser module and its declarations. This
keeps Wholphin in place for future merges and keeps the browser build independent
of the Android SDK. Moving the UI into one toolkit would cost the browser its
native video, storage and fullscreen behavior, and the TV its focus navigation.

Keep action names, settings, language identity, captions, chapter jumps, segment
priority, timer behavior and library query rules here. Map SDK data and actual
player events at the edge. A shared JSON example must exercise the native and
JavaScript routes. Changes to this directory trigger all three builds. A browser
version alone cannot identify the code in its bundled rules. Stamp a production
entry script only when the full npm build runs from a clean checkout. Release
tooling verifies the same revision when packaging, checking and deploying.

## 2026-12-14 – Explicit account choices and local capabilities

One Jellyfin display-preferences client, `ChiliFin.Playback`, holds the 18
[account fields](player.md#account-settings). Keep `ChiliFin.Theme` compatible
with earlier clients. An absent field leaves an installation's old choice in
effect. Automatically publishing the first device's settings would replace
deliberate choices made elsewhere. Let the viewer opt in by changing each field.
Keep volume, network choices, rendering, resolution and caption appearance local.
A phone on mobile data and a TV at home should be able to use different limits.

Jellyfin writes a whole display-preferences document. Merge by field version,
retain other keys, check the result after a write and remember both confirmed
and pending versions per server and user. This repairs a later stale write
when a device that knows the newer choice checks again. It cannot provide
transactional conflict resolution across devices or correct every clock skew.
Coalesce background refreshes, keep the newest waiting playback position, and
preserve ordered commands, start and stop reports.

## 2026-12-14 – Shortcuts, mouse clicks, sections and the next episode

Use eight editable letters and keep Space, arrows, Page Up, Page Down and Back
predictable. Rebinding swaps letters so a key cannot trigger two actions. Only
volume and seek repeat. Reserve native focus navigation for controls and the
TV remote. Delay a mouse click until the 500 ms double-click window closes.
This prevents a fullscreen change from pausing, starting or rewinding the video.
The browser may handle fullscreen Escape before ChiliFin sees it. In either
order, one press dismisses one layer.

Entering a chapter more than three seconds ago makes Page Up restart it.
Order valid section windows by start, ignore a section's last half second and
give an automatic skip priority over an overlapping prompt. After one automatic
jump, rewinding into the same section must let it play. An explicit seek while
paused also supersedes resume rewind.

Use the viewer's selected next-episode timing on every device. The earliest
outro marks credits. A missing marker falls back to the end. Pausing an active
credits countdown or explicitly cancelling it prevents another automatic start
for this title. A player paused by the natural end can still count down. Hiding
the card during credits permits another offer at the end. The TV remote uses
Back to cancel a running countdown before dismissing the card. This keeps a
cancellation action available without a keyboard.

## 2026-12-14 – Version, tracks and subtitle providers

Track numbers belong to a media source. Bind an explicit choice to that version,
including on the second playback negotiation and a quality reload. Reject a
missing version. A slow earlier negotiation must not replace a later selection.
Follow manual track choices between episodes by language and title, including an
explicit choice to disable subtitles. Reset them for unrelated items. Keep the
detail-page override specific to the title. Preserve the existing Android series
memory. A Smart profile must choose dialogue for foreign audio before signs or
forced lines. Honor explicit server defaults for automatic mode, including
index zero, except where Smart needs the actual changed audio language.

Search providers on an explicit action. Verify the signed-in user's management
right before offering the player action. Adding a subtitle saves it on the server
and may renumber existing streams. Match the refreshed list to its predecessor
and select the newly loaded mpv track by its new ID. An index-based URL can
already belong to a different subtitle in memory. Keep the pause and position
through a stream change. Converting a download can permanently put text in the
image. Save that choice with the file and do not silently select a second track.

## 2026-12-14 – Keep offline playback tied to the selected cut

Jellyfin can return several media sources under one library item. The original
download endpoint takes the library ID of the actual file. Asking for the parent
always returned the first file on the 12.4.0 test server. Resolve the selected
source when opening the download dialog and keep it through the transfer.
Require a valid file ID for a title with several cuts. If the selection has
disappeared, fail the download. Keep a single slot and progress record per
title as before. Show the version name with the saved copy.

Selecting a different cut on a phone detail page must stream that cut even
when a copy of the movie is present. Opening the saved copy from Downloads
still plays the local file. Keep the server's original stream numbers and
default indices with the copy. A player can reorder tracks and assign other
numbers to external files. Reconstruct the correspondence once, then leave
the viewer's manual selection alone. Converted movies only have one audio
track. Old downloads without stream facts still play with the information
the local decoder provides. When a movie or episode page already has the source
details for an older original, reuse them only for the same owner, an unambiguous
matching file size and source ID, and compatible sidecars. Do not fetch extra
details for every download or guess the track numbers of a conversion.

The phone also checks explicit audio and subtitle choices when opening a
local copy from a detail or home page. Home items may lack stream lists, so
look up the saved choice in Room for the owner of the file when tapped.
Leaving a page cancels that lookup even if the viewer quickly returns to it.
A converted file may lack the selected audio. Show when that selection will
require streaming. The Downloads tab prefers the saved file even when
another cut is selected. On Android,
include the actual media source in start, progress and stop reports. Without
it, the server displayed the first version while the second one was playing.
When a paused player replaces its stream, report the replacement as paused
once it has a frame or is ready on a backend without a first-frame callback.

Save external text subtitles for browser originals as WebVTT, in the same
IndexedDB record as the video metadata. Store the cue text in a blob so
listing every episode does not load every cue into JavaScript. Check for an
already downloaded episode by key. A failed subtitle request can leave that
track unavailable, but should not discard a complete film. Bound both transfer
time and size so one slow provider cannot stall a season.

## 2026-12-14 – Recheck a repair before writing it from a browser tab

Two tabs may repair the same version of the same account field. The second
tab cannot detect the first repair through storage events if the saved text
did not change. A late read can then overwrite a newer choice from another
device and even lose unrelated fields. Before sending a repair that began
with no local edit waiting, read the latest display preferences again.
An actual new edit still takes the ordinary read, merge and write path.
This adds a read only to recovery. It does not turn the server's whole-document
write into an atomic update.

## 2026-12-14 – Preserve live choices while the player is loading

A change of quality, resolution, language or subtitle can require a new
stream. During the wait, a new choice starts with the latest requested
combination. Keep ordered local saves, replace superseded stream requests
and carry the requested tracks through decoder recovery. On Android keep
the intent to follow forced subtitles distinct from the subtitle currently
shown. The account's playback defaults remain separate from per-session
stream limits and the language of the user interface. Keep the latter on
the PC installation or the current Android user row. Changing it needs
neither a connection nor another sign-in.

## 2026-12-14 – Desktop account migration and session lifetime

Use a separate device ID per login. A name can be reused and an address can
point to a different server. Verify the authenticated server identity and keep
local choices under the server and user IDs. Remember completion of the old
single-session import in `accounts.json`. A later server selection cannot
re-import a leftover token. Retry deletion of the old file before promising
that a PIN was set or that the previous sign-in was removed.

A PIN encrypts the saved token with a random salt and IV and binds it to the
account. A new login cannot silently remove that protection. Keep a restricted
recovery copy before replacing partially damaged data, and leave unreadable
stores alone. A failure to save a sign-out leaves the signed-in screen available
for retry. After a successful local removal, allow up to five seconds for the
server logout to finish even if the initiating screen disappears. Removing a
locked entry without the PIN cannot revoke the server token. Account removal
preserves local downloads for the next sign-in.

## 2026-12-14 – PC offline downloads

Use the Downloads tab to start local files. When the home request fails, show
available downloads and a retry action. Normal title pages keep their online
behavior so a downloaded conversion never silently replaces the original.
Keep downloads per account. They remain unencrypted. A season queues missing
episodes in order. Only resume a partial original when the server can validate
the same file and byte range. Check total length or converted duration before
publishing a completed entry. A failed index write preserves a recoverable file.

Keep one active worker per account. A rapid account switch must finish old
writes before reactivating that store. Refresh completed items in batches, send
pending progress when the player stops and let the next file open immediately.
Keep the last server checkpoint and the last attempted report with local
positions. This distinguishes a deliberate rewind from overwriting unseen
progress, including after a lost response. An unchanged playback date can
still carry a new position. Adopt the server state when there is no local edit.
An explicit local watched toggle orders against uploads. A remote reset with
no date cannot always be ordered against a disconnected device's changes.

## 2026-12-14 – Remote targets and requests from desktop

Choose a concrete Jellyfin session. The desktop and phone share the
[target checks](../shared/src/commonMain/kotlin/app/chilifin/shared/remote/targets/RemoteTargets.kt).
Verify the account on every play and reuse confirmation for up to one second
during a burst of other commands. Never redirect a failed command to a newer
session on the same device. The viewer can select the new session explicitly.
Use the same forward and back intervals in the remote panel and local player.

On desktop, keep inbound control opt-in and session-local.
Stop, disabling reception and a newer play
invalidate a pending title lookup. Only process playback commands.

Open Seerr on demand. A manual connection stays in memory per account.
A search of the Jellyfin library sends no text to Seerr until explicitly
requested. Confirm a request and recheck ownership, destination, policy and
availability before sending. Discard a superseded response, even an
authentication error. This prevents a delayed retry from ending a new login
or sending a request for the previous one.

## 2026-12-14 – Desktop library, people and play queues

Share sort and resolution rules across the four grids while preserving
Wholphin's native collection order and extra sorting options. Remember the
desktop home layout and top-level library filters per account on this device.
Query people and the cast separately to avoid expanding every home item.
Show episodes in a filmography only when their series is absent there.

A playlist can include a title more than once. Address individual occurrences by
queue index for playback and by entry ID for removal. Confirm removal and retain
the video itself. Sorting changes the local view. Shuffle a collection with the
current filters. Starting a new playlist entry at zero makes advancing between
two copies of the same video visible. A normal episode transition can resume
the next episode's saved position.

## 2026-12-13 – Keep the audio language across browser episodes

Jellyfin can offer a different default for each episode. Resolve the language
against each source because stream indices can change. Save manual choices by
series in the existing browser account settings. Changing the audio language
in this browser resets those choices. A change synced from another device
leaves the local series overrides in place, just as a general preference
does not replace an explicit track choice during playback. With server
defaults, carry the language of the first multilingual episode within the same
series in the queue. An episode with only one language offers no choice.
An episode missing the preferred dub can use the configured language or the
server default without replacing the choice for later episodes.

## 2026-12-13 – Browser images at quality 96

The browser app requested card and backdrop images without a quality, and the
server then encodes at 100: a 360 px poster is about 340 kB instead of about
110 kB. Request quality 96, the value the Android app uses. Size and format stay
the same, a side-by-side check showed no difference. Build every image URL with
the parameters in one fixed order, so one image has one URL and one cache entry.
Rejected: a lower quality such as 90 (saves a little more, but differs from the
other clients), and loading images only when they enter the viewport (they would
appear later while scrolling).

## 2026-12-13 – Show browser updates on reload

Henrik still missed click-to-pause after 1.0.5 was live. The hosted build passed
the mouse tests. The worker served the cached entry page first and a new worker
waited until every tab was closed, so reloading kept the previous build. Fetch the
entry page from the network first and fall back to the cache after four seconds or
when offline. Let a new worker take over at once, so the offline shell follows the
release. Open tabs keep their loaded code. Their cached assets stay available,
also offline, until the app starts with no tab open. Rejected: reloading open
tabs automatically, which could interrupt playback or a download.

## 2026-12-13 – Let local progress continue during slow server requests

On desktop the player sends periodic samples through a single conflated channel.
Waiting for Jellyfin in the UI ticker delayed intro prompts and the next episode
countdown. A queued sample belongs to its reporter and expires on a title change.
Start and stop still go through the reporter's lock.

On the phone, share remote status reads for the selected device. A new selection
or command cancels the previous read. Sending commands concurrently could reorder
seeks and pause requests, so send them in order per device and refresh once after
the last command. Keep extrapolating the displayed position locally.

In the browser, redraw byte counts at most four times a second. Rereading the
stored file list for every chunk wasted IndexedDB work. Batch read-only progress
lookups separately so a list of saved titles cannot delay playback start. Keep
pending writes in playback order and recheck the local checkpoint before applying
a server reply.

## 2026-12-13 – Release 1.0.5 after the browser progress fix

Use the merged tree including [the browser progress fix](https://github.com/henrik092/chilifin/pull/55)
for all platforms. Building the browser ZIP and both hosted sites from one commit
keeps the click controls and the order of progress updates consistent. The earlier
desktop proposals [#24](https://github.com/henrik092/chilifin/pull/24) and
[#30](https://github.com/henrik092/chilifin/pull/30) were closed without merging.

## 2026-12-13 – Require the aggregate check for every change to main

Require a pull request and the GitHub Actions result `All affected checks`
against the current base, with no administrator exemption. An unchecked push
from the sync timer would bypass the checks. Keep the main folders clean for
incoming updates and publish changes from worktree branches. Preserve upstream
history by using a merge commit for Wholphin updates.

## 2026-12-13 – Select CI checks by affected component and reuse delivery evidence

A browser-only fix waited for unrelated Android dependencies while CI omitted
browser playback. Select checks from the complete Git diff, keep cross-component
repository rules, and use the full suite for releases and uncertain inputs.
A routine deployment already verifies the public files. Repeating the same
downloads immediately or installing F-Droid on an emulator adds no evidence
about availability. Track device-specific installation separately.

## 2026-12-13 – Reset navigation on a server change and refresh the visible list

A collection belongs to one Jellyfin server. After a successful password or
Quick Connect sign-in, reset the home screen just as for a saved account.
Replaying the old navigation stack would ask the new server for the previous
server's collection. Keep the stack intact on failed or cancelled sign-in.

Removing the active server or user can replace the picker model on the same
screen. On the TV emulator the old model finished loading while its replacement
remained pending. Complete the deletion before publishing the sign-out, then
initialize each new model on TV and phone. Keep the phone's permission prompt
tied to the screen and ignore late status results for removed servers.

Quick Connect can be approved by someone other than the highlighted user.
Only reuse a profile matching the authenticated server and user IDs so the
selected account keeps its own row and preferences. Reset a local PIN only
when the selected profile itself signs in again. An approving account found
by ID keeps its existing PIN.

## 2026-12-13 – Bound browser playback progress reports

Save every valid position locally. For each playback, let one progress request finish
and keep just the latest waiting position and pause state. Sending every intermediate
seek delayed the stop report on slow connections. A fixed delay would also slow down
an isolated pause on a fast connection. Keep start, the final progress update and stop
in order, even when the next playback uses the same item.

## 2026-12-13 – Match player controls on Linux and Windows

Use the same 5–60 second choices as Android for each direction. Buttons and keys
share the settings. Ask mpv for the exact target so a nearby keyframe cannot turn
a short jump into a different interval. Keep the optional next episode beside the
other transport buttons and put speed after it. Fullscreen hides the window title
bar, so offer minimize in the player and on Ctrl+M. Esc still leaves fullscreen
and M still controls mute. Save the two intervals in `skips.json` for the
current device. Older players rewrite `settings.json` when saving volume and
would otherwise discard fields they do not recognize.

## 2026-12-13 – Check desktop installations with each release

The Linux menu could stay on an old build even when the current Linux and Windows
archives were available on GitHub. Include an installation check in the release
steps and let the opted-in menu catch up when the PC was offline. Stage a verified
Linux archive alongside the previous build. Check the graphics and playback
libraries before activation. Help output alone cannot confirm they load. Run
the update in the background so a slow download never delays playback. Replacing
libraries in place can break a running JVM that loads classes later. Keep the
original launcher available for recovery. Windows continues to use the portable
ZIP with the same application JAR.

## 2026-12-13 – Distinguish mouse clicks from fullscreen and touch gestures

Clicking the video should play or pause even with hidden controls. Acting immediately
on the first click of a double-click would briefly interrupt playback or start a
paused video. Allow 500 ms for the second mouse press and switch fullscreen on
release. Discard pending clicks on another control, navigation or a player change.
Keep touch gestures separate so tapping to reveal controls or seek still works.

## 2026-12-13 – Distribute 1.0.4 through F-Droid without updating the private APK page

The phone can receive this release from the signed F-Droid repository. Keep the
stable GitHub assets that supply F-Droid and the built-in updaters. The browser
origins share a deployment directory and can update independently of the private
APK mirror. Require an explicit channel choice so an omitted URL cannot silently
drop an intended download check. A browser rollback only restores the selected sites.

## 2026-12-13 – Return to a paused video on the phone

Keep automatic picture-in-picture while the video is visible, as Henrik requested.
Expanding the window pauses with controls visible. Closing it or leaving the
app without picture-in-picture stops playback until the user presses Play.
Locking the screen during playback still uses the existing audio service.

On stop, replace the player with a paused page and release the stream or file.
Play creates a fresh player for the current video at its local position,
even in the first second before Jellyfin stores a resume point. That position
wins even if another device has played the same title since. Restore the
resolved queue by ID after starting the selected item. If the lookup fails,
keep playing that item.
Before a title is known, Play retries the original request. A shuffled request
can then choose a different title. Back, completion and remote replacement
discard the page. A private snapshot survives normal process death and task
removal, expires after 12 hours to avoid reopening old sessions and is excluded
from backup. Only the same signed-in server and user can restore it. A download
also has to be present and owned by that account. Android's saved stack alone
cannot authorize playback, since it can predate the final stop event. Before
sign-in, the offline area restores only its own paused downloads, matching
server, user, item and download creation time against the local file record.

## 2026-12-13 – Bound Android CI and reuse Gradle build outputs

Keep GitHub's standard runners for the public repository. Starting a job took
seconds. Several Android jobs went silent for tens of minutes, while other jobs
failed in Robolectric's Maven downloader. The logs do not establish a common cause.
Resolve the three SDK jars through Gradle before running tests and give the entire
Android job 15 minutes, superseding the earlier 20-minute limit. Keep unit tests
and APK assembly in separate steps so a stalled download, test or build can be
identified independently.

Enable the build cache for Android and desktop, keeping the T3 Box's single-build
lock and memory limits. Store the build timestamp in a string resource so the
diagnostics page can still display it without changing a compiler constant every
time. Keep the commit-derived version fields. Reuse compilation outputs across
checkouts while running the test suites in each fresh checkout.

## 2026-12-13 – Restore missing TV remote targets

A TV reporting playback over HTTP can lose its Jellyfin command socket. The server
then reports video capability but no active media or remote control. Keep filtering
those sessions on the phone because commands cannot reach them. Refresh the open
picker every four seconds so it picks up a recovered TV without another tap.

A resumed TV checks its own session after three seconds and every fifteen seconds
thereafter. If the server no longer lists a video target, register capabilities
again and recheck. If still unavailable, replace the SDK socket and detach
its old listener so a late failure cannot reset the new connection. Ignore stale
checks after a connection change and leave a healthy socket alone. A failed HTTP
check alone does not establish a lost socket. This complements the SDK retries
during network outages. It cannot restore network access while the server is offline.

## 2026-12-13 – Manual video skips on Android

Henrik found five-minute jumps too long for manual skips. Offer 5–60 seconds
in five-second steps in each direction. Apply the limit when
reading preferences for settings and playback so an old five-minute skip takes
effect as one minute immediately, without rewriting stored data on upgrade.
Keep the 30-second forward and 10-second back defaults and the separate resume setting.

## 2026-12-13 – Vertical swipes in the phone player

Use the initial touch to select the side and the existing drag detector to
separate vertical gestures from seeking and zoom. Half the player height
covers the full range in either orientation. Override only window brightness
(minimum 1%) and restore its previous value on exit or picture-in-picture
so playback cannot change the global brightness setting. Use Android media
volume instead of player gain so hardware keys and swipes share one level.

## 2026-12-13 – Keep the phone navigation buttons together

At Henrik’s request, put Next between forward skip and playback speed in both
orientations. This keeps the navigation buttons together instead of separating
them with the speed shortcut. Without queue controls, speed still follows forward skip.

## 2026-12-13 – Manual updates on Fire TV

The TV only contacts the ChiliFin release feed when someone checks from About.
Keep the external nightly service independent and leave phone reminders and
F-Droid ownership alone. Wholphin uses a different release feed and version scheme.
Compare the build in the stable tag because consecutive builds may share a version name.
Prefer the Fire TV APK for the primary ABI and fall back to the universal APK.
Use the installed signing identity as the trust anchor. A matching download hash
alone cannot establish who signed an APK. Android still requires confirmation and
updates the same package in place to preserve accounts and settings.

## 2026-12-13 – Protect the TV resume position during video stalls

A Fire TV reported playback time while the viewer saw a spinner. On the TV, sample
ExoPlayer's rendered video counter every 250 ms for on-demand video. Start reporting
only after a first frame. Use the same position for the time bar, playback reports,
stream changes and segment checks. Explicit seeks set a new target. A renderer
counter is evidence of output to the surface, not proof of what reached the panel.

After five seconds show which stage is waiting. After 20 seconds without a frame,
reopen the same stream once at the last confirmed position. Give a growing buffer
time to fill. Pauses and playback suppression suspend recovery. Never restart a
live or dynamic stream, or rewind a non-seekable video. A picture returning after
a visible freeze can reveal a clock jump. Allow one corrective seek for that gap.
Keep both limits for the lifetime of the loaded stream to avoid retry loops.

When the video renderer has finished cleanly, allow audio to continue through the
end of the container. A long static frame without an end signal can still look
like a freeze. Only the player knows which output buffers it submitted.

Record bounded video diagnostics at info level. Fire OS may filter debug
events and rotate logcat before the user reaches Settings. Keep the recent timeline
in memory for manual log submission. The timeline contains no URLs or item names.

## 2026-12-13 – Swipe across the video to seek on phones

A horizontal drag on the picture previews the target time and the change in seconds.
Use 6.4 dp per second (roughly a millimetre) so the same motion works across orientations
and movie lengths. The time bar still covers the entire video. Keep the starting position
fixed while dragging and seek once on release to avoid repeatedly buffering a stream.
A second finger cancels the preview and allows pinch zoom. Streams and downloads share
the gesture. The existing tap and double tap actions keep their settings.

## 2026-12-12 – Finish the phone's back animation

The default predictive back gesture removed an opaque page at 70% of its original
size. A recording showed the title and controls disappearing together at that point.
Use one 320 ms transition for the gesture and the back button. The previous page
appears first. The outgoing page shrinks to the center and fades in the second half.
Navigation 3 controls progress and cancellation so a reversed swipe restores the page.

## 2026-12-12 – Put the speed next to forward skip

Opening More to change the speed takes attention away from the video. The phone
now shows the current rate immediately after forward skip in both orientations.
Tap it for all eight choices in two rows. The shortcut and More share the same
session setting for streams and downloads. Keep the existing restriction for audio
passthrough and leave the user's skip intervals unchanged.

## 2026-12-12 – Protect offline playback and episode progress in 1.0.3

A paused ExoPlayer can adjust its last reported time slightly. In the emulator, closing a
paused download wrote 5:35 back to Jellyfin after the sync had accepted 10:00. Accept
changes after actual playback, an explicit seek or the end of playback. Serialize saves
and match the account, item and download instance before writing. Give new downloads
their own storage directory so cancelling a worker cannot remove its replacement.
Existing downloads keep their paths. Discard old bytes before committing a new validator
when a server restarts a partial transfer. Retry failed refreshes up to three times.
Keep retrying unsent progress with backoff.

The TV player reports the selected Direct Play streams after a track change. When
changing the source of the same playing item, sample the position after the server
responds. Use an episode's own saved position when advancing to it. This preserves a
partial viewing of the next episode. Music and other queue entries keep starting at zero.

Converting an already small file can increase its size. A synthetic 8.4 MB source grew
to 18 MB with MPEG-TS overhead. Keep the one-track conversion available, explain the
trade-off and hide the estimate when it promises little or no saving.

## 2026-12-12 – Keep release channels and signing identities consistent

Use a reserved example domain in the Windows instructions. A scan of the staged ZIP
found a real LAN address in the installation notes. Check the home subnet in the
shipped notes, launchers, desktop application JAR and browser files as well as the APKs.

Use the same tested commit for every download. A GitHub release is still an explicit
publication step. The [delivery command](development.md#releases) checks the tag and
every asset before updating the private phone link and both browser origins. Preserve
the old assets so open tabs keep working. If site verification fails, restore the entry
points. Do not silently downgrade an already published Android build.

**Android CI before release (2026-12-13).** The combined Gradle step ran for over
80 minutes on build 2193. The previous nine successful runs on main each spent under
nine minutes on that step. Run unit tests and build debug APKs in separate steps so
GitHub shows which command is still running. Keep both in one job to reuse compiled
files and apply a single 20-minute limit to setup, tests and packaging.

F-Droid and F-Droid Basic installations skip the automatic GitHub check to avoid duplicate
prompts. Direct installations keep their updater, and everyone can check GitHub manually.
The signed repository is staged and verified before a directory exchange. Compare the
public bytes with the last private receipt on every run. Alert once per confirmed
incident and once on recovery to avoid hourly duplicates.

Both Android and repository signing keys are needed to keep installing updates without
changing trust. Encrypt both sets of signing files together, keep two archive copies
and store the decryption identity separately. Verify recovery with fresh signatures
in a separate account. Keep hosts, private paths and the recovery procedure for those
machines in the private runbook.

## 2026-12-12 – Defer submission to the official F-Droid catalog

Henrik is currently the only user. ChiliFin's own signed repository covers his update
needs, so the extra work of maintaining an official listing has little benefit for now.
Revisit submission only if other users express interest.

## 2026-12-12 – Keep private machine details out of Android packages

The phone server field uses a reserved example domain. FFmpeg and mpv record absolute
build paths, so compile them outside home directories and use a separate cache for the
rebuilt AARs. Reject old local AARs during release builds to protect existing checkouts.
The change applies to new builds. Previously signed downloads retain their original bytes.

## 2026-12-12 – Notify Henrik when the F-Droid sync fails

Use systemd's OnFailure handler so a missing interpreter or a timeout also triggers
a warning. Send only a fixed message to the existing homelab ntfy topic. Keep logs
on the box to avoid disclosing request details in phone notifications.

## 2026-12-12 – Public F-Droid repository for phone updates

Henrik wants to install updates without repeated browser downloads or a VPN. A dedicated
[public repository](development.md#f-droid) mirrors stable ARM64 phone releases with
their original APK signature so Android can update existing release installs in place.
A separate key signs the F-Droid index. Only the repository directory is public.
The Fire TV keeps its existing nightly updater for the 32-bit APK.

## 2026-12-12 – Browser version for 1.0.1 and later

The browser uses its package version for both Jellyfin sessions and feedback. Separate
strings had different precision and could identify a new build as an older release.
Keep the browser independently buildable and check its version against the native apps
when packaging a release.

## 2026-12-12 – Posters in History and Library

Henrik wants to recognize titles in History and Library as easily as in Movies and Series.
An episode's primary image is usually a landscape still. Cropping it to a 2:3 poster can
remove both the subject and the setting. Changing the window size cannot recover them.

- Use the movie or series poster in portrait cards. For an episode prefer its series
  poster, then the season poster when available. Keep a wide fallback image whole.
  Library overview tiles use a 16:9 frame for Jellyfin's wide library artwork.
- Keep the episode as the click target and source of progress and watched state.
  Show the series name and identify the episode by season, number and title. This keeps
  consecutive episodes distinguishable even when they share a poster.
- Use the artwork identifiers in the list response. Fetching the series details for
  every episode would delay scrolling. Keep dedicated episode lists and playback
  previews in landscape, where individual scenes help users pick an episode.
- Keep platform navigation and history grouping. A remote control, a touch screen and
  a mouse use different controls even when the artwork matches.

## 2026-12-12 – Standalone browser client

Henrik brought phase 4 forward and wants the phone and Linux workflows in the browser.
This supersedes the December 6 deferral. Keep the web build separate from Gradle and
Wholphin. React and TypeScript let the UI use native browser controls, Media Session,
Web Crypto and offline storage. The Kotlin SDK does not target browsers. Use Jellyfin's
official TypeScript SDK for API calls, including sessions, downloads and display preferences.

- Negotiate a conservative profile and use HTML media for compatible files. HLS.js supports
  Jellyfin transcoding in Chromium. The native fallback covers browsers with built-in HLS.
  Automatic quality requests up to 120 Mbit/s. On server 12.4.0, omitting the request limit
  produced `ContainerBitrateExceedsLimit` for several 24–35 Mbit/s samples. The same calls
  with this limit dropped that reason. Other codec constraints still applied.
- Keep the video element mounted between episodes for fullscreen. Track and bitrate changes
  renegotiate at the current position. Order session reports per sign-in, keep unsent progress
  across restarts and compare UTC timestamps before replay. Use the existing `ChiliFin.Theme`
  format, including explicit selections, pending writes and unknown newer colors.
- The service worker caches only the versioned static app shell. Store downloads per server
  and user. WebKit can deny file access and IndexedDB blob writes in private profiles, so
  keep a separate Cache API fallback for user-selected media. A separate converted MP4 can carry a selected soundtrack and burned-in
  subtitles even where native track selectors are unavailable.
- Use the existing Seerr browser session only after confirmation and check its user again
  before submitting a request. Cross-origin cookie restrictions can require opening Seerr
  directly. No application proxy, admin key, embedded test credentials or hosted service.

See [browser acceptance](browser.md) for what was actually tested and what remains open.

## 2026-12-12 – ChiliFin has its own public version

Henrik approved `ChiliFin 1.0.0 (Build <code>)` for phone, TV and desktop. The public version
comes from `gradle/chilifin-version.txt` in both builds. Android exposes it as `versionName`,
and both Jellyfin clients report it. The build number still counts commits, so two builds of
the same release can be distinguished.

- Keep Wholphin's `<base>-0-g<hash>` in `BuildConfig.WHOLPHIN_VERSION`. The upgrade handler
  reads and writes this value under the existing preference keys. Using ChiliFin's 1.0.0
  there would put existing installations below old migration thresholds again.
- Use the public label as the GitHub release title. Keep numeric tags and asset names so
  installed clients can still find updates. The phone only displays a title whose build
  matches the tag. Otherwise it shows the build number alone.
- Give the desktop JAR a stable name and load it first on Linux and Windows. Extracting a
  new release over an older one can leave a versioned JAR in the same folder, where a
  wildcard classpath alone might load the old app.

## 2026-12-12 – Combine account colors and build 2167 for the next release

Keep both histories so Android's commit count advances past the phone test build.
The PC account page exposes both the account theme and local playback preferences.
They share a settings file, so an update to either must preserve the other, including
a theme waiting for a connection. On the phone, use the theme's foreground and accent
for play and pause while retaining the measured control bounds for the skip button.

## 2026-12-12 – One color theme per Jellyfin account

Use the eight Wholphin themes plus ChiliFin turquoise. The TV keeps its existing device
theme until someone chooses a theme for the account. Phone and desktop keep turquoise by
default. Picking even the current color explicitly shares it. The video itself and subtitle
styles are independent of the controls.

- **Where to change it.** Phone: Settings → Appearance. TV: Settings → Interface →
  Application Theme. Desktop: Account → Color theme. The theme changes in place, including
  the player, without restarting playback.
- **Storage.** All three use the Jellyfin SDK and the same display preferences client
  `ChiliFin.Theme`, ID `default`. A separate client avoids competing with the home screen
  for the same preferences document. Only the theme name and change time are added to
  `CustomPrefs`. Server and user identify the local cache. No new server or plugin is needed.
- **Visibility.** Refresh on sign-in, on return and every minute while visible. An
  unfocused desktop window and a paused Android activity can still show video on a second
  monitor or in split screen. Stop polling when minimized or stopped. The Android dream
  reads the cache so it cannot retry the activity's pending upload independently.
- **Offline.** The last account supplies the color for downloads on cold start. After a
  sign-out, discard that fallback even if the stored session has yet to clear. Upload
  explicit choices immediately and keep an unsent change across restarts. If the server
  already has that color and timestamp, clear the retry marker without a second write.
  A newer unknown theme retires a stale queued edit while older clients keep their local color.
  A newer server choice wins over an older queued edit by device time. This assumes clocks
  agree. Simultaneous writes can still race because the API has no compare-and-set.
- **Player contrast.** Once the account has a theme, use its accent and matching icon
  color on focused TV controls. The original orange border gave a light icon only 2:1
  contrast. Opaque slider tracks keep all nine accents distinguishable over bright video.
  The TV retains its existing device palette until an explicit choice.
- **Builds.** Both Gradle builds compile the same theme sources in `shared/`. The rest of
  the shared module remains outside the Wholphin build. Keeping two copies of the sync code
  would make it easy to break the wire format or the offline rule on one platform.

## 2026-12-12 – Keep the phone player running across a screen lock

Henrik wants to press the power button in the player or in picture-in-picture and keep
listening without a gap. Pausing and resuming can produce a gap and trigger the rewind on
resume. Starting a new audio stream would also require a new request and a seek.

The phone page attaches its existing player session to a private Media3 playback service
while visible. A download has its own local session. Android can show media controls and
keep the process in the foreground during playback. ExoPlayer keeps the CPU awake and
also requests a Wi-Fi lock for a stream. MPV uses a partial wake lock while playing.
The display can turn off normally. The app keeps the current media source and bitrate,
so locking the screen does not turn a video stream into a lower-bandwidth audio stream.

The pause callback can precede the change in display state. Defer the decision to stop
until the activity is no longer visible. Keep an already started video when the screen is
off or locked, leave manual pauses alone and retain the existing sign-in checks. Closing
the player or dismissing the task ends playback. Detach the service and release the MPV
wake lock on an ordinary stop even when Compose defers disposal. Both backends pause
when Android reports that headphones were disconnected.

The phone's next episode timer observes playback state in the ViewModel scope. A card
first created during the credits could otherwise wait for a screen refresh until unlock.
The card displays the same timer, and cancellation, manual play and the "Still watching?"
prompt take precedence. The TV keeps its own lifecycle and timer behavior.
Use the [device checklist](development.md#device-checklist) to check actual audio continuity.

## 2026-12-12 – Review Wholphin weekly and take independent fixes early

Henrik wants useful improvements before the next stable release. Review the
[development branch and stable release](wholphin-review.md) separately, once a week during
active work and before each ChiliFin release. The comparison reads GitHub and leaves the
checkpoint for the person reviewing the changes. A failed or partial lookup must never
hide unreviewed work. There is no background job.

Keep the source IDs in Git. Small, independent fixes can go into the current Android base
after testing. Take SDK changes, migrations and related build changes together in an isolated
trial first. Continue to merge complete releases with their history. This lets a fix reach
ChiliFin without importing unrelated development work or changing the upgrade version.

## 2026-12-12 – Rehearse the first shared Android query separately

The stable upstream release is still 1.1.2. Keep the two current builds independent until the
upstream SDK update. Use history for the [first integration test](wholphin-base.md#first-shared-query-in-the-isolated-copy)
because the two platforms use the same paging and sorting but need different artwork and
metadata. Passing the signed-in client into the query keeps account handling with each app.
This avoids introducing a second session manager on Android.

## 2026-12-12 – Send the last known position for the right playback

- On Android, sample the item, position and pause state on the player thread, before reusing the
  player. The old implementation could read the next episode's position on a later coroutine.
  Tests against the previous code reproduced that race, duplicate stops and progress arriving
  after a stop. A single ordered queue of reports per player now spans stream changes. A
  failed start is retried and an unresponsive request has a four-second budget. Retrying an
  ambiguous stop could overwrite the state of a newer playback.
- If playback never started, close any opened live stream, remux or transcode by its own ID. Once
  playback started, a stop with no reliable position carries `failed = true`. Jellyfin 12.4
  [treats a successful stop without a position as completion](https://github.com/jellyfin/jellyfin/blob/v12.4/Emby.Server.Implementations/Session/SessionManager.cs#L1176-L1203).
  A deliberate seek to zero after a positive position still counts. While the player reports
  the end of the file, keep its duration even if a later callback reads zero. The test
  account retained 5:06 on a failed stop. The original Direct Play incident on the Stick
  remains unconfirmed.
- On the PC, include in-flight progress in the same lock as start and stop. Release the lock
  on an IO thread so a synchronous window close can finish. When changing tracks or episodes,
  stop mpv before reporting the old stream's end. Otherwise an HLS segment request can restart
  the old encoder. A live test with external subtitles left it working for at least 15 seconds
  after shutdown. With the new order the session was clear at each check.

## 2026-12-12 – Date offline progress on the server clock

The latest change still wins. Store elapsed time and Android's boot count alongside each new
unsent progress entry, including remainders after deleting a download. During sync, ask Jellyfin
for UTC once per server with a pending timestamp. Within one boot, subtract the age of the
change and use that time for both conflict resolution and the write. A ten-minute phone clock
error in either direction used to select the wrong change.

Keep the original timestamp for differences up to five seconds to avoid network jitter. A slow
or unavailable time request, a clock sample in a repeated local hour, an older record, a reboot
or an unavailable boot counter also falls back to the original timestamp. Inferring an age
across reboots would be unreliable. Persist the timestamp before sending so a worker restarted
between upload and acknowledgement cannot mistake its own write for a newer server change.
Only clear the pending write if the snapshot still matches. A positive server position also
resumes a rewatch when Jellyfin has retained the watched flag.

SDK 1.7.1 caches the time zone separately for each model's date field. A Berlin to London
change during the same process produced a one-hour difference between the server clock and
last-played time for the very same instant. An upload also arrived an hour early in the
serialization test. Use each model's serializer to recover its UTC offset and to construct
the timestamp for a position update. This also applies when deciding where to start a local
copy. The date for marking a title watched is a URL parameter, which the SDK formats in the
current zone. Tests changed the zone after the serializers were initialized and verified the
instant in both directions.

## 2026-12-12 – Account changes, library results and touch controls

- Validate Seerr credentials and settings on a separate client with its own cookies. Replace
  the login in one Room transaction for the Jellyfin account selected at submit time. Serialize
  activation with account changes. A late save can finish for its owner without replacing the
  active account. The phone page binds request IDs to the Jellyfin account, Seerr server and
  Seerr user that supplied the details. This allows a new client after sign-in is restored.
  Sending or cancelling uses the checked client throughout.
  An HTTP test uses a loopback service because a live request can initiate downloads.
- Publish library filters immediately, cancel obsolete loads and serialize preference writes.
  Only the latest result or error may reach the screen. A dirty home editor uses the same
  save/discard decision for back and tab navigation. Both queues use occurrence indices because
  a media ID can repeat.
- Reuse TV chapter images and the TV genre backdrop preset on phones. A chapter without a tag
  can have a trickplay tile. With neither source, keep the placeholder without a network request.
  Keep the skip action clear of the measured controls, give the time labels stable widths,
  and let next-episode actions wrap at large text sizes.

## 2026-12-12 – PC library and playback preferences

Jellyfin sorts and filters the whole library. Each query owns its pagination and a refresh
replaces the loaded range in bounded pages. This prevents a late response from changing a
different filter and keeps the scroll position after a favorite is removed.

Keep auto-play, episode limit, skip duration, bitrate and subtitle space in the local settings
file. Defaults preserve unlimited quality and the full video area. The episode prompt follows
Android, including the first episode in the count. Mouse motion alone does not reset it. Read
speed from mpv since hiding the controls removes the menu and its local state. Moving plain
subtitles cannot move positioned ASS text, so an optional setting reserves the measured space
for controls and the next episode card.

## 2026-12-11 – Resume position: undo ExoPlayer's jump to 0, progress timer independent of the start report

Henrik lost the resume position of an episode he was re-watching (2026-12-10). Checking it in the
emulator with the test account found two problems in code taken over from Wholphin:

- **Jump to 0 with transcoding and external subtitles.** For a transcode Jellyfin delivers the
  subtitles as a separate file and extracts them from the MKV on the first request, which took
  longer than ExoPlayer's 8 s HTTP timeout. ExoPlayer retries a progressive load of unknown length
  from the beginning and reports position 0; because the subtitle file is merged with the video
  (`MergingMediaPeriod`), the whole playback moved from the resume position to 0
  (`DISCONTINUITY_REASON_INTERNAL`). Stopping before 5 % of the runtime then made Jellyfin drop the
  saved position. Seen three times in the emulator (5:00 → 0 after three timeouts), only on the
  first request of a subtitle; direct play (the usual case on the stick) is not affected.
  Fix: `ChiliStartJumpGuard` seeks back when the player jumps from ≥ 10 s to the start of the same
  item on its own, only for seekable items. Checked: resume at 5:00 kept, server stored 6:05.
  Rejected: a longer HTTP timeout (slows down detecting a dead connection for every stream and only
  moves the limit), passing `startTimeTicks` to the server (does not change the merged period).
- **No progress when the start report failed.** The 5 s progress timer was scheduled only after a
  successful `reportPlaybackStart`; one failed start report meant no progress for the whole
  playback. The timer now starts right away, the start report is retried on the next tick and never
  sent after the stop. Normal case checked in the emulator; the failure case was not simulated.
- Not explained yet: Henrik's own case was direct play on the stick. Its position was already gone
  right after switching from episode 6 to 7 in the player; the same switch stored the position
  correctly in the emulator (ExoPlayer). Open until there is an app log from the stick.

## 2026-12-10 – Phone scroll smoothing: cache windows, sized Coil requests, per-page pager invalidation and baseline profile

After Henrik noticed slight scroll lag on his phone (Samsung Galaxy S25 Ultra, 120 Hz / 8.3 ms frame
budget), the phone UI lists and image loading were tuned:

- **Moderate Dp cache windows and nested row prefetch (`HandyScroll.kt`)**: vertical `LazyColumn`s
  use `LazyLayoutCacheWindow(ahead = 300.dp, behind = 200.dp)`, vertical `LazyVerticalGrid`s use
  `(ahead = 240.dp, behind = 160.dp)`, and nested `LazyRow`s use
  `LazyListPrefetchStrategy(nestedPrefetchItemCount = 5)` (Compose's default of 2 leaves 2–3
  visible poster tiles to compose synchronously when a row enters the viewport). Rejected: larger
  fraction windows (`0.75f`/`0.5f`), which in emulator measurements caused burst composition on
  3-column grids when reversing scroll direction.
- **Explicit `contentType` on phone lazy containers** so Compose does not try to recycle structurally
  unrelated slots (e.g. hero cards or series headers into poster rows or episodes).
- **Sized Coil requests (`handyBildAnfrage`), `mitBildBreite` and own OkHttp image dispatcher**:
  passing explicit pixel bounds with `Precision.INEXACT` lets Coil resolve RAM hits synchronously
  instead of waiting for `ConstraintsSizeResolver` after layout and unifies memory cache keys across
  home rows, grids and detail pages. Jellyfin `/Items/.../Images/...` URLs without size parameters
  (cast portraits and Seerr items matched to Jellyfin) now get `fillWidth` appended instead of
  downloading ~1 MB originals. `CoilConfig` gives image loading its own OkHttp `Dispatcher`
  (`maxRequestsPerHost = 10`) so poster grids over HTTP/1.1 do not queue behind OkHttp's default
  5-request cap.
- **Per-page Compose state and quiet prefetch in `RequestPager`** (`chillfin:`): each page has its
  own `MutableState` so loading page N does not recompose visible tiles from page N-1, concurrent
  fetches for the same page are deduplicated, and reading in the last quarter of a page (`pageSize >= 8`)
  prefetches the next page.
- **Lighter tile hot path and ART baseline profile**: `HandyFortschritt` draws directly with
  `drawBehind` instead of Material 3 `LinearProgressIndicator`; `HandySerienSeite` scopes download
  state collection per episode row; `ChiliFeedbackDialog`'s shake listener drops per-event `Triple`
  boxing; `app/src/main/baseline-prof.txt` pre-compiles hot phone scroll, pager and Coil paths in
  release APKs (`assets/dexopt/baseline.prof`, 19.7 KB) to avoid Compose JIT jank after self-updates.

Checked on 2026-12-10: Android unit tests (`HandyScrollTest`, `RequestPagerScrollTest`,
`RequestPagerRefreshTest` and full `:app:testDefaultDebugUnitTest`), desktop rule tests
(`CancellationRuleTest`, `DocsMarkdownTest`), R8 release build (`:app:assembleDefaultRelease` with
`compileDefaultReleaseArtProfile`), and emulator `dumpsys gfxinfo framestats` (home and library
grids; release build stayed under 8.3 ms on 62/62 cold home frames, 64/64 warm home frames and
98/98 cold series grid frames). Not checked: real 120 Hz Galaxy S25 Ultra hardware and real Fire TV Stick.

## 2026-12-10 – "Still watching?" after a number of episodes (Android)

Henrik's night on the Fire TV: ChiliFin played 11 episodes from 21:59 to 01:58. The last key press
was around 23:50; Wholphin's "Pass out protection" (time since the last key press, default
2 hours) let the episodes run for almost four hours. Henrik wants it to stop after e.g. two
episodes without a key press, as Jellyfin for Android TV does ("Still watching").

- New setting "Ask \"Still watching?\"" / „Schaust du noch?“ fragen: off, after 2, 3 or 5
  episodes, default 3 (the choices come from Jellyfin for Android TV, `StillWatchingBehavior`;
  only the idea, no code). Proto field `still_watching_episodes = 1003`; 0 = not set = 3, so
  existing installs get 3 too; off is stored as -1.
- Counted are the episodes in a row without a key press, including the first: with 2, episode 1
  and the automatically started episode 2 run, episode 3 does not start on its own. A key press
  (the places that already call `reportInteraction`: TV key up in the player, phone touches)
  resets the count. Pass out protection stays as it is and applies too; whichever limit is
  reached first wins.
- At the limit the next up card shows "Still watching?" instead of the countdown (TV: heading of
  `NextUpEpisode`, the focused card starts the episode; phone: label of the card and the button
  "Keep watching" / „Weiterschauen“). Starting from there counts as a key press and resets the
  count. Without an answer nothing starts. With auto play turned off nothing changes.
- Checked in the emulator (TV and phone, test account, limit 2, seeking to the end via the
  server API so no key press was involved): episode 2 started on its own, at the end of
  episode 2 "Still watching?" appeared and nothing started for minutes; "Keep watching" started
  episode 3, after which episode 4 started on its own again and the question came back at its
  end. The TV log shows `keepScreenOn: false` at each episode end and no `true` afterwards.
- The screen may sleep afterwards: the player keeps the screen on only while it plays
  (`PlaybackViewModel.onIsPlayingChanged` → `ScreensaverService.keepScreenOn` →
  `FLAG_KEEP_SCREEN_ON` in `MainActivity`); at the end of an episode the flag is cleared, and
  no player sets a wake lock. Exception, unchanged: with Wholphin's in-app screensaver turned on
  (default off) the app keeps the screen on all the time and shows its own screensaver.
- Where: TV under Settings, group "Next up"; phone under Settings → Playback → Next up; each
  right below pass out protection. Rule in `ui/playback/StillWatching.kt`
  (`StillWatchingTest`); Wholphin's files only call it.
- Rejected: shortening pass out protection (a time limit does not fit episodes of different
  length, and Henrik thinks in episodes); a separate dialog over the player (the next up card
  already sits in the right place and has the focus); a time limit per episode count like
  Jellyfin's 60/90/150 minutes (pass out protection already covers the time).

## 2026-12-10 – Remote commands eventually reconcile with the server

The phone clock retries an unchanged server report once the six-second command lock expires
if the expected state has not been confirmed. Otherwise a failed seek, pause or resume leaves
the panel showing the optimistic state forever. Confirmed commands keep ignoring duplicate
polls, so a running clock does not rewind every two seconds.

A paused seek to zero must reach the server too. Wholphin's activity listener now allows zero
after it has reported positive progress for the same item (`chillfin:` comment). This also
works with MPV, which does not emit a position-discontinuity event for a seek. The general
`position > 0` guard was introduced in Wholphin
commit `cbcae526` together with deferring reports until playback starts; keep that startup
protection so an initial zero cannot replace a saved resume position. Rejected: accepting
unchanged reports without the player fix (undoes a successful paused seek to zero), or
allowing every zero sample (also changes startup reporting). Older target clients that never
report a paused zero position cannot confirm that seek; updating the TV client is necessary.
Checked on 2026-12-10 with the TV and phone emulators (ExoPlayer, test account): a paused seek
to 0:00 from the phone reaches the server (`PositionTicks` 0, paused) and the phone stays at
0:00; pause, resume and a paused seek to the middle stay in sync. Not checked: MPV, the real
Fire TV Stick and a lost command over real Wi-Fi.

## 2026-12-10 – Bound the feedback log by text size

The in-memory feedback log keeps at most 600 entries and 256,000 characters, with each message
limited to 16,000 characters (then marked `[truncated]`). A count alone does not bound memory
when a player error contains a large stack trace. Timestamp formatting shares the buffer lock,
because `SimpleDateFormat` is mutable and logging runs on multiple threads.

## 2026-12-09 – Phone player: design "A · Klar"

Henrik wanted to work on the look of the phone player. The agent showed the current state and two
drafts on a real frame; Henrik chose draft A ("Klar"), the offline player included.

![Phone player after the change: portrait and landscape](images/phone-player.jpg)

- **Same places as decided on 2026-12-07** (controls at the bottom left, nothing in the middle of
  the picture), but a clear order: play/pause is a white circle (46 dp landscape, 56 dp portrait)
  with a dark icon, a small spinner in it while buffering; the skip buttons stay plain icons.
- **Times at both ends of the time bar** in one line ("6:59 ──●── -16:45") instead of
  "6:59 / 23:45 … -16:45" above it. The total length is no longer shown on its own.
- **Audio and subtitles as small labels with the current language** ("Japanisch", "Deutsch",
  "Aus") instead of a music note and a subtitle icon. The name is the language of the chosen
  stream from the server (`Locale` display name, so German on a German phone), else the stream's
  title; the offline player uses the start of its track name. "More" is three dots instead of
  a gear.
- **Portrait: the controls frame the picture.** Title row right above the video, time bar, play
  row and the audio/subtitle labels right below it, instead of at the top and bottom screen edge
  with half a screen of black in between. When the picture fills the screen (zoom "fill") or the
  space is too small, they move to the edges as before. Own file `HandySpielerSteuerung.kt`.
- **Skip intro/credits** is a dark label with a thin line that runs out while it is shown by
  itself (the "Show skip button for" time), instead of a large filled teal button.
- Rejected: draft B, a floating rounded bar without gradients. It covers more of the picture, and
  a real blur behind it is not possible over the video (Android draws the video in its own
  surface layer), so it would only be semi-transparent.

## 2026-12-08 – Fire TV: decode DTS on the stick instead of passing it through

- Symptom: Overlord S1 (German and Japanese track DTS-HD MA) suddenly had no sound on the
  bedroom stick; menu theme music still played.
- Finding: ExoPlayer sent the DTS core as a bitstream over HDMI (`AUDIOINFO format: 7`,
  AudioFlinger direct output `AUDIO_FORMAT_DTS`), because the TV (Samsung, no audio system on
  CEC) reports DTS 5.1 in its EDID. Episode 1 ran that way from 21:35 to 21:54 with sound; after
  restarting playback the stick did exactly the same, but the TV stayed silent. No HDMI hotplug in
  between, so the change was on the TV side. Theme music is PCM and was not affected.
- Fix: on the stick "Use FFmpeg decoder module" = "Prefer FFmpeg". The FFmpeg renderer comes
  before MediaCodec, decodes DTS (and AC3/E-AC3) to PCM, and the TV gets the same kind of audio
  as the menu music. Henrik confirmed sound right away.
- Kept as a device setting, not as a new app default: with TV speakers nothing is lost (the
  stick's HDMI PCM is stereo, the TV mixes down anyway), but with a receiver a default change
  would take away real surround. Wholphin on the same stick is not touched (`AGENTS.md`) and can
  show the same silence with DTS files.
- Rejected: "Always downmix to stereo" (makes the server transcode every multichannel file),
  restarting the TV only (does not prevent it next time).

## 2026-12-08 – Theme music off by default

Henrik noticed on the Fire TV after a reinstall that series pages play their theme music, and
too loud. Wholphin's default is "Medium". ChiliFin now starts with "Play theme music" set to off
(`AppPreference.PlayThemeMusic`, one line in a Wholphin file, because the default lives there).

- Only fresh installs (or cleared app data) are affected. Installs that already have saved
  settings keep their value, also if it is "Medium"; Henrik can switch it off once in Settings.
- Rejected: a migration that switches it off for everybody. It would also overwrite a volume
  someone chose on purpose, and Henrik asked for the default only.

## 2026-12-08 – Feedback button, phone self-update, silent crash reports

Henrik asked how to make the app "a hundred times better". The agent's answer: not more features
but a short loop from Henrik's use to the agents. Henrik chose four levers on 2026-12-08:
feedback button, self-update, crash reports, Wholphin 1.2.0 (wish list, same date).

- **Feedback goes to the own Jellyfin server as a client log document** (`POST
  /ClientLog/Document`, the way Wholphin already sends crash reports and "Send app logs"). Text,
  a screenshot (JPEG, Base64) and the app's last 600 log lines (INFO and up, kept in memory by
  `ui/chili/ChiliLogPuffer.kt`, because Android 16 gives an app nothing from `logcat`; checked in
  the emulator, where Wholphin's own "Send app logs" sends an empty log); the server allows up to 1 MB (checked:
  541 KB accepted, 1.1 MB rejected with 413); since 2026-12-10 the app limits documents to
  900,000 UTF-8 bytes, shortening text at code-point boundaries and omitting a screenshot that
  does not fit. Character counts alone let Unicode logs or large screenshots exceed the server
  limit. `tools/feedback-holen.py` on the T3 Box collects new documents every
  15 minutes into `~/chilifin-feedback/` (outside the repo, because the repo is public and
  screenshots show the library) and sends one ntfy message each. Rejected: an own upload
  service (one more thing to run), GitHub issues (public).
- **How to open it:** TV with the menu key (☰ on the Fire TV remote; Wholphin does not use it),
  phone by shaking firmly or Settings → About → "Send feedback". Reason: it has to work on every
  page, also in the player, and the screenshot must show the page the problem is on.
- **Phone updates itself from the GitHub releases** (`chilifin-<code>`), checked at app start at
  most every 12 hours, one offer per version ("Later" hides it until the next one; after the
  installer opened the offer stays, because the first time Android detours through "Install
  unknown apps" and drops the installer), APK checked
  against GitHub's SHA-256 digest (or `SHA256SUMS`) before Android's installer asks. Own small
  updater (`ui/chili/ChiliUpdate.kt`) instead of Wholphin's `UpdateChecker`, which compares
  `v1.2.3` version names and would need changes in a Wholphin file. The install permission is
  back in the build (`app/src/default/AndroidManifest.xml` removed).
- **The TV updates over ADB at night,** like Wholphin: the homelab updater
  (`prox-controll/tools/firetv_wholphin_update.py --app chilifin`) installs a new release when
  the stick is in standby. Rejected for the TV: the in-app prompt, which would ask Henrik on the
  TV and needs clicks with the remote.
- **Crash reports without a question:** Wholphin asked "Wholphin has crashed!" first. Now the
  report goes to the server right away (the TV setting "Send crash reports" still turns it off;
  the phone has no such switch),
  marked with the first line `ChiliFin crash report` for the collector.
- **Diagnostic authentication values are redacted before upload (2026-12-10).** Jellyfin SDK
  stream/image URLs can include `ApiKey`, and player errors and music logs include those URLs.
  Feedback text, feedback logs and crash fields now hide URL/header tokens and the active session token;
  nested crash JSON also hides common credential fields while keeping its structure. Filtering
  happens before JSON serialization and feedback size limiting, so escaping and truncation
  cannot break it. Screenshots remain subject to the feedback dialog's existing selection.
- **Wholphin 1.2.0** is not released yet (latest tag `v1.1.2`, checked 2026-12-08). A trial merge
  of Wholphin's `main` (26 commits) gave 2 conflicts; the real work is the Jellyfin SDK step
  1.7.1 → 1.9.4 with renamed API extensions (details in `plan.md` → "Ongoing").

## 2026-12-08 – Releases on GitHub, named after the versionCode

Henrik asked for a release after merging everything. Releases are GitHub releases tagged
`chilifin-<versionCode>` (first: `chilifin-2083`), with signed APKs for the Fire TV and the phone,
a universal APK and the PC app for Linux and Windows. Procedure in `development.md` →
"Releases".

- **Name after the versionCode,** because the version name stays in Wholphin's pattern
  (`1.1.2-0-g<hash>`) and the docs already call builds by their versionCode ("release 2029").
  Rejected: own semantic versions like `v0.1.0`, which would clash with Wholphin's `v1.x` tags
  in the history and say nothing the versionCode does not.
- **By hand, no CI:** the native extensions and the signing key exist only on the T3 Box and
  the main PC, not on GitHub.

## 2026-12-08 – Adjustable display time for the "Skip intro" button (Android)

Henrik: the skip intro button on the APK should be adjustable up to 15 s, it was fixed.

- Wholphin hides the button after a fixed 10 s if nobody touches it (TV and phone player).
  New setting "Show skip button for", a slider from 3 to 15 s in 1 s steps, default 5 s
  (Henrik's wish, same day: 10 s is too long by default). `SegmentButtonTimeout`, proto field
  `skip_segment_button_seconds = 1002`; 0 = not set = 5 s, so existing installs get 5 s too.
- Where: TV under Settings → Advanced → Playback → Skip behavior (next to the intro/credits
  choices), phone under Settings → Playback → Skip behavior.
- Minimum 3 s instead of 0: 0 would hide the button right away, which the existing choice
  "Ignore" already does. On the phone the button stays reachable while the controls are shown,
  as before.
- The PC app shows the button for the whole intro, so it has no such setting.

## 2026-12-07 – Same player, server search and history on PC, phone and TV

From Henrik's test of the PC application on 2026-12-07 (seven findings, `wishes.md`). His
words: everything should work and look right on every device, and all apps should have the same
functions.

- **Server search on the PC:** the sign-in page lists Jellyfin servers that answer the SDK's
  UDP search (`DiscoveryService.discoverLocalServers`, port 7359; it is in `jellyfin-core-jvm`
  too, so no own UDP code). The search repeats every 10 s while the page is open; a click
  connects. The address field stays below ("Or enter the address"); its hint is only
  "e.g. 192.168.1.10:8096" so it fits on one line.
  - **T3 Box:** its firewall (ufw) drops the server's answer, because the answer to a broadcast
    is not a tracked connection. The search finds nothing there, while it works with a narrow
    rule (`ufw allow proto udp from 192.168.178.0/24 port 7359`; set only for the check and
    removed again). Not changed for good: the box is no media client. A PC with an active
    firewall needs the same rule.
- **Player controls at the bottom left on all devices:** back 10 s, play/pause and forward 10 s
  sit below the time bar on the left (PC and phone; the TV had them at the bottom already).
  Nothing is in the middle of the picture any more; on the phone the dark layer covers only
  the top and bottom edge instead of the whole picture. Tap on the picture keeps its function
  (PC: pause, phone: show/hide the controls), double tap too (PC: fullscreen, phone: skip).
- **Thin sliders:** time bar and volume are a 4 dp line with a 10 dp round thumb; both grow to
  6 dp and 14 dp under the mouse or while dragging (phone: 12 → 18 dp thumb for the finger).
  Own composables (`SlimSlider`, `HandySchmalerRegler`) instead of Material's slider, whose
  thumb is a tall bar. The TV's seek bar keeps Wholphin's drawing with the same proportions
  (4 dp, focused 6 dp, dot 1.2 × the line height instead of 6/12 dp and a larger dot).
- **History ("Verlauf"):** a page with everything played, also finished titles, grouped by day
  ("Today", "Yesterday", "Saturday, December 5"), the last played first, at most 200 titles.
  Jellyfin has no history endpoint: the page asks `/Items` sorted by `DatePlayed` descending and
  reads pages until the first item that was never played (Jellyfin sorts those last). Place: PC
  side bar, phone library tab below "Favorites", TV nav drawer below "Favorites" (one row per
  day, built from the home page's rows). Rejected: Jellyfin's activity log (admin only, also
  lists other users).

## 2026-12-07 – Images in the docs as Markdown, visible in T3 Code

Henrik's wish: logo, designs and screenshots should be visible where he reads the docs, in
T3 Code's file viewer. Its Markdown preview does not render HTML; the README screenshots
(`<img>` tags) stayed invisible there and the logo was not shown anywhere.

- Images are embedded with `![…](relative path)`, never with HTML tags. Rule in `AGENTS.md`.
- The four portrait phone screenshots are combined into one image
  (`images/phone-overview.jpg`), because Markdown cannot set a width; four full-size portrait
  images in a row would fill several screens. Rejected: keeping `<img width=…>`, which only
  GitHub shows.
- The logo (icon and banner) is shown in the README and next to the logo decision.

## 2026-12-07 – Pop-out playback and back to "All" on the phone home page

From Henrik's voice notes of 2026-12-06 (`wishes.md`), for phone and TV.

- **Pop-out (picture-in-picture):** leaving the app while a video plays moves it into the
  system's small window, with only picture and subtitles. Only while it plays: a paused video
  does not pop out, because a still picture in a window over everything else is in the way.
  Android 12 and later enter the window by themselves (auto enter, smooth with the home
  gesture); Android 8 to 11 (the Fire TV Stick has Android 11) enter it from `onUserLeaveHint`.
  Closing the window ends playback exactly like leaving the app did before; expanding it brings
  back the full player. Devices without the system feature (e.g. the Android TV emulator) keep
  the old behavior. Own file `ui/playback/PopOut.kt`; Wholphin's `PlaybackLifecycleObserver`
  no longer pauses while the activity is in the window.
- **Fire TV Stick (checked 2026-12-07 with a debug build and the test account):** the stick
  reports the picture-in-picture feature, but pressing Home during playback ends the app
  immediately: Fire OS logs `am_kill … mem pressure detected - checkKillAppGoingIntoBg` (1.7 GB
  RAM). No window appears; the app closes as before. Not pursued further: the stick's memory is
  the limit, not the code.
- **Back on the phone home page:** Henrik's words: in "Serien" back closed the app, he wants
  "All" first. While a library chip is selected and the home page is the only open page, back
  returns to "All"; the next back leaves the app as before. Other pages are unchanged (back goes
  one page back).

## 2026-12-06 – Faster remote skips, skip back on resume only after a longer pause

Henrik found skipping with the remote laggy and resuming jumpy. The jump came from his setting
"Skip back when resuming playback", which Wholphin applies after every pause, even a short one.

- **New setting "Minimum pause before skipping back"** (Settings → Playback: none, 5 s, 10 s,
  30 s, 1 min, 5 min). Henrik asked for a choice between "always" and "only after a while";
  one list covers both. The default "none" keeps Wholphin's behaviour, so nothing changes until
  it is set. The proto field has number 1001 so Wholphin's future fields cannot collide.
- **Left/right skip on key down** instead of on key up. Wholphin waited for the release so that
  a hold could become an accelerated seek; holding still accelerates from the 8th repeat, it
  now just starts with one normal skip.
- **Fast forward / rewind keys skip once, on key down.** Wholphin handled them on key up and
  let the key down through; Android then handed it to the MediaSession as well, so one press
  skipped twice (measured in the emulator: 30 + 15 s forward, 10 + 5 s back). The app now
  consumes both events.
- **Remote skips land on the next keyframe in skip direction** (`SeekParameters.PREVIOUS_SYNC`
  / `NEXT_SYNC`, only for left/right and the remote's skip keys). An exact seek decodes all
  frames from the previous keyframe to the target first. The skip is never shorter than set
  and at most one keyframe interval longer (2 s in the anime checked). Chapters, the seek bar
  and the resume position stay exact. Rejected: `CLOSEST_SYNC`, which can jump in the wrong
  direction when keyframes are further apart than twice the skip.
- Rejected for now: a back buffer in ExoPlayer, which would make skipping back instant. It
  counts against the same memory budget as the forward buffer (about 140 MB); with a 4K remux
  a 15 s back buffer alone would fill it and stop forward loading. Only worth it with a limit
  by bytes.

## 2026-12-06 – Chapter cards fall back to the trickplay frame

Henrik saw empty chapter cards in the player. Cause: Jellyfin only stores chapter images when
"Extract chapter images" is enabled for a library, and on CT 108 it is off in all libraries
(trickplay is on for "Filme" and "Serien"). The chapters therefore have no image tag and the
image request fails. Wholphin shows the same empty cards.

- **Chapters without an image show the trickplay tile at their start position**, cut out of
  the sheet in the app (`ChapterTrickplay`, `rememberChapterImageModel`, Wholphin's existing
  `CoilTrickplayTransformation`). The smallest trickplay width of the item's own media source
  is used, which is enough for a card and the cheapest to decode; the sheet URL is the one
  playback already prefetches. A chapter image from the server still wins when there is one.
- Rejected: switching on chapter image extraction on the server. It costs a run of ffmpeg over
  the whole library, is a change to the production server and would only help ChiliFin as much
  as the trickplay frames do already.

## 2026-12-06 – Phone: feature parity with the TV (step 2.8)

Henrik's wish (`wishes.md`); built by five agents in parallel (`plan.md` → "Step 2.8"). Choices
of the agents and the integrator, reversible:

- **Shared frame first, then lanes in own files.** New pages implement
  `HandyZiel.EigeneSeite` in their own file and draw themselves; players implement
  `HandyZiel.SpielerZiel`; strings per lane in `strings_handy_<lane>.xml`. Reason: five agents
  could work at the same time without touching the same files, and the merges had no conflicts.
- **Out of scope: music, live TV, photos, books.** The server has none of them (checked
  2026-12-06), so they would be unused and untestable. TV-only settings (screensaver, refresh
  rate, D-pad, launcher tiles, interface language) are not offered on the phone.
- **Item menu on long press** on every tile and a "more" button on detail pages, with the
  entries of Wholphin's TV context menu. "Remove from continue watching" does what the TV does
  (Wholphin's own `removeContinueWatching` is an empty stub). Shuffle is not offered for plain
  folders (Wholphin's queue does not support them). "Play from start", chapters, extras and local
  trailers always stream: they bypass a download and a chosen remote TV.
- **Detail pages use an own ViewModel** (`HandyDetailDaten.kt`) on Wholphin's services instead of
  `MovieViewModel`, because those ViewModels navigate through the TV's `NavigationManager`
  (delete calls the TV's back) and start theme music and the backdrop.
- **Correction** to "Library grid sorted by name" (step 2.3 below): the phone now has sort,
  filter, grid/list and letter jump. It stores its choice in its own SharedPreferences
  (`handy_browse_ansicht`) per user, library and tab; the TV's saved sort/filter is still neither
  read nor written. A library opens on the "Library" tab (the TV opens on "Recommended").
- **Correction (review fixes):** "Play all" and "Shuffle" in a library or collection now follow
  the active filter, "Play all" also the sort, as on the TV (`AbspielenListe` carries `filter` and
  `sortierung`). Earlier they ignored both because the contract lacked the fields. They are hidden
  for plain folders, which Wholphin's queue cannot play. Playlists have no sort/filter, so "play
  from here" matches the player's order.
- **Queue player on `Destination.PlaybackList`**, with a new field `maxBitrate` (marked
  `chillfin:`; the TV never sets it, so it behaves as before), so the per-network limit applies
  from the first segment instead of reloading.
- **Player menu follows the TV's rules:** speed only with MPV or when the audio is decoded in the
  app, video scale only with ExoPlayer, subtitle delay only with MPV. Zoom also by pinching. The
  quality chosen in the player only applies to the running session.
- **Settings use Wholphin's own preference keys and definitions** (per device, so the TV is not
  affected). No "external player" on the phone: `PlaybackViewModel` throws on it. A PIN is a
  device-local value; PIN users get a numeric keypad with "sign in with password instead",
  because a PIN set on the TV can contain arrow keys.
- **Seerr on the phone has own ViewModels** on Wholphin's `SeerrService`/`SeerrApi` (the TV pages
  navigate through the TV). Deliberate differences from the TV, to avoid wrong requests:
  a movie request always goes through a sheet with a confirm button; "cancel request" removes
  only the user's own unapproved request (Wholphin deletes the first request on the title, which
  can be someone else's); the season choice preselects only the user's own pending seasons;
  updating a pending series request only touches one with the same 4K setting. A title already in
  the library opens the Seerr page with "Open in library" instead of jumping there. The Seerr
  search section hides titles that are fully available, and the TV setting "include Discover in
  search" is not read. The Discover tab appears only while Seerr is connected.
  The request sheet starts with "Server default" for quality profile and root folder and sends
  no server, profile or folder unless the user picks one: Henrik's Seerr chooses an anime profile
  and folder itself when no override comes (Wholphin preselects the Sonarr/Radarr defaults, which
  overrides that). Changing the Seerr server adds the new one first and removes the old login only
  after that worked (Wholphin removes first, so a failed change left no server).
- **Confirmations as on the TV:** marking a whole series or season watched asks first; the item
  menu does not offer "Go to series/season" on that series' own page (TV: `showGoTo`). "Remove
  from continue watching" and "Remove from next up" follow the home row they come from, as the
  TV's HomePage decides it.

## 2026-12-06 – PC player: order of closing, GLFW once per process

After the review of the PC application (`plan.md` → "Review of the PC application"):

- **Closing pauses and frees mpv first, then reports the stop** (at most 5 s, 3 s when the
  window closes; an exit watchdog started before the teardown ends the process after 10 s). Reason: before, mpv kept playing until the server answered, and the native
  teardown ran in parallel with the JVM's exit. Rejected: report first (sound continues with a
  slow server), report on a background thread while the window is gone (the process may end
  before the stop is sent).
- **GLFW is initialised once and never terminated**, EGL displays are not terminated either.
  Reason: both are process-wide; terminating them in one player's teardown can destroy the
  context of the next player. The cost is one GLFW instance left open until the process ends.
- **Every mpv call goes through a lock with a closed flag** instead of making sure no caller can
  be late. Reason: loads run in coroutines that can finish after the page is gone; a no-op after
  close is simpler to prove than an order of all callers.

## 2026-12-06 – Downloads: fixes after the review of step 2.7

A read-only review (Claude Fable) found three blockers and ten smaller points in step 2.7.
Changed rules, decided by the agent, reversible:

- **A queued, running or finished download is never replaced.** Adding a download (single or
  season) only takes the place of a missing or failed one (`darfErsetzen`), checked under the
  lock of the list. The choice dialog loads afresh on every opening. Reason: the dialog's
  ViewModel lives as long as the page; a second "Download season" showed the old list and queued
  finished episodes again (files downloaded twice, progress lost). The queue keeps the episode
  order (creation time + index).
- **Deleting keeps unsent progress as a remainder.** If a deleted download still has progress to
  send, a "remainder" without files stays in the list (`rest = true`, invisible in the UI) until
  the sync sent it or took over a newer server state; a 404 from the server drops it. Downloading
  the item again takes the progress over. Rejected: refuse deleting while progress is unsent
  (the user may need the space now), send before deleting (often offline then).
- **"Smaller" counts as complete only if the file covers the runtime.** Jellyfin ends the
  progressive stream normally also when ffmpeg stopped early, so a clean end proves nothing. After
  the download the worker reads the duration of the MPEG-TS file from its first and last program
  clock (PCR, own parser over the first and last 2 MB, `tsDauerMs`) and compares it with the
  runtime: at most 2 % (at least 10 s) shorter. Otherwise it counts as a network error (discarded,
  tried again, after three attempts "The server's conversion ended too early"). Rejected: size
  against the estimate (the encoder's real bitrate varies too much), Media3's
  `MetadataRetriever` (in 1.11 in a module the app does not have). Additionally the offline
  player counts the end of a file as "watched" only past 90 % of the runtime.
- **Resuming an "Original" checks the part.** Total size and `Last-Modified` (or `ETag`) are saved
  as soon as the server answers; a resume sends `If-Range` with it (checked against the server:
  same date → 206, other date → 200 with the whole file, which then overwrites the part). The
  `Content-Range` of a 206 must also name the same total and start exactly at the end of the part,
  else the part is dropped and the file loaded from the start. A 416 answer (`bytes */<total>`)
  with a part of the full size counts as complete (app killed between the last byte and the rename).
- **The list is written with `AtomicFile`** (fsync, rename). A list that cannot be parsed is kept
  as `downloads.json.bad` and the app starts with an empty list; folders without an entry (left
  over by a crash between list update and delete) are removed only after a successful read and
  while no `.bad` file exists, so the videos of a lost list are never deleted automatically.
- **Worker:** one worker at a time (a lock in `HandyDownloads`; a replaced worker finishes
  putting its download back first), downloads still marked as running are reset at the start.
  Back-off after network errors is linear (30 s, 60 s, 90 s …) instead of exponential, because
  the attempt count belongs to the work, not to one download. "Try again" and the app start
  replace a waiting worker instead of appending behind it. A "smaller" download fails after five
  interruptions in a row ("Stopped too often") instead of converting again and again.
- **Space:** the dialog's warning counts what queued downloads still need. The worker stops with
  "Not enough storage space" below 200 MB free (`PLATZ_MINDESTENS`), also after "Download anyway";
  a "smaller" part is deleted then (it cannot be continued).
- **Downloads belong to the account that made them.** In the signed-in app a title plays from the
  phone only if it was downloaded by the signed-in user on this server and its file exists;
  otherwise it streams (also from the Downloads tab, then from the start). The offline area plays
  every download; its progress goes to the account that downloaded it. Rejected: one download per
  account (another key and folder layout for a rare case).
- **A short look at a watched title** (under 5 %) changes nothing locally, as in Jellyfin.
- **Auto-backup excludes the downloads** (`chilifin_backup_rules.xml`,
  `chilifin_data_extraction_rules.xml`, referenced in Wholphin's `AndroidManifest.xml`, marked
  `chillfin:`): videos of several GB exceed the 25 MB backup quota, and a restored list without
  its files would show downloads that are not there.

## 2026-12-06 – Fixes after the review of steps 2.2 to 2.6

A read-only review of steps 2.2 to 2.6 found one blocker (B1) and several small findings (K1 to
K9). Decisions made while fixing them, reversible:

- **B1, remote control dies after a user switch or a short pause/resume: one websocket
  subscription for the whole app process** (`services/FernsteuerungsVerbindung.kt`). Cause, read
  in the SDK 1.7.1 source and reproduced in a unit test against the SDK's real
  `DefaultSocketApi`: the SDK closes the connection when its count of subscriptions drops to 0,
  but connects only when its shared message flow starts, and that flow keeps running for 5 s
  after the last subscriber left. Wholphin's `ServerEventListener` and the player renew their
  subscriptions on every user switch and on pause/resume; if the count passed through 0 and a
  new subscription came within those 5 s, the connection stayed closed until the app restarted
  (what was seen on the stick in step 2.6). With an anchor subscription held by a singleton the
  count never reaches 0; a new user or token reconnects through the SDK itself
  (`ApiClient.update` → `notifyApiClientUpdate`). Rejected: an anchor per activity (an activity
  recreation could still pass through 0), changing Wholphin's `ServerEventListener` (more lines
  to merge, and the player has the same pattern), waiting 6 s before each re-subscribe (the gap
  would remain).
  - **Trade-off:** the connection stays open while the app is in the background and awake
    (keep-alive every 30 s, a little battery), and the server lists the device as
    remote-controllable then; a "Play" sent in that state is ignored, as before.
  - **A clean close by the server is reported to the SDK as an error**
    (`ServerTrennungMelden`, handed to the SDK in Wholphin's `AppModule`, marked). Jellyfin
    closes the websocket with code 1000 when it shuts down; the SDK reconnects only after a
    disconnect with an error. Before, an app pause/resume repaired that by chance; with the
    anchor it would stay closed. Seen in the TV emulator: "code=1000, reason=System Shutdown".
  - **Reconnect at once when the app comes back to the foreground.** Android cuts the network
    of an app in the background (seen in the phone emulator, Android 16: "Software caused
    connection abort"); the SDK then retries with pauses growing by 1.5× up to 5 minutes. If
    Android also freezes the app, the overdue retry runs as soon as it comes back (seen). If the
    process stays awake (a download running, the Fire TV), the next retry could be minutes away.
    Before the anchor, a resume started a fresh connection; now the wrapper remembers the last
    credentials and `FernsteuerungEmpfaenger` asks it to reconnect on every resume if the
    connection is down. A failed attempt of its own is not shown to the SDK (it would start a
    second chain of retries); the SDK's later retry with the same credentials is answered
    without a second socket.
- **K4, remote start of the same title twice: a running number in the page key** instead of
  moving the position by 1 ms. The 1 ms rule only compared with the page just closed: a third
  start of the same title at the same position got the key of the first page again, which could
  still be fading out. The number makes every remote start a new page. The number is added to the position in
  milliseconds (1 to 999, invisible), so Wholphin's `Destination.Playback` still needs no extra
  key field.
- **K3, stale resume position on the phone:** the phone player asks the server for the current
  position just before it starts (at most 3 s, otherwise the position from the page), and the
  movie and series pages reload quietly on return and when the server sends `UserDataChanged`
  for the title, its season or its series (also for changes made on another device). The movie
  page uses an own small ViewModel (`HandyFilmViewModel`, one request) instead of Wholphin's
  `MovieViewModel`, which also loaded trailers, extras, people and similar titles the phone page
  does not show. The search page got its own ViewModel too: one request per type the libraries
  have, instead of Wholphin's search, which also asked for types the phone does not show.
- **K1, player starting in the background:** the phone player page closes when the app is
  stopped; a player still loading is cancelled. Coming back shows the page the user started
  from, not a paused player. Rejected: pausing instead of closing (Wholphin's player would keep
  the decoder and the transcode on the server busy).
- **K2:** `uiMode` added to `configChanges` of the main activity (Wholphin's manifest, marked),
  so switching dark mode during playback does not recreate the activity and restart the player.
- **K8, leaving full screen kept the phone in portrait:** the forced orientation is released
  again (back to what it was) as soon as the phone is held upright and auto-rotate is on, so the
  button works when the phone is held sideways and auto-rotate keeps working afterwards.
- **Hiding the phone pages on leaving the app when "Sign in automatically" is off** (leftover of
  2.2), as Wholphin does on the TV. Downloads and the offline area are not affected. The phone
  UI has no switch for this setting (default on), so the path only matters if it was turned off
  in the TV UI of the same installation.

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

## 2026-12-06 – Remote control from the phone (step 2.6)

Decisions of the agent in step 2.6, reversible:

- **Jellyfin's own remote control, no own protocol.** The phone sends the standard "Play" and
  playstate commands through the server (`sessionApi.play`, `sessionApi.sendPlaystateCommand`);
  the TV listens for the websocket `Play` message. Reason: works with any Jellyfin client in
  both directions (Jellyfin Web's cast menu can target chillfin, the phone can target other
  clients), no extra connection between the devices. Rejected: a direct connection phone → TV
  (discovery, pairing, firewall), Google Cast (needs a receiver app and Google services, the Fire
  TV has no Cast).
- **TV side in an own class** (`services/FernsteuerungEmpfaenger.kt`), created like Wholphin's
  `ServerEventListener` by injection into `MainActivity` (one marked field). It opens
  `Destination.Playback` on top of the current page, the same destination the `PLAYBACK`
  intent uses. Rejected: extending `ServerEventListener` (Wholphin file, more lines to merge);
  putting the item's detail page under the player as the intent does (the TV should return to
  where it was).
- **Only "play now" and "shuffle"** start something. "Play next", "play last" and "instant mix"
  need a queue that Wholphin's player does not have; they are ignored. With several items (the
  server adds the following episodes when an episode is started), the one at `StartIndex` plays
  and Wholphin's next-up continues from there. Correction after the review: Jellyfin 12.4 never
  sends "shuffle" to the client; it shuffles the list itself and sends "play now" (seen in the
  phone emulator). So "shuffle" plays one random episode, and next-up continues in order from
  there; the shuffle flag that ChiliFin passes on stays unused for now.
- **Requested version, audio and subtitle track are ignored** (`MediaSourceId`,
  `AudioStreamIndex`, `SubtitleStreamIndex`): the TV chooses as always (remembered per item,
  otherwise by its settings). Passing them on would need new fields in Wholphin's
  `Destination.Playback` and `PlaybackViewModel`. The phone does not send them.
- **No remote start on the setup pages** (server or user selection, PIN): a command from outside
  must never skip a sign-in. A running player is closed first (position reported), then the
  new title starts.
- **Same title at the same position again gets a page moved by 1 ms.** (Replaced after the review
  by a running number per remote start, see "Fixes after the review of steps 2.2 to 2.6".) The navigation keeps a
  page's ViewModel by its destination and only drops it once the old page has left the screen.
  On the stick, restarting a title after a playback error showed the old error page again,
  because the closing animation outlasted the 700 ms pause. A start 1 ms later is invisible, and
  it avoids a change to Wholphin's `Destination.Playback` (an extra key field).
- **The phone also accepts "Play"**, because it came almost for free: the phone UI opens its own
  player for it (`HandyFernStarts` → `HandyNavigator.vonFernAbspielen`). It always plays on the
  phone itself, even if a TV is chosen as target.
- **The supported commands the TV announces stay as in Wholphin** (`DisplayMessage`,
  `SendString`, media control on, video). "Play" and the playstate commands are not
  "general commands" and need no entry; the server lists the TV as controllable as soon as its
  websocket is connected (checked).
- **Phone: the target is remembered by device ID, not session ID.** The server creates a new
  session (new ID) when the TV app reconnects; the device ID stays. The target is kept in
  memory only: after the phone app restarts, it plays locally again. Rejected: remembering the
  target permanently (Henrik would start things on a TV that is off).
- **Target list:** sessions the server reports as controllable for the signed-in user
  (`controllableByUserId`), that play video, accept media control right now (websocket
  connected) and are not the phone itself; one entry per device; name "client – device"
  (e.g. "chillfin – Fire TV").
- **Panel state by polling every 2 s while the app is visible**, not by the websocket. Polling
  is simpler and stops by itself in the background; the websocket subscription for session
  updates (`SessionsStart`) is what Jellyfin's admin dashboard uses and was not tried with a
  normal user. Between two updates the position
  runs on with the phone's clock; after an own seek or pause the phone shows the expected state
  at once and ignores contradicting reports for 6 s (`FernUhr`). Seeking uses explicit `Seek`
  with the target position, so ±10 s is exactly 10 s (Wholphin's `Rewind`/`FastForward` use the
  TV's own skip settings).
- **Where the button and the panel are:** the round "Play on TV" button sits next to the search
  field on the home page (design "Overview") and in the top bar of the movie and series pages.
  The panel sits above the bottom bar (in landscape at the bottom of the content), collapsed one
  line with play/pause, expanded with time bar, ±10 s, stop and "Play on this phone again".

## 2026-12-06 – PC application: own choices of the agent (step 3.3)

Reversible choices made while building the PC application. Checks and numbers: `plan.md`,
"Steps 3.2 and 3.3, as they went".

- **Texts as Kotlin tables (`desktop/.../ui/Strings.kt`), English and German, the system
  language decides (`--lang` overrides).** Rejected: Compose Multiplatform resources. They would
  bring a second resource system next to Android's `values-de`, with generated accessors and a
  build step, for about 150 strings. When the Android app moves to the shared module, the
  texts can move to resources together.
- **Own icons (`ui/Icons.kt`, Material paths) instead of `material-icons-extended`.** That
  package is about 35 MB of jars for 25 icons; the zip would grow by half.
- **Navigation rail when the window is at least as wide as it is high, bottom bar otherwise.**
  On a PC the window is almost always wider; a narrow window gets the phone layout. Rejected:
  a fixed width threshold, which gave a bar on short but wide windows.
- **Renderer `auto`:** OpenGL in a hidden GLFW window, and the software renderer when OpenGL is
  missing or itself runs on the CPU (llvmpipe, softpipe, swrast). Mesa's software OpenGL needed
  9 cores in step 3.1; mpv's software renderer is cheaper there.
- **The access token goes to mpv as an HTTP header** (`http-header-fields`), never as `api_key`
  in the URL. URLs end up in mpv's log and in process lists; the log is filtered for
  `api_key`/`token` as well.
- **One signed-in account at a time.** Henrik uses one account per device; switching is sign
  out, sign in. Several stored accounts can come later without changing the store format much.
- **Settings in `settings.json`, the token alone in `session.json`, both owner-only** (POSIX
  600/700, on Windows an ACL for the owner only), in `~/.config/chilifin` or
  `%APPDATA%\chilifin`. Sign-out deletes `session.json`. Rejected: the system keyring (Secret
  Service, Windows Credential Manager): another native dependency per OS for a LAN token that
  the server can revoke.
- **The embedded mpv window (`wid`, way b of step 3.1) is removed.** It could not show Compose
  controls over the video and was only kept for comparison.
- **Track labels are built in the app** from the stream's title, language and codec in the UI
  language. Jellyfin's `DisplayTitle` is written in the server's language and mixed German into
  the English UI ("Portuguese - Standard - ASS").
- **The next episode keeps the audio and subtitle language** of the one before (matched by
  language and title, not by stream number, which differs between files).
- **Subtitles move up while the controls are shown** (`sub-pos`). libass moves only lines without
  an explicit position, so typeset signs stay. `sub-margin-y` had no effect with mpv 0.37.
- **Visible name ChiliFin** (lead's message 2026-12-06: the project was renamed). Window title,
  texts and the client name the server shows. Package (`app.chilifin.desktop`), start scripts,
  zip and config folder (`chilifin`) followed on the same day.

## 2026-12-06 – PC application: shared module next to Wholphin, no move (steps 3.2/3.3)

Decision of the lead agent for steps 3.2/3.3.

- **Wholphin's files are not moved now.** Wholphin 1.2.0 (switch to Jellyfin 12) is announced
  for December 2026 and has to merge cleanly into `app/`. Moving or splitting Wholphin's
  packages before that would turn every file of the merge into a conflict.
- **Instead a new Kotlin Multiplatform module `shared/`** (commonMain, jvm target, android
  target) holds the Jellyfin logic, written new for both platforms: sign-in with password and
  Quick Connect, home rows, libraries with paging, series, seasons and all episodes of a
  season, search, playback info (direct play or transcoding, audio and subtitle streams),
  progress reports, media segments, next episode. Access through the official Jellyfin SDK
  (`jellyfin-core` 1.7.1, multiplatform), no own HTTP calls where the SDK has one.
- **Plain constructor injection, no Hilt.** Hilt is Android only; the PC app has a handful of
  objects that `Main.kt` creates.
- **Settings as a JSON file** in the user's config folder, the token file only readable by its
  owner where the system allows it.
- **The Android app stays unchanged for now.** The `shared/` module is built from `desktop/`;
  the root `settings.gradle.kts` does not include it. The android target compiles with the
  Android SDK, so the Android app can use it later. Switching the Android app to the module is
  the next step after the Wholphin 1.2.0 merge (`plan.md`, step 3.4).
- Rejected: moving Wholphin's data layer into `shared/` now (the plan's original 3.2). It
  would block the 1.2.0 merge and needs a replacement for Hilt, Room and DataStore first.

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

![ChiliFin app icon and TV banner](images/logo/chilifin-overview.svg)

## 2026-12-06 – Phone UI: browsing (step 2.3)

Decisions of the agents in step 2.3, reversible:

- **One back stack for all tabs** of the bottom bar. Simple and predictable; "back" always goes
  to the page seen before. Rejected for now: one stack per tab.
- **Bar on the left in landscape**, so the content keeps its height.
- **Library grid sorted by name**, without the TV's sort and filter settings, and it does not
  write them. Reason: the TV settings stay untouched; sort/filter for the phone can follow later.
  Superseded by step 2.8 (sort and filter on the phone, stored separately).
- **Unwatched series start with episode 1 of the first regular season.** Jellyfin's "next up"
  is empty or odd for unwatched series and would often land on Specials.
- **Search limited** to movies, shows, episodes, collections and videos. People, music,
  Live TV and Seerr are not shown on the phone yet. Since step 2.8 also people, playlists and
  Seerr results.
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

Henrik chose "B · Overview" out of three designs:

![Design B "Overview" for the phone UI](images/handy-entwurf-b.jpg)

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
