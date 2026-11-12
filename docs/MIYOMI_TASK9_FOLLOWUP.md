# Miyomi Task 9 follow-up

Target: **0.21.3-miyomi.10 / 49**, package `app.mihon.dev`, 2026-11-09 (Asia/Manila).

The user's Task 9 text defines the changes. The supplied crash log and seven screenshots were treated as evidence and visual references. Existing Task 1–8 work is retained. No commit, push or publication is included.

## 9.1 Confirmed sorting crash

The likely mixed-number diagnosis was correct, but the actual failing function was the library comparator rather than season ordering. The retained release-47 mapping has the same `pg_map_id` as the supplied crash (`5a20668d3faf0ef3a29be6faecb891e89ac989a84e991d690df928d9d5961a14`). R8 merged multiple comparator classes under `VideoModelsKt$orderedVideoSeasons$$inlined$sortedBy$1`. Its mapped line 724 belongs to `VideoLibraryScreenKt...compareBy$2`, the **Last watched** comparator, with a `VideoEpisode.getLastWatched()` call immediately before it.

In selectors such as `episodes.maxOfOrNull { it.lastWatched } ?: 0`, `compareBy` accepts a `Comparable` key. The compiler boxed a populated timestamp as `Long` and the empty-list fallback as `Integer(0)`. Comparing a title without episodes to one with episodes therefore threw `ClassCastException`. The same defect existed in the uploaded/fetched timestamp selectors. This did not require a race or a corrupted saved sort preference; rapid changes exposed the affected modes.

A test against the faithfully extracted old comparator reproduced `ClassCastException` before the fix. The old bytecode also contained both `Long.valueOf` and `Integer.valueOf(0)` in the same selector. Evidence is retained in `.gradle/task9-before/mapping-47.txt`, `.gradle/task9-before/sort-repro-test.xml` and `.gradle/setup/task9-sort-repro.log`.

The pure `sortedVideoLibrary` function now uses `Long` numeric keys and `0L` fallbacks, deterministic ID tie-breaking, and random keys computed once from the saved seed. No comparator mutates a random generator or captures changing Compose state. Sorting remains memoized on the immutable data/settings snapshot. Season ordering has an explicitly declared `Double` key; the already homogeneous episode comparators were audited too.

Post-fix bytecode inspection confirms that the Last watched selector boxes both populated values and empty-list fallbacks with `Long.valueOf`; it no longer boxes a fallback with `Integer.valueOf`.

Files: `app/src/main/java/mihon/feature/video/{VideoLibrarySort,VideoLibraryScreen,VideoModels}.kt`; `app/src/test/java/mihon/feature/video/VideoLibrarySortTest.kt`.

Tests cover all nine modes, both directions, empty episode lists, timestamps/IDs beyond the integer range, `Long.MAX_VALUE`, deterministic random order across reordered inputs, 2,000 rapid mode/category changes, and fractional/missing season/episode keys.

## 9.2 Videos home (revised overlay card)

This section follows the user's latest replacement 9.2. It supersedes the full-cover / below-cover layout delivered in code 48.

- Each page is one rounded 16dp, borderless card. A top-centered, cropped poster fills the entire card; there is no blurred background, separate poster or next-page peek. The pager viewport is exactly one card wide and clipped.
- Cards keep a 3:4 ratio, use the shared 16dp page margin when space permits, and cap at 420dp wide. The height never exceeds 60% of the Videos screen's available height. To honor both the portrait ratio and height cap on short screens, the whole card scales down and centers. Every page and the loading skeleton use the same dimensions, independent of metadata and title length.
- A bottom gradient transitions from transparent near the middle to the theme surface color. The bottom overlay centers a bold two-line title, an optional one-line genres label (at most three, separated by bullets), and two equal-width 48dp pill buttons. Text and buttons use Material theme colors. Rating, synopsis, type, year and the Details button are absent.
- Play / Resume retains the existing saved-episode playback behavior. My library uses the existing string resource, plus/check icons driven by the local favorites flow, the existing category dialog for additions, and the existing removal confirmation. `VideoLibraryMembershipDialog` extracts that existing membership dialog behavior for reuse by home and details; storage still uses `VideoStore.save`.
- Tapping the card outside its buttons opens details. Existing visible-page lazy detail fetching/cache, six-second rotation, manual swiping, dots, touch/visibility pauses and exclusion of featured titles from Popular remain.
- The original pinned outlined source dropdown and top-bar library icon remain as delivered in code 48. Source selection and all rows below the hero are unchanged. No Comics code changes in this revision.
- Missing genres produce no metadata line or spacer. Missing artwork retains the existing shared image fallback/error behavior; extension backdrops are intentionally unused because this revision explicitly requests a single cropped cover.

Files: `app/src/main/java/mihon/feature/video/{VideosHomeScreen,VideoHeroMetadata,VideoPresentation,VideoScreens}.kt`; genres-only assertions in `app/src/test/java/mihon/feature/video/VideoFollowupTest.kt`; obsolete Details/type-label resources removed from `app/src/main/res/values/video_home_strings.xml`. The now-unused `VideoBackdropTransformation.kt` and its artwork blur option were removed; shared artwork headers, crossfades and error fallbacks remain. Build version advances in `app/build.gradle.kts`.

## 9.3 Migrate alignment

The Videos Browse pager aligns pages to the top. The shared Comics source list, heading and sort controls consequently start directly below the sub-tabs. Its existing empty state remains centered; long lists still scroll.

