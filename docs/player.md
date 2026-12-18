# Shared playback

ChiliFin has four interfaces. The phone and TV run the same Android application.
Linux and Windows use the same desktop application. The browser runs on its own.
[Player rules](../player-core/src/commonMain/kotlin/app/chilifin/player/) are Kotlin on
Android and desktop and compile to JavaScript for the browser. Each interface still
owns its video engine, layout and system controls.

Look up a specific function in the [client comparison](client-parity.md), or compare
it with the [original inventory](feature-inventory.md). This guide explains what
the rules mean, how to change them and how to verify the result.

## Controls

These are the initial bindings. The letter keys are editable in the playback settings.
Choosing a letter that already has an action swaps the two letters. Reset restores
all eight at once for the current Jellyfin account.

| Action | Letter | Other controls |
|---|---|---|
| Play or pause | K | Space, play/pause button, single mouse click on the picture |
| Back 10 seconds | J | Left, rewind button, double-tap near the left edge |
| Forward 30 seconds | L | Right, forward button, double-tap near the right edge |
| Mute | M | Speaker button or the system audio controls |
| Toggle fullscreen | F | Double-click on the picture or use the fullscreen button |
| Skip the current marked section | S | Use the skip prompt |
| Next item | N | Next button when available |
| Previous item | P | Previous button when available |

With keyboard focus on the player, Up and Down adjust volume. Page Down jumps
to the next chapter. Page Up restarts the current chapter, or goes to the previous
one within three seconds of its start. Held seek and volume keys repeat. Held toggles and
chapter or item keys act once. Typing in an editor leaves playback alone. A focused
native slider keeps its keyboard controls. After a pointer adjustment in the browser,
focus returns to the player.

On a mouse, a single click waits up to 500 ms for a second press. A double-click
changes fullscreen without a pause or a resume in between. Interacting with a
control or opening a new title cancels a waiting click. A touch tap shows or hides
the controls. Double-tap near an edge for the account's skip interval. The phone
also supports swiping to seek, adjusting brightness or volume vertically, and pinch
zoom. Fullscreen on the phone switches orientation. TV is already fullscreen and
keeps remote navigation, accelerated seeking and system media keys.

Back, Escape or Backspace closes the current layer. Close an open menu first, then
a next-episode card shown during the credits, then fullscreen, then the player.
Firefox can handle Escape itself to leave fullscreen before the page receives a
key event. On the TV remote, Back cancels an active countdown first.
Each press closes one layer. On desktop Ctrl+M minimizes the window.

## Account settings

Open Account → Playback on desktop or Settings in the browser. On Android,
open playback settings on the phone or the basic playback settings on TV.
For example, set **Back** to 15 seconds. After the other client refreshes this
account, its rewind button and J also go back 15 seconds. A second account on the
same device retains its own settings. The phone and desktop remote panels
also use these intervals. When a remote player signs in with a new session,
select it again before sending another command.

A new installation uses the defaults below. Existing installations keep their local
preferences where the account has no explicit choice. Signing in alone never copies
a device's defaults over another device's choices.

| Fields in `ChiliFin.Playback` | Initial value | What can change |
|---|---|---|
| `back`, `forward` | 10 s, 30 s | Independently from 5 to 60 seconds in steps of five |
| `resumeBack`, `minPause` | 0 s, 0 s | Rewind 0–10 seconds after at least 0, 5, 10, 30, 60 or 300 seconds paused |
| `autoplay`, `still` | On, 3 episodes | Continue automatically and ask after 2, 3 or 5 unattended episodes, or turn the question off |
| `nextWhen`, `delay` | End of playback, 10 s | Show at the end, during credits or never. Countdown from 0 to 60 seconds in steps of five |
| `intro` | 5 s | How long to offer the skip button, from 3 to 15 seconds |
| `skip`, `outro`, `recap`, `commercial`, `preview` | Ask for the first four, ignore previews | Prompt, skip automatically or ignore, separately per segment type |
| `audio`, `subtitle` | Use the server preference | Choose a language or any language. Audio also offers original language |
| `audioFallback` | None | A second audio language for files that lack the first one. Offered while `audio` is a language |
| `subtitles` | Automatic | Server decision, default, smart, off, forced or always |
| `shortcuts` | `kjlmfsnp` | Eight different letters in the order shown above |

The color theme travels separately in `ChiliFin.Theme`. Volume, caption styling,
quality limits, mobile data choices, decoding and local files stay on the device.
The interface language is separate from audio and subtitle languages. It is
local to the desktop installation, the browser or the selected Android user.
A desktop `--lang` argument applies to one launch. Choosing a language in the
account screen changes the current window and future launches.
Home rows, library filters and search history also stay local where available.
A local PIN protects a saved sign-in on that installation. It does not encrypt
the media library or downloaded files.

