# Miyomi Round 2 implementation

Historical Round 2 checkpoint. [Round 3](MIYOMI_ROUND_3.md) supersedes the build deferral and separate-season behavior described below.

APK assembly remains deferred until all three rounds are ready, as requested. These edits build on the uncommitted Round 1 work. Seasons retain their existing separate details pages.

Paths below are relative to `D:\Kevin\mihon`. Unless stated otherwise, Kotlin files are in `app/src/main/java/mihon/feature/video/`, tests in `app/src/test/java/mihon/feature/video/`, and strings in `app/src/main/res/values/`.

## 11.3b: opening entries and returning to the library

- `VideoDetailsScreen.kt` now checks stored episodes before deciding whether initial refresh is needed. The previous check used an asynchronously collected flow's initial empty list, which could cause an unnecessary network refresh for an initialized title.
- `VideoLibraryViewModel.kt` retains library entries, category data, and each category's list/grid state through navigation and rotation. `VideoLibraryScreen.kt` collects those retained values instead of restarting with empty lists on return.
- An uninitialized title or a title without cached episodes can still perform its initial fetch. Explicit details refresh continues to call `VideoLibrary.refresh` for that title only.

## 11.3c–d: scoped updates and category pull-to-refresh

- `VideoLibraryUpdateScope.kt` distinguishes an entire-library request from a named category request. Default is an ordinary explicit category name.
- `VideoLibraryScreen.kt` sends the open category for the category menu action and per-page pull-to-refresh. It reuses Comics' `PullRefresh` component and one-second refresh feedback. The library menu's whole-library action and both Videos updates refresh controls send the entire-library scope.
- `UnifiedUpdatesTab.kt` and the library now enqueue `VideoLibraryUpdateWorker` instead of doing network updates in a composition-owned coroutine. Navigation no longer cancels an update.
- `VideoLibrary.kt` builds one filtered update queue. Its mutex rejects overlapping updates, propagates cancellation, and releases the updater state in `finally`.
- `VideoLibraryUpdateWorker.kt` preserves the existing periodic work name, recognizes previously scheduled requests without the new tags, and rejects malformed manual category input. The periodic worker dispatches a one-time update job, so Cancel stops the current run without cancelling future scheduled updates. Unique work plus a start mutex prevents duplicate update queues. Repeated requests use Comics' existing “update already running” message.
- `VideoLibraryUpdateNotifier.kt` reuses the existing notification channels, notification builder, foreground-worker helper, cancel PendingIntent, and update/error navigation. Videos use separate notification IDs: progress `-801`, errors `-802`, and new episodes `-803`. Progress is ongoing and includes count, current title, and Cancel. Completion removes progress and reports new episodes/errors; a no-change update does not generate a success notification.
- `video_round_two_strings.xml` supplies Videos-specific labels and pluralized notification text. `video_parity_strings.xml` removes the two labels superseded by the new sort labels; the unused Round 1 catalog-error string was also removed.

Source-level causes found for category widening:

1. The old category callback passed `getOrNull(pager.currentPage)` into a nullable parameter. An unresolved page therefore became `null`, the whole-library sentinel. The new callback does not enqueue anything unless it resolves a category, and the worker serializes the scope explicitly.
2. After filtering parent titles, the updater independently refreshed every favorited season returned by a parent, without checking the requested category. That could update entries in another category and update saved seasons twice. Saved seasons now use their own already-scoped library queue entries. This changes update scoping, not season navigation or presentation.

No unconditional whole-library update for a valid, non-null category was found in the previous implementation. The reported device symptom was not reproduced here; the two widening paths above were confirmed by source inspection.

## 12.1: details multi-select

- `VideoDetailsScreen.kt` supplies “Mark previous as watched” whenever exactly one episode is selected, including the first episode. The old extra `index > 0` condition hid the tool for Episode 1 in the supplied screenshot.
- `VideoEpisodeActions.kt` continues using Comics' unchanged `MangaBottomActionMenu`, including its DonePrevious icon and tool ordering. Every action invokes the screen's selection-clear callback immediately after dispatching the action; downloads and delete dialogs retain their captured episode lists.
- `VideoModels.kt` supplies `previousVideoEpisodes`, based on watching chronology rather than display direction, sort mode, or filters. The selected episode and later episodes are excluded.
- Videos updates uses the same selection-clear callback. Back and X behavior is unchanged.

Selection previously stayed open because Videos' action callbacks updated storage or opened download dialogs but never cleared the screen-owned selected IDs. Comics' view model explicitly clears selection in its action handlers.

