# Miyomi iOS implementation handoff

Use this as the task prompt in `D:\Kevin\Miyomi`.

## Goal and boundaries

Implement the iOS counterparts of the current Android work and reconcile the
remaining functional and presentation gaps with Android. **Preserve the existing
floating glass tab bar design** (`Miyomi/Components/FloatingGlassTabBar.swift`):
keep its appearance, animation, placement and safe-area treatment. Preserve its
working navigation/badges while connecting any new state. This is the explicit
exception to matching Android's presentation.

Use the karpathy-guidelines skill throughout:
`C:\Users\Mel Kevin\.codex\skills\karpathy-guidelines\SKILL.md`.
Make focused changes, retain working features, and verify concrete behaviors.

- iOS workspace: `D:\Kevin\Miyomi`.
- Android reference: `D:\Kevin\mihon`. Its latest changes are local and uncommitted;
  read that working tree, not just HEAD or origin. Do not modify/reset/stage it.
- Inspect applicable AGENTS.md instructions and working-tree status first. If a
  graphify graph exists, query it before searching source; follow its update rules.
- Keep this task local: no commits, pushes, CI workflow triggers, IPA/APK packaging,
  hosted deployment, or new extension repository. Do not change the Drive contents.
- This is for personal sideloading. Keep SwiftUI/native iOS integration; Android
  behavior does not require copying Android platform internals.
- The new shared extension repository and upstream extension ports come AFTER
  the iOS changes. Do not mirror, convert, publish or auto-trust those repositories now.
- No Google OAuth in either app. Apps Script is the agreed upload bridge.
- Do not claim full parity from `MIGRATION_PARITY.md`. Its claims are not runtime
  evidence, and some are contradicted by source. Update it to reflect verified work.

## Read the actual Android contracts first

Under `D:\Kevin\mihon`:

- `docs/javascript-extensions.md`
- `app/src/main/java/mihon/feature/javascript/{JsPackages,JsRuntime,JsSources,JsExtensionsScreen}.kt`
- `docs/cloud-sync/{README.md,Code.gs,bridge.test.cjs}`
- `app/src/main/java/mihon/feature/sync/{SyncState,CloudSync,CloudSyncScreen}.kt`
- `app/src/test/java/mihon/feature/{javascript,sync}/`
- `app/src/main/java/mihon/feature/video/{VideoMigrationTargetScreen,VideoManagementScreens,VideoPresentation,VideoStore}.kt`
- `app/src/main/java/eu/kanade/domain/base/ExtensionInstallerPreference.kt`
- Android's current player/session, source/global-search, downloads and library code;
  use graphify to locate the relevant implementations and tests.
- `MIYOMI_ROUND_5.md` and `MIYOMI_PIP_HOTFIX.md` provide navigation/history, but current
  source and tests take precedence. For example, the older Round 5 installer-default
  description has been superseded by the latest local direct-installer change.

## 1. Match the shared JavaScript package and SDK

iOS already has JavaScriptCore, global source handlers and raw `.js` import. Extend
these instead of adding a disconnected second extension system.

Support the SAME local JSON package accepted by Android:

`{pkg, sourceId, name, kind, baseUrl, script, language, versionCode, apiVersion}`.

- `sourceId` is a positive decimal STRING, separate from publisher/package identity;
  keep 64-bit IDs exact. `kind` is `comic` or `video`; SDK `apiVersion` is 1.
- Match Android's defaults and validation directly from JsPackage/JsPackages.
- Add trusted local package import to settings/Browse. Preserve existing raw `.js`
  installations through an explicit compatibility path; do not silently discard them.
- Validate before replacement; reject downgrades, identity/media-kind changes and
  source-ID collisions. Use atomic persistence and preserve the previous working
  package on failure. Uninstall must retain library/progress.
- Add stable source-ID lookup to the extension/store/runtime models. iOS currently
  stores `ext.pkg` in `MediaItem.sourceId` and looks up sources with extensionByPkg.
  Migrate known aliases without duplicating titles or breaking local database IDs,
  categories, tracker links, downloads, history or progress. Never infer aliases from
  display titles. Keep unknown legacy mappings explicit and visible.
