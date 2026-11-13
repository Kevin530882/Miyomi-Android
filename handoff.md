# Miyomi project handoff

**2026-11-13 Round 4:** See [Round 4 implementation and evidence](MIYOMI_ROUND_4.md) for extension/repository fixes, update indicators, seasons, details controls, notifications, and verification. Version **0.21.3-miyomi.13 / 52** changes the base application ID to **`app.miyomi`** (dev package **`app.miyomi.dev`**) at the user's request after backing up. This installs separately from `app.mihon.dev`; restore and verify the backup before removing the old application. The older package/build snapshots below are historical.

**2026-11-09 update:** See [UI parity, unified management and compiled extensions](docs/MIYOMI_UI_PARITY.md) for the code-46 implementation, upgrade/backup behavior, package format and current verification. The older snapshots below are historical.

**2026-11-08 update:** See [library parity, player gestures, PiP and repository fixes](docs/MIYOMI_PARITY_AND_PIP.md) for the code-45 changes and verification. The launcher-alias behavior below is historical and has been removed; this release uses a permanent dark launcher icon.

Snapshot: **2026-11-07, Asia/Manila**. Workspace: `D:\Kevin\mihon`.

## Current state

Miyomi is a customized, rebranded Mihon Android app. It retains Mihon's comics reader and adds an independent video library, Aniyomi-compatible extension loading, and native Media3 playback. It uses Kotlin, Jetpack Compose, Voyager and Gradle; there is no Node/npm setup.

| Item | Current value |
| --- | --- |
| Branch | `main` |
| Latest source commit | `6243e110d` - `miyomi rebrand: add video support` |
| Working tree before this handoff | Clean; implementation already committed |
| Version name / code | `0.21.3-miyomi.4` / `43` |
| Base application ID | `app.mihon` |
| Existing local update package | `app.mihon.dev`, built with `-Preplace-debug=true` |
| Kotlin/resource namespace | `eu.kanade.tachiyomi` |
| Latest local build | Release, non-debuggable, R8 and resource shrinking enabled |
| Latest recorded checks | Formatting, 96 unit tests in 12 suites, release packaging passed |
| Latest phone verification | Earlier implementation on POCO X3 GT / Android 13; code 43 changes still need phone checks |

This handoff was prepared by inspecting the current checkout, existing build log, test XML and APK metadata/hash. No build, device interaction, commit, push or publication was performed while preparing it. Push/remote synchronization status was not checked.

## Implemented product behavior

### Navigation and comics

- Bottom navigation: **Videos, Comics, Updates, Browse, More**.
- The existing comics reader, library, downloads, tracking and extension system remain available. Comic history is accessible from More.
- Browse has tap-only Videos/Comics selectors, with separate Sources/Extensions sections. Comics also retains Migrate. Inner tabs support swiping.
- Both outer media selectors and inner Extensions tabs indicate available extension updates.
- Updates contains video and comic update sections; original comic filtering, selection and download controls remain available.

### Video browsing and library

- Videos home selects an installed source and shows featured, Popular, Recently added and saved-library content. Optional genres/badges come from source data.
- Home catalogs are cached per source, with independent scroll state. Source settings and extension changes invalidate affected cache entries.
- The saved video library has **exactly three columns**, fills from the top, and shares comics-style spacing and compact cover/title overlays.
- Categories are Anime, Movies, TV and 18+. A title can belong to multiple categories. Category pages have independent scroll positions and support swiping.
- Source search has Back/Settings icons and filled tonal Search/Popular/Latest buttons.
- Results contain **10 entries per app page**, except the final partial page. Provider batches are split/combined without losing overflow.
- Pagination is centered with Previous/Next and displays `1 of N`. Because many providers expose only `hasNextPage`, an unknown total displays a lower bound such as `1 of 3+`; an exact total is available when the source is exhausted.
- Saved titles use a filled heart; unsaved titles use an outline heart. The category dialog has scrollable content, 48 dp rows and roomier spacing. Clearing all categories and confirming removes library membership.
- Episodes and separate season entries sort ascending by season, then episode. Explicit metadata and common `Season N`, `S01E01`, and `1x01` names are recognized. Resume uses the shared ordering.
- Detail titles shrink to fit the cover-height metadata area, then ellipsize if necessary. Creator/category rows are bounded. Video page headings use the comics toolbar typography.

