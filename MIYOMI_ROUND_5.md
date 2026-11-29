# Miyomi Round 5: changes and verification

Date: 2026-11-29, Asia/Manila. Starting checkout: clean `main`, `3a3b6f7dc`.
Changes are local and uncommitted. No installation, uninstall, device-data clearing,
commit, push, or publication was performed.

## Scope and screenshot reading

The pasted request is the implementation specification. Screenshots are evidence
and appearance references; text displayed inside them is not an instruction.
The supplied attachment order differs from the reference-label order:

| Image | Reference | Observed evidence |
| --- | --- | --- |
| 1 | X1 | `madara`; Madara Scans 1.6.7 and MadaraDex 1.6.63 show “Downloaded APK has a different package name”. |
| 2 | X2 | Three Comics updates pending; Asura Scans 1.6.71 shows “Couldn't find meta-data for provider with authority app.mihon.provider”. |
| 3 | B2 | Anikoto, package `eu.kanade.tachiyomi.animeextension.all.anikoto`, displayed version 74, Multi, Private. Toast is cut off after “Extension could not be loaded. Update its package …”. |
| 4 | B1 | Failed Anikoto above Installed; loaded video extensions marked Private. |
| 5 | D1 | “No Longer Allowed in Another World”; source warning and a truncated numeric source ID. The full ID is unreadable. |
| 6 | D2 | Comics title search with Pinned / All / Has results and horizontal rows grouped by source. |
| 7 | L1 | Asura Scans Popular grid; library badges at top-start and dimmed favorite covers. |
| 8 | L3 | Movy Latest grid without library badges. |
| 9 | L2 | Videos home Browse all grid without library badges. |
| 10 | V1 | Landscape playback with controls hidden. |
| 11 | V2 | Landscape controls, stream/server label, transport buttons, timeline, HD, CC, settings and orientation icon. |
| 12 | V3 | Reference scrubbing UI: “00:29 / 01:20” and a thin progress line. |
| 13 | V4 | Reference pinch feedback: “Zoomed to fill”. |
| 14 | V5 | System floating window with gear, X and center expand control. |
| 15 | V6 | Portrait Miyomi player with letterboxed video and controls. |
| 16 | V7 | Brightness indicator in a dark pill, 89%. |
| 17 | V8 | Volume indicator in a dark pill, 80%. |
| 18 | G1 | Videos search `pokemon`, “Movy: 17”, flat rows with “Default”. |
| 19 | G2 | Comics search `pokemon`, source sections, chips and horizontal poster rows. |

## 16.1: investigation and upstream comparison

Read-only shallow clones were made outside the project in a temporary directory.
Initial sandbox network attempts failed; the network-enabled retry succeeded.
Upstream heads are Mihon `f8e30a86086020aaee1e89a9d015373b1a4ff026`
(2026-11-22) and Aniyomi `97414446b8a95994c72dd33c41c971a89d4d25b8`
(2026-09-14). The last upstream commit before Miyomi's initial video import is
`e588e04359fe1058206a2cbac1b01018ad787359` (2026-10-26), followed by
`6243e110d`. The Aniyomi source-API provenance README explicitly records
`97414446b8a95994c72dd33c41c971a89d4d25b8` as the port base.

