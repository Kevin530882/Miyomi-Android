# Miyomi UI release - 2026-11-07

Version `0.21.3-miyomi.2`, version code `41`.

## Changes

- App name is Miyomi. The supplied emblem is traced into Android vector drawables for the launcher, themed icon, splash, More header and notifications. The existing blue launcher circle is retained.
- Browse Videos and Comics show counts of available extension updates on their outer tabs and their inner Extensions tabs. Counts follow the installed and available extension state.
- Video library uses exactly three columns, fills the available page from the top, and shares the comics library's grid spacing and compact cover/title overlay.
- Video source search uses Back and Settings icons, filled tonal Search/Popular/Latest buttons, and vertically centered Previous/count/Next controls.
- Search, popular and latest results use ten entries per app page, except the final partial page. Provider batches are cached and divided or combined without discarding overflow. Pagination reads `1 of 10` when the total is known. Extensions expose only `hasNextPage`, so an undiscovered total uses a lower bound such as `1 of 3+`; the exact total appears after reaching the source's end.
- Saved videos use a filled heart; unsaved videos use an outline heart. Category selection has 48 dp rows, wider label spacing and scrollable dialog content.
- Episode order is ascending by season, then episode. Explicit season metadata and common Season/Episode, S01E01 and 1x01 names are supported. Separate season entries also sort ascending. Resume on the video home uses the same ordering.
- Long detail titles shrink within the cover's height, with ellipsis for titles that still cannot fit. Creator/category rows stay within that same height. The video home heading uses the comics toolbar's title typography.

## Build and update

```powershell
. .\.gradle\setup\env.ps1
.\gradlew.bat :app:spotlessCheck :i18n:spotlessCheck :app:testDebugUnitTest :app:assembleRelease -Preplace-debug=true -Pallow-insecure-tls=true --console=plain
```

This retains the existing local release configuration, including package `app.mihon.dev` and its signing key, R8/resource shrinking, and the explicit TLS compatibility option. That existing option disables HTTPS certificate and hostname verification in the shared client. The application is non-debuggable.

ARM64 update: `app/build/outputs/apk/release/app-arm64-v8a-release.apk`.
All architectures: `app/build/outputs/apk/release/app-universal-release.apk`.

Open the ARM64 APK on the existing POCO installation and choose Update. Keep the existing app installed so Android can retain its data.

## Verification

- Final `:app:spotlessCheck :i18n:spotlessCheck :app:testDebugUnitTest :app:assembleRelease` passed with the properties above: `BUILD SUCCESSFUL in 4m 37s`, 647 actionable tasks.
- All 86 unit tests in 10 suites passed with zero failures, errors or skipped tests. This includes nine new pagination and season-ordering tests.
- APK inspection confirmed label `Miyomi`, package `app.mihon.dev`, version `0.21.3-miyomi.2`, code `41`, ARM64 architecture and `debuggable=false`.
- Both ARM64 and universal APK signatures verify and match the previous release certificate: SHA-256 `e4ec5da36abf4693834196bc1f2153596c73c42575deb67d28de2213141cbfd8`.
- ARM64 APK SHA-256: `3da44502edff927dd9fe1c642ee91176995aaa80033fa04a72c257cc537702a7`.
- Generated release configuration retains `ALLOW_INSECURE_TLS=true`, as in the prior local release.
- The new vector logo was visually inspected in a local render. Both existing launcher background drawables, including the blue rings, have no Git diff.
- `git diff --check` passed. Final build log: `.gradle/setup/miyomi-release-final.log`.
- The build reports existing deprecated API/Gradle usage and a nonfatal Compose widget stack-trace mapping warning.

No phone or ADB access was used for this update; device layout, touch behavior and third-party provider responses require on-device verification. No commit, push or publication was performed.