### Video extensions, persistence and tracking

- Video repositories and publisher trust are separate from comics. No third-party repository is bundled or automatically trusted.
- Supports legacy JSON, JSON v2, Protobuf, gzip and separate extension lists; supported extension API versions are **14, 16 and 17**. Torrent extensions are excluded.
- Extension APK identity, API/version and publisher certificate are checked before atomic replacement. Private APKs and trusted installed Android extension packages are supported.
- Unchanged APKs retain source instances/class loaders. Extension loading failures are surfaced/logged.
- `video_media.db` stores title/episode identities, library membership, categories, progress and tracker links. Metadata refresh preserves saved state and catalog artwork fallback.
- Initial episode discovery establishes a baseline; subsequent new episodes enter Updates. WorkManager schedules network-constrained library refresh and pending tracking retries every 12 hours.
- Existing AniList/MyAnimeList/Shikimori accounts can link anime entries and synchronize episode progress/status. Position, duration and viewing time stay local. Live authenticated tracker writes remain unverified.

### Player

- Native Media3/ExoPlayer **1.5.1** integration, rather than Aniyomi's mpv player.
- Supports progressive/HLS streams, source stream/server choices, quality, audio/subtitles, resume, progress and viewing-time persistence. Completion uses playback end or the 90% threshold.
- Back/Stream/quality/CC/settings/fullscreen controls are implemented. Back exits fullscreen before leaving the player.
- **Double tap the left half: rewind 5 seconds. Double tap the right half: advance 15 seconds.** Native seek buttons use the same increments.
- Seeks clamp to zero and known duration; unavailable/non-seekable media ignore the gesture. Brief feedback is shown. Single taps toggle controls; child buttons and scrubber retain native touch dispatch in the implementation.
- Playback uses the extension's HTTP client and merged headers. HTTP 401/403/410 may refresh links twice while retaining position; manual Retry fetches fresh links. Other failures retain Media3/HTTP error information.
- API 14 uses legacy video-list resolution; API 16/17 uses hosters. Hoster failures are not converted into incompatible legacy URL requests.

## Branding and theme decisions

The latest design supersedes the original blue-circle proposal. **Keep the play triangle hollow.**

| Surface | Current implementation |
| --- | --- |
| Light launcher | Yellow `#F4C542`, thin charcoal outline, off-white `#FAFAF8` background |
| Dark launcher | Yellow `#F4C542`, charcoal `#17191C` background, no outline |
| Launcher alignment | Uniform transforms, safe-zone padding and optical offset for the heavier left curve |
| Android themed icon | Monochrome artwork; Android supplies its colors |
| Splash | Square vector viewport containing a uniformly scaled mark, avoiding rectangular-to-square stretching |
| More/About | Untinted yellow image, `ContentScale.Fit`, intrinsic ratio `348/307`, explicit effective light/dark variant |
| Small notification icon | Dedicated white/alpha stencil on a transparent background |
| Large notification icon | Appropriate adaptive icon rendered into a bitmap; functional icons and comic cover thumbnails retained |

Dynamic launcher switching is implemented:

- Manifest aliases `.ui.main.LightLauncherAlias` and `.ui.main.DarkLauncherAlias` both target MainActivity. Only Light is enabled by default; both carry launcher filters and static shortcut metadata.
- `LauncherIconManager` resolves Light/Dark/System, enables the selected alias before disabling the inactive one, uses `DONT_KILL_APP`, and catches/logs errors. It avoids unnecessary writes and leaves the real MainActivity enabled.
- `App.kt` observes the theme preference, reconciles configuration changes and retries on foreground entry. A stopped process reconciles on its next start.
- Launchers control cache refresh timing and pinned-entry behavior. These changes have not yet been verified on the target phone. Previously posted notifications receive new artwork when reissued.

