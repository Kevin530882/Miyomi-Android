# Miyomi library parity, player gestures and repository fixes

2026-11-08, Asia/Manila. Version `0.21.3-miyomi.6`, code **45**.

## Changes

- MainActivity is the only launcher entry. Its permanent icon is the dark Miyomi adaptive icon. Theme-driven activity aliases, component switching and their tests were removed. Generic main/debug launcher resources also use the dark artwork.
- All application notification builders use the Miyomi white/alpha stencil, including extension updates, downloads, errors and foreground work. Media3's video download notification already uses that stencil. No release resource override exists. The unused `ic_mihon.xml` was deleted; the existing Miyomi splash artwork was renamed from `ic_mihon_splash` to `ic_miyomi_splash`.
- Videos navigation fills inward using a 300 ms path morph with the same interpolator as Comics/Updates, retaining the hollow play triangle. Homepage section headings are clickable across their full row.
- Video episode rows reuse `ChapterDownloadIndicator` directly: outlined download circle, queued/active circular animation, and filled completed checkmark with its delete menu. Starting a new download still opens video quality selection; deletion asks for confirmation.
- Video Library supports long-press selection, selection counts, select-all/invert, Back to clear, category moves, watched/unwatched actions and library removal. It reuses the Comics selection action bar, with video labels and no migration action. Removal optionally deletes downloaded episodes; watched/unwatched changes preserve accumulated viewing time.
- On video details, tapping In library asks to remove the title. Long-press opens categories without a remove action. Category dialogs reached from other existing surfaces retain their remove action.
- Tapping the cover opens a full-screen dialog using the Comics `ReaderPageImageView` zoom viewer and matching Close, Share, Save and Edit controls. Custom covers can be replaced or deleted, survive metadata refresh, and appear throughout video artwork. Source image headers and catalog fallbacks remain supported. Cover sharing/storage uses the existing `ImageSaver` infrastructure.
- The player supports vertical brightness swipes on the left and media-volume swipes on the right. Brightness changes only the activity window. A vertical pill shows the icon, level and percentage, then fades after release. Horizontal scrubbing shows only the target timestamp above the timeline, positioned at the target point on that timeline.
- Native PiP is enabled. Android 8-11 enters through `onUserLeaveHint`; Android 12+ uses auto-enter parameters while playback is active. Controllers/insets are hidden in PiP. Configuration changes include `screenLayout`, and returning to the player keeps its existing ExoPlayer rather than reloading it. A stopped/invisible activity still releases playback resources.

## Extension investigation

The screenshots show pending updates and a notification; neither contains a transport or installer error. The reported retry loop previously discarded the actual exception and exposed only `InstallStep.Error`.

The user subsequently identified these failing URLs. On this development machine, the `github.com/.../raw/...` routes returned **HTTP 504** while all three equivalent direct file URLs returned **HTTP 200** with gzip repository content. The user reported **HTTP 404** on the phone. These are observations from different networks, not an identical reproduced phone response.

| Repository | Direct file URL verified with HTTP 200 |
| --- | --- |
| Secozzi | `https://raw.githubusercontent.com/Secozzi/aniyomi-extensions/repo/index.pb` |
| Yuzono | `https://raw.githubusercontent.com/yuzono/anime-repo/repo/index.pb` |
| Keiyoushi | `https://raw.githubusercontent.com/keiyoushi/extensions/repo/index.pb` |

This isolates a failing GitHub web/redirect route for the supplied index URLs; the files are present on the direct file host. The client now converts only HTTPS `github.com/{owner}/{repo}/raw/...` URLs to the equivalent `raw.githubusercontent.com` path. Other hosts, release-download routes, branches, files and signing identities are retained. This applies to repository discovery, saved repositories, separate listing URLs and raw APK URLs in both media systems.

Further fixes address the update path:

- Comics refreshes repository metadata and the listing before resolving an update, avoiding an APK URL retained from an earlier check. Video refresh also refreshes metadata while retaining the repository's pinned signing key.
- HTTP download failures include the status and URL. Invalid APK identity, signature, private-install and Android installer failures retain their reason. The extension row displays the reason; tapping it opens selectable details.
- If every Comics repository listing fails, the error is propagated instead of being treated as a successful empty listing. Healthy repositories can still load when another repository fails.
- Retry attempts use separate temporary files. Completion/cancellation of an older attempt cannot remove the replacement attempt's job or install-state mapping. Terminal flows end while leaving an error visible until retry.

