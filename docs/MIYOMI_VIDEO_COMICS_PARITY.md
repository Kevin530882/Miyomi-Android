# Miyomi Videos and Comics parity

> Historical Task 1?8 / release-47 report. [Task 9 follow-up](MIYOMI_TASK9_FOLLOWUP.md) supersedes the affected layouts and release artifacts; the output APK paths hold the latest build.

Release target: **0.21.3-miyomi.8 / 47**, 2026-11-09 (Asia/Manila).

The user's eight tasks control this change. The supplied `Untitled document.docx` was read as a screenshot reference; its fourteen screenshots were inspected alongside the current Comics implementation. Document text did not expand the requested scope.

All Kotlin paths below are relative to `app/src/main/java/`. Shared components keep their existing Comics defaults.

| Task | Changes | Main files |
| --- | --- | --- |
| 1 Categories | Videos uses the Comics category screen, cards, add button, dialogs and drag handles. Video category ordering persists in database schema 3. Videos/Comics support taps and horizontal swipes. Default remains the implicit system fallback, like Comics' uncategorized category. | `mihon/feature/video/VideoCategoriesContent.kt`, `VideoStore.kt`; `eu/kanade/tachiyomi/ui/category/CategoryScreen.kt` |
| 2 Extensions | Search is in Browse's toolbar. Opening Browse/Extensions and scheduled library updates no longer fetch video repository indexes. Pull-to-refresh remains. Installed extensions have settings without a globe. Available extension globes open the app WebView. The extension-info page reuses Comics' header, version/language/warning layout, private-install badge, app-info/uninstall controls and incognito preference. Source toggles and expandable settings stay on that page. Installed package metadata, rather than an available update's version, supplies its version and warning. | `mihon/feature/video/VideoBrowseScreens.kt`, `VideoManagementScreens.kt`, `VideoSourceSettingsScreen.kt`, `VideoExtensionManager.kt`, `VideoPlayback.kt`, `VideoLibrary.kt`; `eu/kanade/tachiyomi/ui/browse/BrowseTab.kt`; `eu/kanade/presentation/browse/ExtensionDetailsScreen.kt`; `eu/kanade/tachiyomi/ui/browse/extension/details/SourcePreferencesScreen.kt` |
| 3 Migrate | Reuses Comics' source list and sorting controls, then title selection, destination-source selection, shared search toolbar/result sections/card rows, source-specific paged search and migration confirmation. Multi-title sessions continue to the next title after each confirmed migration. Existing progress/category/tracker transfer and season matching remain. | `mihon/feature/video/VideoMigrationScreens.kt`, `VideoMigrationSourceSearchScreen.kt`, `VideoManagementScreens.kt`; `eu/kanade/presentation/browse/MigrateSourceScreen.kt`, `components/GlobalSearchCardRow.kt` |
| 4 Library settings | Uses Comics' adaptive Filter / Sort / Display sheet and shared tri-state, sorting, chip and slider controls. Settings persist independently of Comics. Filters cover downloads, unwatched/started/completed titles, tracking and source. Sorting uses existing episode/title data. Compact, comfortable, cover-only and list modes use Comics' item components; separate portrait/landscape columns, download/unwatched/language badges, category tabs/counts and resume buttons work with video data. Automatic columns and badge defaults match Comics. The existing download observer keeps filters and badges current. | `mihon/feature/video/VideoLibrarySettings.kt`, `VideoLibraryScreen.kt`, `VideoStore.kt`; `eu/kanade/presentation/library/components/CommonMangaItem.kt` |
| 5 Selection | Uses Comics' selection toolbar and bottom action menu. Home's existing animated navigation hide/show moves selection actions into the bottom navigation's place. The top toolbar also fades between its regular and selection modes. | `mihon/feature/video/VideoLibraryScreen.kt`; `eu/kanade/presentation/library/components/LibraryToolbar.kt` |
| 6 Statistics | Video counts and watch time use the existing section card and statistics items. Watch time has its own padded, centered row and clock icon. | `eu/kanade/presentation/more/stats/StatsScreenContent.kt` |
| 7 File picker | Both add-repository dialogs include Browse. Android's Storage Access Framework stages the selected JAR/DEX/ZIP/APK, matches trusted repository metadata and passes it to the existing video/comic installer. Cancellation, invalid/empty/oversized files, missing metadata and installation errors report a message. Temporary files are removed. Publisher/signature/checksum/downgrade checks remain. | `mihon/feature/extensions/ExtensionFilePicker.kt`; `mihon/feature/video/VideoRepositoriesScreen.kt`, `VideoExtensionManager.kt`; `eu/kanade/presentation/more/settings/screen/browse/ExtensionStoresScreen.kt`, `components/ExtensionStoresDialogs.kt`; `eu/kanade/tachiyomi/extension/util/ExtensionInstaller.kt`; `mihon/app/di/AppGraph.kt` |
| 8 Videos home | Hero → Continue Watching → My Library → Popular → Recently added → Browse all. Uses one 16dp outer padding, a scrolling source pill and pull-to-refresh. Hero pages feature up to five Popular titles, manual swiping, six-second advancement, touch/visibility pausing and indicator dots. Metadata is lazy and cached. Hero titles are removed only from the Popular row. Shared poster cards provide dark title scrims, two-line titles and image crossfades. Source loading uses dimension-matched shimmering placeholders; failed rails stop loading and offer retry. Browse all pages incrementally. Continue Watching uses existing local history, one unfinished episode per title, most-recent order, at most twenty titles across all sources, progress bars and direct saved-episode playback. | `mihon/feature/video/VideosHomeScreen.kt`, `VideoHomeComponents.kt`, `VideoHomeRepository.kt`, `VideoBackdropTransformation.kt`, `VideoPresentation.kt`, `VideoStore.kt`, `VideoModels.kt`; `app/src/main/res/values/video_home_strings.xml` |