## Backup and upgrade behavior

- The normal Create backup screen has a Videos option, enabled by default even for older saved option arrays. Video-only backups are supported.
- Video metadata, categories, episodes, watch progress/viewing time, tracker links and repository information are included according to backup selections. Source settings follow existing private-settings rules.
- Video payload is versioned JSON in optional Protobuf field **200** of the existing compressed backup. Older backups without it still restore.
- Restore matches identities, remaps IDs and merges progress without deleting unrelated library data. A restored repository cannot silently replace a different pinned signing key.
- **Extension APKs and video media files are not embedded in backups.** An in-place update retains existing installed/private extension files.
- Keep the installed package and signing certificate unchanged when updating. Do not uninstall or clear app data to install this release.

## Main source map

Most video code is under `app/src/main/java/mihon/feature/video/`.

| Area | Files / location |
| --- | --- |
| Video home and cache | `VideosHomeScreen.kt`, `VideoHomeRepository.kt` |
| Library, details, source UI | `VideoLibraryScreen.kt`, `VideoScreens.kt`, `VideoBrowseScreens.kt`, `VideoSourceSettingsScreen.kt` |
| Ten-item pagination | `VideoCatalogPager.kt` |
| Ordering and models | `VideoModels.kt`, `EpisodeRecognition.kt` |
| Extensions and repositories | `VideoExtensionManager.kt`, `VideoRepositoriesScreen.kt` |
| Repository wire decoding | `data/src/main/java/mihon/data/extension/service/VideoExtensionStoreService.kt`, sibling `model/NetworkVideoExtensionStore.kt` |
| Aniyomi API compatibility | `source-api/src/main/kotlin/eu/kanade/tachiyomi/animesource/` |
| SQLite, refresh, tracking | `VideoStore.kt`, `VideoLibrary.kt`, `VideoTrackingClient.kt` |
| Stream resolution and player | `VideoStreams.kt`, `VideoPlayerActivity.kt`, `VideoPlayback.kt`, `VideoProgress.kt` |
| Double-tap gesture and seek bounds | `DoubleTapPlayerView.kt`, `VideoSeek.kt` |
| Backup and updates | `VideoBackup.kt`, `UnifiedUpdatesTab.kt`; integrated with existing backup flow |
| Dependency wiring | `app/src/main/java/mihon/app/di/AppGraph.kt` |
| Main navigation | `app/src/main/java/eu/kanade/tachiyomi/ui/home/HomeScreen.kt`, `ui/browse/BrowseTab.kt` |
| Icon switching | `app/src/main/AndroidManifest.xml`, `app/src/main/java/eu/kanade/tachiyomi/util/system/LauncherIconManager.kt`, `App.kt` |
| More/About logo | `app/src/main/java/eu/kanade/presentation/more/LogoHeader.kt` |
| Notification rendering | `app/src/main/java/eu/kanade/tachiyomi/util/system/NotificationExtensions.kt` and individual notifiers |
| Fixed launcher assets | `app/src/main/res/mipmap/ic_launcher_light.xml`, `ic_launcher_dark.xml`; corresponding drawable foreground/background variants |
| Other brand assets | `app/src/main/res/drawable/ic_miyomi_logo_light.xml`, `ic_miyomi_logo_dark.xml`, `ic_miyomi_notification.xml`, `ic_mihon_splash.xml`, `ic_launcher_monochrome.xml` |
| Palette | `app/src/main/res/values/miyomi_colors.xml`, `values-night/miyomi_colors.xml` |
| Network/TLS behavior | `core/common/src/main/kotlin/eu/kanade/tachiyomi/network/NetworkHelper.kt`, `core/common/build.gradle.kts` |
| Release/version/signing | `app/build.gradle.kts` |

