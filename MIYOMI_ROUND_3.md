# Miyomi Round 3 implementation and verification

This report covers Round 3 on top of the uncommitted Round 1 and Round 2 changes. No commit, push, or installed application data change was performed. Back up the library outside the application before installing the new database migration.

## Earlier rounds included in this release

Round 2's detailed file list, root causes, migration choices and checkpoint checks are in [MIYOMI_ROUND_2.md](MIYOMI_ROUND_2.md). Its separate-season behavior and APK deferral are historical and superseded by this report. The user explicitly chose to reset legacy source/ascending settings to the latest-first default; other stored sort modes, filters and display choices are retained.

Round 1 file map (Kotlin video paths are under `app/src/main/java/mihon/feature/video/`; shared presentation paths are under `app/src/main/java/eu/kanade/presentation/`):

| Section | Changes | Main files |
| --- | --- | --- |
| Part A | One shared Select data to include dialog, Episodes/Categories, Show entry/Copy/Migrate buttons, aligned checkbox rows; existing number/name matching and duplicate-membership flow retained | `components/MigrationDataDialog.kt`, `mihon/feature/migration/dialog/MigrateMangaDialog.kt`, `VideoManagementScreens.kt`, video string resources |
| 11.1a | Source selector is the first scrollable Home item | `VideosHomeScreen.kt` |
| 11.1b | Retained Home scroll and library/history snapshots, retained loaded catalog pages on return, reserved hero metadata space | `VideoHomeViewModel.kt`, `VideoHomeRepository.kt`, `VideosHomeScreen.kt` |
| 11.2 | Reused Comics' blurred/dimmed/gradient header background, solid content below it, transparent-to-solid scrolled top bar, removed search action, refresh indicator below app bar | `manga/components/DetailsHeaderBackground.kt`, `manga/components/MangaInfoHeader.kt`, `VideoDetailsScreen.kt` |
| 11.3a | Accent on the selected category label; ordinary text color on other labels | `VideoLibraryScreen.kt` |
| 11.4 | Stadium search field, clear-with-focus, three equal-width mode chips, bounded temporary session results/pages and retained scroll | `VideoSourceScreen.kt`, `VideoSourceViewModel.kt` |
| 11.5 | Shared animated circular back-to-top control across current Comics/Video category pages, Videos Home and source search | `components/BackToTopButton.kt`, `library/components/LibraryList.kt`, `LibraryCompactGrid.kt`, `LibraryComfortableGrid.kt`, video screens above |

11.1b investigation found **no eager load-to-end loop**: Browse all already uses lazy rows and a visible footer to request the next page, and remains progressive. The source-level causes of drift were re-entry flow collections starting with empty library/history values (temporarily removing rows above the viewport), composition-owned scroll state, the Home activation path allowing an expired feed to be reloaded/replaced (losing loaded pages), and hero metadata appearing without reserved height. Retaining snapshots/scroll, keeping loaded feeds on navigation and reserving the metadata line address those causes. Exact pixel restoration on a device remains unverified.

Shared components reused/extracted across the rounds: `MigrationDataDialog`, `BackToTopButton`, `DetailsHeaderBackground`, Comics' `MangaInfoBox`, `MangaActionRow`, `MangaChapterListItem`, selection bars, pull-refresh, settings controls and chapter sort flags/comparator. Comic-specific reading-interval/smart-update controls remain absent from Videos. There were no Round 1 database changes; Round 2 adds migration 4→5 and Round 3 adds 5→6, described below.

## 14.1 Extension installation investigation

### FileProvider

The project has one AndroidX `FileProvider.getUriForFile` call, in `FileExtensions.kt`; APK installation, sharing and backup/export callers already use its `getUriCompat` helper. The manifest declares `${applicationId}.provider`. The helper used `BuildConfig.APPLICATION_ID + ".provider"`.

Existing generated outputs showed `app.mihon` in the release BuildConfig and `app.mihon.dev.provider` in the merged release manifest. This is the same authority mismatch reported in X2. Outputs can come from different Gradle invocations, so they do not prove the contents of the installed screenshot APK. The fix removes the dependency on a compiled constant: `fileProviderAuthority(context.packageName)` now matches the running application's manifest identity. It covers release, update-compatible release/dev, debug, foss, nightly and benchmark identities through the same helper.

History: the helper predates Miyomi and still used the build-time constant in January 2024 (`dfb3091e3`, Android 8+ cleanup). Commit `6243e110d` on November 7, 2026 introduced release `-Preplace-debug=true` support, making release/dev identity consistency especially relevant. The November 9 rename (`3d594eddf`) changed branding and added compiled-package imports; it did not change this authority or the provider declaration. The precise build operation that produced the installed binary's mismatch cannot be established without that APK or device logs.