| Concern | Upstream Mihon | Miyomi before Round 5 / relevant change |
| --- | --- | --- |
| Fetch and formats | Gzip magic detection; array → repo.json → index_v2; JSON/protobuf stores and separate extension lists | Already has these models and formats, but the array path returned early through `RepositoryIndexService.legacy`, losing index_v2. Fixed in the shared service for both media kinds. |
| Models / JSON | ProtoNumber definitions, ignoreUnknownKeys, absolute modern resource URLs | Core field numbers match upstream. Custom compiled-package fields retained. Modern JSON now skips malformed entries individually, tolerates absent icons, and gives canonical apkUrl priority over companion aliases. |
| APK/icon URLs | Modern resources supplied by index; legacy base/apk and base/icon | Already preserved absolute URLs and normalized GitHub URLs. Missing modern icons now use the conventional icon location. |
| Signature / trust | APK certificate must match trusted store key | Already enforced. Identity and signature errors remain distinct; package errors now include expected/actual values. Signature comparison is case-insensitive and reports expected/actual fingerprints. |
| Library / metadata | 1.4 and 1.6; tachiyomix metadata with legacy class keys | Already matches. No new library-1.6 API port was necessary. |
| Installer | Legacy, PackageInstaller, Shizuku, Private; private updates stay private | Already matches. Preserve the user's choice and upstream default: Legacy on MIUI, PackageInstaller otherwise. Videos use private storage independently. |
| FileProvider | BuildConfig.APPLICATION_ID + .provider; manifest applicationId placeholder | Miyomi already uses runtime context.packageName, a shared helper, resolver diagnostics and a debug assertion. One actual FileProvider call; no literal app.mihon.provider in current implementation. |
| Persistence | Extension-store rows and legacy repository migration | Existing Comics refresh upserts the resolved index then removes the old URL transactionally. Videos refresh persists resolved repositories after checking the signing key. No new SQL schema is needed. |

The explicit-legacy redirect regression was introduced by `3a3b6f7dc`: its array
branch returns the shared legacy helper before following metadata.indexV2.
This is proven from source/history and covered by a regression test, including an
empty stub. It is **not proof of the historical screenshot APK package mismatch**.

### Proven wrong-asset selection in JSON catalogs

The expanded regression exposed a second concrete bug: modern resource models
annotate apkUrl with alternative names including jarUrl. When the JSON supplies
both fields, the decoder selects the companion JAR instead of the APK. The test
failed with expected `https://example.org/test.apk`, actual
`https://example.org/test.jar`. Both Comics and Videos models are covered by the
fix: when canonical apkUrl is present, the shared parser removes only its
alternative-name fields before decoding. Alternate-only entries remain supported.

Git history locates those aliases in `3d594eddf` (2026-11-09). All three freshly
fetched Keiyoushi target entries contain both apkUrl and jarUrl. The downloaded
Madara companion JAR is 156231 bytes, contains a textual AndroidManifest.xml and
no classes.dex; aapt2 rejects it with “failed to parse binary AndroidManifest.xml”.
It is not the valid, signed APK verified above. The old package check introduced
by `9bf71ccff` used the same package-mismatch message when package parsing returned
null; selecting this wrong container provides a concrete mechanism for that error.
The screenshot's exact index URL/format remains unavailable, so this is a proven
JSON-path bug and failure mechanism, not proof that the screenshot used that path.

| Hypothesis | Evidence and conclusion |
| --- | --- |
| H1 | X2 is consistent with requesting a provider not declared by the installed dev app. Runtime-authority handling already exists in this checkout. History points to `447d157e3` and `3a3b6f7dc` for corrections; no exact historical binary or device log identifies the build that produced X2. |
| H2 | APK ZIP magic does not enter compiled import: that gate requires an explicit local file. However, JSON resource aliases could select a JAR URL before downloading. That separate wrong-asset bug is reproduced and fixed. |
| H3 | The check compares index packageName with Android PackageInfo.packageName; no video-prefix substitution. `9bf71ccff` introduced the original error check; this does not prove the comparison was faulty. |
| H4 | URL concatenation was not the problem for v2 resources. Wrong resource selection was proven: jarUrl overwrote apkUrl in JSON. Canonical APK priority is fixed, as is the explicit-legacy redirect that discarded index_v2. |
| H5 | The Comics base already contains the store system, introduced by upstream `b446d2a6b` on 2026-06-03. An old pre-store base is not the cause. Current target APK/index identities match; historical responses remain unknown. |
| H6 | Confirmed: Comics uses the selected installer and FileProvider where needed; Videos installs app-private .ext files. |

Comics pipeline: store entry → absolute/legacy resource URL → bounded unique cache
APK → optional hash/size → APK identity/feature → repository certificate → selected
installer → ExtensionLoader. Videos: content-specific entry → resource URL → bounded
private staging file → hash/size → APK identity/feature/version/certificate/library
and replacement checks → read-only private .ext → cached source class loader.
Explicit user imports retain their separate compiled-package handling.

