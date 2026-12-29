# Miyomi shared extension repository: new-workspace task prompt

Work in the CURRENT NEW FOLDER as the extension-repository workspace. Create the
local project here; do not put it inside either app or overwrite existing files.

Use `C:\Users\Mel Kevin\.codex\skills\karpathy-guidelines\SKILL.md` throughout.
Inspect workspace instructions/status first. Query an existing graphify graph before
source searches where required. Make concrete, tested changes rather than stopping
at a proposal. Keep a source-backed coverage ledger and resumable implementation notes.

## Goal

Create our own extension repository containing shared JavaScript implementations
usable by Miyomi Android and Miyomi iOS. The target is coverage of ALL THREE upstream
catalogues below, not merely a small permanent selection of favorite sites.

When one supported source breaks, users should be able to install another supported
source on either platform without waiting for a new app build, provided its required
SDK capabilities already exist. Shared source IDs must preserve library/sync identity.

Copying catalogue entries/APKs does not produce working iOS extensions. Port source
logic and shared dependencies into the common SDK; distinguish inventory, a successful
build, fixture validation, live checks and actual device acceptance.

## Scope and boundaries

- Build the extension project, inventory/import tools, shared libraries, source ports,
  deterministic package/index generator, tests, upstream monitoring and CI definitions.
- Android reference: `D:\Kevin\mihon`; iOS reference: `D:\Kevin\Miyomi`.
  Inspect their CURRENT working trees, including uncommitted changes. Treat both app
  workspaces as READ-ONLY here. Do not reset, stage, modify, compile or package them.
- No commits, remote creation, pushes, GitHub publication, workflow dispatches, live
  deployment, bot comments or automated PR creation in this task. Local initialization,
  dependency setup, builds and tests for this new extension project are permitted.
- Do not modify Google Drive sync, the Apps Script bridge or its data. The iOS floating
  glass tab bar and all app UI are outside this workspace's scope.
- Use configurable publication URLs; do not invent a GitHub owner, hosted URL or secret.
  A prepared local release bundle is the reviewable result before any publication.
- The earlier iOS handoff's instruction to defer the extension repo applied to that
  earlier app task. This is the separate repository-creation task.
- Do not quietly reduce full-catalogue scope to two demonstration extensions. Use
  initial representative ports to prove the pipeline, then continue by source family.
  Record genuine blockers with evidence; never label unported sources as compatible.

## Upstreams supplied by the user

1. Comics:
   `https://raw.githubusercontent.com/keiyoushi/extensions/repo/index.pb`
   Source project: `https://github.com/keiyoushi/extensions-source`
2. Videos:
   `https://raw.githubusercontent.com/yuzono/anime-repo/repo/index.min.json`
   Source project: `https://github.com/yuzono/anime-extensions`
3. Videos:
   `https://cdn.jsdelivr.net/gh/salmanbappi/extensions-repo@repo/index.pb`
   Source project: `https://github.com/salmanbappi/sb-extensions-source`

Fetch/verify the current catalogue formats, redirects, source-project locations,
default branches, commits and licenses. Use Git/GitHub APIs for source/code changes;
do not scrape GitHub HTML to discover commits. Follow index_v2 redirects and handle
gzip/protobuf, current JSON schemas, multi-source packages and removed assets.
Android's repository parsers/models are a reference for field numbers and aliases.
Preserve canonical artifact URLs when companion APK/JAR/DEX fields coexist.

Retain upstream license, copyright and notice requirements per file/dependency,
record modifications and maintain attribution/provenance. An APK distribution repo
alone is not a substitute for its source project or dependency licenses.

## 1. Audit the actual app contracts BEFORE freezing the repo format

Read these Android files:

- `D:\Kevin\mihon\docs\javascript-extensions.md`
- `D:\Kevin\mihon\app\src\main\java\mihon\feature\javascript\JsPackages.kt`
- Corresponding `JsRuntime.kt`, `JsSources.kt`, `JsExtensionsScreen.kt` and tests.
- `D:\Kevin\mihon\docs\cloud-sync\README.md` for source-ID and URL identity constraints.

Read these iOS files and any subsequent implementations replacing/extending them:

- `Miyomi/Core/Extensions/JSRuntime.swift`, `ExtensionManager.swift`
- `Miyomi/Core/AppStore.swift`, `Miyomi/Models/MediaModels.swift`
- Package import/verification, source identity and update models added during iOS work.
- `D:\Kevin\mihon\docs\ios-workspace-handoff.md` is context; verify what was actually done.