Files: `app/src/main/java/eu/kanade/tachiyomi/util/storage/FileExtensions.kt` and new `extension/util/ExtensionApkIdentity.kt` / `ExtensionApkIdentityTest.kt`.

### Package verification

The message "Downloaded APK has a different package name" originates in `ExtensionInstaller.downloadAndInstall`. The index's `extension.pkgName` is compared with Android's parsed `PackageInfo.packageName`. There is no Videos prefix in this comparison. The strict check and detailed error appeared in `9bf71ccff` on November 9, 2026; the previous code checked the signing certificate without this identity check. The strict check is retained.

The legacy JSON mapping (`NetworkLegacyExtension.kt`) and newer protobuf mapping (`NetworkExtensionStore.kt`) both map the index package field directly. Legacy URLs append the APK filename under `apk/`; current Keiyoushi protobuf entries contain full GitHub release URLs. `extensionResourceUrl` only rewrites GitHub `/raw/` URLs to the equivalent raw host, leaving release download URLs unchanged. No wrong content-type prefix or wrong URL construction was found for the reported entries.

Public files fetched during this investigation:

| Entry | Index package and parsed APK package | Index / APK version |
| --- | --- | --- |
| Asura Scans | `eu.kanade.tachiyomi.extension.en.asurascans` | 1.6.72 / 106072 |
| Comic Asura | `eu.kanade.tachiyomi.extension.en.comicasura` | 1.6.7 / 106007 |
| Madara Scans | `eu.kanade.tachiyomi.extension.en.madarascans` | 1.6.7 / 106007 |

