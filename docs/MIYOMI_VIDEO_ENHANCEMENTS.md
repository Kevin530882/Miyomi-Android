# Video library, offline playback, player and startup update

Implemented in the working tree on 2026-11-08. Package identities, signing configuration and release version remain unchanged.

## Library and browsing

- Completed episodes use the same `DISABLED_ALPHA` text treatment as read comic chapters, including video Updates.
- Local library search and source search have a clear action. Clearing source search cancels its active results and pending request.
- Home rows show at most ten covers. Section arrows open three-column, infinitely scrolling catalogs; My Library opens the local library.
- See All appears below Recently Added (or Popular when Latest is unsupported) as a static three-column preview of fifteen source titles. Sources with fewer titles display the available titles.
- The extension API has no all-titles endpoint: See All uses its popular catalog. Genre arrows scan that catalog using the genre metadata supplied by the source.
- Search, Popular and Latest append results at the scroll boundary, retain provider overflow, deduplicate identities, expose retry after failure, and have no page-number footer.
- Videos transitions from an outline icon to a filled icon when selected.

## Categories

The supported categories are Default, Anime, Movie/Series and 18+. New titles have no preselected classification. Confirming an empty selection saves to Default. Removing a saved title uses the explicit Remove from library action.

The old TV enum variant is removed. Legacy TV and Movies values are accepted for database/backup compatibility and displayed as Movie/Series.

## Downloads

Episode download actions open a stream/server dialog, then inspect adaptive manifests for supported resolution choices. Downloading starts only after the user selects a quality. Progressive files use their source-provided quality.

Media3 manages the persistent queue, retries, foreground notification and connectivity scheduler. Episode rows expose progress, pause/resume, retry, and confirmed manual deletion. Primary video, external audio and subtitle requests are treated as one episode: all must complete before it is available offline.

Media lives in app-private `filesDir/video_downloads` with a non-evicting cache. Playback checks for a completed local bundle before loading extensions or resolving stream links. Its cache data source has no network upstream. Watching an episode never deletes its files; comic auto-delete preferences do not apply.

Source playback headers and HTTP clients are retained for downloads. Live streams, DRM without offline licensing, and sources requiring an extension-local HTTP proxy are not supported for offline downloads; preparation errors remain visible in the dialog. Source authentication/availability can still prevent a download.

## Player and startup

- Hold the video surface to play at 2x; release/cancel/focus loss restores 1x.
- Double taps and native skip buttons seek ten seconds in either direction.
- Horizontal dragging previews a bounded target timestamp and delta, committing only on release. Canceled drags do not seek. Dragging can start over center transport controls; timeline and toolbar controls retain their own interactions.
- Icon-only previous/next actions flank the rewind/forward actions. Natural completion advances through the chronologically sorted stored episode queue, stopping at its end. The current episode survives activity recreation.
- The controller uses a translucent scrim, Media3 transitions, title and season/episode subtitle.
- The startup overlay reads the existing logo vector contours and draws them with Canvas/PathMeasure over 1200 ms using FastOutSlowIn easing. It holds until the database, migrations and initial screen signal readiness, then fades out over 350 ms. Activity state restoration does not replay the cold-start overlay.

## Verification

Run after loading the local Android environment:

```powershell
. .\.gradle\setup\env.ps1
.\gradlew.bat :app:spotlessCheck :app:testDebugUnitTest :app:assembleDebug --console=plain
```

Regression coverage includes catalog sizes/overflow, legacy category decoding, seek increments and scrub bounds, cross-season navigation, and download bundle completion including audio/subtitles.

Final local result: **BUILD SUCCESSFUL in 1m 48s**. Formatting passed; **103 tests in 14 suites**, with no failures, errors or skips; all debug APKs assembled. `git diff --check` passed. The final log is `.gradle/setup/miyomi-video-enhancements-final.log`.

Review APK: `app/build/outputs/apk/debug/app-arm64-v8a-debug.apk` (68,523,489 bytes), package `app.mihon.dev`, version code 43, debug version `0.21.3-miyomi.4-8216`. This is a debug artifact; the release outputs from the prior handoff were not rebuilt. APK signature verification passed. Its certificate SHA-256 matches the prior release certificate recorded in `handoff.md`.

```text
APK SHA-256:
a7371290049e56bf7e12b0f6189618edf2f5531a705785f5657656a405932295
Certificate SHA-256:
e4ec5da36abf4693834196bc1f2153596c73c42575deb67d28de2213141cbfd8
```

No Android device was connected during implementation. Device acceptance must cover visible/hidden controls, portrait/fullscreen, drag cancellation and center-button taps, holding/releasing, autoplay at the final episode, download interruption/restart and deletion, airplane-mode progressive/HLS playback with subtitles, and cold-start animation/readiness on Android versions before and after 12. Unit/build checks do not establish those runtime results.
