# Miyomi Task 10: Videos parity round 2

Target: **0.21.3-miyomi.11 / 50**, update package **app.mihon.dev**. Date: 2026-11-10 (Asia/Manila).

The supplied R1–R8 screenshots and Task 10 take precedence over the earlier Task 9 hero and extension-loading specifications. The checkout already contained the earlier uncommitted work; it has been retained. No commit or push is part of this task.

## Changes and source map

Paths below are relative to `app/src/main/java/` unless stated otherwise.

| Item | Result | Main files |
| --- | --- | --- |
| 10.1 Video updates | Reuses Comics' `UpdatesUiItem`, last-updated header, relative date formatting, download indicator, selection app bar, and bottom action menu. Covers open details; rows play episodes. Bookmark, watched/unwatched, download, and delete-download actions work through the shared video action controller. The header/tab arrangement from 9.6 remains. | `mihon/feature/video/UnifiedUpdatesTab.kt`, `VideoEpisodeActions.kt`, `VideoUpdatesFilters.kt`; `eu/kanade/presentation/updates/UpdatesUiItem.kt`; `VideoLibrary.kt`, `VideoStore.kt` |
| 10.2 Video details | Uses Comics' header and action-row layout, expandable description and genre chips, chapter-row renderer, selection toolbar, download indicators, and bottom action menu. Adds a theme-based blurred cover background; floating Start/Resume; episode download menu; filter/sort/display sheet; refresh/categories/migrate/share/notes overflow actions; pull refresh; bookmarks and swipe actions. Preserves the default episode chronology. | `mihon/feature/video/VideoDetailsScreen.kt`, `VideoEpisodeSettings.kt`, `VideoEpisodeActions.kt`, `VideoParity.kt`, `VideoStore.kt`, `VideoModels.kt`, `VideoSourceScreen.kt`; shared components under `eu/kanade/presentation/manga/` |
| 10.3 Navigation state | Home and library have separate saveable-state providers. The library pager starts from the saved category name and persists changes; its existing saveable list/grid/pager mechanisms retain positions. Home retains per-source scroll state. | `mihon/feature/video/VideoScreens.kt`, `VideoLibraryScreen.kt`, `VideosHomeScreen.kt` |
| 10.4 Video library | Membership uses Comics' duplicate sheet, with Video artwork/count/source adapters and migration from the existing entry. The source filter is removed, including stale saved source restrictions. Adds Update library, Update category and Open random entry overflow actions. Reselecting Videos while its library is visible opens the settings sheet. | `mihon/feature/video/VideoPresentation.kt`, `VideoStore.kt`, `VideoLibraryScreen.kt`, `VideoLibrarySettings.kt`, `VideoScreens.kt`; `eu/kanade/presentation/manga/DuplicateMangaDialog.kt` |
| 10.5 Home hero | Adds an inset 12dp frame, 20dp card/14dp cover corners, extra horizontal margins, bottom-35% gradient, theme-colored text shadow, 12dp button corners, and the outlined library icon. Fixes timer self-cancellation. | `mihon/feature/video/VideosHomeScreen.kt`, `VideoHeroAutoAdvance.kt` |
| 10.6 Download queue | Extracts and shares Comics' queue-row layout and menu. Videos have source groups/counts, row/group drag handles, ellipsized title and episode lines, percentage, progress bar, and overflow actions. Queue order is persisted and applied to Media3 scheduling. Global pause/resume and sorting/cancel actions cover both queues. Comic pause also cancels pending/running WorkManager work. | `mihon/feature/video/VideoDownloadQueue.kt`, `VideoDownloads.kt`; `eu/kanade/presentation/download/DownloadQueueList.kt`; `eu/kanade/tachiyomi/ui/download/DownloadQueueScreen.kt`; `eu/kanade/tachiyomi/data/download/{DownloadManager,DownloadWorker}.kt` |
| 10.7 Browse | Video catalogs fetch at the same startup and Browse-entry points as Comics, using the existing video protocol decoder and manager cache. Sources and Extensions now use Comics' screen renderers, including loading/empty states, row dimensions, typography, headers, actions, and installation progress. Migrate already uses Comics' shared renderer. | `mihon/feature/video/VideoBrowseScreens.kt`, `VideoExtensionManager.kt`, `VideoMigrationScreens.kt`; `eu/kanade/tachiyomi/ui/main/MainActivity.kt`; `eu/kanade/presentation/browse/{SourcesScreen,ExtensionsScreen}.kt`; `eu/kanade/domain/extension/interactor/ExtensionSearchQueryPredicate.kt`; `eu/kanade/tachiyomi/ui/browse/extension/ExtensionsViewModel.kt` |
| 10.8 Sweep | Also adds persistent tri-state update filters and category filters; library selection downloads; source long-press Pin/Disable options; last-used-source section; shared extension update/not-loaded/installed/language grouping, cancel, update-all, and uninstall confirmation; localized Video filter/sort/action labels. | `mihon/feature/video/VideoUpdatesFilters.kt`, `UnifiedUpdatesTab.kt`, `VideoLibraryScreen.kt`, `VideoLibrarySettings.kt`, `VideoBrowseScreens.kt`, `VideoExtensionManager.kt`; `eu/kanade/tachiyomi/ui/browse/extension/ExtensionsTab.kt`; `app/src/main/res/values/video_parity_strings.xml` |