IMPORTANT: at the Android handoff baseline, JavaScript support accepts LOCAL JSON
packages. Its existing native repository pipeline installs Android executable
packages; it is NOT automatically a JavaScript repo client. The old iOS repository
reader accepts meta/extensions JSON and script URLs but does not establish shared
package/source-ID compatibility. Recheck both apps before claiming URL installation
or automatic repo updates work end to end.

Write `APP_INTEGRATION.md` listing the exact reader/import/update requirements and
any still-missing app changes, with source pointers and example requests/responses.
Do not change the apps here or pretend publishing index.json completes integration.

## 2. Preserve the shared SDK/package contract

Android's package is JSON:

```json
{
  "pkg": "miyomi.comic.en.example",
  "sourceId": "900000000000000001",
  "name": "Example",
  "kind": "comic",
  "baseUrl": "https://example.invalid",
  "script": "function getPopular(page) { return {items: [], hasNextPage: false}; }",
  "language": "en",
  "versionCode": 1,
  "apiVersion": 1
}
```

Use the exact latest app definitions if these have since evolved together. Do not
invent an incompatible second SDK or silently change an existing API version.

- One current shared package represents one source. Expand upstream multi-source
  APKs into distinct shared packages as needed, retaining each original stable source
  ID. Keep IDs as positive decimal strings through JSON, JS tooling, index and tests;
  never round them through JavaScript Number or regenerate them from translated names.
- Separate publisher package ID from stable source ID. Preserve title/chapter/episode
  identity URLs consistently across platforms; canonicalization changes need explicit
  migrations rather than silently creating a new library identity.
- Detect overlaps/conflicts between the video upstreams. Do not silently choose
  whichever catalogue is fetched last or overwrite one publisher's implementation.
  Maintain explicit, documented provenance/selection rules and a single unambiguous
  installable identity per supported source. Keep conflicting variants out of automatic
  updates until their identity/update behavior is resolved.
- Synchronous global handlers:
  `getPopular(page)`, `getLatest(page)`, `search(query,page)`, `getDetails(url)`;
  comic `getChapters(url)`/`getPages(chapterUrl)`;
  video `getEpisodes(url)`/`getStreams(episodeUrl)`.
- Catalogue: `{items,hasNextPage}`. Media:
  `{url,title,coverUrl?,author?,artist?,summary?,status?,genres?}`.
  Units: `{url,name,number?,scanlator?}`. Pages: URL strings or `{url,headers}`.
  Streams: `{url,label?,quality?,headers?}`. Confirm exact supported optional fields
  and status values against the adapters; reject incompatible outputs during tests.
- Host APIs: `miyomi.request`, `queryAll`, per-package `getPref/setPref`, base64,
  regex and console functions as actually implemented. Preserve HTTP headers and
  response status/final URL; do not replace authentication/session behavior with regex.
- Build single-file scripts with classic global handlers compatible with BOTH engines.
  Do not assume Node, browser DOM, URL, fetch, atob, require, runtime imports, promises
  or async handlers exist. Bundle portable helpers/dependencies and test real targets.
- Match host byte/time limits (baseline: 3 MiB JSON package, 2 MiB script, 4 MiB HTTP
  response, 10-second HTTP call, 15-second execution deadline). Treat missing host APIs
  as compatibility blockers, not reasons to disable safeguards.
- Baseline shared SDK v1 is episodes-only and has no generic getSeasons/filter API.
  Native Android source API 14/16/17 support does not imply JS-host support. Record
  any necessary future SDK/app work separately; do not make one platform silently diverge.

## 3. Inventory, porting and coverage

Create a machine-readable inventory and generated human-readable coverage report.
Inventory every source, not only every APK. Include upstream repo/commit/path,
package and source IDs, language, media kind, site URL/mirrors, content classification,
shared base/template, extractor/library dependencies, license, port status, evidence
and blockers. Keep restricted-content classifications intact rather than losing them
when converting metadata.

Group sources by shared frameworks/templates and video extractor dependencies so
that one reusable port can cover an entire family. Preserve source-specific overrides,
pagination, search, URL resolution, chapters/episodes, mirrors, preferences, cookies,
headers and actual stream extraction. Do not assume that converting a selector is
sufficient to port all behavior.

Start with representative comic/video implementations and prove the complete local
package -> host contract -> browse/search/details/pages/streams -> update loop.
Then continue through the inventory, prioritizing reusable families and recording all
remaining per-source work. Individual manual ports may be required; generic Kotlin
to JavaScript transpilation is not an established substitute for Android/JVM APIs.

