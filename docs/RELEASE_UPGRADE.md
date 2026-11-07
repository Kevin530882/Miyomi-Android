# Data-preserving local release upgrade

Latest local APK: Miyomi `0.21.3-miyomi.4`, code 43, verified on 2026-11-07 with the same package ID and signing certificate as the previous release. See [icon switching, asset fixes and double-tap seeking](MIYOMI_ICONS_AND_PLAYER.md). Earlier [Miyomi UI notes](MIYOMI_RELEASE.md) and [video UI notes](VIDEO_UI_UPDATE.md) remain available. The completed device installation described below predates these updates.

The installed development app uses `app.mihon.dev`. A normal release uses `app.mihon`, which Android treats as a separate app with separate data. For this device, build a non-debuggable release retaining the installed package ID:

```powershell
. .\.gradle\setup\env.ps1
.\gradlew.bat :app:spotlessCheck :app:assembleRelease -Preplace-debug=true -Pallow-insecure-tls=true --console=plain
```

`replace-debug` only changes the release application ID suffix. It does not enable debugging, disable R8/resource shrinking, change SDK compatibility, or replace signing configuration. Foss/nightly/benchmark keep their explicit suffixes. Omit it for the normal release package ID. The existing TLS compatibility option remains explicitly enabled in this local release; normal builds without it retain their existing behavior.

Before installing, verify the installed APK and replacement have the same signing certificate and package ID. Retain the existing signing key for future updates. Install with `adb install -r`, without uninstalling the existing package or clearing its data.

## Completed on 2026-11-06

- `:app:spotlessCheck :app:assembleRelease` passed in 8m 3s, with the properties above.
- Verified package `app.mihon.dev`, release version `0.21.3`, version code 39, `debuggable=false`, matching SHA-256 signing certificate, and generated `ALLOW_INSECURE_TLS=true`.
- Installed the ARM64 release successfully on the POCO X3 GT, Android 13. The same Android UID (10770) and app data directory were retained. The app launched, retained its source selection, and exposed all seven previously installed extension choices. Startup logs showed no app fatal exception or relevant missing-class/method error.
- No uninstall, data clear, account migration, new extension installation, or source trust change was performed. The development installation was replaced in place; the package ID still ends in `.dev`, but the installed application is a non-debuggable release.
- A stopped-app private-data archive was validated before installation, containing databases, preferences, private extension APKs, files and no-backup data. The final archive contains 13 video title records and 25 episode records, including records generated during checks. The original installed debug APK and an earlier archive were retained as recovery artifacts. Video data is not covered by Mihon's standard comic backup.

Backups are private ignored files under `.gradle/device-backups/20261106-222338/`; `pre-release-private-data.tar` is the final snapshot and `previous-debug.apk` is the previous installed build. They can include account settings; keep them local. This is a recovery snapshot, not a verified cross-package restore mechanism.

Release APKs are under `app/build/outputs/apk/release/`. The installed APK is `app-arm64-v8a-release.apk`; `app-universal-release.apk` includes all configured architectures. Build log: `.gradle/setup/video-release-build.log`.