The shared Comic renderers keep their existing default parameters and callbacks. Video adapters supply artwork, terminology, source identity, and actions. The queue row extraction preserves the Comic row's spacing, colors, typography, progress animation, drag handle, and menu. The intentional shared behavior change is cancellation of Comic download work on Pause, preventing pending work from starting it again. Update selection/back handling is gated to the active sub-tab, and the bottom navigation reflects that tab's selection state.

Shared detail adapters are in `eu/kanade/presentation/manga/components/{MangaInfoHeader,MangaChapterListItem,MangaBottomActionMenu}.kt`. Video download quality/batch integration also changes `mihon/feature/video/VideoDownloadDialog.kt` and `VideoDownloads.kt`; backup bookmark merging changes `VideoBackup.kt`. The version bump is in `app/build.gradle.kts`.

### Details and description decisions

- The previous `Anime` line came from the Video classification/category model, not the source's ongoing/completed status. It is displayed as a classification tag, alongside source genres. This also handles legacy titles with an unset `kind` but a saved Anime/Movie/Series/18+ category. Custom category names are not invented as source genres. Library category assignments remain separate and unchanged.
- Videos have no Comic smart-update forecast/interval model, so that action is omitted. Library, Tracking, and WebView occupy equal columns. Direct URLs without a web source omit WebView.
- Start/Resume uses Comics' floating-button component and scroll expansion rule. It selects the existing in-progress/next-unwatched episode. Comics does not put a chapter number in that label, so Videos does not either.
- Episode search is retained because it searches the episode list. Refresh moves into the overflow menu.
- Description parsing splits spaced pipes and newlines. Label/value metadata appears below prose only when expanded, with bold labels; malformed fields become plain lines. The shared Comic fade/chevron and animation remain. Ratings available in source text are retained, with a source star-rating paragraph removed from the prose to avoid duplicating the info line; an aggregate source bookmark count is not fabricated.
- Notes use Comics' existing Markdown notes editor. Final saves run in application scope so leaving the editor cannot cancel its disposal-time flush.
- Bulk downloads ask for stream/quality for the first episode. Subsequent requests resolve each episode's first source stream and use the selected height constraint; failures are reported per episode. They do not assume episode URLs are directly downloadable media.

### Auto-advance root cause

The old `LaunchedEffect` included `pager.isScrollInProgress` as a key and called `animateScrollToPage` inside that effect. The animation changed the key, cancelling its own coroutine before the new page settled. The timer now runs a cancellable six-second loop keyed by visibility, touch state, loading state, and stable title identities. Its own animation/settled-page transitions do not restart the effect. Metadata-cache updates do not form part of those keys. Lifecycle, navigation/tab, viewport visibility, and touch changes still pause it; the next interval starts when eligibility returns. Manual pager animation is allowed to finish before a subsequent timed advance.

### Comic extension loading traced

`MainActivity` calls `ExtensionManager.checkForUpdates()` at startup. `ExtensionsViewModel` calls `findAvailableExtensions()` when the Browse view model is created, without waiting for its Extensions sub-tab to become visible. The manager retains the available list in a flow. Repository requests use the shared network client's HTTP cache; there is no separate persistent available-list table. Pull refresh explicitly refetches. The shared screen renders initial loading, empty/search-empty, and populated groups; failed fetches retain an existing catalog and report the error.

Videos now fetches at those same startup/Browse points and presents the same shared screen. Its index decoder remains separate because video Protobuf fields, extension ABI, signing trust, and source interfaces differ. Repositories, installed extensions, and publisher trust remain independent of Comics.

