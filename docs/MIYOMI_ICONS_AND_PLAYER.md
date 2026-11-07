# Miyomi icons, themes and double-tap seeking

Release: `0.21.3-miyomi.4`, version code `43`.

## Behavior

- Light mode uses yellow artwork with a thin charcoal outline on off-white. Dark mode uses yellow on charcoal. Both launcher variants share a uniform scale, safe-zone padding and a small optical offset for the character's heavier left curve. The play triangle remains hollow.
- Appearance's Light/Dark/System preference updates the home-screen icon through two launcher activity aliases. Light is the sole manifest default. The selected alias is enabled before the other is disabled, using `DONT_KILL_APP`. Failures are caught and logged; foreground entry retries. The real MainActivity remains enabled for notifications, deep links and pinned content shortcuts. Both aliases carry static shortcut metadata.
- System day/night changes are reconciled through the application configuration callback and foreground entry. A stopped process reconciles on its next start. Launchers control when their cached icon refreshes; pinned home-screen entries and refresh timing require testing on the target launcher. Android themed icons use the system's colors.
- The splash uses a square vector viewport with a uniformly scaled rectangular mark, replacing the layer that forced a rectangular drawable into a square. More/About use an untinted Image with ContentScale.Fit and the mark's intrinsic ratio, choosing explicit light/dark artwork from the effective UI configuration.
- Brand notification small icons use a separate white/alpha stencil with transparent padding. Large app notification icons render the matching adaptive drawable into a bitmap, replacing BitmapFactory decoding of XML. Per-title cover artwork and functional warning/download icons are retained. Existing posted notifications refresh their artwork when posted again.
- Double-tapping the video surface's left half rewinds 5 seconds; the right half advances 15 seconds. Seeks clamp to zero and the known duration, and unavailable/non-seekable media ignore the gesture. A brief label confirms each seek. Single taps toggle playback controls; buttons and the scrubber keep their normal touch dispatch. Controller rewind/forward buttons use the same 5/15-second increments.

## Build

```powershell
. .\.gradle\setup\env.ps1
.\gradlew.bat :app:spotlessCheck :app:testDebugUnitTest :app:assembleRelease -Preplace-debug=true -Pallow-insecure-tls=true --console=plain
```

The release retains package `app.mihon.dev`, the existing signing key and the previous explicit local TLS option. That option disables HTTPS certificate and hostname verification in the shared client. Release optimization/resource shrinking stay enabled and debugging stays disabled.

ARM64 output: `app/build/outputs/apk/release/app-arm64-v8a-release.apk`.
Universal output: `app/build/outputs/apk/release/app-universal-release.apk`.

## Verification

- `:app:spotlessCheck :app:testDebugUnitTest :app:assembleRelease` passed with the properties above: `BUILD SUCCESSFUL in 4m 44s`, 641 actionable tasks.
- All 96 tests across 12 suites passed with zero failures, errors or skips. Ten new tests cover theme resolution, default aliases, idempotence, enable-before-disable ordering, failure recovery, exact seek increments, boundaries and unknown duration.
- Packaged ARM64 manifest inspection confirmed Miyomi, `app.mihon.dev`, code `43`, version `0.21.3-miyomi.4`, `debuggable=false`, two MAIN/LAUNCHER aliases with only Light enabled by default, and shortcut metadata on both aliases.
- Packaged resources retain the light/dark adaptive icons, white-only stencil, square splash and the DoubleTapPlayerView layout. The launcher artwork was visually inspected in a local circular-mask render; matching transforms, fixed palettes, transparent triangle and stencil constraints were checked against the source XML.
- ARM64 and universal APK signatures verify and match the prior release's SHA-256 certificate: `e4ec5da36abf4693834196bc1f2153596c73c42575deb67d28de2213141cbfd8`.
- ARM64 APK SHA-256: `1197d9348e00a369cfa743a6dd7712cce61bc27390e344dfe88a928ec54f0414`.
- Generated release configuration retains `ALLOW_INSECURE_TLS=true`. `git diff --check` passed. The existing nonfatal Compose widget stack-trace mapping warning remains.
- Final build log: `.gradle/setup/miyomi-icons-release-final.log`. Icon preview: `.gradle/setup/miyomi-final-icons-preview.png`.

No phone/ADB interaction was used. Launcher refresh, pinned entries, notification rendering and actual touch behavior remain unverified on the target phone. No commit, push or publication was performed.

Phone acceptance checks:

1. Update the existing app and launch it. Switch Appearance between Light and Dark, including opposite to the phone's system theme. Confirm exactly one app-drawer entry and the matching icon after the launcher refreshes.
2. Select System and change the phone's day/night mode. Repeat after force-stopping and reopening the app. Verify a cold splash is proportional, More stays yellow, and long-press shortcuts and an existing pinned content shortcut still open the right screen.
3. Trigger a fresh backup/download/library-update notification. Check the white status-bar stencil and the new app artwork. Notification cover thumbnails should still show their comic's cover.
4. Play a seekable video. Double-tap each half with controls shown and hidden, in portrait and fullscreen. Check -5/+15 seconds near both ends, repeated seeks, single-tap control visibility, scrubber, pause, stream/quality controls and an available live/non-seekable stream.

## Android references

- [Activity aliases](https://developer.android.com/guide/topics/manifest/activity-alias-element)
- [Static shortcut metadata on aliases](https://developer.android.com/develop/ui/compose/system/shortcuts/creating-shortcuts)
- [PackageManager component state API](https://developer.android.com/reference/android/content/pm/PackageManager#setComponentEnabledSetting(android.content.ComponentName,int,int))
- [Media3 1.5.1 PlayerView click handling](https://github.com/androidx/media/blob/1.5.1/libraries/ui/src/main/java/androidx/media3/ui/PlayerView.java)