## 12.2: latest-first display and independent watching order

- `VideoEpisodeSettings.kt` reuses Comics' `Manga` bit flags, `getChapterSort`, `SortItem`, `RadioItem`, and tabbed settings presentation. Sort choices are source, episode number, upload date, and alphabetic; tapping the active choice reverses direction, and changing modes starts ascending, as in Comics. The default source mode is descending/latest-first.
- `VideoModels.kt` adds source positions and shared chronology helpers. Ascending source batches are normalized to a latest-first source baseline. Playback chronology remains separate from display sorting.
- `VideoStore.kt` persists flags separately from title metadata so a concurrent metadata refresh cannot overwrite a newer sort/filter choice. Backup export/restore carries flags and source positions through the existing serializable title/episode models. `VideoParity.kt` exposes the same flags through the Comics model adapter.
- `videoEpisodesToDownload` sorts its input into watching order before selecting Next, Unwatched, or Bookmarked episodes. `resumeVideoEpisode` selects the earliest unwatched episode, including one in progress, rather than prioritizing a later in-progress episode over earlier unwatched episodes.
- `VideosHomeScreen.kt` uses that same resume helper and shows Resume after any prior watching activity. Library continue buttons use the helper too.
- Player autoplay already uses `adjacentVideoEpisode` and watching chronology; it does not consume display order. Continue Watching's history ordering, updates' discovery-date ordering, details' Resume label, and library latest-episode sorting were reviewed and remain independent of the display sort.

### Storage migration

`video_media.db` **4 → 5**:

1. Add `titles.episode_flags INTEGER NOT NULL DEFAULT 0`.
2. Add `episodes.source_order INTEGER NOT NULL DEFAULT -1`.
3. Import existing per-title filter/display/sort preferences from `video_episode_display` into flags. As explicitly requested in this conversation, old source/ascending choices switch to the latest-first default. Other saved sort modes and directions are preserved.
4. Seed stable source positions from existing episode chronology, without changing episode IDs, URLs, progress, duration, watched state, watching time, history, bookmarks, categories, or tracking records. Existing download files and download queue storage are not modified by this migration.

The old optional fetch-date sort has no counterpart in Comics' four current sort choices. To preserve an explicit existing choice, it remains visible only while a migrated title uses it; it is not silently reinterpreted as alphabetic sorting.

## Verification

Final verification passed on 2026-11-13. No release or debug APK has been assembled for these rounds.

Executed:

```powershell
. .\.gradle\setup\env.ps1
.\gradlew.bat :app:spotlessApply :app:spotlessCheck :app:testDebugUnitTest :app:lintRelease -Preplace-debug=true --console=plain
```

- Gradle: `BUILD SUCCESSFUL` (5m 12s). This compiled debug/release code as dependencies of tests and lint; it did not assemble an APK.
- App unit tests: **163 tests across 30 suites**, zero failures, errors, or skips. Existing tests and the added cache, scope, cancellation, sort/migration, and watching-order regressions passed.
- Formatting checks and `git diff --check`: passed.
- `graphify update .`: completed with AST-only extraction. The graph skips 357 unsupported files (22% of the scanned corpus); an earlier update also reported a partial parse of `VideosHomeScreen.kt`, which passed the Kotlin compiler. No semantic/API rebuild was run.
- Release lint: **zero Error/Fatal issues**; 225 warnings and 1 hint remain. The new pluralization and unused-resource warnings were corrected.
- Full check log: `.gradle/round2-verification.log`. Lint report: `app/build/reports/lint-results-release.html`. Unit test report: `app/build/reports/tests/testDebugUnitTest/index.html`.

The first final-check attempt hit an internal Kotlin/FIR lint-analysis error while this worker was being revised. The rerun against the unchanged final source completed successfully; no lint checks were disabled.

The SQLite column-migration fixture passed using the actual DDL extracted from `VideoStore.kt`: three titles, six episodes, three tracking records, and three categories retained all original column values and valid foreign keys. This fixture does not execute Android's `SQLiteOpenHelper.onUpgrade` or validate an install over an existing app.

Device acceptance remains pending: light/dark and narrow-screen visuals; real category paging/pull gestures; system notification appearance and Cancel; exact scroll restoration; existing-install migration; and the requested Comics regression walkthrough. The earlier ADB check found no attached device.

Round 2 makes no new behavior changes to Comics. The shared-component extractions and Comics library back-to-top integration from Round 1 remain in the working tree.