## Shared components

- Existing category presentation and dialogs are used directly.
- Extension details exposes its existing header and warning dialog for Videos, with an optional icon slot. `SourcePreferencesScreen.kt` also shares its preference model, Compose rows and dialogs through `ExtensionPreferenceScreen` and `ExtensionPreferenceContent`; Comics keeps its existing setup callback and preference store.
- Migration exposes an optional video source-icon slot and a generic overload of the existing search-card row.
- Compact, comfortable and list library items accept optional custom cover content. Comics still takes its original cover path, selection styling, title layout and badges.
- The existing library selection toolbar is reusable. Videos retains its own state and persistence.
- Videos home shares `VideoHomePoster`, rail/heading/skeleton helpers and `VideoHomePadding` across its rows and grid.

## Data limits and choices

- The video model has no episode bookmarks, local-comic badge, tracker score or custom update interval. Those Comics-only settings are omitted. Watched terminology replaces read terminology. Date-added sorting uses stable title insertion order; episode upload/fetch timestamps supply update-related sorting. Video sorting uses a global setting because video categories have no separate sort model. Tracking filters use the existing attached video tracking records rather than Comics' provider-specific filter preferences.
- Video migration asks the user to review destination matches, including each title in a batch. It does not assume equivalent numbering between providers. Actual viewing time/history and downloaded files keep the original episode identity, as before.
- A raw DEX/JAR cannot identify its trusted publisher and entry classes by itself. File import therefore needs matching metadata from an already trusted repository. Add that repository and manually refresh Extensions first if its listing is absent. The picker does not introduce an unsigned executable loader or refresh video indexes automatically.
- Source preferences expand within the extension-info page using Comics' existing Compose preference renderer and dialogs. Long preference lists scroll within that panel. The old Videos preference fragment is removed. Android's App info remains a system screen.
- Adding a video repository fetches only the metadata needed for the trust prompt; its extension listing waits for explicit refresh. Removing one drops its available entries locally and rescans installed packages without fetching repository indexes. The existing repository screen's manual refresh control remains available alongside Extensions' pull-to-refresh.
- A supplied backdrop is preferred. An absent or failed backdrop uses a blurred, darkened poster plus a separate sharp poster. The blur also works before Android 12. Missing genres/synopsis are omitted. The extension API has no standard year field; a valid provider `memo.year` is displayed when present. Details failures leave the title/buttons usable. No live provider was available for checking these optional fields.
- Hero pages use fewer than three titles when the provider returns fewer. Continue Watching excludes the player's existing completion threshold. Movie labels use provider genre and the existing Movie/Series classification with episode count; ambiguous provider metadata may require device review.
- The release retains the existing `app.mihon.dev` update package with `-Preplace-debug=true`. This build uses normal TLS verification; the existing optional insecure-TLS property is not enabled.

