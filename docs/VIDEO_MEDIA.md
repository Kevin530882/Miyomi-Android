# Unified media implementation

The app keeps the existing comic engine and adds an independent video engine. The home routes are **Videos, Comics, Updates, Browse, More**. Browse has **Videos** and **Comics** tabs, each with separate **Sources** and **Extensions** lists; comic migration remains in Comics. Updates has **Video updates** and **Comic updates** tabs, with the original comic filters, selection, and download controls embedded directly. Comic history is accessible through More. Existing comic shortcuts and notifications continue to address comics.

## Architecture and upstream provenance

The `source-api/.../animesource` package is ported from [Aniyomi](https://github.com/aniyomiorg/aniyomi/tree/97414446b8a95994c72dd33c41c971a89d4d25b8/source-api/src/commonMain/kotlin/eu/kanade/tachiyomi/animesource), commit `97414446b8a95994c72dd33c41c971a89d4d25b8`, under the repository's Apache 2.0 license. Copyright remains with the upstream contributors. Local adaptations use Android's preference type directly, replace recursive catalog defaults with unsupported-operation errors, and close hoster/stream responses after parsing. Models, binary compatibility constructors, Rx-to-suspend bridges, parsed HTTP sources, source factories, hosters, seasons, metadata, subtitles, audio tracks, timestamps, and source HTTP servers are retained.

- `VideoExtensionManager` owns separate video repositories, trusted signing keys, available extensions, loaded sources, and private APK installation. Its `VideoExtensionStoreService` and `NetworkVideoExtensionStore` provide Aniyomi-specific wire decoding (torrent flag at field 8, sources at field 9) for legacy `index.min.json` + `repo.json`, JSON v2, Protobuf `index.pb`, gzip, and separate extension lists. Anime extension feature and metadata keys are taken from Aniyomi's loader. Supported extension API versions are 14, 16, and 17.
- Video repository URLs and approved fingerprints live in `video_extension_repositories` preferences. Comic repository persistence and trust are separate. Repositories are added by the user; no third-party repository is bundled. The fingerprint confirmation authorizes that publisher's APKs.
- APKs are checked for package identity, declared feature, version, supported API, and repository signing certificate before an atomic replacement in `files/video_extensions`. Existing installed Android video extension packages can also load when their repository signing key is trusted. Loading errors remain visible in Browse.
- `VideoStore` owns `video_media.db`: titles keyed by `(source,url)`, episodes keyed by `(title_id,url)`, and video tracker links. Source metadata is serialized without discarding extension memo fields. Progress is stored independently from fetched metadata. An initial episode fetch establishes a baseline; later new episodes enter Updates.
- Episode-number recognition is ported from the same Aniyomi commit (`domain/.../episode/service/EpisodeRecognition.kt`) for sources that omit numeric episode fields.
- `VideoLibrary` refreshes details, episodes, and seasons. Saved seasons can be updated independently. A network-constrained WorkManager job refreshes video libraries and retries pending tracking every 12 hours; manual refresh is also available.
- `UnifiedUpdatesTab` merges comic updates and newly discovered video episodes by discovery time. The existing comic update tools remain available from that screen.
- `VideoStreams` handles source hosters, lazy resolution, legacy video URLs, and direct MP4/M3U8/HTML5 extraction. Source HTTP headers and cookies flow into playback. HLS manifests remain intact so Media3 can retain alternate tracks and adapt between qualities.
- `VideoPlayerActivity` uses [Media3/ExoPlayer](https://developer.android.com/media/media3/exoplayer/hello-world), pinned to 1.5.1 for compatibility. It supports HLS, progressive streams, source server/quality choices, external subtitles/audio, audio focus, lifecycle release, resume, and persistent progress.

The player uses a custom controller derived from Media3 1.5.1's Apache-licensed `exo_player_control_view.xml`. Back is an icon at the upper left, Stream/server is at the upper right, and the HD quality selector sits beside CC. Media3's fullscreen icon sits after Settings and switches portrait/landscape without recreating the player. The player occupies the whole available window, hides system bars with swipe-to-reveal behavior, and respects display cutouts. There is no panel underneath the video.

Browse's Videos/Comics selectors use compact outlined pills; the inner Sources/Extensions tabs retain Mihon's existing layout. Installed extension sources and their class loaders are reused while the APK identity is unchanged, with trust/content-policy checks on every scan. Source settings explicitly recreate the affected extension's sources before invalidating its catalog cache.

Playback dispatch follows the extension API version: API 14 uses the legacy episode video list; API 16/17 uses hosters. Hoster authentication errors and empty hoster lists are never reinterpreted as legacy episode URLs. This prevents opaque episode IDs such as `movie/123#metadata` from becoming invalid hostnames through a legacy fallback. One failing hoster still does not discard streams returned by other hosters.
- `VideoTrackingClient` uses the existing OAuth sessions and refresh interceptors with **anime** endpoints for AniList, MyAnimeList, and Shikimori. The user searches and explicitly links a catalog entry. Resume position, duration, and viewing time stay local; the trackers receive episode counts and watching/completed status. Completion uses the 90% threshold or playback end. Failed updates remain pending, and synchronization reads remote progress before sending an update.

## Preserved local configuration

The existing `core/common/.../network/NetworkHelper.kt` and `core/common/build.gradle.kts` customizations are preserved. Video repository requests, source requests, and Media3's OkHttp data source use the same `NetworkHelper.client`, including its debug/`-Pallow-insecure-tls=true` behavior. This migration does not change the SDK floor, existing dependency versions, signing material, or existing ProGuard rules; it adds Media3/NanoHTTPD dependencies and keeps video API names available to dynamically loaded extensions.

## Videos homepage

Videos is a single mixed-media homepage. Anime, movies, and TV are selected through the installed video source dropdown; there is no Movies/Anime split. Each source supplies its own content. Extensions containing multiple language/source implementations produce a choice for each active source.

The homepage has a featured image with Play and Details, horizontal Popular and Recently added rails, optional genre rails derived from actual source catalog metadata, and a saved-library rail for the current source. Search, immediately left of My library, opens the selected extension's search screen; results come from that extension's search API. My library opens the existing saved-title screen, including manual Anime/Movies/TV organization and direct-stream opening. A catalog item opens its details; Play resumes an unwatched episode or starts the first available episode. Season-based titles lead to season selection. The header respects status bar insets, and detail toolbar titles stay on one line and scroll horizontally by touch.

`VideoHomeRepository` holds catalog state independently of the composable. It caches up to eight source catalogs for 15 minutes and deduplicates in-flight requests. Popular and Latest run concurrently; a failure in one does not discard a successful listing from the other. Failed full refreshes keep cached content visible. Source selection is persisted, cache identity includes the package/version/source ID, and extension updates, uninstallations, or trust changes invalidate affected entries. Returning to Videos scans local installed sources without downloading repository indexes or forcing a fresh catalog request.

The page uses a `SaveableStateHolder` keyed by the source identity with `rememberLazyListState` for the vertical feed and each horizontal rail. Scrolling is independent per source and retained through bottom-navigation changes. This follows [Compose state-saving guidance](https://developer.android.com/develop/ui/compose/state-saving); fetched catalogs stay in application memory instead of Android saved-state bundles.

The standard source API provides Popular and Latest, but not universal ratings, trending, or movie/anime capability flags. The page does not invent Top rated data or quality/subtitle badges. Badges appear when the source title/genre explicitly identifies Dub, Sub, resolution, HD, or Movie. Source cover/backdrop URLs use Coil with source HTTP headers and the existing shared network client, following [Coil's header API](https://coil-kt.github.io/coil/network/#headers).

Loading skeletons, missing artwork, empty catalogs, missing extensions, and partial/full fetch failures have explicit UI states. Refresh bypasses the memory cache. Configurable sources have a settings shortcut in Browse and the homepage error state. Leaving source settings invalidates that source's cached feed. Jellyfin requires a server login and library selection; adding its extension repository alone does not configure a media server.

Legacy detail parsers may return an `SAnime` containing only metadata, with no initialized URL or title. `VideoTitle.withDetails` merges that metadata into the existing title without reading its returned URL, preserving catalog identity, saved title IDs, library membership, and progress. Both episode and season refreshes use this merge.

## Usage

1. More → Settings → Browse → **Video extension repositories** → Add. Enter the publisher's `index.min.json`, `repo.json`, or `index.pb` URL and confirm its signing fingerprint. Existing video repositories remain in place. Comic repositories stay under the separately labeled **Comic extension repositories** preference.
2. Browse → Videos → Extensions: install extensions. Sources lists installed source implementations by language, with pinning, Latest, and source settings shortcuts. Configure sources requiring a server/account before fetching their catalog.
3. Return to Videos and select the source from its dropdown. Open a catalog title, open Add to library and choose its categories, then confirm OK. Use Search beside My library to search that source. For season-based sources, open and save the desired seasons.
4. Open an episode to play. Use Stream/server for extension stream choices, Video quality for HLS tracks, and the player settings for audio/subtitles.
5. To use a direct stream, choose Videos → My library → Open stream and enter an MP4, M3U8, or HTML5 video URL.
6. To track, log in through More → Settings → Tracking, then use Tracking on a video title to search and link the appropriate anime entry. Mainstream movies/TV titles absent from those anime catalogs retain local progress.

## Verification

From PowerShell:

```powershell
. .\.gradle\setup\env.ps1
.\gradlew.bat :app:spotlessCheck :source-api:spotlessCheck :data:spotlessCheck :app:testDebugUnitTest :app:assembleDebug --console=plain
```

Verified on 2026-11-06 after the player and source-dispatch fixes: `:app:spotlessCheck`, `:app:testDebugUnitTest`, and `:app:assembleDebug` passed (`BUILD SUCCESSFUL in 6m 21s`). All 63 app tests passed: 14 homepage cache/state tests, five library/metadata tests, 10 video-engine integration tests, four stream API/error-dispatch tests, and 30 existing app tests. New stream tests ensure API 14 never probes the hoster endpoint, hoster errors retain their cause, empty hosters never become legacy URL requests, and a working hoster survives another hoster's failure. Debug APKs are in `app/build/outputs/apk/debug`; `app-universal-debug.apk` supports all packaged ABIs. The ARM64 build was installed over the existing debug app on a POCO X3 GT running Android 13. See [device testing results](VIDEO_DEVICE_TESTING_RESULTS.md) for the visual/touch checks and remaining provider failures.

The video integration tests cover legacy JSON repositories, embedded and separately fetched gzip Protobuf lists, 64-bit source IDs, legacy source bridges and video constructors, and completion thresholds. They make no live tracker writes.

Device checks still required: install a publisher extension, select its source in the homepage dropdown, switch sources and navigate to Comics/More and back to verify scroll restoration, browse and search its live catalog, play HLS and MP4, switch quality/server/subtitles/audio, pause/background/rotate/reopen, verify progress survives a metadata refresh, discover a new episode, and link test tracker accounts to verify anime progress without touching manga records.

See [Android device testing setup](ANDROID_DEVICE_TESTING.md) to connect the phone for screenshots, touch testing, and app logs.

This is a Media3 integration rather than a port of Aniyomi's mpv player. Torrent sources and mpv/FFmpeg command-line-specific playback options are not implemented. Compatibility with every third-party extension, source-specific anti-bot flow, codec, or provider is not implied by a successful build. Video data has a separate database and is included in standard backups through optional metadata field 200. See [video UI and backup update](VIDEO_UI_UPDATE.md) for category, backup/restore and update-installation behavior.

Latest update (2026-11-07): the release UI/backup changes passed all 77 unit tests, app/i18n formatting checks and release packaging. See [update notes](VIDEO_UI_UPDATE.md) for the verified version-40 APK, signing evidence and remaining device checks.
