# Miyomi Round 4: implementation and evidence

Date: 2026-11-13, Asia/Manila. Base checkout: `447d157e3`. Changes are local; no commit, push, publication, installation, uninstall, or device data clearing was performed.

## Package rename requested during implementation

The user confirmed they have backed up their data and requested the Miyomi application identity. The base application ID is now **`app.miyomi`**; `-Preplace-debug=true` builds **`app.miyomi.dev`**. The Gradle project is named `Miyomi`. This supersedes Round 4's original requirement to install over the existing `app.mihon.dev` application: Android treats the renamed package as a separate installation. Restore the backup into the new application and verify it before removing the old application. Storage access grants and credentials belonging to the old application's sandbox are not transferred automatically.

Kotlin/resource namespaces and extension ABI names remain compatible. The Comick OAuth redirect `app.mihon://comick-auth` is a registered third-party client contract, not the application's Android identity, and is retained. Upstream Firebase configuration and its production-package allowlist are also retained; this local build disables telemetry. Historical reports keep their original package IDs as evidence.

## Reference images

All eight attached files were opened. Their actual file order is U1, U2, B2, B1, N1, G1, X1, X2, rather than the reference-label order in the request.

| Label | Filename prefix | Observed evidence |
| --- | --- | --- |
| X1 | `acea2253` | Comics search `madara`; Madara Scans 1.6.7 and MadaraDex 1.6.63 both show "Downloaded APK has a different package name" and Retry. |
| X2 | `7b832c71` | Three Comics updates pending; Asura Scans 1.6.71 shows "Couldn't find meta-data for provider with authority app.mihon.provider"; Comic Asura 1.6.6 and Madara Scans 1.6.6 are also pending. |
| G1 | `a974622f` | Three inline Game of Thrones season rows with identical names/covers; expanded row shows "Season belongs to another series" and Retry. |
| N1 | `aa66d416` | Video progress notification includes the old title wording, progress 4 / 26, progress bar, and Cancel; separate new-chapter notification. |
| B1 | `8ee44304` | Videos chip and Extensions tab both show 1; failed Anikoto appears above Installed with an info icon; loaded Videos extensions show Private. |
| B2 | `a5184906` | Anikoto package `eu.kanade.tachiyomi.animeextension.all.anikoto`, displayed version 74, Multi, Private; truncated generic load-error toast. |
| U1 | `703e0064` | Video updates selected, no per-tab count badges. |
| U2 | `a02a5f2b` | Comic updates selected, no per-tab count badges. |

## 15.1 Comics installation and update investigation

### Evidence and limits

The FileProvider failure mechanism is established: requesting `app.mihon.provider` cannot resolve the manifest authority `app.mihon.dev.provider` of a dev installation. There is only one `FileProvider.getUriForFile` call in the project, in `FileExtensions.getUriCompat`; installation, application updates, sharing, backup/export, and other file callers use that helper. The manifest declares `${applicationId}.provider`.

However, this checkout already contained the runtime-authority correction from `447d157e3`. The old helper used `BuildConfig.APPLICATION_ID`, not a literal `app.mihon.provider`. `dfb3091e3` retained that build-time dependency; `6243e110d` introduced the release/dev replacement option. The exact build operation or installed binary that produced the stale authority cannot be identified without the screenshot APK or device logs. Do not describe those commits as proven introducers of a literal hard-coded authority.

An intermediate cached build had generated `BuildConfig.APPLICATION_ID = app.miyomi` while its packaged application and provider used `app.miyomi.dev`. After clearing app outputs and disabling the build cache, the generated constant correctly became `app.miyomi.dev`. This demonstrates a stale-build-artifact risk in this environment, not a general defect in Android's generated constant or proof of what produced the screenshot APK. The runtime helper avoids depending on that constant for provider identity.

**The original X1 package mismatch has not been reproduced or conclusively explained.** Its strict check was introduced in `9bf71ccff`; that identifies the origin of the error message, not proof that the check is wrong. The expected value is the listing's package name, and the actual value is Android's parsed APK package name. Signature conflicts cannot produce this particular check failure, and an earlier installed copy is not needed to reach it.

Fresh public downloads are retained in ignored `.gradle/round4-extension-evidence/`. `aapt2 dump badging` confirmed these index-to-APK matches:

| Entry | Package suffix | Version name | Version code | Release asset |
| --- | --- | --- | --- | --- |
| Asura Scans | `extension.en.asurascans` | 1.6.72 | 106072 | `tachiyomi-en.asurascans-v1.6.72.apk` |
| Comic Asura | `extension.en.comicasura` | 1.6.7 | 106007 | `tachiyomi-en.comicasura-v1.6.7.apk` |
| Madara Scans | `extension.en.madarascans` | 1.6.7 | 106007 | `tachiyomi-en.madarascans-v1.6.7.apk` |