Do not generate empty successful handlers, fake URLs, copied APKs renamed as JS,
or "supported" entries whose required handlers/dependencies are absent.
Unsupported/not-yet-ported/fixture-tested/live-checked/device-tested are distinct states.
Publishable indexes include only packages meeting their stated compatibility gate;
the inventory must still account for every upstream source and genuine blocker.

The repository distributes code and metadata, not scraped libraries or media.
Resolve expiring images/streams at runtime on the device. Do not publish cached
user cookies, credentials, signed media URLs, Drive data or downloaded media.

## 4. Distribution and trust

Produce deterministic shared JSON packages, bundled script artifacts where required
by the actual clients, icons, and clearly media/platform-typed indexes. Prefer one
shared implementation artifact consumable by both hosts. If app readers need different
index projections, generate them from the same authoritative metadata and code.

Define the catalog contract from the app audit: package/source identity, media kind,
language, content classification, monotonically increasing version, SDK requirement,
artifact URLs, sizes and SHA-256. Preserve current iOS field spellings/types such as
`version`, `versionCode`, `language` and `scriptUrl` where those readers still require
them. Pair each update's URL/hash/version together. Document needed client changes.

Build immutable versioned artifacts before the index; generate relative URLs or use
an explicitly configured base URL. Do not replace the existing published version
with a failed candidate. Avoid incrementing versions for unchanged artifacts.

Use standard signing libraries if repository signing is introduced. Specify signed
bytes, algorithm, key encoding/fingerprint and verification contract clearly. Do not
confuse an Android APK certificate SHA-256 fingerprint with an Ed25519 public key.
Do not claim existing signingKey string comparison authenticates package signatures.
Keep signing material out of source; use ephemeral keys only for tests. Document
publisher pinning, explicit first trust and key-rotation behavior with the app gaps.

No silent auto-trust, repository-origin takeover or unintentional downgrade. Retain
explicit source provenance and ensure update decisions are compatible with both apps.
If signature enforcement needs client changes, identify that integration gate instead
of advertising verified production support from the generator alone.

## 5. Upstream monitoring and Scrapling

Implement scheduled-capable inventory/diff tooling with pinned input commits and
reproducible snapshots. Detect additions, deletions, version changes, source-ID changes,
dependency/template changes and upstream fixes relevant to already ported sources.

Generate actionable change/coverage reports. Rebuild/retest affected ports and shared
families. Distinguish an upstream change, an automatically rebuildable port, and a
semantic porting change requiring review. Do not ship upstream code modifications
merely because a download or syntax check succeeded.

Use Scrapling, where useful, for permitted site health/selector checks or fixture
maintenance. It is a Python tool for CI/development, not the on-device JS runtime,
an APK converter or a guarantee of automatic scraper repair. Do not add a mandatory
remote scraping backend to the apps. Prefer official source APIs where available.

Routine automated checks should be bounded, rate-limited and cache-aware. Use local
fixtures for deterministic tests. Health checks inspect permitted pages/API responses
and output URL/header structure without downloading media payloads. Network/site
outages must not erase the last known good release or be mislabeled as code fixes.

## 6. Tests, CI and acceptance

- Validate package schemas, exact 64-bit ID strings, duplicate identities, content
  types, handler outputs, dependencies, payload caps and monotonic version behavior.
- Test representative pagination, empty/search/error results, relative URLs, per-page/
  stream headers, preferences, redirects/non-2xx responses and missing dependencies.
- Execute generated scripts with the real Android Rhino configuration or an equivalent
  verified harness. Run JavaScriptCore checks when available; a Node-only test is not
  evidence that both device runtimes can execute the output.
- Test deterministic artifacts, index URL resolution, hash/signature validation,
  tampering, mismatched update metadata, downgrades, interrupted publication and
  preservation of the previous release.
- Test upstream snapshot diffs, overlapping repositories, removed sources and
  shared-template changes invalidating all affected ports.
- Define CI for validation/build/coverage and bounded upstream/health checks. Do not
  expose signing/publish credentials to untrusted PR or upstream code. Keep actual
  publication disabled until the owner authorizes/configures it; local workflow files
  and local release bundles are deliverables, not authorization to run hosted actions.
- No automatic commit/push/PR/comment/deployment during this task. Generate local
  reports and artifacts for review instead.

Deliver a usable local project, commands, source/provenance inventory, shared port
libraries and completed ports, package/index builder, tests, CI definitions, coverage
report, `APP_INTEGRATION.md` and publication/maintenance instructions.

Report separately: repository tooling completed; actual catalogue coverage; app-side
integration still required; live-site checks; Android/iOS device acceptance; and
publication not performed. Do not call full catalogue support complete unless every
source's status and dependency/compatibility evidence justify that statement.