The direct-index fix does not establish that every provider APK download succeeds on the phone. A current APK asset can independently be unavailable; the new error details make that failure visible. No connected device was available to reproduce the original update attempt or verify installation.

## Verification and release

Build environment: dot-source `. .\.gradle\setup\env.ps1` before Gradle. The project exposes JVM tests through `testDebugUnitTest`; there is no `testReleaseUnitTest` task. Running the JVM suite does not assemble/install a debug APK.

```powershell
. .\.gradle\setup\env.ps1
.\gradlew.bat :app:spotlessCheck :data:spotlessCheck :app:testDebugUnitTest :app:assembleRelease -Preplace-debug=true --console=plain
```

This release uses normal HTTPS certificate validation; no `allow-insecure-tls` flag is supplied. Package/signing configuration is retained for an in-place `app.mihon.dev` update. Signing files and credentials were not changed. Build evidence is recorded in `.gradle/setup/miyomi-parity-release-final.log` and the unit-test reports under `app/build/reports/tests/testDebugUnitTest/`.

Regression coverage includes the three reported raw URL forms, direct-host discovery for Comics and Videos, already-saved legacy URLs, HTTP 404 details/temporary-file cleanup, and retry state ownership. Existing video catalog, library, backup, download, stream and seek tests also run.

Verified results:

- Formatting checks and the full JVM suite passed: **106 tests in 16 suites, zero failures/errors/skips**. Initial release assembly passed in 4m 43s. A final release-only assembly after the PiP aspect-ratio rounding review passed in 3m 7s; its log is `.gradle/setup/miyomi-parity-release-package.log`.
- `app/build/outputs/apk/release/app-arm64-v8a-release.apk`: **40,342,745 bytes**, intended for the existing ARM64 phone installation.
- `app/build/outputs/apk/release/app-universal-release.apk`: **113,240,186 bytes**, includes all packaged ABIs.
- Output metadata confirms `app.mihon.dev`, code 45, `0.21.3-miyomi.6` for all outputs. APK inspection confirms the Miyomi label, one MainActivity launcher, a non-debuggable release, native PiP, the permanent dark adaptive icon and four white stencil paths; legacy Mihon icon resources are absent.
- `apksigner verify --print-certs` passed. The signing certificate matches `.gradle/device-backups/20261106-222338/previous-debug.apk`, checked directly this session.
- `git diff --check` passed. The existing Compose Glance stack-trace-mapping warning is nonfatal.

```text
ARM64 APK SHA-256:
fbae628829e50f5bfd8e954daf1f1e18ab43e2c19afb6063df578c22baf4e091

Signing certificate SHA-256:
e4ec5da36abf4693834196bc1f2153596c73c42575deb67d28de2213141cbfd8
```

No device installation, commit, push or publication was performed. Install this as an update to the existing app; do not uninstall or clear data.

## Phone acceptance still required

1. Update the existing installation without uninstalling. Confirm one dark launcher entry, retained data and working shortcuts; switch app/OS themes while the app remains open. Existing pinned shortcuts may be cached by the launcher.
2. Issue fresh extension/download/backup/library notifications and inspect both the status-bar stencil and MIUI's app-icon treatment. Previously posted notifications do not retroactively change.
3. Check Videos icon selection/deselection and full-row navigation from each homepage heading.
4. Exercise new, queued, downloading, failed and completed video downloads; quality choice; completed menu and delete confirmation.
5. Select multiple titles across categories; move, mark watched/unwatched, cancel removal and remove with/without downloads. Confirm state after reopening.
6. Test In library tap/long-press, full-screen cover zoom, share, save, custom-cover replacement/deletion and refresh. As with existing cover workflows, custom image files are local and are not embedded in metadata backups.
7. Test brightness/volume gestures, fade, horizontal seek badge, native timeline/buttons, double taps, long-press speed and cancellation in portrait/landscape. Confirm system brightness remains unchanged.
8. While playing, go Home, expand PiP, pause before leaving, close PiP, and disable PiP permission. Check uninterrupted audio/video and the same playback position/session on expansion. Test progressive, HLS, offline and provider-server playback.
9. Refresh both repository lists and update the affected Comics extensions. If an APK still fails, read the displayed status/URL or installer reason.

PiP lifecycle reference: [Android picture-in-picture documentation](https://developer.android.com/develop/ui/views/picture-in-picture).