File: `app/src/main/java/mihon/feature/video/VideoBrowseScreens.kt`. Comics Browse is unchanged.

## 9.4 Categories pager

The parent now owns one fixed Edit categories app bar and one Videos / Comics tab row. There are exactly two bounded pager pages, with overscroll disabled. The indicator interpolates with swipe progress; taps animate between pages. `rememberPagerState` retains the selected page over rotation.

Each page retains its own existing category presentation, Add button, dialogs, data and reorder callbacks. The shared page renderer can omit its local header while preserving its default standalone behavior. Pressing a drag handle disables horizontal paging until release/cancellation without consuming the existing reorder gesture. Comics' category mutations and dialogs still use its original ViewModel.

Files: `app/src/main/java/eu/kanade/tachiyomi/ui/category/CategoryScreen.kt`; `app/src/main/java/eu/kanade/presentation/category/CategoryScreen.kt`; `app/src/main/java/eu/kanade/presentation/category/components/CategoryListItem.kt`; `app/src/main/java/mihon/feature/video/VideoCategoriesContent.kt`.

The same duplicated-header structure was present in Updates and is fixed under the explicitly requested 9.6. No additional pager-header changes were made elsewhere.

## 9.5 Available-extension first load

Opening the Videos Extensions page ensures its catalog has loaded once. The manager's session cache distinguishes loading, loaded-empty and failed loads, serializes initial requests, reuses a successful result for concurrent callers, and avoids automatic refetches once cached. Adding a repository invalidates that first-load status. Pull-to-refresh and the explicit repository refresh control remain available.

Available extensions show loading progress, or a short empty/search-filter/failure message with retry. A failed refresh preserves any existing catalog. A failed first load clears its loading state and can retry.

Files: `app/src/main/java/mihon/feature/video/{VideoExtensionManager,VideoBrowseScreens}.kt`; `app/src/main/res/values/video_home_strings.xml`; cache/loading/retry tests in `app/src/test/java/mihon/feature/video/VideoFollowupTest.kt`.

## 9.6 Updates layout and video pull-to-refresh

One shared Updates header precedes the unchanged tab row. It uses Comics' existing `UpdatesAppBar`: Videos shows Filter / Refresh; Comics shows Filter / Upcoming / Refresh. The old page headers are omitted. Comics' existing ViewModel instance is passed explicitly so header actions, filters, selection controls, dialogs, navigation and refresh callbacks operate on the same state as its content.

Video updates uses the same `PullRefresh` component as Comics. The empty message lives inside a full-size scrolling list. Pull and header refresh call the same existing `VideoLibrary.updateAll()` operation; its running state drives the indicator, and a single-run guard prevents duplicate work, including concurrent background updates. Filter changes merge only filter fields into the current UI state, preserving asynchronous refresh/error status. The update operation, source filter semantics and periodic schedule are otherwise unchanged. Cancellation releases the guard, covered by a regression test.

Files: `app/src/main/java/mihon/feature/video/{UnifiedUpdatesTab,VideoLibrary}.kt`; `app/src/main/java/eu/kanade/presentation/updates/UpdatesScreen.kt`; `app/src/main/java/eu/kanade/tachiyomi/ui/updates/UpdatesTab.kt`; `app/src/test/java/mihon/feature/video/VideoFollowupTest.kt`.

## Verification

The final command completed successfully in **5m 37s**:

```powershell
. .\.gradle\setup\env.ps1
.\gradlew.bat :app:spotlessCheck :app:testDebugUnitTest :app:lintRelease :app:assembleRelease -Preplace-debug=true --console=plain
```

Formatting, `git diff --check`, and all **138 tests in 25 suites pass**, with zero failures, errors or skipped tests. Release lint's XML report has **zero errors, 207 warnings and one hint**. Existing Gradle deprecation and Compose stack-trace-mapping warnings remain. The complete build log is `.gradle/setup/hero-overlay-final-release.log`; lint reports are `app/build/reports/lint-results-release.*`.

APK metadata confirms Miyomi **0.21.3-miyomi.10 / 49**, package **app.mihon.dev**, minimum SDK 26 and target SDK 36. The release is not marked debuggable, and generated release `ALLOW_INSECURE_TLS` is `false`. Both APK signatures verify using the repository's existing signing certificate, SHA-256 `e4ec5da36abf4693834196bc1f2153596c73c42575deb67d28de2213141cbfd8` (Android Debug signing identity retained for update compatibility).

| Artifact under `app/build/outputs/apk/release/` | Bytes | SHA-256 |
| --- | ---: | --- |
| `app-arm64-v8a-release.apk` | 40,387,169 | `8aa7bdfad0e1d7761d4f4a52bcf11a600d67b56a5ffba3483aaf44208a967eab` |
| `app-universal-release.apk` | 113,284,610 | `a5eb02c4fe8f2fb4cfe2f2715fa263c5fa3115cc0f25f1d85e50e0fcc9f11214` |

ADB currently reports no attached Android device. The one-minute physical rapid-sort/category acceptance test, actual pager/drag gestures, restored dropdown behavior, light/dark and narrow/wide rendering, extension first-load UI and pull-to-refresh gestures remain device checks. Unit tests and compilation do not establish those visual or touch results.

For revised 9.2 specifically, device checks remain for bright/busy covers in light and dark themes; narrow and landscape sizing; card taps versus nested button taps; add-category/removal confirmation and cancellation; and touch/off-screen auto-advance pauses. The 3:4 card scales down when its 60% height cap binds.
