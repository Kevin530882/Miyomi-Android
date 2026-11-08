# Installed extensions, notification identity and startup corrections

Version: `0.21.3-miyomi.5`, version code **44**. This follows the video/player update and supersedes the earlier backup and notification limitations in the code-43 handoff.

## Notifications

The blue circular icon in the supplied screenshot is the notification header/app identity at the upper left. The yellow mark on the right was a large notification image and did not replace that identity.

- The application now explicitly uses the Miyomi adaptive icon for both its regular and round icon. A new resource identity avoids continuing to reference the legacy application-icon resource.
- The shared notification builder supplies the Miyomi monochrome small icon by default. Backup/restore notifications explicitly use it too.
- Extra large Miyomi branding images were removed from backup, download and library-update notifications. Functional comic cover/image thumbnails remain.
- Launcher theme aliases, package identity and signing configuration are preserved. The version-code increase makes this a new in-place update.

Android/OEM notification rendering and icon-cache refresh still require verification on the phone. Existing screenshots are evidence of the old behavior, not the rebuilt APK.

## Installed-extension backups

Create backup and Restore backup now have **Installed extensions (APKs)**, enabled by default, including when upgrading old saved option arrays.

Both comic and video extensions are included, whether originally installed as Android packages or privately inside Miyomi. Where several copies exist, the currently preferred highest version is backed up. The backup stores the actual APK, its package/type/version, signing-certificate fingerprints, SHA-256 and known source IDs.

The existing compressed `.tachibk` format is retained. Optional protobuf field 201 contains the small extension manifest and repeated field 202 contains APK bytes. APKs are streamed individually; metadata scans skip the binary content. A temporary snapshot stabilizes each APK while it is copied, then is deleted. The maximum size per APK is 100 MiB.

Restore first restores the selected repositories/preferences, then verifies and installs each embedded APK privately. It requires matching APK bytes, identity and signing certificates, refuses publisher replacement, retains equal/newer existing versions, and reports individual extension failures in the restore log. Source managers reload after the batch. Existing repository/publisher trust and content restrictions remain in force; restoring APK files does not grant new trust.

Old backups are still readable. **They cannot restore APKs that were never included: create a new backup using version 44 with Installed extensions enabled.** Video media downloads are still excluded from backups.

## Startup

The launch theme now uses a transparent icon and the same light/dark background as the drawing view. It no longer displays the completed static logo before the animation. The Canvas/PathMeasure drawing is the first visible logo; it retains the 1200 ms drawing, initialization handshake and fade to the app.

Android's required launch window remains as a matching background while the process starts; it no longer shows a separate static logo. See [Android splash-screen behavior](https://developer.android.com/develop/ui/views/launch/splash-screen).

## Verification

```powershell
. .\.gradle\setup\env.ps1
.\gradlew.bat :app:spotlessCheck :app:testDebugUnitTest :app:assembleDebug --console=plain
```

New regression tests cover embedded APK/library round trips, metadata scans that omit APK bytes, extraction, old backups, truncation, changed identities/digests/certificates, version retention and backup-option compatibility.

Local result: **BUILD SUCCESSFUL in 4m 59s**, formatting passed, **109 tests in 15 suites** with no failures/errors/skips, debug APKs assembled, and `git diff --check` passed. Log: `.gradle/setup/miyomi-backup-branding-build.log`.

APK inspection confirms application `icon` and `roundIcon` both resolve to `mipmap/ic_miyomi`. The packaged launch theme references `ic_miyomi_startup_empty` and `miyomi_startup_background`. The ARM64 APK signature verifies and uses the same certificate recorded for the code-43 package.

Artifact: `app/build/outputs/apk/debug/app-arm64-v8a-debug.apk`, package `app.mihon.dev`, debug version `0.21.3-miyomi.5-8216`, code 44, 68,140,929 bytes. Release artifacts were not rebuilt.

```text
APK SHA-256:
48fc130baa640a4352a021a00660727da8702e8a3489cce5ea7de8e667babb80
Certificate SHA-256:
e4ec5da36abf4693834196bc1f2153596c73c42575deb67d28de2213141cbfd8
```

No Android device was connected during implementation. Actual installation/extension execution from a restored backup, the notification header on the target OEM, and cold-start appearance remain device acceptance checks.
