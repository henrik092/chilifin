# Wholphin review

| Checked on | Reviewed main commit | Latest stable release seen |
|---|---|---|
| 2026-12-18 | `58c660acbde0a4cfa39d09bab7632ad586c96a93` | `v1.1.2` |

This row records what we have **reviewed**. The app's integrated release is
`wholphinBase` in [app/build.gradle.kts](../app/build.gradle.kts). Those can differ.

## Weekly and before a ChiliFin release

1. During dedicated weekly maintenance in active development and before preparing a release, run
   `python3 tools/check-wholphin.py`. It reads public GitHub data for
   [main](https://github.com/damontecres/Wholphin/commits/main/) and the
   [latest stable release](https://github.com/damontecres/Wholphin/releases/latest)
   separately. It writes nothing. There is no background job. Use `--since-base` for the
   full list since the integrated release, including changes already reviewed. The label
   `[backport recorded]` refers to a `Wholphin-Commit: <full SHA>` trailer in the local
   branch history. It cannot detect reverts or older changes without this trailer.
2. The report flags review areas using changed paths, including renames. With the integrated
   tag in local Git it also lists paths modified in both projects. These include previous
   backports. An overlap is a reason to compare the files. Git can often merge them cleanly.
   Read the linked diffs and prioritize security, crashes, playback, accounts, TV performance
   and Jellyfin compatibility. A fix can ship on a release branch under a different ID.
3. For an independent fix, keep this trailer and the original author in Git and reproduce the
   issue with a regression test where possible. Retain the current base version. For a new
   release, follow the [full merge procedure](wholphin-base.md#merging-wholphin-updates).
   Recheck each local adjustment below during that merge, including files Git merged cleanly.
4. Record decisions here and replace the single row above only after a complete review. Keep
   the previous row on network errors, missing commits or changed history. If a release tag
   is ahead of main on a separate branch, inspect the two histories separately before using
   `--since-base` again. Review new releases even when main has not moved. Publishing needs
   separate approval.

## December 18, 2026

Keep Wholphin v1.1.2 for ChiliFin 1.2.0. It is still the latest stable release.
Leave both new changes for the next upstream merge.

- [7f2fe795](https://github.com/damontecres/Wholphin/commit/7f2fe79545b3af16d92ce39fd6b2340ff870ca70)
  adds a YouTube trailer app preference, Android package visibility queries and
  handling for missing apps. The change spans settings, intents and the TV detail
  pages. Check the fallback with no handler and after uninstalling a chosen app
  when integrating it. The current external link can still fail if no app handles it.
- [58c660ac](https://github.com/damontecres/Wholphin/commit/58c660acbde0a4cfa39d09bab7632ad586c96a93)
  aligns TV controls and labels the playback method. It changes the overlay and
  seek bar layout without changing decoder selection. Recheck ChiliFin's controls,
  focus and seek endpoints together when merging the layout changes.

## December 15, 2026

The latest stable release remains v1.1.2 and main is still at `9a63c016`.
The [new merge rehearsal](wholphin-base.md#rehearsal-on-2026-12-15) covers
ChiliFin through #68. Only the season zero rule and four public settings fields
come from [3a51d229](https://github.com/damontecres/Wholphin/commit/3a51d229f64d2ce1240514c367ae70f451558db6).
The `Wholphin-Partial` commit trailer marks a partial backport. The grid, blocklist and settings refresh
still need review. Keep the shared TV and phone season checks in
`SeerrSeasons.kt` and `SeerrRequests.kt` when merging the upstream TV view model.

## December 14, 2026

The checks before ChiliFin 1.1.0 and 1.1.1 found no new commits on Wholphin main since
the last review. The latest stable release is still v1.1.2. No further merge
or backport was needed.

### Check at the next merge

ChiliFin now shares Seerr rules and TV controls across the Wholphin v1.1.2
movie and series pages. Compare upstream changes in `DiscoverMovieDetails.kt`,
`DiscoverSeriesDetails.kt`, `DiscoverMovieViewModel.kt`,
`DiscoverSeriesViewModel.kt`, `RequestMovie.kt` and `RequestSeasons.kt` with
the shared code in `ui/detail/discover`. Check the `serverId` and `profileId`
field names in `seerr-api.yml` against the request body and response tests.

Upstream main at `9a63c016` has already changed the series view model and
stream choice tests. Carry any new cases into the shorter fixtures in
`StreamChoiceServiceTest.kt`, `TestTrackSelection.kt` and `TestSeriesTrackChoice.kt`.
Compare the track IDs, order and expected selections for both players.

## December 13, 2026

The pre-release checks for ChiliFin 1.0.4 and 1.0.5 found no new commits on Wholphin main
since the December 12 review. The latest stable release remains v1.1.2. Keep the
integrated base and the reviewed backports unchanged.

## December 12, 2026

[27 commits since 1.1.2](https://github.com/damontecres/Wholphin/compare/v1.1.2...3a51d229f64d2ce1240514c367ae70f451558db6).
Five changes also shipped on the release branch. The merge itself contributes another entry.

The [three additional commits](https://github.com/damontecres/Wholphin/compare/3a51d229...9a63c016)
reviewed for 1.0.3 leave the release base at 1.1.2. The URL intent tests failed for both
play and search before the backport. The updated intent suite passed.

### Included early in ChiliFin

| Wholphin change | Decision and checks to keep |
|---|---|
| [460fd6a6](https://github.com/damontecres/Wholphin/commit/460fd6a6490f2e37274e80710ef9b0be039e587b) | Prefer hardware decoder dimensions on Android 10 and later. Fall back to software when hardware cannot report a size. Check the AFTKRT HEVC limits in `DecoderResolutionTest`. |
| [d963549d](https://github.com/damontecres/Wholphin/commit/d963549dd4aa21534f77f84702aabdbdd0769852) | Cancel row requests with a discarded home load. Keep the pager alive after a successful load. See `TestHomeRowJobs`. |
| [101b853c](https://github.com/damontecres/Wholphin/commit/101b853c4aede5676f4284a81fe8a3b899670df9) | Honor playlist order, filters and sorting on Play All. Keep `overwriteIncludeTypes = false` in the audio pager. The original filter clears the audio restriction. For equal sort values, order by title as in the playlist view. See `PlaylistPlaybackTest`. |
| [9a63c016](https://github.com/damontecres/Wholphin/commit/9a63c0169465e4e842245f0cacb385a0add0a1ab) | Handle Android VIEW links for `chilifin://play` and `chilifin://search`. Keep explicit actions and unrelated URLs unchanged. See `IntentServiceTest`. |

### Already included in 1.1.2

The patches for remembered subtitles (`889fae3f`), AV1 support (`74885024`), favorite seasons
(`8dcf189a`), the language dialog (`79f83e0e`) and AFTKRT Dolby Vision (`fea40c5b`) were
already in the integrated release. `0e32298c` merged that release back into Wholphin main.

### Revisit with the full merge

| Area | Commits | Why |
|---|---|---|
| Jellyfin 12, Android and build tools | `41657241`, `00499077`, `7827bb46`, `04806df8`, `dfa46c63` | Test SDK, minimum Android version and build tools together in the [isolated rehearsal](wholphin-base.md#rehearsal-on-2026-12-12). |
| CI | `87d8cc24` | ChiliFin maintains its own workflows. |
| TV presentation and navigation | `6d70e9d5`, `a32239d8`, `550f9e1a`, `99ea950d`, `bf3610b2`, `f9c36441` | Check cards, collections, slideshows, descending letter search and time displays on the TV. Preserve the latest filter selection. |
| Home and card settings | `0a48a6d6`, `77071409` | Exercise stored settings and the card migration on upgrade. |
| Playback options | `bdd0ea6d`, `0ba9bfd6` | Experimental Dolby Vision and manual decoder override options need real media and device tests. |
| Launcher images | `fddbe79a` | Review the new image provider and access control before exposing images to a launcher. |
| Seerr | `3a51d229` | Changes API models, permissions, server settings and the preview grid. Preserve account isolation on both Android interfaces. |
| Home and playback | `f8eae965` | Check invalid home row options, pending indicators, remote playback URLs and translations with the TV navigation changes. |
| Playlists | `d2e41228` | Verify concurrent permission lookups and shared add-to-playlist dialogs with the intended user and retain ChiliFin's playback ordering. |

### Verification

The GitHub comparison and local Git history agreed on all 27 commits and 30 overlapping
paths. The [full merge rehearsal](wholphin-base.md#rehearsal-on-2026-12-12) found seven
conflicts. The three early fixes and local playlist changes passed the current Android
suite (775 tests). The original queries reproduced the ordering issue.

On the bedroom Fire TV Stick (AFTKRT, Android 11), a temporary headless check ran
`getMaxResolution` from the Android build against the device's actual codec list. The
results agreed with an independent pass over hardware-accelerated decoders. Before the
fix, taking the maximum over all decoders yielded 4096 × 4096 for HEVC and 4080 × 4080
for H.264. Both now return 3840 × 2176. AV1 remained at 3840 × 2176. VC-1 remained
unsupported. These are advertised dimensions. The check did not play a video or change
the installed app.

On an isolated Jellyfin 12.4.0 server, the compiled Android code built queues for two
four-item playlists, one audio and one video. The order matched in all six cases on both
SDK 1.7.1 and the 1.9.4 trial. Checks covered a manually arranged playlist, equal play
counts and a descending title sort restricted to unplayed favorites. A separate query
check confirmed the same order across two pages.
