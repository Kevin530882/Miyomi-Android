# Video UI and backup update - 2026-11-07

## Implemented behavior

- Browse Videos/Comics are tap-only pills with clipped rounded selection feedback. Inner Sources/Extensions tabs, and comic Migrate, use their own swipeable pagers. The shared toolbar routes video source/extension-name filtering and comic extension filtering to the active section, with separate saved queries. Comic global search remains in its original Sources toolbar.
- Installed video rows use the installed APK logo; available extension rows use their repository icon URL, with a default source icon when an extension has no usable icon.
- Details use an icon Back action, cover on the left and title/creator metadata on the right, library/tracking icon actions, a Resume action occupying the remaining half of the action row, collapsible description and ascending episode order. Download, sort and overflow actions are absent. Creator metadata is displayed when supplied by the extension.
- Library membership opens a category dialog with Close/OK. Categories are Anime, Movies, TV and 18+, and a title can belong to several. Clear every selection and press OK to remove it from the library. Existing saved titles retain their category through the previous Anime/Movies/TV type fallback. Existing saved seasons retain membership and categories during parent metadata refresh.
- Library uses icon Back/Refresh/Open stream actions and the existing comic-style search toolbar. Search is immediately before Open stream. Its categories are tappable, horizontally scrollable tabs with swipeable pages and separate grid scroll positions; there is no All category.
- Video updates have source-filter and refresh icons, with no Upcoming action. The bottom Videos icon animates on selection.
- Video home surfaces, text and typography inherit the app theme. My library and the source dropdown outline retain the requested gold accent. Artwork is loaded with the same extension headers on home, details, library and source-result surfaces, with a catalog-cover fallback retained through metadata refresh.
- Playback uses the extension's OkHttp client and merged stream/source headers for MIME detection and media loading. HTTP 401/403/410 playback failures may refresh source links twice, preserving resume position. Manual Retry preserves position and starts with fresh links. Other failures expose the Media3 error code and HTTP status when available. These changes do not establish that the reported delayed provider failure is resolved; no phone/provider playback testing was performed for this update.

## Backup and restore

The normal Create backup screen includes a Videos option, enabled by default even for previously saved option arrays. Backups support video-only libraries, metadata, categories, episodes, watch progress, viewing time, tracking links and video repositories. Chapters and episodes, tracking, history, categories, source settings and repository selections control the corresponding data. Source settings use the existing private-settings selection rules.

Video data is stored in a versioned JSON payload in optional Protobuf field 200 of the existing compressed backup. Old backups without that field still restore. Restoration matches titles by source ID and URL, remaps episode/tracker title IDs to local rows, merges progress, and avoids deleting unrelated library items. Restored repository signing keys cannot silently replace a differently pinned key for an existing URL. The validator recognizes video sources and tracker accounts too.

An update keeps existing installed extension APKs. A backup carries repository URLs and source settings; extension APKs and video media files are not embedded in it.

## Update installation

The intended release is version 0.21.3-video.1, code 40, package app.mihon.dev, using the existing signing configuration. It is non-debuggable and retains R8/resource shrinking and the explicit local TLS compatibility option.

```powershell
. .\.gradle\setup\env.ps1
.\gradlew.bat :app:spotlessCheck :app:testDebugUnitTest :app:assembleRelease -Preplace-debug=true -Pallow-insecure-tls=true --console=plain
```

Copy app/build/outputs/apk/release/app-arm64-v8a-release.apk to the POCO phone, open it in Files, and choose Update. Keep the existing app installed. The unchanged package ID and matching signing certificate allow Android to retain its data, private extension APKs, source accounts and progress.

## Verified release

- `:app:spotlessCheck :i18n:spotlessCheck :app:testDebugUnitTest :app:assembleRelease` passed with the properties above: BUILD SUCCESSFUL in 3m 13s.
- All 77 unit tests passed, with zero failures/errors/skips. Coverage includes video-only backup serialization, old backups and option arrays, category/cover retention, resume ordering, progress merge behavior, source MIME/headers, and metadata edits made during a refresh.
- APK inspection confirmed `app.mihon.dev`, version code 40, version name `0.21.3-video.1`, and `debuggable=false`.
- The finished ARM64 APK matches the signing certificate of the previous installed build: SHA-256 `e4ec5da36abf4693834196bc1f2153596c73c42575deb67d28de2213141cbfd8`.
- ARM64 APK SHA-256: `af14a6d405a225a5e46ca2135da472d4555d9fc05eb2a0b2fa93ec4c01865908`.
- The shared network helper and core/common Gradle compatibility file retain their previously recorded hashes. The existing release TLS option remains enabled in this build.
- `git diff --check` passed. Final build log: `.gradle/setup/video-ui-release-final.log`.

No ADB or phone interaction was used for this update. Visual/touch behavior, a real on-device backup restore, and delayed provider playback remain for user verification. The tests above do not certify every third-party stream or subtitle format.