- Match synchronous handlers: `getPopular(page)`, `getLatest(page)`,
  `search(query,page)`, `getDetails(url)`, comic `getChapters/getPages`, video
  `getEpisodes/getStreams`. Accept JSON values and JSON-encoded string returns.
- Match `miyomi.request` response `{ok,status,headers,body,finalUrl,error}` and request
  method/body/headers behavior. Return non-2xx response metadata to scripts.
- Match `miyomi.queryAll(html,selector) -> [{text,html,attrs}]`, per-package
  `getPref/setPref`, base64 and regex helpers. Use a suitable HTML parser rather
  than relying on regex for DOM parsing. Protect credentials in logs.
- Video stream headers already exist: preserve them. Add comic `{url,headers}`
  pages alongside URL strings and carry the headers through the actual image loader.
- Match Android's 3 MiB package, 2 MiB script, 4 MiB HTTP-response caps, 10-second
  request timeout and 15-second execution deadline where supported. Enforce bounds
  during streaming. A background queue or a timed-out Swift Task does not stop a
  synchronous infinite JS loop: provide real termination/isolation or explicitly
  identify that gate. Validation must not expose the normal HTTP/preference bridge.
- Shared SDK v1 is synchronous and episodes-only. Do not invent Promise/filter/
  getSeasons compatibility that the Android JS host does not implement. Existing
  Android APK support and native Android source APIs are separate capabilities.

## 2. Implement the SAME Google Drive sync contract

Folder: `https://drive.google.com/drive/folders/1Xg5qxdQY5geaeTL7FJdGgTg7CSZdCLR6`

Use Android's existing Apps Script bridge and `miyomi-sync-v1.json`; do not invent
another server, schema or whole-database overwrite scheme. There was no hosted
deployment or live cross-device acceptance during Android implementation.

- Settings: deployed `/exec` endpoint, write key, automatic-sync toggle, Sync now,
  last-success time and actionable errors. Store the write key in Keychain. Never
  hardcode it. The public folder URL alone cannot receive app uploads; deployment
  and the owner's one-time Drive authorization remain separate setup steps.
- POST `{folderId,key,document:{version:1,records:[...]}}`; handle redirects and
  `{ok:false,error}` even with HTTP 200. Match Android's validation and size caps.
- Record: `{key,value,revision,device}`. Key:
  `{kind,sourceId,url,unitUrl,field}`. Include default `version` and empty `unitUrl`.
  Source IDs remain strings; local numeric primary keys are never cloud identities.
- Title fields: metadata/inLibrary. Unit fields: metadata/bookmark plus comic
  read/page or video watched/position/duration. Respect the exact Android metadata
  names, nulls and encoding: cover, parentUrl, fetchType (`Episodes`/`Seasons`),
  categories, seasonNumber/seasonOrder, description/author/genre, unit name/number.
  Metadata decimal numbers/order are strings; progress is integer milliseconds;
  comic page positions are zero-based.
- Persistent device ID and durable baseline/outbox; per-field logical revisions
  above the largest observed value, deterministic `(revision,device)` ordering.
  Use Android-compatible ordinal device comparison, not locale sorting or timestamps.
- Preserve offline changes and edits made while network requests/apply operations
  run. Apply progress and membership with transactional per-field compare-and-set
  behavior so a local bookmark change cannot discard incoming read progress.
- Propagate explicit unread/unwatched resets and false membership. Retain progress
  after removal, make retries idempotent, and avoid writing unchanged snapshots.
- Support metadata-only library entries when the source is not installed. Do not
  install/trust extensions from sync data. Preserve season parent/child relationships
  and stable URLs without duplicating entries.
- Sync at launch/foreground and after appropriate local changes, with supported
  best-effort background scheduling. Do not promise Android's 15-minute scheduling
  cadence on iOS. Keep manual sync dependable; follow incognito persistence rules.
- V1 does NOT synchronize downloaded files/paths, credentials, scripts, repository
  trust, tracker links, comic categories, or cross-site migration alias links.
  Do not silently extend the shared wire format in only one app.