## Playback behavior

- **Resume.** Only a recorded pause can cause a rewind. A resume consumes it once.
  A different title or moving the position by more than one second while paused
  discards it. Buffering and the initial start never cause a rewind.
- **Segments.** Use server timestamps, ordered by start. Ignore unknown or disabled
  sections and the last half second of a section. A pending automatic jump takes
  precedence over an overlapping prompt. A jump is automatic only once per title
  and section, so viewers can rewind and watch it. While the next-title card is
  visible it takes precedence over a skip prompt and its shortcut.
- **Next title.** The **During credits** option starts at the first marked outro and falls back
  to the end if there is none. Seeking back before the credits hides the card and
  resets the clock. Back hides it until the end. Cancelling the countdown or
  pausing while it runs prevents automatic advance for this title. The player
  can still offer **Play now**. A natural end can leave the video engine paused
  while the countdown runs. Zero seconds means immediate advance. The unattended
  limit asks for confirmation before advancing.
- **Never.** With the card disabled, nothing starts automatically. At the end,
  autoplay on leaves the controls available. Autoplay off closes the player.
  When there is no next item the player closes at the end.
- **Version and tracks.** A manual choice belongs to the source whose tracks
  were listed. A missing explicit version produces an error. Reordering source
  lists cannot silently change the movie. Manual track choices from a detail
  page apply to that title. Choices inside the player, including subtitles off,
  can follow consecutive episodes of the same series. A track missing in one
  episode falls back to the account and server. Android also remembers series
  preferences beyond the current session. In the browser, selecting an audio
  track while watching saves its language for this series and account on this
  device. Changing the audio preference in this browser clears these overrides.
- **Audio order.** A choice for this title or series comes first. Then the account's
  audio language, then its second audio language, for example German, then
  English. A file with neither plays the server's choice or its default track.
- **Smart subtitles.** Match the audio that actually plays. Prefer a full dialogue
  track in the desired subtitle language for unfamiliar audio and forced lines
  or signs for familiar audio. A default or external signs track must not replace
  available dialogue. Automatic normally follows the server's chosen subtitle
  index, including zero and explicit off. When a different known audio language
  plays and the profile uses Smart, recompute for that audio. Original audio
  needs metadata identifying it. With no such flag use the file default.