The manager loads installed sources before starting a repository refresh so a slow or failed index request does not prevent their discovery. Extension search is extracted from Comics and shared, preserving comma-separated OR searches and matching extension names, source names, source URLs, and source IDs. The Comic wrapper continues to call the same predicate with its original HTTP-source URL lookup.

## Storage and compatibility

- **`video_media.db` schema 3 → 4:** adds `episodes.bookmark INTEGER NOT NULL DEFAULT 0`. No tables or existing rows are dropped. Upgrades from v1/v2 continue through their existing category/history migrations and the new column addition. Source refresh updates episode metadata without overwriting the bookmark column. Backup restore and migration merge bookmarks from either side.
- **Title JSON:** additive `VideoTitle.notes = ""` default in the existing `titles.data` payload. Old titles/backups decode without a notes field; new notes participate in existing video backups and migration. No new notes table is needed.
- **Episode JSON:** additive `bookmark = false` default supports older backups; the live SQL column is authoritative.
- **Preferences:** `video_library_display.last_library_update` records a completed video library update, including a completed run with per-title errors; cancelled runs do not advance it. `last_category` retains a category name.
- **Additional UI preferences:** `video_episode_display.title:<id>` stores episode filter/sort/display settings; `video_updates_filters.filters` stores update filters; `video_download_queue.order` stores episode scheduling order; `video_extension_repositories.last_used_source` stores Video Browse's last source. These use new keys and do not replace Comic preferences or existing Video settings.
- Release version advances to **50 / 0.21.3-miyomi.11**. The build uses `-Preplace-debug=true` to retain `app.mihon.dev`; TLS remains secure by default.

Duplicate-title matching uses the same `trim`/`lower`/SQLite `LIKE` expression and nonzero tracker/media identity rules as `manga.sq:getDuplicateLibraryManga`. The SQLDelight Comic repository itself cannot query the separate Video database, so the predicate is adapted to Video records rather than inserting Videos into Comic tables. This preserves SQLite wildcard and ASCII-case-folding semantics instead of introducing a fuzzy-title heuristic.

## Deliberate omissions and limits

- No Comic smart-update prediction or Video upcoming-release calendar is invented. The Video Updates header continues to follow 9.6.
- Comic page counts, reader settings, local comic-folder browsing, scanlator-exclusion controls, and missing-chapter inference are not added to Videos. Episode uploaders already supplied by a source remain visible. These require different Video semantics or a broader implementation; current episode ordering is retained.
- No aggregate bookmark popularity count is shown when a Video source does not supply one. Episode bookmarks are separate and persisted.
- Video tracking retains its existing services and linkage flow. Comic and Video repositories, source protocols, storage, and download engines remain independent.
- Video details uses one scrolling column. Comics' separate tablet two-pane composition was not ported; the supplied portrait layout is the target for this round.
- Physical installation over existing user data, rendered light/dark/narrow layouts, rotation, gestures, real playback/source requests, simultaneous Comic/Video downloads, and Comic regression acceptance require a connected Android device. Unit tests and the host SQLite fixture do not establish those results.

## Verification

Formatting and the repository's debug test tasks pass. **265 tests in 33 suites** pass with zero failures, errors, or skips: app 150/27 suites, domain 93/5 suites, and core/common 22/1 suite. Modules without debug tests report `NO-SOURCE`. Unchanged test tasks may be reused from Gradle's cache.

Release lint's XML report has **zero errors, 225 warnings, and one hint**. The two Task 10 errors found during verification were fixed: the library callback now captures configuration-aware string resources, and the selection bar collects download state with lifecycle awareness. No lint-error suppression was added. Warnings remain; this is not a warning-free build.

Commands actually run for the final validation and packaging:

```powershell
. .\.gradle\setup\env.ps1
.\gradlew.bat :app:spotlessCheck testDebugUnitTest :app:lintRelease -Preplace-debug=true --console=plain
# The build script checks lint-results-release.xml and requires zero Error/Fatal issues.
.\gradlew.bat :app:assembleRelease -Preplace-debug=true --console=plain
```

Validation completed successfully in **5m 30s**; packaging completed successfully in **4m 4s**. Validation log: `.gradle/setup/task10-complete-validation.log`. Packaging log: `.gradle/setup/task10-complete-apk.log`. Test totals: `.gradle/setup/task10-test-summary.json`. Lint reports: `app/build/reports/lint-results-release.*`. `git diff --check` passes. Existing Gradle deprecation and Compose stack-trace-mapping warnings remain.