## 3. Match one-tap install/update behavior

Android now defaults to in-app installs/updates for both media kinds, with a one-time
migration of old system-installer choices. iOS already installs scripts internally;
retain that one-tap behavior and make it dependable from every entry point.

- Single tap Install/Update must run through validation, persistence and reload;
  show busy/progress, block duplicate requests, retain failures with a retry action,
  and update badges only for actual eligible newer versions.
- iOS `mergeRepoEntries` currently stores the new URL/version but retains the old
  SHA-256; installOrUpdateExtension verifies the new script against that old hash.
  Keep each update's URL/hash/version/API requirements together, and atomically
  promote them only after successful validation. Preserve enabled/pinned/hidden
  preferences during upgrades rather than silently re-enabling disabled sources.
- Honor API compatibility. Surface errors from Update all instead of swallowing
  them with `try?`. Preserve the current version on failed/canceled updates.
- Preserve publisher-origin/key checks. Current signingKey storage/comparison is
  not digital signature verification; do not claim it is. Reject disappearance of
  an already pinned key. Keep explicit initial publisher trust separate from normal
  repeated updates. Do not introduce a new signing/repository format in this phase.
- Do not treat Android `.pb`/APK catalogue entries as executable iOS sources.

## 4. Implement actual migration and duplicate handling

The current iOS MigrationView only opens GlobalSearchView. There is no completed
transfer workflow matching Android's existing migration dialogs.

- Match source/title selection, replacement search, candidate selection and
  **Select data to include** with Copy/Migrate/Cancel/Show entry behavior.
- Required route: library title tap -> search -> replacement details -> Add to
  library -> Possible duplicates -> tap original entry -> selection dialog using
  that original and the already chosen replacement. Do NOT start search again.
- Match both comic and video behavior, including categories, bookmarks, progress,
  tracking/options supported by the Android migration implementation, season
  selection, multi-title continuation and transactional failure/cancel recovery.
- Use explicit chapter/episode matching. Do not assign progress merely because
  display titles or episode numbers happen to match. Preview ambiguous matches.
- Local migration preserves supported data; keep its capabilities distinct from
  the deliberately smaller cloud-sync contract.

## 5. MATCH THESE: additional gaps found during the iOS rescan

These are source findings to implement/verify, not device-test results.

### Player and PiP lifecycle

`VideoPlayerView` owns AVPlayer in view state, tears it down on disappearance,
recreates it on appearance/stream changes and always calls play. Match Android's
retained playback session semantics: same-episode reopening, paused versus playing
state, stream/track/speed selection, buffer, zoom, controls and position survive
ordinary presentation changes and PiP entry/exit. Explicit closure releases once.
Support best-effort process recovery without treating deliberate closure as recovery.
Use native AVKit/PiP lifecycle callbacks; do not copy Android activity/task mechanics.
Match progress and actual viewing-time accounting; do not count paused wall time.
Current iOS seek defaults are -5/+15; current Android double-tap behavior is -10/+10.
Match current Android controls/gesture behavior and defaults while preserving explicit
saved user preferences. Include scrubbing/HUD visibility, pinch thresholds,
brightness/volume, queues, next/previous, completion and supported track headers.

### Search, Browse and navigation state

iOS GlobalSearchView reruns and clears the initial query on every onAppear; old
task-group results can still publish after cancellation. Match Android's cached
return, query/source scoping, cancellation/generation guards, bounded concurrency,
loading/errors and vertical/horizontal scroll retention. Audit SourceCatalogView's
view-local state for the same navigation-return issue. Preserve search mode,
pagination, filters, selected source, pins, hidden/language filters and source-
settings invalidation. Keep exact source-ID/URL library badges/dimming reactive.

### Library membership and ordinary progress

`AppStore.setInLibrary` currently converts an add with empty/nil categories into
removal; CategoryPickerSheet also defaults empty selection to Remove. Match
Android's add-with-no-selected-category -> Default behavior, while preserving
explicit removal and its confirmation. Normal video progress currently writes
watched=false below the threshold, and normal comic progress writes read=false
before the last page: preserve completion when rewinding/backtracking. Explicit
unread/unwatched actions and newer sync resets must still clear completion.
Keep category edits, metadata refresh, custom covers, notes and tracker state from
overwriting each other. Verify missing-source handling and bulk actions.

