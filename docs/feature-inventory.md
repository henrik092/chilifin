# Feature inventory before the rework

For the current state, see the [client comparison](client-parity.md) and
[shared playback rules](player.md).

This file describes the **state before the unification rework**: the code at commit `4c755367`
(2026-12-13, release 1.0.6 preparation). Later changes are not included. Every statement comes
from reading the source code and the existing tests at that commit. Nothing was built, run or
tried on a device for this inventory. Runtime observations are in [plan.md](plan.md),
[browser.md](browser.md) and [wishes.md](wishes.md).

Clients and where their code lives:

| Client | Code | UI toolkit, player |
|---|---|---|
| Web | [browser/src/](../browser/src/) | React, HTML media and hls.js, no backend |
| Desktop (Linux, Windows) | [desktop/src/main/kotlin/app/chilifin/desktop/](../desktop/src/main/kotlin/app/chilifin/desktop/) on [shared/](../shared/src/commonMain/kotlin/app/chilifin/shared/) | Compose Desktop, libmpv |
| Phone | [ui/handy/](../app/src/main/java/com/github/damontecres/wholphin/ui/handy/) on Wholphin services and `PlaybackViewModel` | Compose, Media3 or MPV |
| TV | Wholphin 1.1.2 UI under [wholphin/](../app/src/main/java/com/github/damontecres/wholphin/) plus ChiliFin files in [ui/chili/](../app/src/main/java/com/github/damontecres/wholphin/ui/chili/) | Compose for TV, Media3 or MPV |

Phone and TV are the same APK. [`istHandy`](../app/src/main/java/com/github/damontecres/wholphin/ui/handy/HandyThema.kt)
selects the phone UI when the device has no leanback feature and is not in TV UI mode
([MainActivity.kt](../app/src/main/java/com/github/damontecres/wholphin/MainActivity.kt)).
Phone and TV therefore share the server, account, playback, Wholphin services, preferences
store and database. Most differences between them are in the UI layer.

Android uses only the theme package of `shared/`. [app/build.gradle.kts](../app/build.gradle.kts)
adds `shared/src/commonMain/kotlin/app/chilifin/shared/theme` as a source directory. Browsing,
sign-in, playback and progress on Android are Wholphin code. The desktop uses all of `shared/`.
The web client has its own TypeScript implementation and shares nothing at code level.