The current [Keiyoushi index](https://raw.githubusercontent.com/keiyoushi/extensions/repo/index.pb) points to release `d0478bb`. All three downloaded APK manifests matched their index entries, using Android SDK `aapt2 dump badging`. `apksigner verify --print-certs` also verified all three APKs against repository signing fingerprint `9add655a78e96c4ec7a53ef89dccb557cb5d767489fac5e785d671a5a75d4da2`. The legacy `index.min.json` now contains an "Outdated App" notice; `repo.json` directs the app to `index.pb`, which this app already follows. Evidence is in ignored `.gradle/round3-extension-evidence/` (index, selected metadata, three APKs, and a small protobuf inspection script).

**The screenshot's original package mismatch was not reproduced, and no introducing corruption change can honestly be assigned.** Verification remains strict; the installer now logs sanitized download URL, expected package/version, local-import status, and parsed package/version at DEBUG level. A genuine mismatch keeps its specific original error message. A matching package with the wrong extension content type is also rejected. Signature, downgrade, compiled replacement, and import checks remain in place.

### Videos and compiled imports

Videos uses `VideoExtensionManager.install`, not the Comics system-installer function. It already checks package identity, video feature, index version, signing key and replacement versions, then installs privately. It does not use a FileProvider, so the reported provider failure does not apply to that pipeline. Its common repository URL helper and APK ZIP unwrapping were inspected; no equivalent mismatch was found. System installation prompts, update-all orchestration, retry actions and source discovery were not redesigned.

Compiled JAR/DEX/ZIP support was added in `3d594eddf` on November 9; local file selection was added in `7d138c625` on November 12. The compiled branch still verifies its signed metadata and is unchanged. APK wrappers still unwrap exactly one bounded APK before ordinary verification. Local file import still reaches the same installation pipeline.

Tests added: runtime authority builder for all distribution IDs; matching expected/actual package identities for the three reported Comics packages; mismatch rejection with the original error; wrong-type rejection with its separate error.

## 13.1 Comics Extensions alignment

Cause: Comics' nested `HorizontalPager` used its default vertical centering, while Videos explicitly used `Alignment.Top`. The nested Comics pager was introduced by `6243e110d` on November 7, 2026. A short, measured list was centered by its parent; neither its section arrangement nor individual rows requested centering.

Fix: set that Comics pager's `verticalAlignment = Alignment.Top` in `app/src/main/java/eu/kanade/tachiyomi/ui/browse/BrowseTab.kt`. Sources and Migrate share this exact pager, so this same one-line fix also covers their short lists. `ExtensionsTab.kt` also passes a full-screen modifier through `ExtensionsScreen.kt` to the existing pull-refresh container, keeping the blank area of a short list available for pull gestures. Empty/loading screens still fill and center their own contents. Videos uses the unchanged default modifier; no Videos pager or extension-list alignment was changed.

## 11.6 Seasons

### Previous behavior

`VideoLibrary.refresh` fetched a seasonal parent's list, saved seasons as unrelated ordinary title rows and returned them. `VideoDetailsScreen` held that list only in composition memory and forced a refresh for every seasonal entry, even when its metadata was initialized. A season row navigated to a second `VideoDetailsScreen(season.id)`. Episodes and progress were stored under that ordinary season title ID; neither a parent ID nor source list order was recorded. The supporting line "Default" came from `VideoTitleRow`'s library category helper, not from source season metadata.

### Storage and migration

`video_media.db` advances from version 5 to **6**. `VideoStore.createSeasonColumns` adds:

- `titles.parent_id`, a nullable title foreign key, plus an index;
- `titles.season_order`, the stored watching-order position;
- `titles.content_initialized`, distinguishing a successfully loaded empty list from a list never loaded.

The 5→6 migration marks titles with existing episode rows initialized. It does not delete or renumber any title, episode, category or tracking row and does not touch progress, watched/bookmark/history columns, downloaded files, or the Media3 download index. The previous Round 2 migration 4→5 still runs first when upgrading from the installed Round 1 baseline; it adds episode sort flags and source order and applies the user's requested source/ascending reset to latest-first. Previous migrations remain intact.

Legacy parent relationships were never saved, so migration cannot reliably reconstruct them offline. On the first successful season-list refresh, `syncSeasons` reconciles exact `(sourceId, URL)` identities, retains child and episode IDs, links those children to the parent, moves their visible library membership/categories to the parent, and merges compatible tracking progress without replacing an existing parent link to a different tracker media ID. Existing child records remain as hidden durable identities so episode/download references survive. Child notes and tracking records are retained. An old installation needs this one-time successful refresh before parent-based offline caching and duplicate consolidation can be guaranteed. A season already linked to a different series is rejected rather than silently reassigned. Previously cached seasons omitted by a later source response are retained to preserve their episode/history/download references.

Backups keep payload version 2 and serialize the new optional title metadata. They include linked children even if a child has no favorite flag or playback history. Each title exports only its own episode rows; restore resolves parent IDs by source and parent URL after all titles exist, rather than trusting IDs from another database. Versions 1 and 2 remain accepted.

Files: `VideoStore.kt`, `VideoModels.kt`; shared models continue through the existing `VideoBackup.kt` serializer.

### Fetching, UI and ordering

`VideoLibrary.kt` persists the source season list and refreshes every season sequentially. Per-source locks prevent overlapping request groups and preserve the source's client/rate limiter. There is no arbitrary season-count cap. A failed season does not prevent subsequent seasons from being attempted; it gets a section error/retry while already stored data stays usable. A newly discovered season on an already initialized series contributes new-episode updates.

The season-list initialization marker commits inside the relationship transaction. A small serialized `notifyOnInitialize` marker retains update eligibility if a newly discovered season's first episode fetch fails and succeeds on a later retry. Backups made without episodes clear initialization metadata, and restoration of old backups with episode rows treats those rows as cached.

`VideoDetailsViewModel.kt` retains title, season list, episode snapshot, scroll position, expanded IDs and section status across child navigation and rotation. Initialized titles do not trigger a source request on entry. Expanding a cached season uses local data; an uninitialized season loads only itself. The first initialization uses season skeleton rows and does not show a global refresh indicator over the title. Explicit refresh uses the existing indicator below the app bar.

`VideoDetailsScreen.kt` has one header/action row/top bar. Season rows expand inline with a rotating chevron and lazy row animations; several may be open. `VideoSeasonRow.kt` keeps the 56×80 dp thumbnail, replaces the category placeholder with episode/watched counts once initialized, and uses theme colors. Flat and seasonal episodes call the exact same `MangaChapterListItem` rendering/actions. Filters and display settings apply to all seasons. Select-all/invert operate on filtered episodes in expanded seasons; selected IDs can span sections, and existing action-completion selection clearing remains in place.

Source order establishes season watching order unless every season has a clear distinct number (including "Part N"). Stored watching order is independent of display. The same per-title direction reverses both seasons and the episodes within them, with latest-first by default. `VideoEpisodeSettings.kt` keeps the Comics comparator within each season. `orderedVideoEpisodes`, resume, previous and next helpers compare season watching order before episode order.

"Mark previous as watched" marks stored earlier episodes in this season and stored episodes in every earlier season. It does not fetch missing seasons or infer watched state for episodes not stored yet; after those episodes are fetched, they retain their actual stored/default state.

### Aggregation and entry points

Parent episode queries include linked children. This covers library counts/unwatched badges, total/unwatched/latest/last-watched sorting, library filters/statistics, history, Continue Watching, updates, download selection and Start/Resume. No flat title query behavior changes. Video history, Updates and Continue Watching open the parent page with the selected episode ID; that season expands automatically. `VideoPlayerActivity.kt` queues the parent series across season boundaries while resolving each episode with its original child source metadata. `VideoPlayback.kt` and `VideoTrackingClient.kt` record series-level progress instead of treating repeated season episode numbers as global episode numbers.

Start/Resume in details, the library Continue action, hero playback and the details download menu call `ensureEpisodes` before choosing the next episode. Missing season data is fetched sequentially; a failure stops the action instead of silently skipping an unknown earlier season. Opening the details page itself still uses cached data, and tapping a stored episode can still play that episode directly. Auto-play's queue contains stored series episodes; it does not invent episodes from a failed/unfetched season.

Only the Videos callbacks in the shared history tab changed; Comics history behavior is untouched. Details below the existing Comics-derived header remain on the solid theme background.

Adding a linked season, or selecting one as a migration destination, routes library membership to its parent. Migration still copies progress into the chosen season's existing episode IDs using the existing number/name matcher; its category/notes/tracker destination is the visible parent. A series cannot be migrated into its own child. This prevents a successful Copy/Migrate from creating only an invisible favorite child. Cross-source matching of ambiguous repeated episode names/numbers retains the existing matcher behavior rather than inventing season equivalences.

## Verification

Final command, after formatting completed successfully:

```powershell
. .\.gradle\setup\env.ps1
.\gradlew.bat :app:spotlessCheck :app:testDebugUnitTest :app:lintRelease :app:assembleRelease -Preplace-debug=true --console=plain
```

**BUILD SUCCESSFUL.** Final log: `.gradle/round3-final.log`.

- 175 app tests in 33 suites; zero failures, errors or skips, including the existing installer retry/compiled-package/backup tests and new authority, identity, season ordering/cache/refresh tests.
- Release lint: zero Error/Fatal issues, 227 warnings and one hint. Warnings are not reported as errors; the new season-count string has a `PluralsCandidate` warning and the added transaction follows the store's existing explicit-transaction style (`UseKtx` suggestion).
- `:app:spotlessApply`, `:app:spotlessCheck`, and `git diff --check` passed.
- Debug app/test sources and release sources compiled. No separate debug APK was assembled or installed.
- Unit report: `app/build/reports/tests/testDebugUnitTest/index.html`; lint report: `app/build/reports/lint-results-release.html`.
- `graphify update .` passed after the final source change: 11,951 nodes, 35,291 edges; AST-only, no API cost. The tool reports 358 unsupported files (~22%) and partial parsing of `VideosHomeScreen.kt`; these graph limitations are separate from the successful Kotlin compiler checks. No paid semantic-label refresh was run.

### Release artifact

`D:\Kevin\mihon\app\build\outputs\apk\release\app-arm64-v8a-release.apk`

- Package `app.mihon.dev`; version `0.21.3-miyomi.12`; code 51.
- 40,479,013 bytes; written November 13, 2026 at 04:45:00 UTC.
- SHA-256: `74cae5fb9e2b3c2f9975e5b40e04e9a35d83bd1b45f06b98547bd6d6f930f446`.
- Non-debuggable; min SDK 26, target SDK 36. `aapt2` confirmed the packaged `app.mihon.dev.provider` authority.
- `apksigner verify --verbose --print-certs` passed (v2 signature); signing certificate SHA-256: `714009e3910def6c244217be894d3ea4613e89ea02f5cf11f362efb00cd8686e`.
- Uses the existing configured signing setup and update-compatible application ID. No uninstall, data clearing, or installation was performed.

Already checked: public index/APK package and version agreement for all three reported extensions; an in-memory SQLite fixture applying the actual new DDL retained 3 titles, 6 episodes, 3 tracking records and 3 categories with original columns/IDs unchanged. Simulated exact-URL linking produced one visible parent entry and six aggregate episodes, with a clean foreign-key check. This is a SQL fixture, not an Android `SQLiteOpenHelper` install-over test.

`adb devices -l` currently lists no devices. System install prompts, successful installed extension updates/update-all/retries/source discovery, real file-picker imports, airplane-mode opening, physical rotation, theme/narrow/landscape layout and real install-over data preservation cannot be claimed from unit tests or source review. They remain device acceptance checks.
