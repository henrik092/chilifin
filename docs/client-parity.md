# Client feature parity

Source comparison of ChiliFin across **Web**, **Desktop**, **Phone** and **TV**. The historical pre-rework baseline is [feature-inventory.md](feature-inventory.md) at commit `4c755367`. Shared player behavior and rules are documented in [player.md](player.md).

Only actions and settings wired into a client's UI or controller count as present. The tables describe the code. See [runtime checks](#runtime-checks) for the subset exercised with real players and a test server.

## Shared architecture

Cross-client rules live in [player-core/](../player-core/src/commonMain/kotlin/app/chilifin/player/). Android and Desktop compile `player-core` directly as Kotlin, and Web imports the same rules as a generated ES module via [player-core.mjs](../browser/tools/player-core.mjs).

| Client | Code | Shared code used | UI toolkit, player |
|---|---|---|---|
| Web | [browser/src/](../browser/src/) | `player-core` (Kotlin/JS module: policy, profile sync, theme, tracks, quality, captions, resume, next-up, chapters, clicks, home rows, library rules) | React, HTML media and hls.js, no backend |
| Desktop (Linux, Windows) | [desktop/src/main/kotlin/app/chilifin/desktop/](../desktop/src/main/kotlin/app/chilifin/desktop/) | All of [shared/](../shared/src/commonMain/kotlin/app/chilifin/shared/) and `player-core` | Compose Desktop, libmpv |
| Phone | [ui/handy/](../app/src/main/java/com/github/damontecres/wholphin/ui/handy/) on Wholphin services | `player-core`, `shared/.../profile`, `shared/.../theme`, `shared/.../quality` and `shared/.../subtitle` ([app/build.gradle.kts](../app/build.gradle.kts)) | Compose, Media3 or MPV |
| TV | Wholphin 1.1.2 UI under [wholphin/](../app/src/main/java/com/github/damontecres/wholphin/) plus [ui/chili/](../app/src/main/java/com/github/damontecres/wholphin/ui/chili/) | Same APK and shared packages as Phone (`istHandy` in [HandyThema.kt](../app/src/main/java/com/github/damontecres/wholphin/ui/handy/HandyThema.kt)) | Compose for TV, Media3 or MPV |

Legend: **✅** wired in UI or controller · **◐** partial or limited (see note) · **–** not wired · **n/a** not applicable to the hardware.

## Main changes since `4c755367`

| Area | Change compared with [feature-inventory.md](feature-inventory.md) |
|---|---|
| Shared rules | New `player-core` module shares theme merge, account playback profile, track selection and episode carry-over, quality limits, caption style, resume skip-back, next-up and credits timing, chapters, pointer clicks, home row order and library filter rules across Web, Desktop and Android. |
| Account profile sync | New `ChiliFin.Playback` display-preferences sync shares 19 playback, segment, track-language and shortcut settings across all four clients alongside `ChiliFin.Theme`. |
| Identity | Desktop gained multiple saved accounts, account switching, local PIN encryption (4–12 digits), Quick Connect approval and per-sign-in device IDs. Web hardened PIN validation, account locking and stale-401 handling. |
| Home, library, browsing | Desktop gained home row customization, shared library sort/filter controls with per-library persistence, a Favorites tab, Playlists (list, create, add, remove entry, filter, view sort, play, shuffle, global search), collection shuffle, watched toggles, People/Cast pages, trailers/extras, similar titles and version/audio/subtitle start choices. Web gained SD resolution filtering, "Last episode added" sort for shows and audio/subtitle choices on detail pages. Android adopted shared sort tie-breaking and resolution filtering. |
| Input | Phone and TV gained keyboard shortcuts (`playerKeyboard`, customizable via `ShortcutDialog`), chapter keys (`PageUp`/`PageDown`) and mouse click/double-click (`playerTaps`). Web and Desktop switched to the shared 8-letter rebindable shortcut set and chapter keys. |
| Playback and subtitles | Desktop gained chapters, chapter marks, trickplay previews, fit/fill zoom, in-player quality and resolution limits, subtitle delay, media info, device-local subtitle styling, transcode fallback with Retry, previous item, interactive queue panel (`OptionsPage.QUEUE`), searchable full ISO language picker and in-player online subtitle search (`SubtitleSearchPanel`). Web gained configurable skip steps, skip-back on resume with minimum pause, per-type segments, configurable countdown and next-up timing, episode track carry-over (`carriedTracks.ts`), full caption styling with preview, maximum resolution limit and in-player media info and subtitle search. Phone and TV share in-player resolution changes and track updates. Phone gained minimum pause before skip-back on resume. |
| Offline | Desktop gained single-item and season downloads (with optional burned-in subtitles and sidecar text tracks), pause/resume/retry/cancel, HTTP Range resume for originals, offline Home fallback to `DownloadsScreen` and clock-corrected progress reconciliation. Web gained sequential season downloads and switchable text tracks on originals. Desktop has an offline episode picker. Web, Phone and Desktop download a chosen movie version. |
| Remote control | Desktop gained bidirectional Jellyfin remote control (sender and opt-in receiver per session). |
| Seerr | Desktop gained Seerr Discover (Home entry, Discover page, explicit Search tab integration, detail and request dialog via server plugin or session sign-in). |
| Updates | Browser service worker serves updated releases on reload while keeping hashed assets for open tabs, and Web Settings shows the browser version and build revision. |

## Identity and accounts