All packages have the full prefix `eu.kanade.tachiyomi.`. All three assets come from Keiyoushi release `d0478bb`; `apksigner verify --print-certs` verified each against the index certificate fingerprint `9add655a78e96c4ec7a53ef89dccb557cb5d767489fac5e785d671a5a75d4da2`. The [repository metadata](https://raw.githubusercontent.com/keiyoushi/extensions/repo/repo.json) points to the modern protobuf index. Current data matches; this does not prove the bytes served at the time of the screenshots matched.

| Hypothesis | Result |
| --- | --- |
| H1, stale FileProvider authority | Confirmed failure mechanism from X2; runtime builder already fixed in the base checkout. Added diagnostics and debug resolver check. Exact original binary/introducing build remains unavailable. |
| H2, APK mistaken for ZIP/JAR/DEX | Rejected as the cause of X1: ZIP unwrapping checked the URL suffix, not APK ZIP magic. Found and removed the separate unsafe network fallback to compiled installation when APK parsing returned null. |
| H3, wrong index field or content prefix | Rejected for the inspected mappings and current three entries: index package is mapped directly and compared exactly. Content-type validation is separate. |
| H4, incorrect normalized APK URL | Rejected for the current entries: downloaded the exact modern release URLs and verified the resulting APKs. |
| H5, index/APK mismatch | Rejected for today's three public artifacts; historical screenshot responses remain unknown. |
| H6, different installation paths | Confirmed: Videos uses app-private files; Comics follows the selected installer, with private updates kept private. |

### Pipeline comparison

| Stage | Comics | Videos |
| --- | --- | --- |
| Repository | Comic protobuf/modern JSON wire format or legacy JSON array | Separate video protobuf decoder, including its different source-field numbers; modern/legacy JSON |
| Download URL | Modern absolute asset URL; legacy `base/apk/filename`; shared GitHub raw-URL conversion | Same URL layouts and helper |
| Download | Unique `.apk` file in app cache; bounded 100 MB transfer | Mutex-protected `.part` file in private extension directory; bounded 100 MB transfer |
| Verification | Exact package, comic manifest feature, trusted repository certificate; optional size/checksum; compiled replacement checks | Exact package, video manifest feature, exact index version, trusted repository certificate, supported library, downgrade/replacement checks; optional size/checksum |
| Installer | Legacy, PackageInstaller, Shizuku, or Private preference; MIUI defaults to Legacy; existing private copies stay private | App-private installer by design, independent of the Comics preference |
| Provider | System paths obtain a URI through the shared FileProvider helper | No FileProvider or Android installer involved |
| Load | `ExtensionLoader`, with loaded/not-loaded states and installation broadcasts | `VideoExtensionManager`, private `.ext` files plus shared installed APK discovery, cached class loaders |
| User file import | Explicit local input may unwrap a ZIP or use signed compiled-package metadata | Same explicit import boundary; existing package/signature requirements retained |

The custom compiled-package support originated in `3d594eddf`; file-picker integration followed in `7d138c625`. They did not change the normal `.apk` package field into a video-prefixed value. Network downloads now never enter the JAR/DEX/ZIP import fallback; a null Android APK parse produces its own invalid-APK error. The exact mismatch and wrong-content-type errors remain separate and strict.

### Diagnostics and installer decision

`MiyomiExt` DEBUG diagnostics include extension/index identity, version, sanitized download URL, system/private installer selection, response content type, app-relative file path/name/size/eight leading bytes, expected/actual APK packages, and FileProvider authority/runtime ID/resolution. Credentials, URL queries/fragments, absolute user-profile paths, and source exception messages are not logged by the new diagnostics. Normal release logging is limited to minimal failure identities and exception types.

Enable capture on a release build, reproduce the operation, then disable it:

```powershell
adb shell setprop log.tag.MiyomiExt DEBUG
adb logcat -s MiyomiExt:D '*:S'
adb shell setprop log.tag.MiyomiExt INFO
```

The authority builder uses the runtime package name; debug builds check that the provider resolves before making the URI. It automatically covers `app.miyomi`, dev, nightly, foss, benchmark, and legacy IDs used in the regression test.

**Recommendation: retain the Comics installer choice.** Upstream private support remains available, but the provider issue has a direct shared-helper fix. There is no evidence that system installation is inherently unreliable enough to justify silently moving Comics to private storage. Actual system-installer and retry acceptance still requires a phone.

Tests cover authority variants, matching/mismatched/null APK identities, wrong media kind, and the network/user-import boundary even with ZIP magic bytes.

## 15.2 Repository formats and compatibility

Shared repository support accepts a full `index.min.json`, `index.json`, `repo.json`, or `index.pb` URL; raw base URLs with or without a trailing slash; GitHub repository pages resolved through their actual default branch; and named `/tree/branch` URLs. Repository identity is normalized by base, while the stored index URL retains its actual format. Duplicate detection uses that normalized identity. Additions fetch and validate the listing before saving. Typed UI errors distinguish network, 404, invalid JSON, empty index, unsupported content, and duplicates.

Existing modern JSON, protobuf, gzip, legacy metadata redirection, and different Comics/Videos protobuf layouts remain. Format sniffing preserves protobuf's leading `0x0a` field tag instead of mistaking it for removable JSON whitespace. JSON arrays are decoded entry by entry with unknown fields ignored; missing optional fields are accepted; malformed entries are skipped with their ordinal only logged. Source IDs are decoded as Long directly from strings or integer tokens, including values above 2^53. Site URLs are not required to be valid websites just to list an entry. Explicit icons override the conventional `icon/package.png` path. Optional SHA-256 and size fields are checked before installation.

Repositories with only an array and no `repo.json` can derive their publisher fingerprint from the first APK, for user trust, instead of requiring metadata particular to one publisher. APK signatures remain checked against that trusted fingerprint; unknown repository formats and unsigned packages are not accepted indiscriminately.

Comics and Videos package prefixes are filtered into their own content lists. A repository containing only the other media kind produces an offer to add it to the correct list. Display names remove the Aniyomi/Tachiyomi prefix. Separate repository listings retain their publisher name; updates prefer the recorded installation repository among compatible, correctly signed listings, falling back to the newest eligible listing when no origin was recorded. Existing installations have no reconstructable historical origin and use that fallback until a subsequent installation records one.

### SalmanBappi and Anikoto evidence

The live [SalmanBappi index](https://raw.githubusercontent.com/salmanbappi/extensions-repo/main/index.min.json) differs materially from the supplied older snapshot: this run fetched **99 entries, all declared library 16**, with string source IDs. None carried the optional icon/size/SHA-256 fields. Numeric-ID, optional-field, and malformed-entry behavior is covered with fixtures rather than claimed as present in that live response.

The current Anikoto entry is `aniyomi-all.anikoto-v16.74.apk`, version **16.74**, code **74**. Its downloaded APK has the same package/version/code; its manifest declares `tachiyomi.animeextension`, library **16**, entry class `.Anikoto`, and min SDK **24**. Its signing fingerprint matches repository metadata: `c7ebe223044970f2f9738f600dc25c180d3ed03994e088aaf5709338c57b93af`.

The app already accepts libraries **14, 16, and 17**. The ported source API includes legacy episode methods, library-16 hoster/video APIs, and library-17 combined episode/season update APIs. No range widening was needed. Unsupported versions remain listed with a specific Incompatible reason and no Install action and are excluded from updates. There are no declared-library incompatibilities among the current 99 entries; this is not proof that every extension executes successfully on a phone.

The complete old APK error text was **"Extension could not be loaded. Update its package or check the repository."** It came from a catch-all in `VideoExtensionManager.loadExtensions`; a separate compiled-package catch had similar wording. The failed APK object discarded `versionName`, so details displayed `versionCode` (74) as a fallback. Therefore **the screenshot's 74 does not prove it lacked a library-version prefix or was a different build**. Today's verified APK is compatible by declared API, metadata, signature, and min SDK. Its actual original device-side load exception is unavailable and remains unproven.

Failures now retain version/signature information, distinguish known metadata/trust/library/SDK/content-filter errors from class-loading failures, and show the safe root exception class for class-load errors. Details keeps the error visible and offers package-level Retry and compatible Reinstall from repository; no downgrade is enabled. Runtime Anikoto class instantiation still needs device verification.

Tests cover exact large IDs, optional fields, malformed-entry isolation, URL forms/default/named branches, media mismatch, supported/unsupported library declarations, and protobuf/JSON format detection.

## 15.3 Browse indicators

Videos counted any newer listing, including failed installed extensions, in multiple separate UI expressions. Comics persisted a count including not-loaded extensions; the Browse navigation badge read only that Comics preference. These definitions could disagree with the actual update section.

The managers now derive eligible updates from successfully loaded, nonobsolete installed extensions with a newer compatible, correctly signed repository version. The Videos chip, Extensions tab, pending group, and Update all use that same manager result. Comics' displays use the manager's derived count, and its legacy persisted mirror is recomputed for existing consumers. The navigation badge combines the two manager results. Startup, repository refresh, successful install/update, and uninstall update the corresponding flows. Failed extensions remain under Not loaded and do not contribute to counts. Eligibility and origin preference have unit coverage.

## 15.4 Seasons

The reproducible code defect was introduced by the inline-season work in `447d157e3`: a linked season could inherit `fetchType = Seasons` from source metadata, enter the parent-series refresh branch, fetch sibling seasons, and trip the ownership guard because those siblings belong to the original parent. A regression fixture returns series metadata for a linked same-name/same-cover child and verifies that only that child's episode API is called.

Linked children are now leaves regardless of inherited fetch type, and requests and refreshed children use Episodes. Source/URL and stored parent identity establish ownership; names and artwork never do. A matching stored parent URL can reconcile a stale numeric parent link. Genuine cross-series/source relationships still fail before episode syncing; the relationship transaction rolls back on failure and existing episodes/progress are not deleted. Retry continues to target only its selected child.

Ambiguous, blank, duplicate, or series-equal labels display Season N using the stored watching order, independently of reversed display order. Distinct source names such as Part 3 are retained. Existing databases and backups continue through the same parent/source identity reconciliation; there is no ID renumbering or database-version bump in this round.

Real Lupin, Movy Game of Thrones, older-library, and never-opened-title behavior was not exercised on a phone. The regression and existing season/cache/view-model tests are the executable evidence available here.

## 15.5 Details back-to-top

Both Comic layouts and Video details reuse `BackToTopButton` through `DetailsFloatingActions`. The stack aligns to the end with a 12dp gap above Start/Resume; Scaffold places it above selection bars and navigation insets. The existing scroll threshold, theme colors, circular appearance, animation, and long-list scroll behavior are reused. The large Comic layout also returns its separately scrollable cover/header panel to the top. Expanded Video seasons remain part of the same lazy list.

## 15.6 Updates indicators

Both labels reuse the shared `TabText` badge styling. Their counts come from unfiltered update arrival/fetch times, independently of watched/read, dimming, and display filters; the count source is not the visible 500-row window. Each tab has its own persisted last-seen time. A resumed, selected tab hides its badge; leaving/pausing records arrivals during the visit as seen. Counts greater than 99 show 99+. The existing navigation-count preference still works and is combined with the new per-media counts.

Assumption: new per-tab tracking begins when this version first initializes it, because older versions stored no per-tab seen timestamps. The pre-existing navigation counter is retained rather than discarded.

## 15.7 Notification titles

Ongoing titles are string resources: Updating video library and Updating comic library. Whole-library and category updates share the corresponding notifier. Video progress count, progress bar, title text, and Cancel remain; Comics' existing progress/title-content behavior remains. Notification IDs remain distinct (`-801` Video progress and `-101` Comics progress). Channel IDs are unchanged. The shared progress channel already has a generic Progress display name, so it did not require a media-specific rename.

## Storage and migrations

- New **`updates_seen` preference migration 0 -> 1** initializes separate Video and Comic timestamps once; it does not rewrite library records.
- Additive repository-origin preferences default to unknown for older installations; successful installations record package/version/repository identity. No existing origin or user records are deleted or guessed.
- **No new SQL schema migration.** `video_media.db` remains version 6 and the Comics database is unchanged. Earlier version migrations remain intact: 1->2 category/history creation; 2->3 category position; 3->4 parity/bookmark-related columns; 4->5 episode ordering; 5->6 parent/season order/content initialization. Existing backup formats and title/episode IDs are retained.
- The separately authorized application-ID rename requires restoring the user's backup into the new Android sandbox. It cannot automatically migrate old private storage across different Android application identities. Device restore/download access remains an acceptance check.

## Verification

Final release packaging and lint completed successfully on the final source. Source review, public artifact inspection, unit tests, lint, and device behavior are separate evidence classes.

| Executed check | Result |
| --- | --- |
| App unit tests | 186 tests / 38 suites, zero failures, errors, or skips |
| Domain unit tests | 93 tests / 5 suites, zero failures, errors, or skips |
| Common unit tests | 22 tests / 1 suite, zero failures, errors, or skips |
| Total | **301 tests / 44 suites passed** |
| Formatting | App, data, domain, and presentation-core Spotless checks passed |
| Release packaging | `:app:assembleRelease` passed; all ABI splits and universal APK generated |
| Release lint | **Zero Error/Fatal findings**; 240 warnings and one hint remain |
| APK inspection | `aapt2` verified package/version/SDK/provider; `apksigner verify --print-certs` passed |
| Source hygiene | `git diff --check` passed |
| Knowledge graph | `graphify update .` passed, AST only: 12,094 nodes / 35,627 edges |

New test classes are `ExtensionImportRoutingTest`, `ExtensionUpdateEligibilityTest`, `RepositoryIndexTest`, `RepositoryUrlFormsTest`, and `UpdatesIndicatorsTest`. Existing authority/identity, installer, repository URL/integration, follow-up, and season/library tests were expanded or updated. URL-addition tests use intercepted HTTP fixtures; they do not represent taps through the Android repository dialog.

Build setup and checks used:

```powershell
. .\.gradle\setup\env.ps1
.\gradlew.bat :domain:testDebugUnitTest :core:common:testDebugUnitTest :app:spotlessCheck :data:spotlessCheck :domain:spotlessCheck :presentation-core:spotlessCheck --console=plain
.\gradlew.bat :app:clean --no-build-cache --console=plain
.\gradlew.bat :app:spotlessCheck :app:testDebugUnitTest :app:lintRelease :app:assembleRelease -Preplace-debug=true --no-build-cache --console=plain
.\gradlew.bat :app:assembleRelease :app:lintRelease -Preplace-debug=true --no-build-cache --max-workers=1 --stacktrace --console=plain
```

The app tests in the combined invocation passed, but parallel APK-split packaging failed. The final one-worker invocation completed packaging and lint successfully in 9m 3s without further source changes. Earlier incremental resource processing referenced a missing generated `.flat` file; app-only cleanup and disabling the build cache regenerated it. Clean and build were separated because a combined invocation let generated-resource tasks write during cleanup. The first lint report also identified one configuration-unaware toast string lookup; that was corrected before these final checks.

Build logs are retained in ignored `.gradle/round4-module-checks.log`, `.gradle/round4-app-clean.log`, `.gradle/round4-release-final.log`, and `.gradle/round4-package-final.log`. The final lint report is `app/build/reports/lint-results-release.html` (with XML and SARIF alongside it).

### Release artifact

- ARM64 APK: `app/build/outputs/apk/release/app-arm64-v8a-release.apk`
- Application ID: **`app.miyomi.dev`**; version **52 / 0.21.3-miyomi.13**.
- FileProvider: **`app.miyomi.dev.provider`**, confirmed in the packaged manifest.
- Minimum Android API 26; target API 36; release build is not debuggable, with R8 and resource shrinking enabled.
- Size: **40,507,377 bytes**.
- SHA-256: **`24dd42e40e8b64ad85d037779cac64235f06e4af1de87f82935d2f4eba8af6fe`**.
- Signing certificate SHA-256: `714009e3910def6c244217be894d3ea4613e89ea02f5cf11f362efb00cd8686e`, the same local Android Debug certificate as the saved previous release. This describes the signing key; the APK build type is release.
- The saved previous artifact is version 51 / `0.21.3-miyomi.12`, package `app.mihon.dev`. Matching signatures do not make differently named Android packages an in-place update.

### Acceptance boundary

| Section | Executed evidence | Device checks still outstanding |
| --- | --- | --- |
| 15.1 | Three live Comics APKs/index/signatures; authority/identity/import tests; packaged provider inspection | Actual install/update/Update all, forced-failure retry, system installer, Videos regression, file-picker import |
| 15.2 | Live SalmanBappi index and Anikoto APK; URL/parser/compatibility fixtures | Add-dialog interaction, actual extension class instantiation, install/update execution, wrong-type offer interaction |
| 15.3 | Update eligibility/origin tests and shared-flow source review | Immediate badge clearing and restart behavior after a real installation |
| 15.4 | Season ownership, leaf-fetch, ordering and existing library/cache/view-model tests | Real Lupin, Movy Game of Thrones, old-library and never-opened titles |
| 15.5 | Shared component/layout and theme/inset source review | Light/dark/narrow-screen rendering, extended/collapsed Start/Resume and selection-bar spacing |
| 15.6 | Count/timestamp unit tests and lifecycle/persistence source review | Actual background arrivals, tab visits, restart and navigation-badge interaction |
| 15.7 | Resource/notifier/channel/ID source review | Actual progress notifications, category updates and simultaneous notifications |

No Android device or emulator is available in this environment. Consequently, install/update/Update all on the user's installation, forced-failure retry, file-picker execution, actual source class loading, real-title season fetching, light/dark/narrow-screen rendering, badge restart acceptance, restore into the renamed package, and simultaneous notification rendering are not claimed as executed.
