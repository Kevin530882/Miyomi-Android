# Miyomi UI parity and unified management

Release target: **0.21.3-miyomi.7 / code 46**, 2026-11-09 (Asia/Manila).

## Behavior

- Video Browse has Sources, Extensions and Migrate. Its global search queries installed enabled video sources concurrently (up to four requests at once, with independent 30-second request timeouts). Extension search is a separate local field. Source/language visibility is managed with the toolbar filter. Sources retain pinning and latest navigation.
- Extensions refresh with a swipe down. Available packages have install and source-website icons. Installed packages expose their source preferences and uninstall action through extension settings.
- Migration searches other sources and confirms progress, categories, tracking and copy/replace options. Episode matches use names or unambiguous season/episode numbers. The target is refreshed before a transaction transfers state. When migrating an episode-bearing title to a season collection, users choose the matching target season first. Replacing removes the original's library membership; its records, history and downloaded media remain. Downloaded files are not reassigned to the new source. Resume position and completion migrate; viewing-time counters and history stay with the episode actually played, so migration does not count the same viewing minutes twice. Video episode/completion statistics count library entries; lifetime viewing time also includes retained history outside the library.
- More removes Downloaded only, Support us, About and Help. The removed global Downloaded-only flag is cleared on startup so an existing installation cannot remain trapped in that mode. History has an icon and a back arrow. Comic and video history interleave by date in one searchable feed. Clearing video history preserves playback progress. Incognito playback does not record progress/history or send tracking updates.
- Statistics combine library counts, completed titles and reading/viewing duration in the overview, followed by separate video and comic detail statistics. Video downloads appear in the same queue as comics, with individual pause/resume/retry/cancel controls and shared pause/resume/cancel-all actions. More's queue count includes both media types.
- Categories has Videos and Comics tabs. Video categories can be created, renamed and deleted. Default is the system fallback and is excluded from category selection checkboxes. Renaming/deleting preserves library membership and watch progress.
- My Library stays within the Videos tab, keeping the bottom navigation visible. Video accents follow the selected app theme. Library and details toolbars order Search, Filter, Refresh. Library filters select a source and title sorting; details filter watched/downloaded episodes.
- Playback covers the full display, including the cutout/status-bar region. The Videos homepage keeps its own status-bar protection.
- About uses native privacy and changelog pages and removes social links. Existing Mihon documentation/help links route to bundled Miyomi guides, including storage, tracking and migration. Package IDs, source API names and serialized compatibility identifiers remain stable. Upstream licensing/attribution remains in the source and license screens.
- Video operation failures and comic extension loading failures use transient toasts. Existing comic snackbars remain. Crash recovery keeps restart/log-export controls without displaying raw exceptions. Confirmation and configuration dialogs remain available.

## Data upgrade and backup

`video_media.db` upgrades from schema 1 to 2 without dropping records. Existing video assignments become editable category rows; legacy Movies/TV assignments normalize to Movie/Series. New installs start with Default only. Removing a category moves otherwise uncategorized titles to Default.

Schema 1 never stored playback dates. Existing episodes with progress, viewing time or watched status enter the timeline with the **upgrade time**. This is a fallback date, not a recovered historical viewing date. New playback records actual timestamps.

Video backup payload version 2 includes custom category definitions and history timestamps, including unused category definitions. Version 1 payloads still restore. History-disabled backups omit timestamps and viewing time. When categories are excluded, new restored titles explicitly use Default, and existing titles keep their current categories. Existing optional protobuf field 200 remains unchanged. Private compiled extension packages and media files are not embedded in metadata backups.

## Compiled extension contract

APK signatures/manifests continue to work unchanged. A ZIP wrapper containing one APK is unpacked into staging and uses that APK's normal identity/signature checks; multiple APKs and oversized expanded payloads are rejected. Comic and video repositories can additionally list `.jar`, `.dex` and `.zip` executables. JAR/ZIP files must contain Android `classes.dex`; ordinary Java `.class` JARs and arbitrary source archives are not Android extensions. These packages cannot supply APK Android resources through PackageManager.

For JSON/protobuf v2 listings:

```json
{
  "entryClasses": ["example.extension.SourceFactory"],
  "resources": {
    "packageUrl": "https://publisher.example/extension.jar",
    "iconUrl": "https://publisher.example/icon.png",
    "sha256": "<64 hex characters for the executable>",
    "signingCertificate": "<base64 DER X.509 publisher certificate>",
    "packageSignature": "<base64 detached signature>"
  }
}
```