Sources: Web [Login.tsx](../browser/src/Login.tsx), [session.ts](../browser/src/session.ts), [Settings.tsx](../browser/src/Settings.tsx) · Desktop [SessionManager.kt](../shared/src/commonMain/kotlin/app/chilifin/shared/auth/SessionManager.kt), [Accounts.kt](../shared/src/commonMain/kotlin/app/chilifin/shared/store/Accounts.kt), [DesktopPinCipher.kt](../shared/src/jvmMain/kotlin/app/chilifin/shared/desktop/DesktopPinCipher.kt), [SignInScreen.kt](../desktop/src/main/kotlin/app/chilifin/desktop/ui/screens/SignInScreen.kt), [AccountComponents.kt](../desktop/src/main/kotlin/app/chilifin/desktop/ui/screens/AccountComponents.kt) · Android unchanged from [feature-inventory.md](feature-inventory.md#identity-and-accounts).

| Action or setting | Web | Desktop | Phone | TV | Notes |
|---|---|---|---|---|---|
| Enter server address | ✅ | ✅ | ✅ | ✅ | Web accepts http(s) without credentials or query. |
| Find servers on local network | – | ✅ | ✅ | ✅ | Browsers cannot send UDP discovery. |
| Password sign-in | ✅ | ✅ | ✅ | ✅ | |
| Quick Connect sign-in | ✅ | ✅ | ✅ | ✅ | |
| Approve Quick Connect for another device | ✅ | ✅ | ✅ | ✅ | Web and Desktop isolate approval from 401 sign-out. |
| Several saved servers and users, switch account | ✅ | ✅ | ✅ | ✅ | Desktop stores multiple server/user accounts with per-sign-in device IDs (`accounts.json`) and switches via `leaveAccount`. |
| Remove saved user or server | ✅ | ✅ | ✅ | ✅ | Desktop and Web end plain-token server sessions on removal. PIN-locked tokens stay on the server until revoked there. |
| Local PIN per profile | ✅ | ✅ | ✅ | ✅ | Web and Desktop encrypt the token with a 4–12 digit PIN. Web can also re-encrypt several addresses with the current PIN and restore a missing address. Desktop stores one sign-in per server and user. Android offers a Room PIN or "require sign-in". |
| Automatic sign-in toggle | – | – | ✅ | ✅ | `AppPreference.SignInAuto`. Web and Desktop restore the active unprotected account automatically. |
| Sign out ends server session | ✅ | ✅ | – | – | Web and Desktop call `reportSessionEnded`. Android `ServerRepository.removeUser` deletes local Room data only. |
| Expired or revoked token (401) | ✅ | ✅ | ◐ | ◐ | Web and Desktop drop the current sign-in on 401 and ignore late 401s after switch/sign-out. Android handles expired tokens at app start only, with no in-use 401 handler. |
| Client name sent to server | ChiliFin Browser | ChiliFin | ChiliFin | ChiliFin | Desktop and Web assign each sign-in its own device ID. |

## Home, library, search and filters

Sources: Shared [HomeRows.kt](../player-core/src/commonMain/kotlin/app/chilifin/player/browse/HomeRows.kt), [LibraryFilter.kt](../player-core/src/commonMain/kotlin/app/chilifin/player/browse/LibraryFilter.kt), [LibraryRules.kt](../player-core/src/commonMain/kotlin/app/chilifin/player/browse/LibraryRules.kt) · Web [Home.tsx](../browser/src/Home.tsx), [catalog/index.tsx](../browser/src/catalog/index.tsx), [catalog/libraryFilter.ts](../browser/src/catalog/libraryFilter.ts), [catalog/Detail.tsx](../browser/src/catalog/Detail.tsx), [catalog/StartChoice.tsx](../browser/src/catalog/StartChoice.tsx) · Desktop [App.kt](../desktop/src/main/kotlin/app/chilifin/desktop/ui/App.kt), [AppState.kt](../desktop/src/main/kotlin/app/chilifin/desktop/ui/AppState.kt), [HomeScreen.kt](../desktop/src/main/kotlin/app/chilifin/desktop/ui/screens/HomeScreen.kt), [HomeArrangement.kt](../desktop/src/main/kotlin/app/chilifin/desktop/ui/screens/HomeArrangement.kt), [LibraryScreens.kt](../desktop/src/main/kotlin/app/chilifin/desktop/ui/screens/LibraryScreens.kt), [FavoritesScreen.kt](../desktop/src/main/kotlin/app/chilifin/desktop/ui/screens/FavoritesScreen.kt), [DetailScreens.kt](../desktop/src/main/kotlin/app/chilifin/desktop/ui/screens/DetailScreens.kt), [DetailActions.kt](../desktop/src/main/kotlin/app/chilifin/desktop/ui/screens/DetailActions.kt), [StartChoicePicker.kt](../desktop/src/main/kotlin/app/chilifin/desktop/ui/screens/StartChoicePicker.kt), [PersonScreens.kt](../desktop/src/main/kotlin/app/chilifin/desktop/ui/screens/PersonScreens.kt), [PlaylistScreens.kt](../desktop/src/main/kotlin/app/chilifin/desktop/ui/screens/PlaylistScreens.kt), [PlaylistPages.kt](../desktop/src/main/kotlin/app/chilifin/desktop/ui/PlaylistPages.kt), [PlaylistService.kt](../shared/src/commonMain/kotlin/app/chilifin/shared/browse/PlaylistService.kt), [BrowseService.kt](../shared/src/commonMain/kotlin/app/chilifin/shared/browse/BrowseService.kt), [DesktopBrowseSettings.kt](../shared/src/jvmMain/kotlin/app/chilifin/shared/desktop/DesktopBrowseSettings.kt), [SearchAccountScreens.kt](../desktop/src/main/kotlin/app/chilifin/desktop/ui/screens/SearchAccountScreens.kt) · Android [ChiliLibraryRules.kt](../app/src/main/java/com/github/damontecres/wholphin/data/filter/ChiliLibraryRules.kt), [GetItemsFilter.kt](../app/src/main/java/com/github/damontecres/wholphin/data/model/GetItemsFilter.kt), [CollectionFolderView.kt](../app/src/main/java/com/github/damontecres/wholphin/ui/components/CollectionFolderView.kt), [HandyFilter.kt](../app/src/main/java/com/github/damontecres/wholphin/ui/handy/HandyFilter.kt), [HandyBrowseDaten.kt](../app/src/main/java/com/github/damontecres/wholphin/ui/handy/HandyBrowseDaten.kt), [PlaylistDetails.kt](../app/src/main/java/com/github/damontecres/wholphin/ui/detail/PlaylistDetails.kt).

| Action or setting | Web | Desktop | Phone | TV | Notes |
|---|---|---|---|---|---|
| Continue watching, Next up, Latest per library | ✅ | ✅ | ✅ | ✅ | Web and Desktop fall back to library tiles when all rows are empty. |
| Customize home rows | ◐ | ◐ | ✅ | ✅ | Web and Desktop share `HomeRows` (reorder and hide per account locally). Android has full Wholphin home settings (presets, item limits, server save/load). |
| Home list layout | ✅ | – | – | – | Web remembers the layout per account in this browser. |
| Remove item from Continue watching or Next up | ✅ | ✅ | ✅ | ✅ | Both Web and Desktop ask for confirmation. Web can also clear the position of a rewatch while preserving the watched flag. Desktop offers removal only for unwatched items. Hidden series return after later playback of an episode. |
| Library grid with paging | ✅ | ✅ | ✅ | ✅ | Web and Desktop switch between poster and 16:9 tiles based on the first 24 items. |
| Standalone video thumbnails | ✅ | ✅ | ✅ | ✅ | A Jellyfin `Video` uses a 16:9 card in poster views. Movies and series retain their posters. |
| Home video folders | ✅ | ✅ | ✅ | ✅ | Browse one level at a time, including mixed photo albums. Filters reach videos in subfolders. Desktop and phone skip individual photos. |
| Standalone video details | ✅ | ✅ | ✅ | ✅ | Open a chapter by its start time even without a preview image. Web keeps direct playback on the card and offers a separate Details button. |
| Sort | ✅ | ✅ | ✅ | ✅ | Web and Desktop share `LibraryRules.SORTS` (name, date added, rating, release, runtime, last played, plays, last episode added for shows). Android keeps Wholphin's extra sorts (critic/parental rating, random) and shares name tie-breaking and `SeriesDatePlayed` via `ChiliLibraryRules`. |
| Filters and saved filter persistence | ✅ | ✅ | ✅ | ✅ | Web saves per account and library in `localStorage` (`filters.<account>.<library>`), Desktop per account and top-level library in `settings.json` (`DesktopBrowseSettings`, not collections/subfolders/Favorites), Phone per user and grid in `SharedPreferences` (`handy_browse_ansicht`), TV per user and library in Room (`LibraryDisplayInfoDao`). Web and Desktop clean and prune saved filters via `LibraryRules`. |
| Letter jump | ✅ | ✅ | ✅ | ✅ | Web and Desktop offer an "Initial" A–Z filter. Android has a jump bar. |
| Genre and studio browse views | ✅ | – | ✅ | ✅ | Desktop filters by genre inside a library but has no separate genre or studio tabs. |
| Collections | ✅ | ✅ | ✅ | ✅ | Desktop includes collection shuffle (`CollectionShuffleButton`) in addition to browsing. |
| Playlists: view, create, add, remove | ✅ | ✅ | ✅ | ✅ | Desktop opens video playlists from Libraries, Search or Favorites, filters and sorts locally, plays or shuffles, checks edit rights (`PlaylistAccess`) and asks before removing one entry. |
| Playlists: reorder on server | ✅ | ✅ | ✅ | ✅ | All clients move entries in unfiltered original order. Android checks the server position and rejects ambiguous entry IDs before moving or removing a row. |
| Favorites page | ✅ | ✅ | ✅ | ✅ | Web and Desktop share `LibraryScope.FAVORITES` controls (sort, direction, watched, type, initial, resolution, minimum rating, year). |
| History page | ✅ | ✅ | ✅ | ✅ | Grouped by date on Web and Android, flat most-recent list on Desktop. |
| Movie and series pages, seasons, episodes | ✅ | ✅ | ✅ | ✅ | Desktop episode rows include an options button to open the single-episode detail page. |
| Mark watched or unwatched | ✅ | ✅ | ✅ | ✅ | Desktop asks for confirmation before changing a whole season or series. |
| Toggle favorite | ✅ | ✅ | ✅ | ✅ | Includes person pages on Desktop. |
| Cast and person page | ✅ | ✅ | ✅ | ✅ | Desktop provides `CastRow`, `PersonScreen` and parallel people search. |
| Extras and local trailers | ✅ | ✅ | ✅ | ✅ | Desktop shows trailers and extras rows (`DetailExtrasRows`). Android also supports `CinemaMode` (pre-movie trailers). |
| Similar titles | ✅ | ✅ | ✅ | ✅ | |
| Media info on detail page | ✅ | ✅ | ✅ | ✅ | Desktop shows the selected version’s file, video, audio and subtitle information before playback. |
| Choose version, audio, subtitle before playing | ✅ | ✅ | ✅ | ✅ | Web (`StartChoice.tsx`) and Desktop (`StartChoicePicker.kt`) offer version, audio and subtitle selectors before playback. |
| "Play with" another player or transcoding | – | – | ✅ | ✅ | Android only (Phone hides "prefer MPV" and external player). |
| Play from start, shuffle | ✅ | ◐ | ✅ | ✅ | Desktop offers play from start on details and shuffle on playlists and collections, not series shuffle. |
| Delete media from server | – | – | ✅ | ✅ | Android `AppPreference.ManageMedia`. Excluded on Web by scope decision ([browser.md](browser.md)) and absent on Desktop. |
| Text search grouped by type | ✅ | ✅ | ✅ | ✅ | Web keeps recent searches locally and opens search with `/`. |
| Search people, playlists, Seerr | ◐ | ✅ | ✅ | ◐ | Web searches people and playlists (Seerr in Discover). Desktop searches people, video playlists (`BrowseService.SEARCH_TYPES`) and offers an explicit "Search Seerr" block in the Search tab. TV Seerr search is in Discover. |
| Voice search | – | – | – | ✅ | TV only. |
| Music, Live TV, photos, slideshow | ◐ | – | – | ✅ | Web lists and plays audio albums/tracks. Excluded on Phone by plan. Desktop omits them. |
| TV backdrop, clock, logos, theme music | – | – | – | ✅ | TV-only Wholphin interface settings. |

### Library filter fields

Web and Desktop share [LibraryRules.kt](../player-core/src/commonMain/kotlin/app/chilifin/player/browse/LibraryRules.kt). Android keeps Wholphin's filter sets and uses `LibraryRules.resolution` via [ChiliLibraryRules.kt](../app/src/main/java/com/github/damontecres/wholphin/data/filter/ChiliLibraryRules.kt).

| Filter | Web | Desktop | Phone and TV |
|---|---|---|---|
| Watched state, favorites | ✅ | ✅ | ✅ |
| Genre | ✅ | ✅ | ✅ |
| Studio | – | – | ◐ series libraries and genre pages, not movie libraries |
| Tag | ✅ | ✅ | – |
| Year | ◐ single 4-digit year | ◐ single 4-digit year | ✅ years and decades |
| Minimum community rating | ✅ 5+ to 9+ | ✅ 5+ to 9+ | ✅ 1+ to 9+ |
| Parental rating | – | – | ✅ |
| Resolution or video type | ◐ 4K, HD, SD | ◐ 4K, HD, SD | ✅ 4K, HD, SD, 3D, Blu-ray, DVD |
| Audio and subtitle language | ✅ | ✅ | – |
| Item type | ✅ | ✅ (`OPENABLE_KINDS`, video types + playlists) | – |

## Input methods (keys, mouse, touch, D-pad)

Sources: Shared [PlayerPolicy.kt](../player-core/src/commonMain/kotlin/app/chilifin/player/PlayerPolicy.kt), [VideoClicks.kt](../player-core/src/commonMain/kotlin/app/chilifin/player/VideoClicks.kt), [ChapterPolicy.kt](../player-core/src/commonMain/kotlin/app/chilifin/player/ChapterPolicy.kt) · Web [player/index.tsx](../browser/src/player/index.tsx), [Settings.tsx](../browser/src/Settings.tsx), [main.tsx](../browser/src/main.tsx) · Desktop [PlayerKeys.kt](../desktop/src/main/kotlin/app/chilifin/desktop/player/PlayerKeys.kt), [PlayerScreen.kt](../desktop/src/main/kotlin/app/chilifin/desktop/player/PlayerScreen.kt), [Main.kt](../desktop/src/main/kotlin/app/chilifin/desktop/Main.kt), [App.kt](../desktop/src/main/kotlin/app/chilifin/desktop/ui/App.kt) · Android [AndroidPlayerInput.kt](../app/src/main/java/com/github/damontecres/wholphin/ui/playback/AndroidPlayerInput.kt), [PlayerInputSettings.kt](../app/src/main/java/com/github/damontecres/wholphin/ui/chili/PlayerInputSettings.kt), [HandySpieler.kt](../app/src/main/java/com/github/damontecres/wholphin/ui/handy/HandySpieler.kt), [HandyOfflineSpieler.kt](../app/src/main/java/com/github/damontecres/wholphin/ui/handy/HandyOfflineSpieler.kt), [PlaybackPage.kt](../app/src/main/java/com/github/damontecres/wholphin/ui/playback/PlaybackPage.kt), [PlaybackKeyHandler.kt](../app/src/main/java/com/github/damontecres/wholphin/ui/playback/PlaybackKeyHandler.kt).

All four clients share the same 8 rebindable single-letter shortcuts synced in `ChiliFin.Playback` (default `K` play/pause, `J`/`L` skip back/forward, `M` mute, `F` fullscreen, `S` skip segment, `N`/`P` next/previous item). Rebinding a letter already in use swaps both bindings. Held keys repeat seek and volume (`back`, `forward`, `louder`, `quieter`) and never repeat toggles.

| Input | Web | Desktop | Phone | TV |
|---|---|---|---|---|
| Play or pause key | `Space`, `MediaPlayPause`, `K`* | `Space`, `MediaPlayPause`, `K`* | Media key, `Space`, `K`* | Media keys, D-pad center, `Space`, `K`* |
| Seek keys | `←`/`→`, `MediaRewind`/`MediaFastForward`, `J`/`L`* (configured steps) | `←`/`→`, `MediaRewind`/`MediaFastForward`, `J`/`L`* (configured steps) | `←`/`→` (alphabetic keyboard only), `J`/`L`* (configured steps) | D-pad with seek modes and acceleration (`PlaybackKeyHandler`), media FF/RW, `J`/`L`* |
| Volume and mute keys | `↑`/`↓`, `M`* | `↑`/`↓`, `M`* | `↑`/`↓` (alphabetic keyboard only), `M`* (`STREAM_MUSIC`), hardware buttons | `M`* (`STREAM_MUSIC` where not fixed), hardware buttons |
| Chapter jump keys | `PageUp` / `PageDown` (no `Shift`) | `PageUp` / `PageDown` (no `Shift`) | `PageUp` / `PageDown` (no `Shift`) | `PageUp` / `PageDown` (no `Shift`) |
| Fullscreen, minimize | `F`* | `F`*, `Ctrl+M` minimize | `F`* (toggles landscape) | `F` ignored (already fullscreen) |
| Next or previous item | `N`* / `P`*, `MediaTrackNext`/`Previous` | `N`* / `P`*, `MediaTrackNext`/`Previous` | `N`* / `P`*, media keys | `N`* / `P`*, media keys |
| Skip segment | `S`* | `S`* | `S`*, on-screen button | `S`*, button focus |
| Leave player or panel | `Escape`, `Backspace`, browser Back exits playback | `Escape`, `Backspace`, mouse Back or `Alt+←` exits playback | Back, `Escape`, `Backspace` | Back, `Escape`, `Backspace` (see [controls](player.md#controls) for TV and browser exceptions) |
| Edit shortcuts UI | ✅ Settings dropdowns + reset | ✅ Account page key-capture + reset | ✅ Playback settings `ShortcutDialog` + reset | ✅ Basic Playback `ShortcutDialog` + reset |
| Pointer (mouse) | Click play/pause (500 ms window), double-click fullscreen | Click play/pause (500 ms window), double-click fullscreen | Click play/pause (500 ms window), double-click fullscreen (`playerTaps`) | Click play/pause (`playerTaps`, no double-click) |
| Touch | Tap controls, double-tap left/right edges seek | n/a | Tap, double-tap seek, horizontal swipe seek, vertical swipe for brightness (left) or volume in 5% steps (right), pinch zoom, long-press item menu | Tap shows controls (`playerTaps`) |
| Browse navigation | `/` search, `←`/`→` in rows, `Escape`, native Back/Forward including mouse buttons | Keyboard focus, `Escape`, `Alt+←` / `Alt+→`, mouse Back/Forward | Touch, edge back gesture | D-pad, nav drawer |
| Feedback shortcut | – | – | Shake or Settings | Menu key |

`*` Default letter binding, customizable per account across all four clients.

## Account profile, themes and sync

Sources: Shared [ProfileState.kt](../player-core/src/commonMain/kotlin/app/chilifin/player/ProfileState.kt), [ThemeState.kt](../player-core/src/commonMain/kotlin/app/chilifin/player/ThemeState.kt), [PlaybackSync.kt](../shared/src/commonMain/kotlin/app/chilifin/shared/profile/PlaybackSync.kt), [ThemeSync.kt](../shared/src/commonMain/kotlin/app/chilifin/shared/theme/ThemeSync.kt) · Web [playbackSync.ts](../browser/src/playbackSync.ts), [theme.ts](../browser/src/theme.ts), [preferences.ts](../browser/src/preferences.ts), [main.tsx](../browser/src/main.tsx), [progress.ts](../browser/src/progress.ts) · Desktop [DesktopPlaybackSettings.kt](../shared/src/jvmMain/kotlin/app/chilifin/shared/desktop/DesktopPlaybackSettings.kt), [DesktopThemeSettings.kt](../shared/src/jvmMain/kotlin/app/chilifin/shared/desktop/DesktopThemeSettings.kt), [DesktopBrowseSettings.kt](../shared/src/jvmMain/kotlin/app/chilifin/shared/desktop/DesktopBrowseSettings.kt), [SettingsStore.kt](../shared/src/commonMain/kotlin/app/chilifin/shared/store/SettingsStore.kt), [PlaybackPreferences.kt](../desktop/src/main/kotlin/app/chilifin/desktop/ui/screens/PlaybackPreferences.kt), [LanguagePreference.kt](../desktop/src/main/kotlin/app/chilifin/desktop/ui/screens/LanguagePreference.kt), [WatchedActions.kt](../desktop/src/main/kotlin/app/chilifin/desktop/ui/WatchedActions.kt), [OfflineProgress.kt](../shared/src/jvmMain/kotlin/app/chilifin/shared/offline/OfflineProgress.kt) · Android [PlaybackProfile.kt](../app/src/main/java/com/github/damontecres/wholphin/ui/chili/PlaybackProfile.kt), [PlaybackProfileMapping.kt](../app/src/main/java/com/github/damontecres/wholphin/ui/chili/PlaybackProfileMapping.kt), [PlaybackProfileService.kt](../app/src/main/java/com/github/damontecres/wholphin/ui/chili/PlaybackProfileService.kt), [ChiliTheme.kt](../app/src/main/java/com/github/damontecres/wholphin/ui/theme/ChiliTheme.kt), [UserPreferencesService.kt](../app/src/main/java/com/github/damontecres/wholphin/services/UserPreferencesService.kt), [HandyDownloadArbeit.kt](../app/src/main/java/com/github/damontecres/wholphin/ui/handy/HandyDownloadArbeit.kt).

### Synced account profile vs device-local values

Two sparse documents sync per account via Jellyfin display preferences, using last-write-wins per field (only explicitly edited fields are uploaded, untouched fields keep each device's local fallback):

| Scope | What is stored | Clients syncing or using it |
|---|---|---|
| Account profile (`ChiliFin.Theme`) | 9 account color themes (`ThemePalette`) | Web, Desktop, Phone, TV |
| Account profile (`ChiliFin.Playback`, 19 fields) | Skip back/forward (`back`, `forward`), skip-back on resume (`resumeBack`, `minPause`), autoplay next (`autoplay`), still watching (`still`), countdown (`delay`), next-up timing (`nextWhen`), per-type segment modes (`skip`, `outro`, `recap`, `preview`, `commercial`), skip button timeout (`intro`), preferred audio/subtitle language (`audio`, `subtitle`), second audio language (`audioFallback`), subtitle mode (`subtitles`), 8 keyboard shortcuts (`shortcuts`) | Web, Desktop, Phone, TV |
| Local per account on device | Local sync caches (`ChiliFin.Theme`, `ChiliFin.Playback`), home row layout, saved library sort/filter choices, local PIN, downloads and offline progress journal. Web also stores quality, mobile quality, max resolution, caption style, volume and playback speed per account in `options.<account>`. Android Room stores UI language, nav drawer pins, TV library display info and per-series track choices (`SeriesTrackChoice`). | Per client (never synced, except optional manual Android TV home layout save to server) |
| Local per device | Desktop `settings.json`: interface language and first-run status, bitrate limit, max resolution, caption style, ASS space reservation, volume, last server address. Android stores the pre-login language in local preferences. Android `AppPreferences` DataStore: quality/bitrate, max resolution, Wi-Fi/mobile limits, subtitle appearance, player engine and decoder options, pass-out protection, cinema mode, TV interface and screensaver options. Web: UI language (`chili.language`), account list. | Per client (never synced) |

Android overlays synced account fields onto `AppPreferences` and `JellyfinUserPreferences` on read (`UserPreferences.forPlayback()`) without overwriting device DataStore defaults. Editing a synced field writes to `PlaybackProfileService`. Jellyfin's server-side `UserConfiguration` (audio/subtitle language and mode) stays read-only across all clients and acts as fallback when set to "Server default" / "Use server profile".

### Lost server responses and reconciliation

| Area | Clients | Behavior on lost responses, concurrent edits and reconnect |
|---|---|---|
| `ChiliFin.Playback` sync | All four (`ProfileState`) | Each round reads remote prefs first, merges per field by `*.changedAt` (deterministic tie-break), writes only newer fields and reads back to confirm (up to 3 writes per round). Confirmed field versions stay cached locally so an older snapshot from another device or a dropped response is repaired on the next refresh (60 s active timer, focus/foreground, reconnect, Android `ConnectivityManager`, Web cross-tab `storage` + `absorb()`). |
| `ChiliFin.Theme` sync | All four (`ThemeState`) | Explicit edits keep their version when confirmed. A dated server value carries a separate observed timestamp after restart, and never starts a repair by itself. A tab rechecks a response if another tab confirmed an edit during the read. An edit made during a failed request gets a fresh attempt. |
| Offline progress sync | Web, Desktop, Phone | All three sample Jellyfin UTC time (`getUtcTime`) and compare timestamps before uploading (last write wins). Desktop (`OfflineProgressJournal`) freezes `OfflineBaseline` (`sent`) before upload so a lost response matching `sent` is recognized instead of overwritten, compares `base` to preserve intentional rewinds against unseen advances on other devices, uses `replaceIfSame` so concurrent local playback stays pending, and applies unreported offline stops via `forStream` when streaming later. Phone freezes `fortschrittAm` before sending (`pendingWrite`) and guards commit with `sameProgressAs`. Web serializes pending uploads with live reports and checks `localPoint.at === point.at` before clearing `pending`. |
| Browse mutations and local writes | Desktop (`AppState`, `WatchedActions`, `PlaylistPages`, `DesktopBrowseSettings`) | Watched toggles, favorites and playlist edits allow one write at a time per target, send target values (not toggles for watched), drop late replies after account switch, guard loaded pages with `Loader.updateValue` (`valueRevision`) and trigger reload (`refreshTick++` / `reloads++`) even after uncertain failures. `DesktopBrowseSettings` coalesces local writes via a conflated channel and retains failed batches for retry or shutdown flush. |

### Settings pages per client

| Client | Page or section | Wired settings |
|---|---|---|
| Web | Settings → Account | Switch account, sign out, local PIN (4–12 digits, confirm removal), approve Quick Connect (6 digits) |
| Web | Settings → Appearance | UI language (shared catalog), account color theme (9 colors + pending sync notice) |
| Web | Settings → Playback (account-synced) | Sync status, skip back/forward, skip back on resume + minimum pause, next-up timing, autoplay next, countdown, "Still watching?", 5 per-type segment modes, skip button duration, audio language (full ISO 639-1 list + synced code + original), second audio language, subtitle mode (6 modes), subtitle language, 8 keyboard shortcuts + reset |
| Web | Settings → On this device | Quality limit, cellular quality limit, maximum resolution, subtitle appearance with live preview (size, free color picker, bold, italic, edge, background opacity, reset) |
| Web | Settings → Feedback | Version and build revision, feedback text to Jellyfin server log |
| Desktop | Account → Profile & Security | User, server, version, mpv renderer summary, interface language, color theme (9 colors + sync/cache status), switch account, sign out, local PIN (4–12 digits), approve Quick Connect (6 digits) |
| Desktop | Account → Account playback (synced) | Sync/cache status, next-up timing, autoplay next, "Still watching?", countdown, skip back/forward, skip back on resume + minimum pause, 5 per-type segment modes, skip button duration, searchable audio language picker (full ISO 639-1 list + synced code + original), second audio language, subtitle mode (6 modes), searchable subtitle language picker, 8 keyboard shortcuts (press-key capture + reset) + shortcut summary |
| Desktop | Account → On this device | Quality limit (bitrate), maximum resolution, reserve space for positioned ASS subtitles, subtitle appearance with live preview (size, 9 colors, bold, italic, edge, background opacity, reset) |
| Phone | Playback | Account sync status (tap to retry), keyboard shortcuts dialog, skip forward/back, skip back on resume + minimum pause, next-up timing, autoplay, countdown, pass-out protection, "Still watching?", 5 per-type segment modes, skip button time, max resolution, cinema mode, debug info |
| Phone | Quality, Subtitles & audio, Player, Design, Language, Home, Account, Seerr, Storage, About | Quality (Wi-Fi, mobile, mobile downloads). Subtitles & audio (sync status, filterable audio/subtitle language including Original, second audio language, subtitle mode, rich Android subtitle style with preview + reset). Local language selection with a system default. Player, Design, Home, Account, Seerr, Storage, About unchanged from [feature-inventory.md](feature-inventory.md#settings-in-detail) |
| TV | Basic: Playback | Account sync status, keyboard shortcuts dialog, skip forward/back, skip back on resume + minimum pause, next-up timing, autoplay, countdown, pass-out protection, "Still watching?" |
| TV | Basic: Profile, Interface, About, More · Advanced: Interface, Playback, Player backend, More · Home, Screensaver, Live TV | Profile filterable audio/subtitle languages (including Original), second audio language and subtitle mode sync via `PlaybackProfile`. Advanced Skip segments page also shows sync status. Remaining TV sections unchanged from [feature-inventory.md](feature-inventory.md#settings-in-detail) |

### Settings that still differ across clients

Synced account fields share identical ranges everywhere (`back`/`forward` 5–60 s step 5, `resumeBack` 0–10 s, `minPause` 0/5/10/30/60/300 s, `delay` 0–60 s step 5, `still` 0/2/3/5, `nextWhen` end/credits/never, `intro` 3–15 s, 5 segment modes ask/auto/off, 6 subtitle modes auto/default/smart/forced/always/off, 8 shortcuts). Remaining differences:

| Setting | Web | Desktop | Phone | TV |
|---|---|---|---|---|
| Bitrate limit | auto, 1, 2, 4, 8, 12, 20, 40, 80 Mbit/s (auto) | original, 1, 2, 4, 8, 12, 20, 40, 80 Mbit/s (original) | common list plus Android values between 0.5 and 200 Mbit/s, Wi-Fi (unlimited) and mobile (8) | same Android list (100) |
| Mobile bitrate limit | same list (4 Mbit/s) on detected cellular | n/a | separate mobile setting (8 Mbit/s) | n/a |
| Maximum resolution | none, 360p–8K | same | same | same |
| In-player quality persistence | current playback session | current playback session | current playback session | current playback session |
| Audio/subtitle language picker | server default, any, full ISO 639-1 (`player-core` + `Intl.DisplayNames`) + active synced code (+ original for audio) | searchable dialog: server default, any, full ISO 639-1 (`player-core`) + active synced code (+ original for audio) | filterable dialog: server profile, any, server culture list (+ original for audio) | filterable list: same as Phone |
| Subtitle appearance | 6 portable fields (size, free color, bold, italic, edge, background opacity) | 6 portable fields (size, 9 colors, bold, italic, edge, background opacity) | full Wholphin style (also font/edge/bg color, opacity, edge thickness, margin, image opacity) | same as Phone |
| Pass-out protection (time-based) | – | – | 0–3 h (2 h) | 0–3 h (2 h) |
| [UI language](decisions.md#2026-12-19--interface-language-before-sign-in) | First launch, login and Appearance (`chili.language`) | First launch and Account, system default or temporary `--lang` override | First launch, then per profile in Settings including system default | Same as phone, in Profile |
| Countdown default (new installation) | 10 s | 10 s | 10 s | 10 s |

## Playback, tracks, quality, segments and countdown

Sources: Shared [MediaVersions.kt](../player-core/src/commonMain/kotlin/app/chilifin/player/MediaVersions.kt), [SegmentTimeline.kt](../player-core/src/commonMain/kotlin/app/chilifin/player/SegmentTimeline.kt), [SubtitlePolicy.kt](../player-core/src/commonMain/kotlin/app/chilifin/player/SubtitlePolicy.kt), [TrackPolicy.kt](../player-core/src/commonMain/kotlin/app/chilifin/player/TrackPolicy.kt), [QualityLimits.kt](../player-core/src/commonMain/kotlin/app/chilifin/player/QualityLimits.kt), [NextUpTiming.kt](../player-core/src/commonMain/kotlin/app/chilifin/player/NextUpTiming.kt), [EpisodeTimer.kt](../player-core/src/commonMain/kotlin/app/chilifin/player/EpisodeTimer.kt), [ResumePolicy.kt](../player-core/src/commonMain/kotlin/app/chilifin/player/ResumePolicy.kt), [CaptionStyle.kt](../player-core/src/commonMain/kotlin/app/chilifin/player/CaptionStyle.kt) · Web [player/index.tsx](../browser/src/player/index.tsx), [player/usePlayback.ts](../browser/src/player/usePlayback.ts), [player/stream.ts](../browser/src/player/stream.ts), [player/carriedTracks.ts](../browser/src/player/carriedTracks.ts), [player/MediaInfo.tsx](../browser/src/player/MediaInfo.tsx), [player/quality.ts](../browser/src/player/quality.ts), [player/useResumeRewind.ts](../browser/src/player/useResumeRewind.ts), [player/SubtitleSearchPanel.tsx](../browser/src/player/SubtitleSearchPanel.tsx), [catalog/SubtitleSearch.tsx](../browser/src/catalog/SubtitleSearch.tsx) · Desktop [PlayerScreen.kt](../desktop/src/main/kotlin/app/chilifin/desktop/player/PlayerScreen.kt), [PlayerController.kt](../desktop/src/main/kotlin/app/chilifin/desktop/player/PlayerController.kt), [PlayerOptionsMenu.kt](../desktop/src/main/kotlin/app/chilifin/desktop/player/PlayerOptionsMenu.kt), [PlayerOptions.kt](../desktop/src/main/kotlin/app/chilifin/desktop/player/PlayerOptions.kt), [PlaybackRecovery.kt](../desktop/src/main/kotlin/app/chilifin/desktop/player/PlaybackRecovery.kt), [PlaybackErrorActions.kt](../desktop/src/main/kotlin/app/chilifin/desktop/player/PlaybackErrorActions.kt), [ViewerPlayPause.kt](../desktop/src/main/kotlin/app/chilifin/desktop/player/ViewerPlayPause.kt), [NextUp.kt](../desktop/src/main/kotlin/app/chilifin/desktop/player/NextUp.kt), [SegmentRules.kt](../desktop/src/main/kotlin/app/chilifin/desktop/player/SegmentRules.kt), [SubtitleSearch.kt](../desktop/src/main/kotlin/app/chilifin/desktop/player/SubtitleSearch.kt), [SubtitleSearchPanel.kt](../desktop/src/main/kotlin/app/chilifin/desktop/player/SubtitleSearchPanel.kt), [TrackDefaults.kt](../shared/src/commonMain/kotlin/app/chilifin/shared/playback/TrackDefaults.kt), [PlaybackService.kt](../shared/src/commonMain/kotlin/app/chilifin/shared/playback/PlaybackService.kt), [PlaybackPlan.kt](../shared/src/commonMain/kotlin/app/chilifin/shared/playback/PlaybackPlan.kt), [MpvCaptionStyle.kt](../desktop/src/main/kotlin/app/chilifin/desktop/mpv/MpvCaptionStyle.kt) · Android [PlaybackViewModel.kt](../app/src/main/java/com/github/damontecres/wholphin/ui/playback/PlaybackViewModel.kt), [PlaybackDialog.kt](../app/src/main/java/com/github/damontecres/wholphin/ui/playback/PlaybackDialog.kt), [HandySpieler.kt](../app/src/main/java/com/github/damontecres/wholphin/ui/handy/HandySpieler.kt), [HandySpielerMenues.kt](../app/src/main/java/com/github/damontecres/wholphin/ui/handy/HandySpielerMenues.kt), [EpisodeNextUp.kt](../app/src/main/java/com/github/damontecres/wholphin/ui/playback/EpisodeNextUp.kt), [ResumeSkipBack.kt](../app/src/main/java/com/github/damontecres/wholphin/ui/playback/ResumeSkipBack.kt), [TrackPolicyAdapter.kt](../app/src/main/java/com/github/damontecres/wholphin/services/TrackPolicyAdapter.kt), [DownloadSubtitlesDialog.kt](../app/src/main/java/com/github/damontecres/wholphin/ui/playback/DownloadSubtitlesDialog.kt).

### Core playback controls and quality switching

| Action or setting | Web | Desktop | Phone | TV | Notes |
|---|---|---|---|---|---|
| Player engine | HTML/hls.js | libmpv | Media3, MPV, prefer MPV | Media3, MPV, prefer MPV, external app | |
| Direct play range | ◐ | ✅ | ✅ | ✅ | Web limited to browser codecs. Desktop and Android direct-play broadly. |
| Resume and play from start | ✅ | ✅ | ✅ | ✅ | Desktop fetches the latest server position before resuming and reconciles with pending offline progress (`forStream`). |
| Back/forward skip (configurable) | ✅ | ✅ | ✅ | ✅ | Synced account setting (5–60 s in 5 s steps) across all four. |
| Pause/play, seek bar, volume, mute | ✅ | ✅ | ◐ | ◐ | Phone and TV adjust system media volume. |
| Fullscreen, minimize | ✅ / – | ✅ / ✅ | ✅ / n/a | n/a | Desktop adds window minimize (`Ctrl+M` and fullscreen bar button). |
| Picture-in-picture | ✅ | – | ✅ | ◐ | Fire OS closes TV background playback ([wishes.md](wishes.md)). |
| Keep playing with screen locked | – | n/a | ✅ | n/a | Phone `PhonePlaybackService`. Browser decides on Web. |
| Playback speed | ✅ | ✅ | ✅ | ✅ | |
| Zoom or video scale | ✅ | ✅ | ✅ | ✅ | Desktop offers Fit/Fill in `PlayerOptionsMenu`. |
| Audio track choice in player | ✅ | ✅ | ✅ | ✅ | |
| Bitrate limit in player | ✅ | ✅ | ✅ | ✅ | In a streaming session, changes carry over to the next item. The device default remains unchanged. Desktop reloads only when `qualityChangeNeedsReload` requires it. |
| Max resolution limit in player | ✅ | ✅ | ✅ | ✅ | The in-player limit applies to online video. Web uses `ResolutionChoice`, Desktop uses `OptionsPage.RESOLUTION`. On Phone and TV the shared view model updates the ExoPlayer or mpv profile. Desktop can fall back to the original when the server cannot transcode. |
| Chapters list and seek-bar marks | ✅ | ✅ | ✅ | ✅ | Desktop shows chapter list, prev/next chapter, marks on seek bar and chapter label in preview. |
| Seek thumbnails (trickplay) | ✅ | ✅ | ✅ | ✅ | Desktop `SeekPreview` / `TrickplaySheets`. |
| Previous/next item and queue view | ✅ | ✅ | ✅ | ✅ | Desktop offers playlist and collection queues, the current series or its downloaded episodes. TV, phone, desktop and web keep separate queue positions for repeated playlist entries. The downloaded list excludes incomplete and missing files. |
| Media info / debug overlay in player | ✅ | ✅ | ✅ | ✅ | Web `MediaInfo.tsx` and Desktop `OptionsPage.INFO` show play method, limits (noting unapplied limits), codecs, dimensions, tracks and burned-in captions. |
| Automatic fallback to transcoding after media error | ✅ | ✅ | ✅ | ✅ | Web retries once with forced transcode on media error or 60 s timeout plus Retry button. Desktop retries once for server direct-play media errors (`UNKNOWN_FORMAT`/`NOTHING_TO_PLAY`) after checking `transcodingAllowed` plus manual Retry button. |
| Stalled video recovery | – | – | – | ◐ | `ChiliVideoWatch` is TV ExoPlayer only. |
| Media session (OS controls) | ✅ | – | ✅ | ✅ | Desktop has no MPRIS or Windows SMTC integration. |
| Return to paused video after Home | – | n/a | ✅ | – | Phone 12 h window (`PhoneVideoReturn.kt`). TV leaves player on `onRestart`. |

### Pause, credits, autoplay and segments

| Action or setting | Web | Desktop | Phone | TV | Notes |
|---|---|---|---|---|---|
| Skip back on resume + minimum pause | ✅ | ✅ | ✅ | ✅ | Shared `ResumePolicy` and `ResumeTracker`. Viewer pause/resume only (Android also tracks audio-focus loss / noisy disconnect). Dropped on title change or seeks over 1 s while paused. |
| Autoplay next episode on/off | ✅ | ✅ | ✅ | ✅ | Synced via `ChiliFin.Playback`. |
| Countdown delay (0–60 s) | ✅ | ✅ | ✅ | ✅ | Synced via `ChiliFin.Playback` and driven by shared `EpisodeTimer`. |
| When to show next-up card | ✅ | ✅ | ✅ | ✅ | Shared `NextUpTiming`: at end, during credits (earliest Outro), or never. |
| Pause during credits cancels countdown | ✅ | ✅ | ✅ | ✅ | Shared `EpisodeTimer` (`pausedDuringCredits`) cancels auto-advance when paused during credits on all four while keeping end-of-playback countdowns working. |
| Dismiss credits card with Back | ✅ | ✅ | ✅ | ✅ | Dismiss hides the card until playback ends. Cancel stops the countdown for this title. The TV remote uses the first Back on a running countdown to cancel it. A browser can reserve Escape to leave fullscreen. |
| Cancel countdown | ✅ | ✅ | ✅ | ✅ | |
| "Still watching?" (0/2/3/5 episodes) | ✅ | ✅ | ✅ | ✅ | Shared `PlayerPolicy.nextMode` on same-series episode chains. Android also keeps time-based `PassOutProtection`. |
| Carry over manual audio/subtitle choice to next episode | ✅ | ✅ | ✅ | ✅ | Web (`carriedTracks.ts`, online same-series chain) and Desktop (`TrackDefaults.resolve`, online and offline same-series chain) share `TrackPolicy.follow` including explicit "subtitles off". Android persists per series and account in Room (`SeriesTrackChoice`). Web also remembers the selected dub locally per series and account across sessions. A missing dub does not erase the preference. |
| Skip segments (intro, outro, recap, preview, commercial) | ✅ | ✅ | ✅ | ✅ | All five types supported on all four clients. Skip buttons hide while the next-up card is visible (`NextUpTiming.skipButton`). |
| Per-type behavior (ask, auto, off) | ✅ | ✅ | ✅ | ✅ | Synced per type across all four. |
| Skip button display time (3–15 s) | ✅ | ✅ | ✅ | ✅ | Synced across all four. |

### Subtitles, audio and burned-in tracks

| Action or setting | Web | Desktop | Phone | TV | Notes |
|---|---|---|---|---|---|
| Preferred audio/subtitle language and 6 subtitle modes | ✅ | ✅ | ✅ | ✅ | Shared `TrackPolicy` across all four. A file without the audio language plays the account's second audio language, then the server's choice. Android keeps the second language in the account profile only, so it needs a signed-in session. Limitation: Kotlin SDK 1.7 does not expose `isOriginal`, so `original` audio falls back to the file's default track on Desktop and Android (`TrackDefaults.kt`, `TrackPolicyAdapter.kt`), while Web reads `MediaStream.IsOriginal`. |
| Subtitle appearance (device-local) | ✅ | ✅ | ✅ | ✅ | Web (`CaptionSettings.tsx`) and Desktop (`CaptionStylePreferences.kt` → `MpvCaptionStyle.kt`) share `CaptionStyle` (plain text subtitles only, live preview, reset). Android keeps Wholphin's richer styling. |
| Reserve space for positioned ASS subtitles | – | ✅ | – | – | Desktop only. |
| ASS rendering and PGS direct play | – | ✅ | ✅ | ✅ | Web burns in ASS/SSA and image subtitles via server transcode (`Encode` profile). |
| Burned-in subtitles in converted downloads | ✅ | ✅ | – | n/a | Web and Desktop label permanent subtitles in the player and media info. Web keeps the conversion choice with the MP4 in IndexedDB. Desktop also saves available external text tracks and prevents automatic or carried subtitles from covering the burned-in text. A viewer can deliberately add a second track. Phone saves separate text files and warns about omitted image subtitles. |
| Subtitle delay | ◐ | ✅ | ✅ | ✅ | Web shifts converted external text cues. Desktop offers `±0.1 s` / `±1 s` / reset in `PlayerOptionsMenu` (`±60 s` clamp). Android offers 50 ms / 250 ms / 1 s steps. |
| Search and download subtitles online | ✅ | ✅ | ✅ | ✅ | Available in each online player subject to account rights. Web also offers search on the detail page. The shared `SubtitlePolicy` matches streams again after the server refresh. A late result for another title or version cannot select a track. |
| External subtitle files | ✅ | ✅ | ✅ | ✅ | |
| Downmix, AC3, AV1, HDR overrides, refresh/resolution switch | n/a | – | ◐ | ✅ | Android ExoPlayer options. Refresh-rate and resolution switching remain TV-only. Desktop exposes mpv flags via CLI (`--renderer`, `--hwdec`, `--mpv-*`). |

## Downloads and offline

Sources: Web [downloads.tsx](../browser/src/downloads.tsx), [seasonDownloads.ts](../browser/src/seasonDownloads.ts), [offlineText.ts](../browser/src/offlineText.ts), [storage.ts](../browser/src/storage.ts), [progress.ts](../browser/src/progress.ts), [worker.js](../browser/worker.js), [main.tsx](../browser/src/main.tsx) · Desktop [OfflineDownloads.kt](../shared/src/jvmMain/kotlin/app/chilifin/shared/offline/OfflineDownloads.kt), [OfflineOffers.kt](../shared/src/jvmMain/kotlin/app/chilifin/shared/offline/OfflineOffers.kt), [OfflinePlayback.kt](../shared/src/jvmMain/kotlin/app/chilifin/shared/offline/OfflinePlayback.kt), [OfflineProgress.kt](../shared/src/jvmMain/kotlin/app/chilifin/shared/offline/OfflineProgress.kt), [OfflineRules.kt](../shared/src/jvmMain/kotlin/app/chilifin/shared/offline/OfflineRules.kt), [OfflineUi.kt](../desktop/src/main/kotlin/app/chilifin/desktop/offline/OfflineUi.kt), [HomeScreen.kt](../desktop/src/main/kotlin/app/chilifin/desktop/ui/screens/HomeScreen.kt), [PlayerController.kt](../desktop/src/main/kotlin/app/chilifin/desktop/player/PlayerController.kt) · Phone [HandyDownloadSeite.kt](../app/src/main/java/com/github/damontecres/wholphin/ui/handy/HandyDownloadSeite.kt), [HandyInhalt.kt](../app/src/main/java/com/github/damontecres/wholphin/ui/handy/HandyInhalt.kt), [HandyDownloadLogik.kt](../app/src/main/java/com/github/damontecres/wholphin/ui/handy/HandyDownloadLogik.kt), [HandyDownloadArbeit.kt](../app/src/main/java/com/github/damontecres/wholphin/ui/handy/HandyDownloadArbeit.kt), [HandyOfflineSpieler.kt](../app/src/main/java/com/github/damontecres/wholphin/ui/handy/HandyOfflineSpieler.kt), [HandyOfflineSpurWahl.kt](../app/src/main/java/com/github/damontecres/wholphin/ui/handy/HandyOfflineSpurWahl.kt), [SavedStartReader.kt](../app/src/main/java/com/github/damontecres/wholphin/ui/handy/SavedStartReader.kt).

| Action or setting | Web | Desktop | Phone | TV | Notes |
|---|---|---|---|---|---|
| Download single item (original or smaller) | ✅ | ✅ | ✅ | – | Web saves converted MP4 up to 720p. Desktop and Phone offer conversion up to 1080p and about 4 Mbit/s. When multiple versions exist each client requests the selected file and keeps progress on the parent title. The Downloads list includes the version name when available. |
| Download a whole season | ✅ | ✅ | ✅ | – | Sequential queue, skips already-stored episodes, cancelable while keeping finished files. |
| Choose audio track for smaller download | ✅ | ✅ | ✅ | – | Single item by track, season by language (Web and Desktop). |
| External text tracks in original downloads | ✅ | ✅ | ✅ | – | The browser saves up to 12 external WebVTT tracks from the selected version. New phone and PC copies remember the server defaults. The converted formats differ as described above. |
| Pause, resume, retry, cancel queue | ◐ | ✅ | ✅ | – | Web cancels active jobs only (no pause/resume). Desktop offers pause, resume, retry, retry now, cancel and remove with confirmation on the Downloads tab. |
| Resume interrupted original transfer | – | ✅ | ✅ | – | Desktop and Phone resume originals with HTTP Range requests. Desktop stops after five consecutive network failures, Phone after three. Smaller conversions restart on interruption. Web requires an open tab and restarts on interruption. |
| Download only on Wi-Fi | – | n/a | ✅ | – | Phone WorkManager constraint. |
| Play offline and sync progress later | ✅ | ✅ | ✅ | – | All three correct for server clock differences. Desktop also compares the last known server position before sending an offline change. Desktop syncs every 5 min (`App.kt`), on manual "Sync now", after offline stop and on watched toggles. |
| Offline app start | ✅ | ✅ | ✅ | n/a | Web service worker opens Downloads automatically when offline. Desktop restores saved accounts locally (including PIN unlock), shows a Downloads button while Home loads, and replaces a failed Home screen with `DownloadsScreen` plus a Retry bar whenever finished downloads exist (`HomeOffline`). Phone opens its offline area (`HandyOfflineBereich`) with a Connect button when downloads exist and the server is unreachable. |

## Remote control

Sources: Web [remote.tsx](../browser/src/remote.tsx), [player/usePlayerCommands.ts](../browser/src/player/usePlayerCommands.ts) · Desktop [DesktopRemote.kt](../desktop/src/main/kotlin/app/chilifin/desktop/remote/DesktopRemote.kt), [RemoteDialog.kt](../desktop/src/main/kotlin/app/chilifin/desktop/remote/RemoteDialog.kt), [RemoteApplier.kt](../desktop/src/main/kotlin/app/chilifin/desktop/remote/RemoteApplier.kt), [RemoteSender.kt](../shared/src/commonMain/kotlin/app/chilifin/shared/remote/RemoteSender.kt), [RemoteCommand.kt](../shared/src/commonMain/kotlin/app/chilifin/shared/remote/RemoteCommand.kt) · Android unchanged from [feature-inventory.md](feature-inventory.md#remote-control-and-devices).

| Action or setting | Web | Desktop | Phone | TV | Notes |
|---|---|---|---|---|---|
| "Play on" another session of same account | ✅ | ✅ | ✅ | – | Desktop and Phone [check the selected session](../shared/src/commonMain/kotlin/app/chilifin/shared/remote/targets/RemoteTargets.kt) before each new play. Another app on that device cannot take its place. |
| Control remote session (pause, seek, stop) | ✅ | ✅ | ✅ | – | Phone and Desktop use account skip intervals. Web also sends navigation keys. |
| Next and previous from the sender | ✅ | ✅ | – | – | The compact phone panel offers skip steps and a time bar. |
| Be a remote target: receive Play | ✅ | ◐ | ✅ | ✅ | Desktop receiving is opt-in per session (off at every app start, switched on in `RemoteDialog`). Accepts `PLAY_NOW` from the same account only and rejects foreign or unknown controllers. |
| Be a remote target: receive pause, seek, stop, next/prev | ✅ | ◐ | ✅ | ✅ | Desktop accepts pause, resume, toggle, seek, rewind, fast-forward, stop, next and previous while receiving is turned on. |

## Seerr (Discover)

Sources: Desktop [DesktopDiscover.kt](../desktop/src/main/kotlin/app/chilifin/desktop/discover/DesktopDiscover.kt), [DiscoverEntries.kt](../desktop/src/main/kotlin/app/chilifin/desktop/discover/DiscoverEntries.kt), [DiscoverScreen.kt](../desktop/src/main/kotlin/app/chilifin/desktop/discover/DiscoverScreen.kt), [DiscoverService.kt](../shared/src/commonMain/kotlin/app/chilifin/shared/discover/DiscoverService.kt) · Android [SeerrRequests.kt](../app/src/main/java/com/github/damontecres/wholphin/ui/detail/discover/SeerrRequests.kt) · Web [feature-inventory.md](feature-inventory.md#integrations).

| Action or setting | Web | Desktop | Phone | TV | Notes |
|---|---|---|---|---|---|
| Discover rows and search | ✅ | ✅ | ✅ | ✅ | Desktop offers a Home header entry (`DiscoverHomeEntry`), a Discover screen and an explicit "Search Seerr" block in the Search tab. |
| Title details and availability | ✅ | ✅ | ✅ | ✅ | Desktop detail dialog links directly to the Jellyfin library item when available. |
| Request movies, series seasons, 4K | ✅ | ✅ | ✅ | ✅ | Desktop checks permissions and asks for confirmation before sending. TV and phone recheck permissions and season availability, keep the selected quality and destination, and verify the request ID before cancellation. TV managers can also select another user's request. |
| Connection setup | cookies/CORS | server plugin or session sign-in | server plugin or device login (`DISCOVER_ENABLED`) | same as Phone | Desktop manual Seerr sign-ins stay in memory for the current process and are cleared on sign-out, removal or 401. |

## Feedback, crash reports and integrations

Sources: Web [Settings.tsx](../browser/src/Settings.tsx) · Android unchanged from [feature-inventory.md](feature-inventory.md#integrations).

| Integration | Web | Desktop | Phone | TV | Notes |
|---|---|---|---|---|---|
| Feedback to developer | ◐ | – | ✅ | ✅ | Web sends text to Jellyfin client log. Phone uses shake or Settings (with screenshot and log). TV uses menu key. Desktop has no feedback UI. |
| Automatic crash reports | – | – | ✅ | ✅ | Android `CrashReportSenderFactory` (on by default, toggle on TV only). |
| Send app logs to server | – | – | ✅ | ✅ | Android only. |
| Android intents and deep links (`chilifin://`) | n/a | n/a | ✅ | ✅ | |
| Launcher "continue watching" tiles | n/a | n/a | n/a | – | Disabled by `TV_PROVIDER_ENABLED=false`. |
| Screensaver | n/a | – | n/a | ✅ | TV only. |
| Install as app (PWA) | ✅ | n/a | n/a | n/a | Web manifest and service worker. |

## Updates and distribution

Sources: Web [worker.js](../browser/worker.js), [Settings.tsx](../browser/src/Settings.tsx) · Desktop [Main.kt](../desktop/src/main/kotlin/app/chilifin/desktop/Main.kt), [desktop_update.py](../tools/desktop_update.py) · Android [ChiliUpdate.kt](../app/src/main/java/com/github/damontecres/wholphin/ui/chili/ChiliUpdate.kt), [ChiliTvUpdateDialog.kt](../app/src/main/java/com/github/damontecres/wholphin/ui/chili/ChiliTvUpdateDialog.kt), [release.py](../tools/release.py), [fdroid-sync.py](../tools/fdroid-sync.py).

| Mechanism | Web | Desktop | Phone | TV |
|---|---|---|---|---|
| In-app update check | Reload loads latest release from network with cache fallback while keeping hashed assets for open tabs | – | ✅ automatic and manual GitHub check, SHA-256 | ✅ manual Settings → About |
| Store or package channel | Own origin | Linux menu launcher activates new release on next start, Windows ZIP manual | F-Droid (arm64) takes over automatic checks | Nightly ADB updater (outside this repo) |
| Version shown | ✅ Settings → Feedback (version + revision) | ✅ Account | ✅ About | ✅ About |

## Remaining gaps

### Desktop gaps compared with Web, Phone or TV

- Online subtitle search is only available in the player.
- Saved filters apply to top-level libraries only, not collections, subfolders or Favorites.
- No genre or studio browse tabs and no series shuffle.
- No feedback form, crash reports, OS media session (MPRIS / SMTC), picture-in-picture or in-app update check on Windows.
- No server media deletion, music, Live TV or photos.

### Web gaps compared with Desktop, Phone or TV

- No background downloads, no pause/resume of downloads and no HTTP Range resume for interrupted files (browser tab must stay open).
- Converted MP4 downloads can include one burned-in subtitle. Switchable external text tracks are saved with originals only.
- Subtitle delay shifts converted external text cues only. ASS/SSA and image subtitles require server burn-in.
- No server media deletion (by design) or UDP server discovery (platform limit).
- No parental-rating, decade, studio or 3D/Blu-ray/DVD filters.

### Phone gaps compared with TV

- No external player (by design), no voice search, no stalled-video watch (`ChiliVideoWatch` is TV-only).
- TV-specific controls such as the clock, backdrop, logos, controller timeout and one-click pause remain on TV.
- Music, Live TV and photos excluded by plan.

### Android (Phone and TV) gaps compared with Web or Desktop

- Sign-out does not call `reportSessionEnded`, and expired tokens (401) are handled at app start only, not while the app is in use.
- Phone smaller downloads cannot burn in image subtitles (sidecar text tracks only).

### TV gaps compared with Phone, Web or Desktop

- No downloads (stick storage limit) and no "Play on" remote sender.
- No picture-in-picture window on the Fire TV Stick (Fire OS terminates background playback).

### Cross-client differences remaining

- Track choice memory: Room per series on Android (survives restart), in-session same-series chain on Web (online) and Desktop (online and offline).
- Original-language audio (`original`): works when the server reports `IsOriginal` on Web. Kotlin SDK 1.7 does not expose that flag, so Desktop and Android fall back to the file's default track.
- Home layout: Android can save/load layout on the server and has presets/limits. Web and Desktop store row order and hidden rows locally per account only.
- The [initial inventory](feature-inventory.md) records the historical baseline. The [playback guide](player.md) explains the current default bindings and the account and device settings.

## Existing tests by area

These source links identify the tests that cover each area. A unit test alone cannot establish input delivery or decoding on a particular device.

| Area | `player-core` | Web | Desktop and `shared` | Android |
|---|---|---|---|---|
| Sign-in, accounts, PIN | – | [session.test.ts](../browser/src/session.test.ts), [accounts.spec.ts](../browser/tests/accounts.spec.ts), [app.spec.ts](../browser/tests/app.spec.ts) | [SessionManagerTest.kt](../shared/src/jvmTest/kotlin/app/chilifin/shared/SessionManagerTest.kt), [AccountsTest.kt](../shared/src/jvmTest/kotlin/app/chilifin/shared/AccountsTest.kt), [AccountSafetyTest.kt](../shared/src/jvmTest/kotlin/app/chilifin/shared/AccountSafetyTest.kt), [AccountCompletionTest.kt](../shared/src/jvmTest/kotlin/app/chilifin/shared/AccountCompletionTest.kt), [SignInFlowTest.kt](../desktop/src/test/kotlin/app/chilifin/desktop/ui/SignInFlowTest.kt), [AccountStringsTest.kt](../desktop/src/test/kotlin/app/chilifin/desktop/ui/AccountStringsTest.kt) | `ServerRepositoryTest`, `SwitchUserNavigationTest`, `TestDbMigrations` |
| Home, library, filters, playlists, people | [LibraryRulesTest.kt](../player-core/src/jvmTest/kotlin/app/chilifin/player/browse/LibraryRulesTest.kt) | [libraryFilter.test.ts](../browser/src/catalog/libraryFilter.test.ts), [startChoice.test.ts](../browser/src/catalog/startChoice.test.ts), [app.spec.ts](../browser/tests/app.spec.ts) | [BrowseServiceTest.kt](../shared/src/jvmTest/kotlin/app/chilifin/shared/BrowseServiceTest.kt), [LibraryFilterServiceTest.kt](../shared/src/jvmTest/kotlin/app/chilifin/shared/LibraryFilterServiceTest.kt), [DesktopBrowseSettingsTest.kt](../shared/src/jvmTest/kotlin/app/chilifin/shared/DesktopBrowseSettingsTest.kt), [PlaylistServiceTest.kt](../shared/src/jvmTest/kotlin/app/chilifin/shared/PlaylistServiceTest.kt), [PlayQueueTest.kt](../shared/src/jvmTest/kotlin/app/chilifin/shared/PlayQueueTest.kt), [PeopleServiceTest.kt](../shared/src/jvmTest/kotlin/app/chilifin/shared/PeopleServiceTest.kt), [ItemActionsTest.kt](../shared/src/jvmTest/kotlin/app/chilifin/shared/ItemActionsTest.kt), [LibraryFilterPageTest.kt](../desktop/src/test/kotlin/app/chilifin/desktop/ui/LibraryFilterPageTest.kt), [FavoritesPageTest.kt](../desktop/src/test/kotlin/app/chilifin/desktop/ui/FavoritesPageTest.kt), [PlaylistActionsTest.kt](../desktop/src/test/kotlin/app/chilifin/desktop/ui/PlaylistActionsTest.kt), [PeopleTest.kt](../desktop/src/test/kotlin/app/chilifin/desktop/ui/PeopleTest.kt), [WatchedActionsTest.kt](../desktop/src/test/kotlin/app/chilifin/desktop/ui/WatchedActionsTest.kt), [StartSelectionTest.kt](../desktop/src/test/kotlin/app/chilifin/desktop/ui/StartSelectionTest.kt), [WindowBackTest.kt](../desktop/src/test/kotlin/app/chilifin/desktop/ui/WindowBackTest.kt) | [ChiliLibraryRulesTest.kt](../app/src/test/java/com/github/damontecres/wholphin/data/filter/ChiliLibraryRulesTest.kt), `CollectionFolderViewModelTest`, `HandyBrowseTest`, `HandyDetailsTest`, `VerlaufGruppierenTest`, `PlaylistPlaybackTest` |
| Profile sync, theme | [PlayerScenariosTest.kt](../player-core/src/jvmTest/kotlin/app/chilifin/player/PlayerScenariosTest.kt) | [playbackSync.test.ts](../browser/src/playbackSync.test.ts), [theme.test.ts](../browser/src/theme.test.ts), [sync.test.ts](../browser/src/sync.test.ts) | [ProfileStateTest.kt](../shared/src/jvmTest/kotlin/app/chilifin/shared/ProfileStateTest.kt), [ProfileSyncTest.kt](../shared/src/jvmTest/kotlin/app/chilifin/shared/ProfileSyncTest.kt), [PlayerPrefsTest.kt](../shared/src/jvmTest/kotlin/app/chilifin/shared/PlayerPrefsTest.kt), [DesktopPlaybackSettingsTest.kt](../shared/src/jvmTest/kotlin/app/chilifin/shared/DesktopPlaybackSettingsTest.kt), [ThemeStateTest.kt](../shared/src/jvmTest/kotlin/app/chilifin/shared/ThemeStateTest.kt), [ThemeSyncTest.kt](../shared/src/jvmTest/kotlin/app/chilifin/shared/ThemeSyncTest.kt), [PlaybackPreferencesTest.kt](../desktop/src/test/kotlin/app/chilifin/desktop/ui/PlaybackPreferencesTest.kt) | [PlaybackProfileMappingTest.kt](../app/src/test/java/com/github/damontecres/wholphin/ui/chili/PlaybackProfileMappingTest.kt), [PlaybackProfileServiceTest.kt](../app/src/test/java/com/github/damontecres/wholphin/ui/chili/PlaybackProfileServiceTest.kt), `ChiliThemeTest` |
| Playback, input, tracks, quality, captions, segments | [CaptionStyleTest.kt](../player-core/src/jvmTest/kotlin/app/chilifin/player/CaptionStyleTest.kt), [QualityLimitsTest.kt](../player-core/src/jvmTest/kotlin/app/chilifin/player/QualityLimitsTest.kt) | [player.test.ts](../browser/src/player/player.test.ts), [carriedTracks.test.ts](../browser/src/player/carriedTracks.test.ts), [scenarios.test.ts](../browser/src/player/scenarios.test.ts), [trackPolicy.test.ts](../browser/src/player/trackPolicy.test.ts), [quality.test.ts](../browser/src/player/quality.test.ts), [mediaInfo.test.ts](../browser/src/player/mediaInfo.test.ts), [resume.test.ts](../browser/src/player/resume.test.ts), [NextUpTiming.test.ts](../browser/src/player/NextUpTiming.test.ts), [captionStyle.test.ts](../browser/src/captionStyle.test.ts), [escape.engine.ts](../browser/tests/escape.engine.ts) | [TrackPolicyTest.kt](../shared/src/jvmTest/kotlin/app/chilifin/shared/TrackPolicyTest.kt), [ResolutionLimitTest.kt](../shared/src/jvmTest/kotlin/app/chilifin/shared/ResolutionLimitTest.kt), [ResumePolicyTest.kt](../shared/src/jvmTest/kotlin/app/chilifin/shared/ResumePolicyTest.kt), [NextUpTimingTest.kt](../shared/src/jvmTest/kotlin/app/chilifin/shared/NextUpTimingTest.kt), [CaptionSettingsTest.kt](../shared/src/jvmTest/kotlin/app/chilifin/shared/CaptionSettingsTest.kt), [PlaybackExtrasTest.kt](../shared/src/jvmTest/kotlin/app/chilifin/shared/PlaybackExtrasTest.kt), [PlaybackVersionChoiceTest.kt](../shared/src/jvmTest/kotlin/app/chilifin/shared/PlaybackVersionChoiceTest.kt), [TranscodeFallbackServiceTest.kt](../shared/src/jvmTest/kotlin/app/chilifin/shared/TranscodeFallbackServiceTest.kt), [RemoteSubtitlesTest.kt](../shared/src/jvmTest/kotlin/app/chilifin/shared/RemoteSubtitlesTest.kt), [PlayerKeysTest.kt](../desktop/src/test/kotlin/app/chilifin/desktop/player/PlayerKeysTest.kt), [PlayerOptionsTest.kt](../desktop/src/test/kotlin/app/chilifin/desktop/player/PlayerOptionsTest.kt), [PlaybackRecoveryTest.kt](../desktop/src/test/kotlin/app/chilifin/desktop/player/PlaybackRecoveryTest.kt), [ResolutionLimitTest.kt](../desktop/src/test/kotlin/app/chilifin/desktop/player/ResolutionLimitTest.kt), [SegmentRulesTest.kt](../desktop/src/test/kotlin/app/chilifin/desktop/player/SegmentRulesTest.kt), [StartChoiceTest.kt](../desktop/src/test/kotlin/app/chilifin/desktop/player/StartChoiceTest.kt), [SubtitleSearchTest.kt](../desktop/src/test/kotlin/app/chilifin/desktop/player/SubtitleSearchTest.kt), [ViewerPlayPauseTest.kt](../desktop/src/test/kotlin/app/chilifin/desktop/player/ViewerPlayPauseTest.kt), [MpvCaptionStyleTest.kt](../desktop/src/test/kotlin/app/chilifin/desktop/mpv/MpvCaptionStyleTest.kt), [MpvPlayerOptionsTest.kt](../desktop/src/test/kotlin/app/chilifin/desktop/mpv/MpvPlayerOptionsTest.kt) | [AndroidPlayerInputTest.kt](../app/src/test/java/com/github/damontecres/wholphin/ui/playback/AndroidPlayerInputTest.kt), [TrackPolicyAdapterTest.kt](../app/src/test/java/com/github/damontecres/wholphin/services/TrackPolicyAdapterTest.kt), [ChiliResolutionTest.kt](../app/src/test/java/com/github/damontecres/wholphin/preferences/ChiliResolutionTest.kt), `PlaybackViewModelTests`, `ResumeSkipBackTest`, `PhoneNextUpTest`, `HandyPlayerLayoutTest` |
| Offline | – | [downloads.test.ts](../browser/src/downloads.test.ts), [seasonDownloads.test.ts](../browser/src/seasonDownloads.test.ts), [offlineText.test.ts](../browser/src/offlineText.test.ts), [playback.engine.ts](../browser/tests/playback.engine.ts) | [OfflineDownloadsTest.kt](../shared/src/jvmTest/kotlin/app/chilifin/shared/offline/OfflineDownloadsTest.kt), [OfflineDownloadsLifecycleTest.kt](../shared/src/jvmTest/kotlin/app/chilifin/shared/offline/OfflineDownloadsLifecycleTest.kt), [OfflineProgressTest.kt](../shared/src/jvmTest/kotlin/app/chilifin/shared/offline/OfflineProgressTest.kt), [OfflineRulesTest.kt](../shared/src/jvmTest/kotlin/app/chilifin/shared/offline/OfflineRulesTest.kt), [OfflineStoreTest.kt](../shared/src/jvmTest/kotlin/app/chilifin/shared/offline/OfflineStoreTest.kt), [OfflineFormatTest.kt](../desktop/src/test/kotlin/app/chilifin/desktop/offline/OfflineFormatTest.kt) | `HandyDownloadLogikTest`, `HandyOfflineSpurWahlTest`, `HandyOfflineGruppenTest`, `HandyNavigationTest`, `OfflinePlaybackTimeTest` |
| Remote control | – | [app.spec.ts](../browser/tests/app.spec.ts) | [RemoteDecisionTest.kt](../shared/src/jvmTest/kotlin/app/chilifin/shared/remote/RemoteDecisionTest.kt), [RemoteReceiverTest.kt](../shared/src/jvmTest/kotlin/app/chilifin/shared/remote/RemoteReceiverTest.kt), [RemoteSenderTest.kt](../shared/src/jvmTest/kotlin/app/chilifin/shared/remote/RemoteSenderTest.kt), [DesktopRemoteTest.kt](../desktop/src/test/kotlin/app/chilifin/desktop/remote/DesktopRemoteTest.kt), [RemoteApplierTest.kt](../desktop/src/test/kotlin/app/chilifin/desktop/remote/RemoteApplierTest.kt), [RemoteStringsTest.kt](../desktop/src/test/kotlin/app/chilifin/desktop/remote/RemoteStringsTest.kt) | `FernsteuerungEmpfaengerTest`, `FernsteuerungsVerbindungTest`, `HandyFernsteuerung*Test` |
| Seerr | – | [app.spec.ts](../browser/tests/app.spec.ts) | [DiscoverServiceTest.kt](../shared/src/jvmTest/kotlin/app/chilifin/shared/discover/DiscoverServiceTest.kt), [SeerrModelTest.kt](../shared/src/jvmTest/kotlin/app/chilifin/shared/discover/SeerrModelTest.kt), [JdkSeerrTransportTest.kt](../shared/src/jvmTest/kotlin/app/chilifin/shared/discover/JdkSeerrTransportTest.kt), [DesktopDiscoverTest.kt](../desktop/src/test/kotlin/app/chilifin/desktop/discover/DesktopDiscoverTest.kt), [DiscoverStringsTest.kt](../desktop/src/test/kotlin/app/chilifin/desktop/discover/DiscoverStringsTest.kt) | `TestSeerr*`, `SeerrAccount*Test`, `HandySeerr*Test` |
| Updates, docs, rules | – | [app.spec.ts](../browser/tests/app.spec.ts) | [AppVersionTest.kt](../desktop/src/test/kotlin/app/chilifin/desktop/AppVersionTest.kt), [DocsMarkdownTest.kt](../desktop/src/test/kotlin/app/chilifin/desktop/DocsMarkdownTest.kt), [CancellationRuleTest.kt](../desktop/src/test/kotlin/app/chilifin/desktop/CancellationRuleTest.kt), [test_desktop_update.py](../tools/tests/test_desktop_update.py) | `ChiliUpdateIntegrityTest`, `ChiliVersionTest`, [test_fdroid.py](../tools/tests/test_fdroid.py) |

Android test files live under [app/src/test/](../app/src/test/java/com/github/damontecres/wholphin/) and [app/src/androidTest/](../app/src/androidTest/).

## Runtime checks

The checks below used two test accounts, a separate Jellyfin 12.4.0 server
and generated video clips. The clips have chapters, two labeled audio tracks
and external captions. The test movie has two cuts with different file sizes,
resolutions and track lists. Audio selection was checked by track and stream
information. The clips have no dialogue to judge by ear.

| Check | Observation |
|---|---|
| Account round trip | Changed the forward step on Linux, back on the phone and a shortcut on TV. The other interfaces picked up the changes. A further shortcut change while disconnected reached the PC after reconnection. The second account kept its own controls and color. |
| Pointer and keyboard | Chromium and Linux distinguished a pause click from fullscreen. A seek during pause kept the chosen position. Chromium also ran the touch scenarios. Firefox and WebKit exercised Escape with a menu in fullscreen, progress and an offline restart. |
| Android phone emulator | Switching between portrait and landscape kept the pause and position. System Back returned to portrait. Changing the interface language kept the current account. A fresh copy of the long cut started with English audio and the German text track while Jellyfin was unavailable. Continue watching reopened it with a manual German track and subtitles off. Selecting the short cut streamed that file. The server reported the same version as the player. A paused switch to 360p kept the session paused. |
| Android TV emulator | Checked letter shortcuts, chapters, seeking away from the end card, cancelling the countdown and moving between episodes. A 720p source became a 640 × 360 stream at the 360p limit. The switch held the pause at 1 min 1 s. The next resume rewound five seconds. |
| Saved versions | Compared the SHA-256 digest of each original with its source for both cuts on the phone, Linux and Chromium. Chromium reopened the original offline and switched between the two captions and Off. |
| Linux desktop | Tested at 800 × 600, including the series and playlist queues. Opened the app without a reachable server, selected a saved episode, sought and saved progress, then checked the server position after reconnection. Played a converted copy with a permanent subtitle. Tested PIN unlock, Quick Connect and account switching against the test server. Selecting the shorter version kept the stored long cut labeled separately. |
| Desktop Discover | On a simulated Seerr server, cancelling at confirmation sent no request. Confirming sent exactly one. |
| Remote control | Started and paused a desktop video from the browser. From the desktop, started, paused, sought and stopped a phone video. Stopping returned to the previous phone screen. |

### Hardware checks for 1.1.0

We used isolated installations, synthetic media and automated input on both
devices. The Galaxy S23 Ultra played a new original download with English audio
and German text while disconnected from the test server. Double taps skipped
30 seconds forward and 10 back. Playback continued through a short screen-off
interval. On reconnection the position reached Jellyfin.

The Fire TV Stick resumed the same title at 64.4 seconds in Direct Play.
Pause, resume and stop reached the server. Initially even an independent
Android AudioTrack stayed at zero played frames. Restarting the idle stick
restored both the system audio clock and video playback with audio.

For 20 key presses on the same row, SurfaceFlinger reported a median and
90th percentile of 16.7 ms with the Image only backdrop, with 2% over 25 ms.
Dynamic colors took 33.4 ms and 50.1 ms respectively before the change below.

### Browser and desktop checks (2026-12-15)

Chromium desktop and touch tests use simulated responses. They covered
opening a downloaded film offline at the saved position after adding its
address back with the new PIN, moving a repeated playlist entry and
recovering a hidden series after later playback. The worker tests use a
local HTTP fixture in Chromium, Firefox and WebKit.

On Linux, an isolated profile with a Jellyfin test account displayed the
resume removal and season confirmation dialogs and the selected episode's
media information. Both dialogs were cancelled. Tests with simulated
responses cover the writes.

An isolated Jellyfin 12.4.0 instance with synthetic media confirmed series
and season changes, the latest episode lookup after playback and the
display preference round trip. A playlist editor could move a unique
entry to the expected position. The server included even a title from
outside the editor's library view. Ordering when the server omits entries
remains unverified. Two copies of a film shared a playlist entry ID.
Deleting by that ID removed both copies, so desktop and web withhold
remove and move controls for those rows.

### Dynamic colors on Fire TV (2026-12-15)

On the bedroom Fire TV Stick (AFTKRT), compare minified release builds with
the same test account, default dynamic colors and first tile of the latest
movies row. Each SurfaceFlinger run measured 20 right key presses.
Only the color layer changed. A visual check kept artwork and text sharp.

| Build | Active frame intervals | Median | 90th percentile | Over 25 ms | Over 50 ms |
|---|---:|---:|---:|---:|---:|
| #68 (`47b0d84c`) | 847 | 33.3 ms | 50.0 ms | 100% | 21 |
| Cached colors | 1,870 | 16.7 ms | 16.7 ms | 3% | 27 |
| Cached colors, repeat | 1,897 | 16.7 ms | 16.7 ms | 2% | 14 |

Typical scrolling now matches the previous Image only result. Occasional
long frames remain. The test covered home row navigation.

### What still needs a device or external service

- Hands-on gestures and remote control, Bluetooth keyboards, hardware media
  buttons, audio quality, HDR, display mode switching and prolonged screen lock.
- The Windows package was built on Linux. Native Windows playback, macOS,
  mobile Safari and picture-in-picture on other TVs were outside these runs.
- The Seerr and external subtitle-provider flows were exercised with test doubles.
  No real media request or provider download was submitted. Simultaneous,
  interleaved writes and delayed replies were reproduced with controlled transports.