The release classes were inspected to confirm the active-tab selection/back-handler correction is compiled, and generated release `ALLOW_INSECURE_TLS` is `false`.

Both APK signatures verify and match the retained code-49 APK (`.gradle/task10-before/app-arm64-v8a-release.apk`). Certificate SHA-256: `e4ec5da36abf4693834196bc1f2153596c73c42575deb67d28de2213141cbfd8`. APK metadata confirms **app.mihon.dev**, version **50 / 0.21.3-miyomi.11**, min SDK **26**, target SDK **36**, ARM64 ABI for the ARM64 artifact, and a non-debuggable release.

| APK under `app/build/outputs/apk/release/` | Bytes | SHA-256 |
| --- | ---: | --- |
| `app-arm64-v8a-release.apk` | 40,438,649 | `e892fefe835b6b4b4dcd69b567690893a1bd7e002e9ebac2be0c1567feaf38d3` |
| `app-universal-release.apk` | 113,336,090 | `8b75327f836211bcc11ba6f06e3e9d7ec0c16eedae1c17a839b225d1fe04de16` |

Signature/hash evidence: `.gradle/setup/task10-artifact-verification.json`. The final rating-parser expression, bookmark migration SQL, and last-update/category preference keys were also checked directly in the packaged dex strings. The latest active-tab correction is present in the release classes.

`adb devices -l` returned no attached device. No physical installation over real user data, rendered theme/narrow-screen check, rotation/gesture test, mixed-queue test, or manual Comic regression pass was performed. Matching the previous package/certificate and the synthetic migration check support update compatibility; they do not replace that device acceptance pass.

The host SQLite check executes the migration SQL extracted from `VideoStore` against a synthetic v3 database. It preserves seeded title/episode IDs, favorites, category order, playback/history fields, fetch timestamps, and tracking. Foreign-key and integrity checks pass; bookmarks default to false and survive metadata replacement. Eight duplicate-predicate cases also pass, including blank input, wildcards, apostrophes, and SQLite's non-ASCII case behavior. Evidence: `.gradle/setup/task10-upgrade-check.json`; fixture: `.gradle/device-tests/task10-v3-upgrade.sqlite`. This is a SQL-level check, not an Android installation test.

Regression tests are in `app/src/test/java/mihon/feature/video/VideoParityRound2Test.kt` and `VideoExtensionSearchParityTest.kt`; existing cancellation/extension cache tests remain in `VideoFollowupTest.kt`, with strict mocks updated for the new preference and completion timestamp assertions. Existing backup, ordering, migration, player, extension, and Comic tests are retained.

| Acceptance area | Automated or source evidence | Still requires Android interaction |
| --- | --- | --- |
| Updates | Shared row/date/header/download/selection renderers; own completion timestamp; filter and bookmark tests | Cover versus row taps, menu states, multi-selection, day transitions |
| Details | Shared header/actions/description/tags/rows/selection; parser, legacy classification, ordering, filters, bookmark restore/migration tests | Layout, expand/collapse, genre search/copy, floating button, swipe, notes, refresh, actual downloads/playback |
| Navigation | Saveable home/library providers, category-name preference, saveable pager/list/grid state | Back navigation, leaving/re-entering the tab, rotation and scroll restoration |
| Library | Shared duplicate sheet, canonical SQL matching, migration routing, stale-source-filter removal, menu/reselect handlers | Add anyway/cancel/migrate from Browse, hero, details and category-edit paths; random/update feedback |
| Hero | Virtual-clock six-second advance/wrap/scroll/cancellation/resume regression; stable identity keys | Bright-cover readability, light/dark/narrow/landscape sizing, touch and screen-off pauses |
| Queue | Shared row/menu layout; priority tests; Media3 scheduling; both engines targeted by global actions | Row/group drag geometry and auto-scroll, cancel/retry, mixed active queues, rapid Pause/Resume |
| Browse | Shared Sources/Extensions/Migrate screens, cache/concurrency tests, shared extension-search tests | Startup cache timing, offline/error UI, source pin/disable, extension installation/cancel/update/uninstall |
| Comics | Shared defaults/callbacks retained; debug unit suite and release compilation/lint | Manual updates/details/library/extensions/queue regression pass |