### Seasons

The current iOS DTO mapping forces `.episodes`; refreshing details can discard
season metadata, and the refresh path fetches episodes without implementing full
season discovery. Match parent/child storage, ordering, aggregate progress and
leaf behavior for available persisted/synced data. Preserve parentUrl/fetchType
during refresh and migration. Distinguish this from future dynamic season APIs in
shared extensions: SDK v1 has no getSeasons handler. Record any real source-format
dependency instead of pretending both runtimes already support it.

### Downloads and offline reading/playback

The current DownloadManager only enqueues videos, buffers the entire response via
a 100 MiB general client, has no resume/retry implementation, and does not enforce
the Wi-Fi-only preference. DownloadsView offers cancel/remove, not a real resumable
queue. Match Android's exposed queue controls, real progress, failures/retries,
pause/resume, persisted recovery and Wi-Fi policy using appropriate iOS networking.
Implement comic chapter/page downloads with per-page headers and working offline
reading. Handle progressive video and HLS according to supported native mechanisms;
do not save a playlist text file and claim the media is downloaded. Keep device-local
download state separate from cloud sync and avoid source-index HTTP caps on media.

### Backup/restore and database semantics

iOS expects Android `{titles,categories:[{name}]}` with nested episodes/`seen`, but
Android exports `{entries:[{title,episodes,tracking}],categories:[String]}` with
numeric sourceId and `watched/position/duration/watchedMillis` fields. Fix import
against actual Android payloads, preserving 64-bit identity and season relationships.
Do not claim full Android backup-container support when only extracted video JSON
is handled. Existing upsertEpisodes/upsertChapters preserve old progress for existing
rows, so restoration cannot currently merge the imported progress as claimed.
Use distinct, explicit source-refresh, backup-merge and sync-reset rules; apply
imports transactionally, roll back errors, and report imported/skipped counts.
Audit currently exported history/tracker/category data for actual restoration and
correct ID remapping instead of relying on the parity document.

### Verify the rest; match confirmed discrepancies

Compare current Android source against iOS feature by feature: Videos home/hero and
Continue Watching; library filters/sorts/layout/density/badges; details, covers,
notes and bulk actions; Comics library/reader modes/zoom/CBZ; Updates and independent
seen timestamps; history/statistics; categories; tracking providers and progress/
status; theme/appearance; privacy/incognito/app lock and settings actually affecting
behavior. Match Android's functional behavior and presentation where applicable,
with the floating glass tab bar design explicitly preserved. Do not rewrite
already matching screens. Record genuine native-platform limitations explicitly.

## Verification and handoff

- First produce/update a source-backed matrix: matched, implemented gap, or deferred
  platform/device dependency. Then implement the confirmed gaps; do not stop at a plan.
- Add meaningful SDK contract fixtures, package upgrade/failure tests, sync merge/
  wire-format tests and migration tests. Include exact 64-bit IDs, JSON default
  fields, decimal-string metadata, resets/removal, offline edits, concurrent fields,
  wrong keys, malformed records and retry idempotency. Reuse Android bridge tests
  without writing to live Drive.
- Add lifecycle/search/download regressions for the gaps above and preserve old
  persisted data with explicit migrations.
- Configure runnable iOS tests as needed. Run available non-packaging checks/tests;
  if Windows lacks Xcode, mark Swift compilation and device/PiP testing as deferred.
  Do not substitute delimiter checks for a real build/test result or trigger CI.
- Provide an Android <-> iOS manual test guide covering library/progress round trips,
  removals/resets, absent sources, source migration, one-tap upgrades, offline use,
  player/PiP state and the unchanged floating tab bar. Hosted acceptance requires
  the bridge deployment URL/write key and actual device builds; do not invent them.
- Finish with changed files, evidence, remaining limitations and setup steps.
  Keep commits, publication, packaging and the future extension repo outside scope.