`apkUrl`, `packageUrl`, `jarUrl`, `dexUrl` and `zipUrl` are aliases for the download URL. The normal package name, name, API version, version code/name, content warning and source listing fields still apply. Legacy JSON indexes support `entryClasses`, `sha256`, `signingCertificate` and `packageSignature` alongside their existing `apk` filename field. Protobuf adds extension field 10 for entry classes and resource fields 3/4/5 for hash/certificate/signature.

The certificate's SHA-256 fingerprint must equal the already trusted repository signing key. Sign the UTF-8 bytes of these newline-separated fields with SHA256withRSA or SHA256withECDSA, with **no final newline**:

```text
Miyomi extension v1
<package name>
<decimal version code>
<API as Double.toString, e.g. 17.0 or 1.4>
<fully qualified entry classes separated by semicolons>
<lowercase executable SHA-256>
<content warning ordinal: SAFE=0, MIXED=1, NSFW=2>
```

Installation verifies the executable, signed identity and entry points before committing a read-only payload. Publisher replacement and version downgrades are rejected. Installed compiled metadata is verified again before loading. Comic entry classes implement Source/SourceFactory; video entry classes implement AnimeSource/AnimeSourceFactory. A repository needs this metadata to distribute a raw DEX: executable bytes alone do not identify the extension's entry class or trusted publisher.

## Verification

Run from the workspace after `. .\.gradle\setup\env.ps1`:

```powershell
.\gradlew.bat :app:spotlessCheck :data:spotlessCheck :domain:spotlessCheck :i18n:spotlessCheck :core:common:spotlessCheck :icons:material-symbols:spotlessCheck :app:testDebugUnitTest :app:assembleRelease -Preplace-debug=true -Pallow-insecure-tls=true --console=plain
```

The requested release opts into the existing insecure shared-client TLS setting. `-Preplace-debug=true` retains the existing `app.mihon.dev` update package and signing configuration. No debug APK is needed.

Device acceptance still needs: updating a real populated schema-1 installation; category deletion while its library tab is selected; source/global search cancellation and partial failures; migration across real providers (including season numbering); mixed queue controls after process restart; native guide links; theme changes; cutouts/rotation/PiP; and loading signed compiled fixtures on Android. The repository exposes unit tests through the debug variant; running them does not assemble a debug APK. Pure unit tests and APK packaging do not establish these device results.

Android references: [dynamic class loading](https://developer.android.com/reference/dalvik/system/DexClassLoader), [display cutouts](https://developer.android.com/develop/ui/views/layout/display-cutout).

## Verified release evidence

The final build completed successfully on 2026-11-09: **4 minutes, 673 tasks**. All six requested module formatting checks passed. The unit-test report contains **123 tests in 22 suites, zero failures, errors or skips**. No debug APK was assembled.

The packaged ARM64 manifest reports **Miyomi**, `app.mihon.dev`, version **0.21.3-miyomi.7 / 46**, ARM64 only, and **not debuggable**. R8 and resource shrinking ran. The generated release configuration confirms `ALLOW_INSECURE_TLS = true`.

| Artifact | Bytes | SHA-256 |
| --- | ---: | --- |
| `app/build/outputs/apk/release/app-arm64-v8a-release.apk` | 40,334,529 | `883ebea18989b97b4ace9a3f2be8b397802cca7f8e94a1c64735edd2d11cba10` |
| `app/build/outputs/apk/release/app-universal-release.apk` | 113,231,970 | `8cb86ff689ab72fe2c8a279c1bd7450b6b889d6fe9dd40b6de643229b2187e17` |

`apksigner verify` passed for the ARM64 APK. Its signing-certificate SHA-256 is unchanged from the pre-change local release:

```text
e4ec5da36abf4693834196bc1f2153596c73c42575deb67d28de2213141cbfd8
```

Local evidence: `.gradle/setup/miyomi-parity-final-check.log`, `app/build/test-results/testDebugUnitTest/`, and `app/build/outputs/apk/release/output-metadata.json`. `git diff --check` passes. Changes remain uncommitted on `main`; no push, publication or device installation was performed. The device acceptance checks above remain outstanding.