The entire Comics source-API directory has no diff against the fresh Mihon clone.
The base already includes `4c37f4c76` (source adaptation for TachiyomiX 1.6),
`430b13bb8` (network adaptation) and `94cab02c1` (model adaptation). The latter's
existing persistence/serialization work and migration 12 are ancestral code,
not new Round 5 migrations. This is why accepting library 1.6 did not require a
new API or database port in this round.

Fresh network evidence is retained in ignored `.gradle/round5-extension-evidence/`.
Both repositories' repo.json, index.min.json, index.pb and index.json were fetched.
Keiyoushi's legacy stub is 765 bytes; gzip protobuf is 128166 bytes / 860942
uncompressed; JSON has 1719 entries. SalmanBappi has 101 entries, Anikoto 16.76.

| Fresh APK | Index and aapt2 version | Certificate verification |
| --- | --- | --- |
| Asura Scans | 1.6.72 / 106072 | Keiyoushi trusted key matched |
| Comic Asura | 1.6.7 / 106007 | Keiyoushi trusted key matched |
| Madara Scans | 1.6.7 / 106007 | Keiyoushi trusted key matched |
| Anikoto | 16.76 / 76, library 16 | SalmanBappi trusted key matched |

`aapt2 dump badging` matched every packageName and versionCode above. `apksigner
verify --print-certs` validated all four APKs. This verifies artifacts, not Android
installation or extension execution. The committed 381-byte Keiyoushi fixture
retains actual wire records; its provenance and hashes are in
`app/src/test/resources/extensions/README.md`.

## 16.2: Aniyomi comparison and load failures

Upstream and Miyomi support libraries 14, 16, 17, the anime extension feature,
aniyomix metadata and legacy class/factory keys. The API port already includes
library-17 suspend methods and legacy Rx/Video constructors. A direct directory
diff against current upstream shows only the documented Android PreferenceScreen
adaptation, nonrecursive unsupported hoster defaults and scoped HTTP response
closing, plus the provenance README. Core AnimeSource and Video definitions match.
Miyomi uses delegate-last loading and private/system package discovery; upstream
uses PathClassLoader/child-first handling. Existing API keep rules remain.

The modern wire formats deliberately remain distinct: Comics sources are field 8;
Videos has torrent in field 8 and sources in field 9. Source.message is field 7 for
Comics and field 6 for Videos. These numbers were read from the cloned models.

Dependency comparison (declared versions): Miyomi / current Aniyomi use OkHttp
5.5.1 / 5.4.0, Jsoup 1.23.2 / 1.22.2, Kotlin 2.4.2 / 2.4.0, serialization
1.12.0 / 1.9.0, coroutines 1.11.0 / 1.10.2, RxJava 1.3.8 / 1.3.8, and injekt
1.16.1 / upstream's `91edab2317` commit dependency. These differences alone do
not prove a linkage error. `source-api/consumer-proguard.pro` keeps the anime API
and the shared network/util ABI used by extensions. No second anime API tree was
added. Runtime/minified extension loading still needs Android verification.

The installed screenshot's Anikoto failure cannot be assigned to L1 (library),
L2 (linkage), L3/L4 (other metadata/load conditions) without its APK and exception.
The fresh catalog/APK uses supported library 16. An earlier cached APK labeled 74
is 16.74; it is not proof of the screenshot device's bytes. No new library-17
support was needed or claimed. Failed APK loads now expose the innermost exception
class and first message line in details, with Copy. MiyomiExt logs stack frames
with URLs, credential-like values and private storage paths redacted.

The screenshot toast is truncated and cannot be transcribed beyond its visible
text. Git history supplies the former APK-load fallback verbatim:
“Extension could not be loaded. Update its package or check the repository.”
It was in the APK failure catch in VideoExtensionManager before `3a3b6f7dc`.
Current APK loading had already replaced it with specific metadata/trust/
library/class errors; the legacy generic text also exists in compiled Comics code.
No claim is made that a particular historical toast came from that current path.