Legend: **✅** present in code · **◐** partial or limited (see note) · **–** not found in code
· **n/a** not applicable to the hardware. Points only a device can answer are listed under
[Open questions](#open-questions-device-and-environment).

## Identity and accounts

Sources: web [Login.tsx](../browser/src/Login.tsx), [session.ts](../browser/src/session.ts),
[main.tsx](../browser/src/main.tsx), [Settings.tsx](../browser/src/Settings.tsx) · desktop
[SessionManager.kt](../shared/src/commonMain/kotlin/app/chilifin/shared/auth/SessionManager.kt),
[SettingsStore.kt](../shared/src/commonMain/kotlin/app/chilifin/shared/store/SettingsStore.kt),
[DesktopJellyfin.kt](../shared/src/jvmMain/kotlin/app/chilifin/shared/desktop/DesktopJellyfin.kt),
[SignInScreen.kt](../desktop/src/main/kotlin/app/chilifin/desktop/ui/screens/SignInScreen.kt) · phone
[HandyServerSeite.kt](../app/src/main/java/com/github/damontecres/wholphin/ui/handy/HandyServerSeite.kt),
[HandyAnmeldeSeite.kt](../app/src/main/java/com/github/damontecres/wholphin/ui/handy/HandyAnmeldeSeite.kt),
[HandyPinEingabe.kt](../app/src/main/java/com/github/damontecres/wholphin/ui/handy/HandyPinEingabe.kt) · TV
[ui/setup/](../app/src/main/java/com/github/damontecres/wholphin/ui/setup/),
[SwitchUserViewModel.kt](../app/src/main/java/com/github/damontecres/wholphin/ui/setup/SwitchUserViewModel.kt),
[ServerRepository.kt](../app/src/main/java/com/github/damontecres/wholphin/data/ServerRepository.kt),
[SetPinFlow.kt](../app/src/main/java/com/github/damontecres/wholphin/ui/preferences/SetPinFlow.kt).

| Action or setting | Web | Desktop | Phone | TV | Notes |
|---|---|---|---|---|---|
| Enter server address | ✅ | ✅ | ✅ | ✅ | Web accepts only http(s) without credentials or query (unit test). |
| Find servers on the local network | – | ✅ | ✅ | ✅ | Browsers cannot send UDP discovery. Platform difference. |
| Password sign-in | ✅ | ✅ | ✅ | ✅ | |
| Quick Connect sign-in on this device | ✅ | ✅ | ✅ | ✅ | |
| Approve Quick Connect for another device | ✅ | – | ✅ | ✅ | |
| Several saved servers | ◐ | – | ✅ | ✅ | Web stores server/account pairs. Desktop keeps one server and one user in `AppSettings`. |
| Several users per server, switch user | ✅ | – | ✅ | ✅ | Desktop must sign out to change user. |
| Remove a saved user or server | ✅ | – | ✅ | ✅ | Desktop sign-out clears the user only. |
| Local PIN per profile | ✅ | – | ✅ | ✅ | Web PIN (4–12 digits) encrypts the stored token. Android stores PIN or "require sign-in" per user in Room. |
| Automatic sign-in setting | – | – | ✅ | ✅ | `AppPreference.SignInAuto`. Web and desktop always restore the last session. |
| Sign out ends the server session | ✅ | ✅ | – | – | Web and desktop call `reportSessionEnded` (web ignores errors). Android removing a user deletes the Room entry and token only (`ServerRepository.removeUser`); no server call found. |
| Expired or revoked token | ✅ | ✅ | ◐ | ◐ | Web: any HTTP 401 forgets the account and shows sign-in with an expiry notice. Desktop `onUnauthorized` clears the token. Android: a failing restore at app start opens the server list (`MainActivity` start handler); choosing the user then shows "credentials expired" and the sign-in form. No app-wide handler for a 401 while the app is in use was found. |
| Client name sent to the server | ChiliFin Browser | ChiliFin | ChiliFin | ChiliFin | Web device name "Web browser" with a random device ID per stored account. Desktop device name is "ChiliFin on" followed by the host name. |

## Home and browsing

Sources: web [Home.tsx](../browser/src/Home.tsx), [catalog/index.tsx](../browser/src/catalog/index.tsx),
[catalog/Detail.tsx](../browser/src/catalog/Detail.tsx) · desktop
[BrowseService.kt](../shared/src/commonMain/kotlin/app/chilifin/shared/browse/BrowseService.kt),
[AppState.kt](../desktop/src/main/kotlin/app/chilifin/desktop/ui/AppState.kt),
[HomeScreen.kt](../desktop/src/main/kotlin/app/chilifin/desktop/ui/screens/HomeScreen.kt),
[LibraryScreens.kt](../desktop/src/main/kotlin/app/chilifin/desktop/ui/screens/LibraryScreens.kt),
[DetailScreens.kt](../desktop/src/main/kotlin/app/chilifin/desktop/ui/screens/DetailScreens.kt),
[HistoryScreen.kt](../desktop/src/main/kotlin/app/chilifin/desktop/ui/screens/HistoryScreen.kt) · phone
[HandyStartSeite.kt](../app/src/main/java/com/github/damontecres/wholphin/ui/handy/HandyStartSeite.kt),
[HandyStartseiteAnpassen.kt](../app/src/main/java/com/github/damontecres/wholphin/ui/handy/HandyStartseiteAnpassen.kt),
[HandyBibliothekSeite.kt](../app/src/main/java/com/github/damontecres/wholphin/ui/handy/HandyBibliothekSeite.kt),
[HandyFilter.kt](../app/src/main/java/com/github/damontecres/wholphin/ui/handy/HandyFilter.kt),
[HandyAktionen.kt](../app/src/main/java/com/github/damontecres/wholphin/ui/handy/HandyAktionen.kt),
[HandySuchSeite.kt](../app/src/main/java/com/github/damontecres/wholphin/ui/handy/HandySuchSeite.kt) · TV
[ui/main/](../app/src/main/java/com/github/damontecres/wholphin/ui/main/),
[ui/main/settings/](../app/src/main/java/com/github/damontecres/wholphin/ui/main/settings/),
[HomeSettingsService.kt](../app/src/main/java/com/github/damontecres/wholphin/services/HomeSettingsService.kt),
[ui/detail/](../app/src/main/java/com/github/damontecres/wholphin/ui/detail/),
[ui/search/](../app/src/main/java/com/github/damontecres/wholphin/ui/search/) · Android filters and sorting
[ItemFilterBy.kt](../app/src/main/java/com/github/damontecres/wholphin/data/filter/ItemFilterBy.kt),
[SortAndDirection.kt](../app/src/main/java/com/github/damontecres/wholphin/ui/data/SortAndDirection.kt).

| Action or setting | Web | Desktop | Phone | TV | Notes |
|---|---|---|---|---|---|
| Continue watching, Next up, Latest per library | ✅ | ✅ | ✅ | ✅ | Desktop rows are fixed (`HomeRow.Kind`). |
| Customize home rows | ◐ | – | ✅ | ✅ | Web: reorder and hide. Android: Wholphin home settings, see [Settings in detail](#settings-in-detail). |
| Remove an item from Continue watching or Next up | – | – | ✅ | ✅ | |
| Library grid with paging | ✅ | ✅ | ✅ | ✅ | |
| Sort | ✅ | ◐ | ✅ | ✅ | Desktop: name, date added, rating. Web adds release, runtime, last played, plays. Android uses Wholphin's lists per type (movies: name, release, date added, last played, community rating, critic rating, parental rating, runtime, plays, random). |
| Filters | ✅ | ◐ | ✅ | ✅ | Desktop: watched and favorites only. Field comparison in the next table. |
| Letter jump | ✅ | – | ✅ | ✅ | Web offers it as an "Initial" filter. |
| Genre and studio views | ✅ | – | ✅ | ✅ | Phone tabs: recommended, collections, genres, studios. |
| Collections | ✅ | ◐ | ✅ | ✅ | Desktop opens a collection library as a folder grid only. |
| Playlists: view, create, add, remove, reorder | ✅ | – | ✅ | ✅ | Web also filters a playlist. |
| Favorites page | ✅ | – | ✅ | ✅ | Desktop has the favorites filter in a library, no page. |
| History page (everything played, by date) | ✅ | ✅ | ✅ | ✅ | TV: [HistoryPage.kt](../app/src/main/java/com/github/damontecres/wholphin/ui/main/HistoryPage.kt), service [VerlaufService.kt](../app/src/main/java/com/github/damontecres/wholphin/services/VerlaufService.kt). |
| Movie and series pages, season tabs, all episodes | ✅ | ✅ | ✅ | ✅ | |
| Mark watched/unwatched | ✅ | – | ✅ | ✅ | Desktop shows the state only. Phone asks before marking a series or season. |
| Toggle favorite | ✅ | ✅ | ✅ | ✅ | |
| Cast, person page | ✅ | – | ✅ | ✅ | |
| Extras, local trailers | ✅ | – | ✅ | ✅ | Android `TrailerService` and `CinemaMode` (trailers before a movie). |
| Similar titles | ✅ | – | ✅ | ✅ | |
| Media information dialog | ✅ | – | ✅ | ✅ | |
| Choose version, audio, subtitle before playing | ◐ | – | ✅ | ✅ | Web: version on details, tracks only in the player. |
| "Play with" another player or transcoding | – | – | ✅ | ✅ | Phone offers Media3, MPV and transcoding; it leaves out "prefer MPV" and the external player. |
| Play from start, shuffle | ◐ | ◐ | ✅ | ✅ | Desktop: play from start only. Web: both on details. |
| Delete media from the server | – | – | ✅ | ✅ | Android `AppPreference.ManageMedia`. Web excludes it on purpose ([browser.md](browser.md)). |
| Text search grouped by type | ✅ | ✅ | ✅ | ✅ | Web keeps recent searches locally and opens search with `/`. |
| Search people, playlists, Seerr results | ◐ | – | ✅ | ◐ | Web has a People type filter. TV Seerr search is in Discover. |
| Voice search | – | – | – | ✅ | Wholphin [SearchForDialog.kt](../app/src/main/java/com/github/damontecres/wholphin/ui/search/SearchForDialog.kt), [VoiceInputManager.kt](../app/src/main/java/com/github/damontecres/wholphin/ui/components/VoiceInputManager.kt). No voice input in `ui/handy/`. |
| Music, Live TV, photos, slideshow | ◐ | – | – | ✅ | Excluded on the phone on purpose (plan step 2.8). Web lists albums and tracks and plays common audio files. |
| Backdrop, clock, logos, theme music, display toggles | – | – | – | ✅ | TV-only Wholphin interface settings. Theme music defaults to off. |

Library filter fields. Phone and TV share Wholphin's filter sets; the movie library uses
`DefaultFilterOptions`, a TV-series library `DefaultTvFilterOptions`.

| Filter | Web | Desktop | Phone and TV |
|---|---|---|---|
| Watched state, favorites | ✅ | ✅ | ✅ |
| Genre | ✅ | – | ✅ |
| Studio | – | – | ◐ series libraries and genre pages, not movie libraries |
| Tag | ✅ | – | – |
| Year | ◐ one year | – | ✅ years and decades |
| Minimum community rating | ✅ | – | ✅ 1+ to 9+ |
| Parental rating | – | – | ✅ |
| Resolution or video type | ◐ HD, 4K | – | ✅ 4K, HD, SD, 3D, Blu-ray, DVD |
| Audio language, subtitle language | ✅ | – | – |
| Item type | ✅ | – | – |

Web stores the filter state per account and library in local storage (`filters.<account>.<library>`).

## Playback controls

Sources: web [player/index.tsx](../browser/src/player/index.tsx),
[player/model.ts](../browser/src/player/model.ts),
[player/usePlayback.ts](../browser/src/player/usePlayback.ts),
[player/stream.ts](../browser/src/player/stream.ts) · desktop
[PlayerScreen.kt](../desktop/src/main/kotlin/app/chilifin/desktop/player/PlayerScreen.kt),
[PlayerController.kt](../desktop/src/main/kotlin/app/chilifin/desktop/player/PlayerController.kt),
[PlaybackService.kt](../shared/src/commonMain/kotlin/app/chilifin/shared/playback/PlaybackService.kt) · phone
[HandySpieler.kt](../app/src/main/java/com/github/damontecres/wholphin/ui/handy/HandySpieler.kt),
[HandySpielerSteuerung.kt](../app/src/main/java/com/github/damontecres/wholphin/ui/handy/HandySpielerSteuerung.kt),
[HandySpielerMenues.kt](../app/src/main/java/com/github/damontecres/wholphin/ui/handy/HandySpielerMenues.kt) · Android
[PlaybackViewModel.kt](../app/src/main/java/com/github/damontecres/wholphin/ui/playback/PlaybackViewModel.kt),
[PopOut.kt](../app/src/main/java/com/github/damontecres/wholphin/ui/playback/PopOut.kt),
[ChiliVideoWatch.kt](../app/src/main/java/com/github/damontecres/wholphin/ui/chili/ChiliVideoWatch.kt) · TV
[ui/playback/](../app/src/main/java/com/github/damontecres/wholphin/ui/playback/),
[PlaybackDialog.kt](../app/src/main/java/com/github/damontecres/wholphin/ui/playback/PlaybackDialog.kt),
[PlaybackKeyHandler.kt](../app/src/main/java/com/github/damontecres/wholphin/ui/playback/PlaybackKeyHandler.kt).

| Action or setting | Web | Desktop | Phone | TV | Notes |
|---|---|---|---|---|---|
| Player engine | HTML/hls.js | mpv | Media3, MPV, prefer MPV | Media3, MPV, prefer MPV, external app | The phone hides the external player: `PlaybackViewModel` cannot hand off ([HandyEinstellungenBausteine.kt](../app/src/main/java/com/github/damontecres/wholphin/ui/handy/HandyEinstellungenBausteine.kt)). |
| Direct play range | ◐ | ✅ | ✅ | ✅ | Web profile is conservative (H.264/AAC MP4, common audio). Desktop declares nearly all containers ([DeviceProfiles.kt](../shared/src/commonMain/kotlin/app/chilifin/shared/playback/DeviceProfiles.kt)). Android probes codecs ([util/profile/](../app/src/main/java/com/github/damontecres/wholphin/util/profile/)). |
| Resume and play from start | ✅ | ✅ | ✅ | ✅ | Desktop reads the server position again before resuming. |
| Back/forward skip | ◐ | ✅ | ✅ | ✅ | Web fixed 10 s both ways (`SEEK_STEP`). Others configurable, see [Settings in detail](#settings-in-detail). |
| Skip back on resume | – | – | ✅ | ✅ | `SkipBackOnResume`. The ChiliFin minimum pause ([ResumeSkipBack.kt](../app/src/main/java/com/github/damontecres/wholphin/ui/playback/ResumeSkipBack.kt)) is a TV setting only. |
| Pause/play, seek bar, volume, mute | ✅ | ✅ | ◐ | ◐ | Phone volume is the system media volume via swipe. TV uses system volume. |
| Fullscreen | ✅ | ✅ | ✅ | n/a | Phone switches orientation. |
| Minimize window | – | ✅ | n/a | n/a | Desktop button and Ctrl+M. |
| Picture-in-picture | ✅ | – | ✅ | ◐ | `PopOut` is used by the phone and the TV player page when the device reports the PiP feature. On the Fire TV Stick no window appears: Fire OS ends the app in the background ([wishes.md](wishes.md)). Web uses the browser API. |
| Keep playing with screen locked | – | n/a | ✅ | n/a | Phone [PhonePlaybackService.kt](../app/src/main/java/com/github/damontecres/wholphin/ui/handy/PhonePlaybackService.kt). The web player has no own background handling; the browser decides. |
| Playback speed | ✅ | ✅ | ✅ | ✅ | Web stores the speed per account. Desktop sets mpv `speed` per session. Phone: Wholphin's list 0.25 to 2. |
| Zoom or video scale | ✅ | – | ✅ | ✅ | Web cover/contain toggle. |
| Audio track choice in player | ✅ | ✅ | ✅ | ✅ | |
| Quality or bitrate in player | ✅ | – | ✅ | ✅ | Desktop limit is only in settings. |
| Chapters list | ✅ | – | ✅ | ✅ | Web shows chapter marks on the seek bar. |
| Seek thumbnails (trickplay) | ✅ | – | ✅ | ✅ | Web [Preview.tsx](../browser/src/player/Preview.tsx). |
| Queue with previous/next | ✅ | ◐ | ✅ | ✅ | Desktop has next episode or next video only, no previous and no queue view. |
| Playback info or debug overlay | – | – | ✅ | ✅ | |
| Fallback after a playback error | ✅ | – | ✅ | ✅ | Web: after a media error or 60 s without a start, one automatic retry with forced transcoding from the last position, then a "Retry" button. Android: an error during direct play or direct stream switches to transcoding; an error while transcoding is shown. Desktop shows the error and a Back button. |
| Stalled video recovery | – | – | – | ◐ | `ChiliVideoWatch`: ExoPlayer, on-demand video, TV UI only (`!istHandy`). After 20 s without picture or data it reopens the stream once and shows a message. |
| Media session (system controls) | ✅ | – | ✅ | ✅ | Web `navigator.mediaSession` ([usePlayerCommands.ts](../browser/src/player/usePlayerCommands.ts)). Android Media3 session ([PlayerFactory.kt](../app/src/main/java/com/github/damontecres/wholphin/services/PlayerFactory.kt)). Desktop has no MPRIS or Windows media integration. |
| Return to a paused video after Home | – | n/a | ✅ | – | Phone [PhoneVideoReturn.kt](../app/src/main/java/com/github/damontecres/wholphin/ui/handy/PhoneVideoReturn.kt), 12 h window. TV: when the app comes back from the background, `MainActivity.onRestart` leaves the player page (except for an external player). Web has no own handling; the tab keeps the player open. |

## Autoplay, next episode and segments

Sources: web [Settings.tsx](../browser/src/Settings.tsx), [player/model.ts](../browser/src/player/model.ts) · desktop
[NextUp.kt](../desktop/src/main/kotlin/app/chilifin/desktop/player/NextUp.kt),
[PlaybackPreferences.kt](../desktop/src/main/kotlin/app/chilifin/desktop/ui/screens/PlaybackPreferences.kt) · Android
[AppPreference.kt](../app/src/main/java/com/github/damontecres/wholphin/preferences/AppPreference.kt),
[StillWatching.kt](../app/src/main/java/com/github/damontecres/wholphin/ui/playback/StillWatching.kt),
[SegmentButtonTimeout.kt](../app/src/main/java/com/github/damontecres/wholphin/ui/playback/SegmentButtonTimeout.kt),
[PhoneNextUp.kt (now EpisodeNextUp.kt)](../app/src/main/java/com/github/damontecres/wholphin/ui/playback/EpisodeNextUp.kt).

| Action or setting | Web | Desktop | Phone | TV | Notes |
|---|---|---|---|---|---|
| Autoplay next episode on/off | ✅ | ✅ | ✅ | ✅ | |
| Countdown delay setting | – | – | ✅ | ✅ | `AutoPlayNextDelay`. Web and desktop use a fixed countdown. |
| When to show the next-up card | – | – | ✅ | ✅ | `ShowNextUpTiming`. |
| Cancel countdown | ✅ | ✅ | ✅ | ✅ | |
| "Still watching?" after 0/2/3/5 episodes | ✅ | ✅ | ✅ | ✅ | Same choices and default (3) in all four. Android also keeps Wholphin's time-based `PassOutProtection`. |
| Keep audio/subtitle choice for the next episode | ◐ | ✅ | ✅ | ✅ | Web picks tracks from the language settings again; a choice made in the player is not carried over. Desktop carries `TrackPreference` within the session only. Android stores per series and account in Room (`SeriesTrackChoice`); the phone can clear them. |
| Skip button for intro, recap, preview, outro, commercial | ✅ | ◐ | ✅ | ✅ | Desktop labels intro and recap only and has no per-type setting. |
| Per-type behavior (ask, auto, off) | ◐ | – | ✅ | ✅ | Web has one global choice. Android has one setting per segment type. |
| Skip button display time | ✅ | ✅ | ✅ | ✅ | 3–15 s, default 5, in all four (web only when "show button" is chosen). |

## Subtitles and audio

Sources: web [Settings.tsx](../browser/src/Settings.tsx),
[catalog/SubtitleSearch.tsx](../browser/src/catalog/SubtitleSearch.tsx),
[player/model.ts](../browser/src/player/model.ts),
[player/stream.ts](../browser/src/player/stream.ts) · desktop
[TrackPreference.kt](../shared/src/commonMain/kotlin/app/chilifin/shared/playback/TrackPreference.kt),
[TrackLabels.kt](../desktop/src/main/kotlin/app/chilifin/desktop/player/TrackLabels.kt) · Android
[UserPreferencesViewModel.kt](../app/src/main/java/com/github/damontecres/wholphin/ui/preferences/user/UserPreferencesViewModel.kt),
[UserProfileSettings.kt](../app/src/main/java/com/github/damontecres/wholphin/preferences/UserProfileSettings.kt),
[StreamChoiceService.kt](../app/src/main/java/com/github/damontecres/wholphin/services/StreamChoiceService.kt) · phone
[HandyUntertitelEinstellungen.kt](../app/src/main/java/com/github/damontecres/wholphin/ui/handy/HandyUntertitelEinstellungen.kt) · TV
[ui/preferences/subtitle/](../app/src/main/java/com/github/damontecres/wholphin/ui/preferences/subtitle/),
[UserProfilePreferencesPage.kt](../app/src/main/java/com/github/damontecres/wholphin/ui/preferences/user/UserProfilePreferencesPage.kt),
[DownloadSubtitlesDialog.kt](../app/src/main/java/com/github/damontecres/wholphin/ui/playback/DownloadSubtitlesDialog.kt).

| Action or setting | Web | Desktop | Phone | TV | Notes |
|---|---|---|---|---|---|
| Preferred audio language | ✅ | – | ✅ | ✅ | Storage differs per client, see [Language and subtitle mode](#language-and-subtitle-mode). Desktop uses the stream the server marks as default. |
| Preferred subtitle language | ✅ | – | ✅ | ✅ | Same as above. |
| Subtitle mode | ✅ | – | ✅ | ✅ | Web: automatic, off, forced only, always. Android: server profile (default), default, smart, only forced, always, none. |
| Subtitle style | ◐ | – | ✅ | ✅ | Web: text size and color. Android: font size, color, bold, italic, opacity, edge style, color and thickness, background style, color and opacity, margin, image subtitle opacity; phone and TV edit the same values. |
| Reserve space for positioned ASS subtitles | – | ✅ | – | – | Desktop only. |
| ASS handling, PGS direct play | – | ✅ | ✅ | ✅ | Desktop mpv renders ASS and image subtitles. Android `AssSubtitleMode`, `DirectPlayPgs`. Web burns in image subtitles. |
| Subtitle delay | ◐ | – | ✅ | ✅ | Web shifts converted external text cues only. Phone steps 50 ms, 250 ms, 1 s as on the TV. |
| Search and download subtitles | ✅ | – | ✅ | ✅ | |
| External subtitle files | ✅ | ✅ | ✅ | ✅ | |
| Downmix to stereo, AC3, AV1 decoding, HDR overrides | n/a | – | ✅ | ✅ | Android ExoPlayer options. Desktop relies on mpv and has no such settings. |

### Language and subtitle mode

How each client chooses the preferred language and subtitle mode before the rework:

| | Web | Desktop | Phone and TV |
|---|---|---|---|
| Stored where | Local storage per account in this browser (`options.<account>`) | Nothing stored | Room, per account on this device (`JellyfinUser.appPreferences`, [JellyfinServer.kt](../app/src/main/java/com/github/damontecres/wholphin/data/model/JellyfinServer.kt)) |
| Default | "Server default": no language, take the stream the server marks as default | Stream the server marks as default | "Use server profile": read the account's Jellyfin user configuration |
| Other choices | Ten fixed languages; audio also "Original" | – | "Any language" or any language the server lists |
| Written to the server | No | No | No. Android never writes the Jellyfin user configuration; it only reads it as the default |

Android details from the code: the per-series track choice in Room takes precedence over these
settings when one exists. The "smart" subtitle mode compares with the server profile's audio
language even when a local audio language is set
([StreamChoiceService.kt](../app/src/main/java/com/github/damontecres/wholphin/services/StreamChoiceService.kt)).
The subtitle list on Android detail pages is sorted by the server profile's subtitle language,
not by the local override (`MovieDetails.kt`, `EpisodeDetails.kt`, `SeriesOverview.kt`).

## Quality and network

Sources: web [Settings.tsx](../browser/src/Settings.tsx), [player/stream.ts](../browser/src/player/stream.ts) · desktop
[SettingsStore.kt](../shared/src/commonMain/kotlin/app/chilifin/shared/store/SettingsStore.kt) · phone
[HandyQualitaet.kt](../app/src/main/java/com/github/damontecres/wholphin/ui/handy/HandyQualitaet.kt),
[HandyEinstellungenSeite.kt](../app/src/main/java/com/github/damontecres/wholphin/ui/handy/HandyEinstellungenSeite.kt) · TV
[AppPreference.kt](../app/src/main/java/com/github/damontecres/wholphin/preferences/AppPreference.kt).

| Action or setting | Web | Desktop | Phone | TV | Notes |
|---|---|---|---|---|---|
| Bitrate limit | ✅ | ✅ | ✅ | ✅ | Value lists differ, see [Settings in detail](#settings-in-detail). |
| Separate limit on mobile data | ◐ | n/a | ✅ | n/a | Web only when the browser reports a cellular connection. |
| Maximum resolution | – | – | ✅ | ✅ | `MaxResolutionPref`: no limit, 8K, 4K, 1080p, 720p, 576p, 480p, 360p. |
| Refresh rate and resolution switching | – | – | – | ✅ | TV hardware feature. |
| mpv options (hardware decoding, gpu-next, mpv.conf) | – | ◐ | ✅ | ✅ | Desktop chooses OpenGL or software rendering by command-line flag only. |
| Experimental ExoPlayer options | – | – | ✅ | ✅ | Video tunneling, prefer Dolby Vision over HDR10+, convert Dolby Vision profile 7, prefer AC3 for surround, disable audio offload. |

## Offline

Sources: web [downloads.tsx](../browser/src/downloads.tsx), [storage.ts](../browser/src/storage.ts),
[progress.ts](../browser/src/progress.ts), [worker.js](../browser/worker.js) · phone
[HandyDownloads.kt](../app/src/main/java/com/github/damontecres/wholphin/ui/handy/HandyDownloads.kt),
[HandyDownloadArbeit.kt](../app/src/main/java/com/github/damontecres/wholphin/ui/handy/HandyDownloadArbeit.kt),
[HandyDownloadLogik.kt](../app/src/main/java/com/github/damontecres/wholphin/ui/handy/HandyDownloadLogik.kt),
[HandyDownloadKnopf.kt](../app/src/main/java/com/github/damontecres/wholphin/ui/handy/HandyDownloadKnopf.kt),
[HandyOfflineSpieler.kt](../app/src/main/java/com/github/damontecres/wholphin/ui/handy/HandyOfflineSpieler.kt).

| Action or setting | Web | Desktop | Phone | TV | Notes |
|---|---|---|---|---|---|
| Download an item, original or smaller | ✅ | – | ✅ | – | Web "smaller" = converted MP4 up to 720p. Phone "smaller" = H.264 and AAC, about 4 Mbit/s, up to 1080p, one audio track. TV excluded (Stick storage). |
| Download a whole season | – | – | ✅ | – | Web offers Download on movie and episode pages only. Its Downloads page plays saved episodes of one series as a queue. |
| Choose the audio track of a smaller download | ✅ | – | ✅ | – | Phone: for a single item with more than one audio track. |
| Subtitles in a download | ✅ | – | ◐ | – | Web burns one chosen subtitle into the MP4. Phone stores text subtitles as separate files and warns that image subtitles are not available in "smaller". |
| Download only on Wi-Fi | – | – | ✅ | – | WorkManager network constraint; downloads on mobile data are a separate setting. |
| Background transfer, resume interrupted download | – | – | ✅ | – | Phone WorkManager. An original file resumes with HTTP range requests; a "smaller" one restarts the conversion and fails after 5 interruptions in a row. Web needs the tab open. |
| Play offline, offline progress sync later | ✅ | – | ✅ | – | Both: last write wins by Jellyfin's `LastPlayedDate`; a newer server position is taken over, not overwritten. Web also corrects for the server clock offset. |
| Offline app start | ✅ | n/a | ✅ | n/a | Web service worker caches the app shell and opens Downloads when offline. |

## Remote control and devices

Sources: web [remote.tsx](../browser/src/remote.tsx),
[player/usePlayerCommands.ts](../browser/src/player/usePlayerCommands.ts) · Android
[FernsteuerungsVerbindung.kt](../app/src/main/java/com/github/damontecres/wholphin/services/FernsteuerungsVerbindung.kt),
[FernsteuerungEmpfaenger.kt](../app/src/main/java/com/github/damontecres/wholphin/services/FernsteuerungEmpfaenger.kt),
[ServerEventListener.kt](../app/src/main/java/com/github/damontecres/wholphin/services/ServerEventListener.kt),
[HandyFernsteuerung.kt](../app/src/main/java/com/github/damontecres/wholphin/ui/handy/HandyFernsteuerung.kt),
[HandyFernBedienung.kt](../app/src/main/java/com/github/damontecres/wholphin/ui/handy/HandyFernBedienung.kt).

| Action or setting | Web | Desktop | Phone | TV | Notes |
|---|---|---|---|---|---|
| "Play on" another session of the same account | ✅ | – | ✅ | – | |
| Control the remote session (pause, seek, stop, next/previous) | ✅ | – | ✅ | – | Web also sends navigation keys. |
| Be a remote target: receive Play | ✅ | – | ✅ | ✅ | Android registers capabilities while the activity runs. The phone hands the start to its own player. |
| Be a remote target: receive pause, seek, stop | ✅ | – | ✅ | ✅ | Android via `PlaybackViewModel`. |
| Desktop as target or controller | n/a | – | n/a | n/a | Desktop registers no session capabilities and opens no WebSocket. |

## Input methods

Sources: web [main.tsx](../browser/src/main.tsx), [player/index.tsx](../browser/src/player/index.tsx) · desktop
[PlayerScreen.kt](../desktop/src/main/kotlin/app/chilifin/desktop/player/PlayerScreen.kt) · phone
[HandySpieler.kt](../app/src/main/java/com/github/damontecres/wholphin/ui/handy/HandySpieler.kt),
[PhonePlayerDrags.kt](../app/src/main/java/com/github/damontecres/wholphin/ui/handy/PhonePlayerDrags.kt),
[PhonePlayerLevels.kt](../app/src/main/java/com/github/damontecres/wholphin/ui/handy/PhonePlayerLevels.kt) · TV
[PlaybackKeyHandler.kt](../app/src/main/java/com/github/damontecres/wholphin/ui/playback/PlaybackKeyHandler.kt),
[SeekAcceleration.kt](../app/src/main/java/com/github/damontecres/wholphin/ui/playback/SeekAcceleration.kt).

The phone UI has no key handler of its own (no key events in `ui/handy/`). Media buttons reach
the player through the Android Media3 session. How a hardware keyboard or Bluetooth remote
behaves on the phone was not checked on a device.

| Input | Web | Desktop | Phone | TV |
|---|---|---|---|---|
| Play/pause key | Space, K | Space, K, media key | media key (Media3 session) | media keys, D-pad center |
| Seek keys | ←/→ 10 s | ←/→, J/L, configured values | – | D-pad with seek modes and acceleration, media FF/RW |
| Volume keys | ↑/↓, M mute | ↑/↓, M mute | system | system |
| Fullscreen, minimize | F | F, Ctrl+M | n/a | n/a |
| Next/previous item | N / P | N only | – | media next/previous |
| Skip segment | S | S | on-screen button | button focus |
| Leave player | Escape | Escape, Backspace | Back | Back |
| Pointer | click play/pause, double-click fullscreen | click play/pause, double-click fullscreen | n/a | n/a |
| Touch | tap controls, double-tap edges seek | n/a | tap, double-tap seek, horizontal swipe seek, left/right vertical swipe brightness/volume, long press item menu | n/a |
| Browse navigation | `/` search, ←/→ in rows, browser Back | mouse, keyboard focus | touch, edge back gesture | D-pad, nav drawer |
| Feedback shortcut | – | – | shake | menu key |

## Integrations

| Integration | Web | Desktop | Phone | TV | Notes |
|---|---|---|---|---|---|
| Seerr: discover, details, requests | ✅ | – | ✅ | ✅ | Android needs `DISCOVER_ENABLED`. It is `true` in the `default` flavor that [release.py](../tools/release.py) packages and `false` in the unused `firetv` flavor ([app/build.gradle.kts](../app/build.gradle.kts)). Web depends on Seerr cookies and CORS. |
| Feedback to the developer | ◐ | – | ✅ | ✅ | Web: text via Jellyfin client log. Phone: shake or Settings with screenshot and log. TV: menu key. [ui/chili/](../app/src/main/java/com/github/damontecres/wholphin/ui/chili/), collector [feedback-holen.py](../tools/feedback-holen.py). |
| Automatic crash reports | – | – | ✅ | ✅ | [CrashReportSenderFactory.kt](../app/src/main/java/com/github/damontecres/wholphin/util/CrashReportSenderFactory.kt). On by default; only the TV has the switch. |
| Send app logs to server | – | – | ✅ | ✅ | |
| Android intents and deep links | n/a | n/a | ✅ | ✅ | [Intents.md](../Intents.md), scheme `chilifin://`. |
| Launcher "continue watching" tiles | n/a | n/a | n/a | – | Disabled by `TV_PROVIDER_ENABLED=false`. |
| Screensaver | n/a | – | n/a | ✅ | Wholphin [WholphinDreamService.kt](../app/src/main/java/com/github/damontecres/wholphin/WholphinDreamService.kt) and screensaver settings. |
| Install as app | ✅ | n/a | n/a | n/a | Web manifest and service worker. |

## Updates and distribution

Sources: [ChiliUpdate.kt](../app/src/main/java/com/github/damontecres/wholphin/ui/chili/ChiliUpdate.kt),
[ChiliTvUpdateDialog.kt](../app/src/main/java/com/github/damontecres/wholphin/ui/chili/ChiliTvUpdateDialog.kt),
[desktop_update.py](../tools/desktop_update.py), [fdroid-sync.py](../tools/fdroid-sync.py),
[release.py](../tools/release.py), [browser worker.js](../browser/worker.js).
Wholphin's own update checker is off in every flavor (`UPDATING_ENABLED=false`).

| Mechanism | Web | Desktop | Phone | TV |
|---|---|---|---|---|
| In-app update check | shell update on next load | – | ✅ automatic and manual GitHub check, SHA-256 | ✅ manual Settings → About |
| Store or package channel | own origin | Linux menu launcher activates a new release on a later start; Windows ZIP manual | F-Droid (arm64); takes over automatic checks | nightly ADB updater (outside this repo) |
| Version shown | – | ✅ Account | ✅ About | ✅ About |

The web version is only sent as the client version and in feedback text, not shown.

## Settings storage and sync

Sources: [ThemeSync.kt](../shared/src/commonMain/kotlin/app/chilifin/shared/theme/ThemeSync.kt),
[PlayerTheme.kt](../shared/src/commonMain/kotlin/app/chilifin/shared/theme/PlayerTheme.kt),
[ChiliTheme.kt](../app/src/main/java/com/github/damontecres/wholphin/ui/theme/ChiliTheme.kt),
[HandyDesignSeite.kt](../app/src/main/java/com/github/damontecres/wholphin/ui/handy/HandyDesignSeite.kt),
[browser theme.ts](../browser/src/theme.ts),
[JsonFileSettingsStore.kt](../shared/src/jvmMain/kotlin/app/chilifin/shared/desktop/JsonFileSettingsStore.kt),
[browser main.tsx](../browser/src/main.tsx),
[DatabaseModule.kt](../app/src/main/java/com/github/damontecres/wholphin/services/hilt/DatabaseModule.kt),
[UserSwitchListener.kt](../app/src/main/java/com/github/damontecres/wholphin/services/UserSwitchListener.kt),
[HomeSettingsService.kt](../app/src/main/java/com/github/damontecres/wholphin/services/HomeSettingsService.kt).

Where each client keeps its settings:

| Scope | Web | Desktop | Phone and TV |
|---|---|---|---|
| Whole device or browser | UI language (`chili.language`), account list | Everything in `AppSettings` (one account per device), skip seconds in a separate file | `AppPreferences` DataStore `app_preferences.pb`: all settings on the app settings pages, shared by every account on the device |
| Per account on this device | All playback, language and subtitle settings, hidden home rows, volume, speed (`options.<account>`); filters per library | Last known theme per account (`themes`) | Room `JellyfinUser`: PIN or "require sign-in", UI language, preferred audio and subtitle language, subtitle mode. Room also: nav drawer pins, per-series track choices. Home layout file `home_settings_<user>.json` |
| On the server | Account theme | Account theme | Account theme. Home layout only when saved there explicitly (display preferences `home_settings`); it is loaded when no local file exists, then the Wholphin server plugin, then the default |

| Action or setting | Web | Desktop | Phone | TV | Notes |
|---|---|---|---|---|---|
| Account color theme, nine colors, synced via Jellyfin | ✅ | ✅ | ✅ | ✅ | Display preferences `ChiliFin.Theme`. The only setting all clients sync. Web has its own TypeScript merge. |
| UI language | ✅ en/de setting | system en/de | ◐ | ✅ setting | TV `UserInterfaceLanguage`, stored per account and applied to the whole app on account switch. The phone has no setting; it follows a stored per-account language if one exists, else the system language (`values-de`). |
| Volume remembered | ✅ | ✅ | n/a | n/a | |

## Settings in detail

Settings pages per client. Values in brackets are ranges and defaults from the code.

| Client | Page | Settings |
|---|---|---|
| Web | Settings | Account: switch account, sign out, local PIN, approve Quick Connect. Appearance: language (en, de), account color theme. Playback: quality limit, limit on detected cellular networks, autoplay next episode, "Still watching?", skip segments (show button, automatically, off), skip button time, audio language, subtitles mode, subtitle language, text size (75–200 %), text color. Feedback text |
| Desktop | Playback preferences | Autoplay next, "Still watching?", skip button time, quality limit, reserve space for ASS subtitles, skip back and forward times |
| Desktop | Account | Color theme, version, sign out |
| Phone | Playback | Skip forward and back, skip back on resume, per-type segment behavior, skip button time, maximum resolution, cinema mode, playback debug info. Next up: card timing, autoplay, countdown, pass-out protection, "Still watching?" |
| Phone | Quality | Limit on Wi-Fi, limit on mobile data, downloads on mobile data |
| Phone | Subtitles and audio | Preferred audio and subtitle language, subtitle mode, subtitle style with preview, reset style |
| Phone | Player | Player backend, ExoPlayer options, HDR formats, MPV options, mpv.conf, experimental options |
| Phone | Design, Home | Color theme. Home rows plus maximum items, rewatch in Next up, maximum days in Next up |
| Phone | Account | Approve Quick Connect, PIN or "require sign-in", automatic sign-in, media management |
| Phone | Seerr, Storage, About | Seerr server (default flavor). Image cache size, clear cache. Version, update check, server, licenses, feedback, send logs, verbose logging |
| TV | Basic: Interface | Automatic sign-in, remember selected tab, theme music, subtitle style, color theme, screensaver page |
| TV | Basic: Playback, Next up | Skip forward and back, skip back on resume, minimum pause before skip back. Card timing, autoplay, countdown, pass-out protection, "Still watching?" |
| TV | Basic: Profile | PIN, customize home, nav drawer pins, UI language, server-profile overrides (audio language, subtitle language, subtitle mode) |
| TV | Basic: About, More | Version, ChiliFin update check. Seerr, advanced settings |
| TV | Advanced: Interface | Clock, backdrop, logos, media management, display toggles, slideshow duration, videos in slideshow |
| TV | Advanced: Playback | One-click pause, controller timeout, cinema mode, content scale, skip segments page (five types, button time), D-pad seek mode, maximum resolution, maximum bitrate, refresh-rate switching, resolution switching, debug info |
| TV | Advanced: Player backend | Backend; ExoPlayer options (FFmpeg extension, downmix, AC3, ASS mode, PGS direct play, AV1 software decoding, HDR10, HDR10+, Dolby Vision 5/7/8 overrides); MPV options (hardware decoding, gpu-next, mpv.conf); external player app |
| TV | Advanced: More | Approve Quick Connect, send logs, crash reports, verbose logging, image cache size, clear cache, experimental options, licenses |
| TV | Home settings | Rows, presets, maximum items, rewatch in Next up, maximum days in Next up, click behavior of Continue watching, save to or load from the server, load the web client's layout, server plugin |
| TV | Screensaver, Live TV | Screensaver on, start delay, duration, clock, animation, maximum age, item types, start now, dimming and its level. Live TV: show details, favorite channels first, sort by recently watched, color-coded programs |

Settings that exist on more than one client but differ in values:

| Setting | Web | Desktop | Phone | TV |
|---|---|---|---|---|
| Skip back / forward | fixed 10 s / 10 s | 5–60 s in 5 s steps (10 / 30) | 5–60 s in 5 s steps (10 / 30) | same as phone |
| Skip back on resume | – | – | 0–10 s (0) | 0–10 s (0), plus minimum pause 0, 5 s, 10 s, 30 s, 1 min, 5 min (0) |
| Bitrate limit | automatic, 1, 2, 4, 8, 12, 20, 40, 80 Mbit/s (automatic) | none, 2, 4, 8, 12, 20, 40, 80 Mbit/s (none) | unlimited or 0.5–200 Mbit/s, Wi-Fi (unlimited) and mobile (8) | 0.5–200 Mbit/s (100) |
| Mobile limit | same list (4 Mbit/s) | n/a | see above | n/a |
| Countdown before next episode | fixed | fixed | 0–60 s in 5 s steps (15) | same as phone |
| Pass-out protection | – | – | 0–3 h (2) | same as phone |
| Next-up card timing | fixed | fixed | end of playback, at outro, never | same as phone |
| Segment behavior | one choice: show button (default), automatically, off | button only | per type: ignore, skip automatically, ask (ask) | same as phone |
| Audio language choices | server default (default), ten languages, Original | – | server profile (default), any language, server's language list | same as phone |
| Subtitle mode | automatic (default), off, forced only, always | – | server profile (default), default, smart, only forced, always, none | same as phone |
| Controller timeout, one-click pause | – | – | – | 0.5–15 s (5 s); switch |

## Main gaps

Desktop has the narrowest feature set. Missing compared with the other three:

- Several accounts, PIN, approving Quick Connect.
- Watched toggle, people, extras, trailers, similar titles, playlists, genres and studios,
  favorites page, delete, library filters beyond watched and favorites.
- Subtitle and audio language preferences, subtitle mode, style, delay and online search.
- Chapters, trickplay, zoom, quality in the player, queue and previous item, media info,
  automatic fallback to transcoding after an error.
- Remote control in both directions, media session integration, feedback and crash reports,
  in-app update on Windows.
- Downloads (no decision found whether the desktop should get them).

Web gaps compared with phone and TV:

- Fixed 10 s skips, no skip back on resume, one global segment behavior.
- No server discovery (platform limit), no delete, no remove from Continue watching.
- Countdown delay and next-up timing are not configurable.
- Subtitle styling limited to size and color.
- No season download, no background downloads, no resume of an interrupted download.
- No parental-rating, decade, studio or SD/3D/disc filters.

Phone gaps compared with TV:

- No external player, no voice search, no stalled-video watch.
- No UI language setting and no minimum pause before skip back on resume.
- No TV interface options (clock, backdrop, logos, display toggles, controller timeout,
  one-click pause, Continue watching click behavior).
- Music, Live TV and photos excluded on purpose.

TV gaps compared with phone:

- No downloads, no "Play on" sender (on purpose or not decided; no record found).
- No picture-in-picture window on the Fire TV Stick (Fire OS limit; the code is present).

Cross-client differences in the same feature:

- Preferred languages and subtitle mode: on Android a local override per account in Room that
  defaults to the Jellyfin user configuration; on the web local storage per account; on the
  desktop the server's default stream. No client writes them to the server, so a change on
  one client does not reach another.
- Track choice memory: per series in the Android database, per session on desktop, from the
  language settings only on the web.
- Skip segments: per type on Android, global on the web, button only on desktop.
- Home layout: local file or server on Android, local on the web, fixed on desktop.
- Sign-out ends the server session on web and desktop, not on Android.
- The account theme is the only shared setting. Its merge logic exists twice: Kotlin
  `ThemeSync` (Android, desktop) and [theme.ts](../browser/src/theme.ts).

## Intended or hardware-bound differences

| Difference | Reason and source |
|---|---|
| No UDP server discovery on the web | Browser platform. [browser.md](browser.md) |
| No PiP window on the Fire TV Stick | Fire OS ends the app in the background. [wishes.md](wishes.md) |
| No external player on the phone | The phone player is built on `PlaybackViewModel`, which cannot hand off. [HandyEinstellungenBausteine.kt](../app/src/main/java/com/github/damontecres/wholphin/ui/handy/HandyEinstellungenBausteine.kt) |
| No music, Live TV, photos on the phone | No such library on Henrik's server. [plan.md](plan.md) step 2.8 |
| TV-only screensaver, refresh-rate switching, D-pad options, launcher integration | TV hardware. [plan.md](plan.md) step 2.8 |
| Launcher tiles off | Avoid three apps writing the same row. [wishes.md](wishes.md) |
| No server media deletion and no external player on the web | Scope decision. [browser.md](browser.md) |
| Web direct play limited to browser codecs | Browser media support. [stream.ts](../browser/src/player/stream.ts) |
| Desktop decodes nearly everything directly | mpv/FFmpeg. [DeviceProfiles.kt](../shared/src/commonMain/kotlin/app/chilifin/shared/playback/DeviceProfiles.kt) |
| Playback preferences stay local, only the theme syncs | [decisions.md](decisions.md), README "Colors" |
| Android does not use `shared/` beyond the theme | Wait for the Wholphin 1.2.0 merge. [plan.md](plan.md) step 3.4 |

## Existing tests by area

Listed from the tree at `4c755367`. None were run for this inventory.

| Area | Web | Desktop and shared | Android |
|---|---|---|---|
| Sign-in, accounts | [app.spec.ts](../browser/tests/app.spec.ts) (PIN, revocation, switching), [player.test.ts](../browser/src/player/player.test.ts) (address check) | [SessionManagerTest.kt](../shared/src/jvmTest/kotlin/app/chilifin/shared/SessionManagerTest.kt), [JsonFileSettingsStoreTest.kt](../shared/src/jvmTest/kotlin/app/chilifin/shared/JsonFileSettingsStoreTest.kt) | `ServerRepositoryTest`, `SwitchUserNavigationTest`, `TestDbMigrations` |
| Browsing, library, history | app.spec.ts (filters, favorites, history) | [BrowseServiceTest.kt](../shared/src/jvmTest/kotlin/app/chilifin/shared/BrowseServiceTest.kt), [LibraryGridResultsTest.kt](../desktop/src/test/kotlin/app/chilifin/desktop/LibraryGridResultsTest.kt), [HistoryTest.kt](../desktop/src/test/kotlin/app/chilifin/desktop/ui/HistoryTest.kt) | `HandyBrowseTest`, `HandyDetailsTest`, `CollectionFolderViewModelTest`, `VerlaufGruppierenTest`, `TestHomeRow*`, `PlaylistPlaybackTest` |
| Playback, tracks, segments | player.test.ts (negotiation, tracks, skip window, unattended limit), app.spec.ts (mouse, touch, fullscreen, episode chain) | [PlaybackServiceTest.kt](../shared/src/jvmTest/kotlin/app/chilifin/shared/PlaybackServiceTest.kt), [TrackPreferenceTest.kt](../shared/src/jvmTest/kotlin/app/chilifin/shared/TrackPreferenceTest.kt), [MpvPlayerTest.kt](../desktop/src/test/kotlin/app/chilifin/desktop/mpv/MpvPlayerTest.kt), [PlayerControlsTest.kt](../desktop/src/test/kotlin/app/chilifin/desktop/player/PlayerControlsTest.kt), [NextUpTest.kt](../desktop/src/test/kotlin/app/chilifin/desktop/player/NextUpTest.kt) | `PlaybackViewModelTests`, `TestTrackSelection`, `TestSeriesTrackChoice`, `StillWatchingTest`, `SegmentButtonTimeoutTest`, `QuickSkipTest`, `ResumeSkipBackTest`, `SeekAccelerationTest`, `PlaybackKeyHandlerSeekTest`, `HandySpieler*Test`, `PhoneVideo*Test`, `PhoneNextUpTest`, `PopOutTest` |
| Progress reporting | [sync.test.ts](../browser/src/sync.test.ts) | [ProgressReporterTest.kt](../shared/src/jvmTest/kotlin/app/chilifin/shared/ProgressReporterTest.kt), [ProgressUpdatesTest.kt](../desktop/src/test/kotlin/app/chilifin/desktop/player/ProgressUpdatesTest.kt) | `TrackActivityPlaybackListenerTest`, `ChiliStartJumpTest` |
| Offline | [downloads.test.ts](../browser/src/downloads.test.ts), app.spec.ts (offline restart), [playback.engine.ts](../browser/tests/playback.engine.ts) | – | `HandyDownloadLogikTest`, `OfflinePlaybackTimeTest` |
| Remote control | app.spec.ts (remote seek isolation) | – | `FernsteuerungEmpfaengerTest`, `FernsteuerungsVerbindungTest`, `HandyFernsteuerung*Test` |
| Theme | sync.test.ts (theme merge), app.spec.ts | [ThemeSyncTest.kt](../shared/src/jvmTest/kotlin/app/chilifin/shared/ThemeSyncTest.kt), [PlayerThemeTest.kt](../desktop/src/test/kotlin/app/chilifin/desktop/player/PlayerThemeTest.kt) | `ChiliThemeTest` |
| Seerr | app.spec.ts (account change) | – | `TestSeerr*`, `SeerrAccount*Test`, `SeerrGenreImageTest`, `HandySeerr*Test` |
| Updates, version | – | [AppVersionTest.kt](../desktop/src/test/kotlin/app/chilifin/desktop/AppVersionTest.kt), [test_desktop_update.py](../tools/tests/test_desktop_update.py) | `ChiliUpdateIntegrityTest`, `ChiliVersionTest`, `TestUpdateChecker`, [test_fdroid.py](../tools/tests/test_fdroid.py) |

Android test sources are under [app/src/test/](../app/src/test/java/com/github/damontecres/wholphin/)
and [app/src/androidTest/](../app/src/androidTest/).

## Open questions (device and environment)

The code answers everything above. These points depend on a device, a browser or the server
and were not checked:

- Phone with a hardware keyboard or Bluetooth remote: which keys work beyond Media3's media
  button handling.
- Web: whether playback continues in a background tab or with the screen locked, per browser.
- Picture-in-picture on TV devices other than the Fire TV Stick.