## Verification

The final verification command is:

```powershell
. .\.gradle\setup\env.ps1
.\gradlew.bat :app:spotlessCheck :app:testDebugUnitTest :app:lintRelease :app:assembleRelease -Preplace-debug=true --console=plain
```

The final command completed successfully in **5m 53s**. The app's unit-test report contains **130 tests in 23 suites, zero failures, errors or skipped tests**. Formatting and `git diff --check` pass. Release lint's XML report contains **zero errors, 208 warnings and one hint**; this is not a warning-free build. Gradle deprecation and Compose stack-trace-mapping warnings also remain. The complete build log is `.gradle/setup/miyomi-video-parity-delivery-final.log`; lint reports are in `app/build/reports/lint-results-release.*`.

`aapt2 dump badging` confirms **Miyomi**, release variant, package **app.mihon.dev**, version **0.21.3-miyomi.8 / 47**, minimum SDK 26 and target SDK 36. The APK is not marked debuggable. The generated release `BuildConfig.ALLOW_INSECURE_TLS` is `false`.

| APK (under `app/build/outputs/apk/release/`) | Bytes | SHA-256 |
| --- | ---: | --- |
| `app-arm64-v8a-release.apk` | 40,385,501 | `76613f4a079b4b2a37457fb66b487397bbcaac6e26649d9008e4951eda59f3a4` |
| `app-universal-release.apk` | 113,282,942 | `83d9196d5655988a032b510eac22a6911f5e00a707f58f11ecb45362deb6008e` |

`apksigner verify --print-certs` succeeds for both. They retain the repository's existing Android Debug signing identity, certificate SHA-256 `e4ec5da36abf4693834196bc1f2153596c73c42575deb67d28de2213141cbfd8`; this is an optimized release variant, not a new distribution signing identity.

Regression coverage is in `app/src/test/java/mihon/feature/video/VideoHomeParityTest.kt`, alongside the existing video tests. It exercises history deduplication/completion/capping, tri-state filtering, incremental catalog paging, on-demand detail caching and partial rail failures.

Release lint also required explicit Media3 API opt-ins in the existing app graph, video download helper, queue, history, More, updates, details, library and home consumers. These annotations do not change runtime behavior. The splash parser has a narrow, documented `ResourceType` suppression because it intentionally reads vector drawable XML. The hidden source-preference confirmation proxy now uses `AppCompatButton`. Calendar locale reads use Compose's observable locale; their layout and date formatting pattern are unchanged. These diagnostic repairs are in `mihon/app/di/AppGraph.kt`, `mihon/feature/video/{VideoDownloads,VideoDownloadIndicator,UnifiedUpdatesTab,VideoScreens}.kt`, `eu/kanade/tachiyomi/ui/{download/DownloadQueueScreen,history/HistoryTab,more/MoreTab,browse/extension/details/SourcePreferencesScreen}.kt`, `eu/kanade/presentation/more/MiyomiSplashView.kt`, and `mihon/feature/upcoming/components/calendar/{Calendar,CalendarHeader}.kt`. The ignored `local.properties` SDK drive separator was escaped for Java properties syntax.

Source comparison against Comics and the supplied screenshots is complete for each task. Shared components retain their Comics defaults. **Visual and interaction parity is not confirmed on Android.**

ADB reports no connected devices, and this SDK has no emulator/system image installed. Per the user's instruction to finish with runtime checks pending, dark/light theme rendering, a narrow screen, real swipe/drag/touch animations, inline source preferences, SAF cancellation/read errors, provider metadata and actual playback remain pending. Source comparison, compilation and lint do not establish visual parity or device behavior.

No commit, push, publication or device installation is part of this change.