Repo URL normalization, duplicate detection, wrong-content-type offers, pinning,
source visibility, publisher labels and origin-preferred updates were retained.
The shared legacy redirect fix applies to full index URLs as well as base URLs;
legacy-only repositories still fall back to their array.

A new real-fixture negative test reproduced an opaque protobuf decoding error
when adding a Comics catalog under Videos. The shared decoder now checks the
other existing upstream wire model when decoding fails, and identifies the media
type from package names. It raises the existing wrong-content-type result so the
UI can offer the appropriate destination. Genuine decoding failures remain
failures. Successful protobuf decoding also checks content before conversion or
torrent filtering; root and separate-list paths use the same helper.

## 16.3, 16.4 and 16.12: title search and library marks

Video details uses the existing MangaInfoBox title behavior, including long-press
copy, and opens VideoGlobalSearchScreen with the title immediately. It works with
a missing original source. Description genre callbacks keep their existing path.

Source cards use Comics' InLibraryBadge and BrowseFavoriteCoverAlpha (0.34), keyed
by exact source ID and URL. VideoStore exposes one shared observable identity set;
cards do not query the database individually. Home source rails/Browse all,
source grids, and global/migrate result cards use it. Continue Watching and the
hero retain their own presentation. Existing home metadata badges sit at the other
corner on source posters so they do not cover the library badge.

The old normal Videos search used SearchToolbar plus flat VideoTitleRow results;
only migration used the Comics toolbar and horizontal rows. Both now use the
shared GlobalSearchToolbar, SharedGlobalSearchResults extracted from Comics, and
GlobalSearchCardRow. Comics' section keys, animation, text, spacing and callbacks
are retained. Results have cover/title only; no “Default” or result-count header.
Header arrows fill the source search query. Migrate dialogs and selection remain.

VideoGlobalSearchViewModel retains results and vertical/horizontal scroll state,
persists All/Pinned and Has results, filters enabled languages/hidden sources,
uses existing source pins, and limits parallel searches to five like Comics.
Leaving cancels pending work; returning can resume unfinished sources while
retaining completed results. IME Search submits a new query.

G1 does not prove why Movy was the only eligible source: the old code already
enumerated installed, loaded, nonhidden sources. Actual installed/filtered/error
state was unavailable. The new regression test covers multiple enabled sources,
a hidden source, a lazy linkage failure, canceled initial loading, pinned filtering and cached return without duplicate requests. Result-bearing sources sort first, followed by pinned sources and the shared name/language ordering.

## 16.5–16.11: playback and floating window

Before: a separate VideoPlayerActivity in the main task, default launch mode,
PiP/resizing enabled, configuration handling for orientation/screen sizes/layout,
no explicit task affinity, no landscape lock; playback owned by the Activity.
onStop cancelled stream loading and released ExoPlayer and the source server;
onStart emptied streams and called startPlayback. That directly explains reloads.

Now: the same Activity is sensorLandscape and singleTop; launch intents reorder
the existing player instead of creating another. An application-scoped
VideoPlayerSession owns ExoPlayer, load/sampling jobs, media/server/streams,
track selections, playback state, zoom and controls state. The Activity owns the
surface and UI. Backgrounding retains the session and buffer; foregrounding
resumes previously playing media while paused media stays paused. The existing
progress store is updated live. An additive private journal saves position,
stream index and desired playing state for best-effort process-death recovery.
An active-session marker distinguishes process recovery from deliberate closure:
a later explicit Play starts playing, while recovering an interrupted paused
session retains its pause, position and stream. Separate regression tests cover
both cases.

The former orientation button now enters system PiP. Unsupported devices hide
it; disabled permission opens an explanation/settings shortcut. The same entry
helper serves the explicit button and older-Android Home entry; Android 12+
automatic entry uses the same PiP parameter builder. Parameters include aspect
ratio, source rect, seamless resize and a state-dependent play/pause RemoteAction.
PiP hides in-app controls/gestures and uses fit mode; expansion restores session
zoom and landscape. The system owns gear/X/expand placement. No overlay permission
or attempt to reposition system controls was added.

