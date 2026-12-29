# Android JavaScript extensions (SDK v1)

More > Settings > Data and storage > JavaScript extensions supports importing a local
JSON package after an explicit trust confirmation. Existing APK extensions remain supported.
This does not create, mirror, or subscribe to an extension repository.

Package shape:

```json
{
  "pkg": "miyomi.comic.en.example",
  "sourceId": "900000000000000001",
  "name": "Example",
  "kind": "comic",
  "language": "en",
  "versionCode": 1,
  "apiVersion": 1,
  "baseUrl": "https://example.invalid",
  "script": "function getPopular(page) { return {items: [], hasNextPage: false}; }"
}
```

Use a decimal-string source ID agreed with the future iOS host. Preserve it during updates,
even if the publisher changes the package name. Do not reuse an existing unrelated source ID.
Use `kind: video` for videos. Uninstalling a script retains library and progress data.

Each request starts a fresh JavaScript context. Implement these synchronous global handlers:

- `getPopular(page)`, `getLatest(page)`, `search(query, page)` -> `{items, hasNextPage}`.
- `getDetails(url)` -> `{url, title, coverUrl?, author?, artist?, summary?, status?, genres?}`.
- Comic: `getChapters(url)` -> `[{url, name, number?, scanlator?}]`.
- Comic: `getPages(chapterUrl)` -> URL strings or `[{url, headers}]`.
- Video: `getEpisodes(url)` -> `[{url, name, number?}]`.
- Video: `getStreams(episodeUrl)` -> `[{url, label?, quality?, headers?}]`.

Catalogue items have the same fields as getDetails. A handler can return a JSON value
or a JSON-encoded string, matching the current iOS handlers. Promises and browser globals
are not supported. Bundle dependencies into the script. SDK v1 returns episodes directly;
season discovery and filters require a later shared contract.

Host functions:

- `miyomi.request(url, method, headers, body)` -> `{ok, status, headers, body, finalUrl, error}`.
  HTTPS only; shared app HTTP cookie storage; 10-second call timeout; 4 MiB response cap.
- `miyomi.queryAll(html, selector)` -> `[{text, html, attrs}]` using CSS selectors.
- `miyomi.getPref(key)` / `miyomi.setPref(key, value)` persist JSON per package.
- `miyomi.base64Encode(text)` / `base64Decode(text)`; `extractRegex(text, pattern)` returns
  the first capture group per match (whole match when no capture exists).
- `console.log/warn/error` are accepted and discarded; credentials are not logged.

Runtime: Rhino in interpreted mode, safe globals, Java class access denied, 15-second
instruction deadline; package cap 3 MiB, script cap 2 MiB. These limits do not make arbitrary
untrusted scripts safe against every resource-exhaustion case. Only install trusted code.
Import validation executes top-level code without host capabilities; put HTTP/preferences
calls inside handlers. Test malformed scripts, infinite loops, update identity and media kind.

The iOS runtime needs the corresponding host additions before these richer packages can run
unchanged there. Neither upstream APKs nor arbitrary third-party JS formats work automatically.