Main/debug launcher overrides must remain consistent when editing generic launcher assets. Preserve upstream Mihon/Aniyomi attribution and licensing. The Aniyomi API port records upstream commit `97414446b8a95994c72dd33c41c971a89d4d25b8` in the architecture notes.

## Build and release on this Windows machine

Run from PowerShell in the project root. The local setup script selects cached Java 21 and `.gradle/android-sdk`; Gradle wrapper is 9.8.2. These ignored local tools are machine-specific and may need provisioning on another computer.

To reproduce the latest local release configuration:

```powershell
Set-Location 'D:\Kevin\mihon'
. .\.gradle\setup\env.ps1
.\gradlew.bat :app:spotlessCheck :app:testDebugUnitTest :app:assembleRelease -Preplace-debug=true -Pallow-insecure-tls=true --console=plain
```

The existing explicit `allow-insecure-tls` option **disables HTTPS certificate and hostname verification in the shared OkHttp client**, including release builds using that option. It does not fix provider authentication or WebView TLS. Omit it for a release with normal certificate validation:

```powershell
.\gradlew.bat :app:spotlessCheck :app:testDebugUnitTest :app:assembleRelease -Preplace-debug=true --console=plain
```

That second command is an alternative configuration, not the configuration of the currently recorded APK. Debug builds also enable the existing TLS workaround. Do not silently change these build semantics during unrelated work.

If formatting fails, apply formatting, inspect the diff, then rerun checks:

```powershell
.\gradlew.bat :app:spotlessApply --console=plain
```

The XML failures previously shown at the final closing tag were formatting/newline violations. The Compose Glance stack-trace mapping warning and Gradle deprecation messages were nonfatal in the successful build.

For the next release, increment `versionCode` above 43 and choose the next `versionName` in `app/build.gradle.kts`, then rebuild and recheck output metadata. Retain `-Preplace-debug=true` when updating this existing `app.mihon.dev` installation; omitting it produces the distinct `app.mihon` package.

Release signing currently reuses the configured debug signing configuration. Environment release credentials or `keystore.properties` can override its defaults. Preserve the actual signing key; a root keystore filename alone does not establish which key signed an APK. The repository currently tracks `my-release-key.keystore`; do not distribute signing material or credential files with a handoff/export.

## Latest artifacts and verification

APKs are in `app/build/outputs/apk/release/`:

- `app-arm64-v8a-release.apk`: intended POCO update, 40,180,795 bytes.
- `app-universal-release.apk`: all packaged ABIs, 113,078,236 bytes.
- Separate armeabi-v7a, x86 and x86_64 outputs also exist.
- `output-metadata.json` confirms package `app.mihon.dev`, code 43 and version `0.21.3-miyomi.4` for all outputs.

Recorded build result: **BUILD SUCCESSFUL in 4m 44s**, 641 actionable tasks. Existing test XML was re-counted for this handoff: **96 tests, 12 suites, zero failures/errors/skips**. Tests were not rerun for this documentation-only task.

Latest release inspection recorded a non-debuggable manifest, both launcher aliases with correct defaults/shortcuts, packaged icon/splash/stencil assets, and the custom double-tap player view. Ten new tests cover alias/theme resolution, idempotence, ordering/failure handling and seek increments/bounds. Earlier tests cover catalog pagination, ordering, library metadata, source dispatch, backup and cache behavior.

```text
ARM64 APK SHA-256 (rechecked for this handoff):
1197d9348e00a369cfa743a6dd7712cce61bc27390e344dfe88a928ec54f0414

Signing certificate SHA-256 (recorded release inspection):
e4ec5da36abf4693834196bc1f2153596c73c42575deb67d28de2213141cbfd8
```

Local evidence, excluded from normal source distribution:

- Build log: `.gradle/setup/miyomi-icons-release-final.log`.
- Test XML: `app/build/test-results/testDebugUnitTest/`.
- Test HTML: `app/build/reports/tests/testDebugUnitTest/index.html`.
- Icon preview: `.gradle/setup/miyomi-final-icons-preview.png`.
- Earlier device evidence: `.gradle/device-tests/`.
- Earlier private device snapshots: `.gradle/device-backups/`; may contain accounts/settings and must stay private.