Explicit PiP entry brings the existing MainActivity forward with reorder-to-front,
preserving its navigator. Home entry leaves the launcher behind. Details,
Continue Watching, Updates and hero entry all share the player launch/session path.
Same-episode launches reuse playback; different episodes replace the session after
saving progress. Closing the player releases it. These are implementation paths,
not observed device outcomes. MIUI dismissal, expansion, background orientation,
back-stack visibility and transition quality need device acceptance.

Horizontal gesture scrubbing hides the controller and shows only a bottom
timeline/time overlay, then restores the prior visibility without controller
animation and restores the configured timeout. Precise native auto-hide deadline
behavior still needs device verification. Timeline-thumb behavior is unchanged. Pinch uses Media3 native FIT/ZOOM
with 1.15/0.85 thresholds, one toggle per gesture, cancelling single-finger actions,
and transient “Zoomed to fill” / “Original” feedback. Brightness/volume retain their
dimensions and gestures with no pill, white fill/translucent track and shadow.

## Storage, checks and remaining acceptance

No SQL schema changes or destructive migrations. Existing Comics store-refresh
transactions and Videos repository preference refresh migrate resolved URLs in
place. New `video_global_search` and `video_player_resume` preference files are
additive and do not delete or rewrite existing libraries, categories, bookmarks,
history, downloads, progress or user repository lists.

Final unit tests: **312 tests / 46 suites, zero failures, errors or skips**:
app 197/40, domain 93/5, core/common 22/1.
Both `:app:spotlessCheck` and `:data:spotlessCheck` passed. The expanded malformed
modern-entry regression failed against the prior compiled decoder (expected one
valid entry, got two), then passed after rebuilding with per-entry library
validation. The test assertions were retained. The canonical APK-over-JAR
regression also failed before the fix and passes for both media models. The
Comics-as-Videos protobuf test failed before the content-type diagnosis fix and
passes against the real gzip fixture. Exact source IDs above 2^53,
gzip/protobuf fixture decoding, legacy redirects/fallbacks, cached multi-source
search and retained/closed playback sessions are covered.

Final release lint/build and APK metadata are recorded below once packaging
finishes. Authoritative log: `.gradle/round5-final-validation.log`. The earlier
complete release pass is in `.gradle/round5-validation.log`; the reproduced
malformed-entry failure is retained in `.gradle/round5-parser-before.log`.
Additional before-fix failures are in `.gradle/round5-apk-url-before.log` and
`.gradle/round5-wrong-kind.log`. `git diff --check` is clean.

The graph was refreshed with `graphify update .` (AST only, no LLM/API cost).
Its extractor reports unsupported file types (362 of 1666 files); it is not
complete source coverage. Compiler and test evidence is
the verification gate. The graph's community visualization is aggregated because
the graph exceeds 5000 nodes.

No ADB device is attached; no emulator executable was found in either checked SDK
location and no user AVD configuration was found. The following remain unverified: upgrade installation
over the existing app, all three Comics installs/updates/Update all/forced retry,
real extension class loading and source browsing, Anikoto's historical exception,
four URL forms exercised against actual Android persistence, file-picker imports,
light/dark visual acceptance, live badges and navigation scroll behavior on a
device, gesture interactions, no-reload lifecycle scenarios, and MIUI PiP controls,
dismissal, underlying screen and orientation transitions. No emulator/device smoke
or physical-device success is claimed.

Capture extension diagnostics:

```powershell
adb shell setprop log.tag.MiyomiExt DEBUG
adb logcat -s MiyomiExt ExtensionLoader
# Reproduce the operation, then restore minimal logging:
adb shell setprop log.tag.MiyomiExt INFO
```

Release command (the TLS opt-in was explicitly requested):

```powershell
. .\.gradle\setup\env.ps1
.\gradlew.bat :app:spotlessApply :data:spotlessApply :app:spotlessCheck :data:spotlessCheck :domain:testDebugUnitTest :core:common:testDebugUnitTest :app:testDebugUnitTest :app:lintRelease :app:assembleRelease -Preplace-debug=true -Pallow-insecure-tls=true --max-workers=1 --console=plain
```