- **Quality and captions.** Height limits use video height, so a 1920 × 800
  picture fits a 1080p limit. Actual tracks and stream type depend on server
  capabilities, permissions and the engine. A quality reload keeps the current
  position and pause. An in-player choice lasts for the session, including the
  next episode. Set the device default in Settings. Embedded bitmap captions,
  styled ASS and text burned into video have different limits from plain
  external text. For engine-specific options see [tracks and quality](client-parity.md#playback-tracks-quality-segments-and-countdown).

## Saving a film or episode

Pick the version before opening **Download**. **Original** keeps the file,
including all its embedded tracks. The browser can only play codecs and
select tracks its media engine supports. **Smaller** asks Jellyfin for a
conversion with one audio track. A subtitle burned into the image cannot
be turned off. Conversion can increase the size of an already small file.

There is one saved copy per title. Open **Downloads** to play it. To switch
the copy, remove it and choose the other cut. On the phone, **Play** and
**Continue watching** use the local copy when it matches the selected
version and includes the requested tracks. A different cut or a missing
track on a converted copy requires the network. The desktop and browser
use the server from the online detail page. Each cut shares the item's
resume position, even if its runtime differs.

New originals on all three platforms can include separate text subtitles.
Use the player's subtitle menu to change or disable them. Older downloads
still play. On the phone, opening the title online can fill in missing
track information for an older original when its version, length and
external files match. Without this information a quick start can use the
file's default audio. To include missing text files, save a fresh copy.
The [browser limits](browser.md#storage-and-progress)
apply to both single titles and seasons.

## Synchronization and recovery

The Kotlin and JavaScript clients use Jellyfin display preferences with ID
`default`. The client name is `ChiliFin.Playback`. Each field in `CustomPrefs`
has a string value and a companion timestamp, for example `back` and
`back.changedAt`. Times are epoch milliseconds. Unrelated keys and the rest of the
document survive the update. A future reset value `~` is understood on read.
Resetting shortcuts today explicitly saves the eight default bindings.

1. An explicit choice updates the current interface and the local cache for this
   server and user. A repeated choice counts. Even after a local clock rollback,
   the next choice is newer than the greatest timestamp this client has seen.
2. On refresh the client reads the document, merges each field separately, and
   uploads only when it has a newer value to preserve. Editing forward on the TV
   therefore leaves a phone's edit to back intact. Equal timestamps on the same
   field use a deterministic string comparison.
3. Another read confirms the upload. Work per refresh is bounded. An offline
   client or a lost confirmation leaves an edit available for a later retry.
   A browser tab also merges newer cached changes from other tabs.
4. Jellyfin replaces a whole display-preferences document. It has no conditional
   write for individual keys. A late write can temporarily hide a newer field.
   A client that retained the newer timestamp repairs it at the next refresh.
   If a device never reconnects, changes known only there cannot propagate.
   A device with a slow clock can lose a same-field conflict before it sees the
   latest value. The last clock tick is not proof of the order of human input.

A color change has its own version. The cache distinguishes a local edit, a
confirmed local choice and a color read from another device. Only an explicit
local choice can trigger an upload. A delayed response cannot make a tab
republish an edit another tab just confirmed. The client checks again first.
The same rule applies to the playback profile when the local copy changes
during a read. Both browser stores also recheck before repairing an older
server value from an already confirmed local copy. Two tabs can repair the
same version without changing the saved timestamp.

The pending **playback preferences** above and **viewing progress** are separate.
Progress reports preserve start and stop order and replace only obsolete waiting
position updates. Offline checkpoints stay local to the account until reconciliation.
An explicit server-side reset can lack a modification timestamp. Two offline edits
to the same title therefore cannot always be ordered. See the [decisions](decisions.md)
and [browser storage notes](browser.md#storage-and-progress) for recovery behavior.

## Where to change a rule

1. Edit [the Kotlin sources](../player-core/src/commonMain/kotlin/app/chilifin/player/).
   [PlayerPolicy](../player-core/src/commonMain/kotlin/app/chilifin/player/PlayerPolicy.kt)
   defines account keys, allowed values, defaults and key actions. Use the existing
   wire names and keep the shortcut order stable. Keep engine APIs, SDK objects,
   network access and translated text in adapters.
2. Add a case to [the common examples](../player-core/src/jvmTest/resources/) and exercise
   it in [native tests](../player-core/src/jvmTest/kotlin/app/chilifin/player/) and
   [browser tests](../browser/src/player/scenarios.test.ts). Expose new browser entry points
   in [the JavaScript bindings](../player-core/src/jsMain/kotlin/).
3. Update the adapters that consume the rule. For example, an account field needs a
   native mapping, a desktop preference, a browser setting, both translations and a
   merge test. Implement only delivery of actions and display of results per interface.
   Check the [comparison](client-parity.md) for missing entry points and record intentional
   differences.
4. Run the affected tests with an up-to-date module. From the repository root, the
   following commands cover the three builds on Linux.

```sh
tools/gradle-gedrosselt.sh :app:prepareRobolectricSdks :app:testDefaultDebugUnitTest :app:assembleDefaultDebug
(cd desktop && ../tools/gradle-gedrosselt.sh test :shared:jvmTest stage windowsZip)
(cd browser && npm ci && npm run build && npm test && npm run e2e && npm run engines)
python3 -m unittest discover -s tools/tests
```

Android and the desktop JVM build include the portable Kotlin sources directly.
They also include the same JVM test sources and resources. The browser build runs
`webModule` from the independent [Kotlin/JS project](../player-core/build.gradle.kts).
It generates an ES module and declarations inside `browser/src/generated/`. Generated
files stay out of version control. The [browser setup](browser.md#verification)
covers Playwright and FFmpeg. The [CI selector](../tools/ci_targets.py) schedules all
three jobs for changes to `player-core/`. The [release steps](development.md)
require a clean checkout and a matching browser revision.

## Acceptance checks

Use two test accounts and an isolated library. Keep the same server and user on
every client for the first four checks.

| Check | Expected observation |
|---|---|
| Change the rewind step on the phone and forward on desktop | Both changes appear on the TV and in the browser. The buttons and shortcuts use the displayed values |
| Swap J and K, then disconnect and edit another key | Each action still has a unique key. The offline change survives reopening and reaches another client after reconnection |
| Pause, go fullscreen, seek, resume, open a menu and press Back | Fullscreen keeps the position and pause. An intentional seek wins over resume rewind. Each Back dismisses one layer |
| Use a series with out-of-order tracks, overlapping segments and credits | The same language follows the episode despite different indices. Returning to an automatically skipped section works. A cancelled countdown stays cancelled |
| Switch accounts, then reopen a saved title with the server unavailable | The second account has its own choices and downloads. The original account can still play a completed local file. Its progress survives reconnect |

These checks complement the automated tests. Device input delivery, hardware decoding,
autoplay policy, subtitle providers and background playback depend on the target.