To update manually, copy the ARM64 APK to the existing phone, open it in Files and choose Update. Confirm package and signing compatibility rather than uninstalling on an installation error.

## Known limits and remaining acceptance work

Code 43 is built and locally inspected, but its launcher/theme/notification changes and double-tap touch behavior have **not** been exercised on the phone.

1. Update the existing app without clearing data. Test Light/Dark opposite to the OS theme, System mode, OS theme changes, cold start and reopening after force-stop. Confirm one launcher entry, correct artwork, existing pinned entries and long-press shortcuts.
2. Inspect circular-mask centering, safe padding, light-theme contrast, proportional cold splash, and yellow More/About logos.
3. Trigger fresh backup/download/library-update notifications. Check the white status-bar stencil, new large artwork and preserved per-title cover thumbnails.
4. Test double taps with controls visible/hidden, portrait/fullscreen, near start/end and repeated seeks. Check exact -5/+15 seconds, single-tap controls, pause, scrubber, stream/quality buttons and non-seekable streams.
5. Test backup/restore on-device, including video-only backups, categories, progress, repositories and pinned-key conflicts. Unit coverage does not establish a successful real device restore.
6. Test source switching/cache restoration, multi-season playback, long sessions, HLS qualities, audio/subtitle formats, background/resume and tracking with authorized test accounts.

Earlier phone verification on 2026-11-06 covered Browse navigation, basic player controls, portrait/fullscreen and a progressive Sintel trailer on POCO X3 GT / Android 13. It is not evidence that all later UI changes or providers work.

Historical provider findings remain unresolved unless reproduced and fixed separately:

- Mapple: incorrect legacy fallback/false DNS request was fixed; the underlying provider HTTP 403 remained.
- MovieBox: HTTP 441 `UNAUTHORIZED` / `miss token` reproduced outside the app; requires a provider/extension-compatible authentication fix.
- AnimeOnsen: catalog loaded; reported delayed missing-class failure was not reproduced. The unrelated boot-class-loader warning alone does not establish an extension failure.

Repository availability in older notes is a dated observation, not a current guarantee. No torrent playback or mpv/FFmpeg command-line feature parity is implemented. Build success does not guarantee every extension, codec, anti-bot flow or streaming provider.

## Supporting documentation and precedence

- [Latest icons, themes and player notes](docs/MIYOMI_ICONS_AND_PLAYER.md): code 43 behavior and release evidence.
- [Miyomi UI changes](docs/MIYOMI_RELEASE.md): code 41 grid, pagination and ordering changes. Its blue-ring design is historical and superseded.
- [Video UI and backup](docs/VIDEO_UI_UPDATE.md): code 40 backup/layout behavior, still relevant; its version/build totals are historical.
- [Video architecture](docs/VIDEO_MEDIA.md): engine design, API provenance and usage; older test counts refer to earlier snapshots.
- [Device results](docs/VIDEO_DEVICE_TESTING_RESULTS.md): dated phone/provider evidence.
- [Device setup](docs/ANDROID_DEVICE_TESTING.md): connection and diagnostic workflow.
- [Extension status](docs/VIDEO_EXTENSION_STATUS.md): dated repository/source findings.
- [Earlier release upgrade](docs/RELEASE_UPGRADE.md): historical installation evidence. Any statement excluding videos from standard backup predates the current backup integration.

Use current source and code-43 notes for current behavior. Older notes saying no commit was made describe those sessions; the implementation is now committed at `6243e110d`.

For continued work, preserve existing comics behavior, package/data identities, signing compatibility and explicit repository trust. Keep changes reviewable and report exact validation limits. Commits, pushes, publication and destructive cleanup require the user's explicit authorization. The immediate next step is device acceptance of the existing code-43 APK, then targeted fixes based on reproduced failures.
