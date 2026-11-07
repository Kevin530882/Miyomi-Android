# Device verification, 2026-11-06

Device: POCO X3 GT (21061110AG), Android 13. Updated `app.mihon.dev` with `adb install -r -t`, preserving existing app data. USB debugging became stable after restarting ADB and accepting the authorization prompt. No release build, commit, push, repository auto-trust, tracker write, or global TLS/DNS setting change was performed.

## Verified on the phone

- Browse renders outlined Videos/Comics pills. Tapping Comics opens its original Sources/Extensions/Migrate tabs; Videos retains its separate Sources/Extensions lists.
- Player Back icon is at the upper left; Stream/server is at the upper right; HD quality is beside CC; fullscreen is after Settings.
- Portrait and landscape render without the former panel underneath the video. The fullscreen button rotates the player; Back first returns to portrait, then exits playback.
- A public Sintel trailer from `https://media.w3.org/2010/05/sintel/trailer.mp4` played through a temporary localhost server and ADB reverse. Playback, pause/seek, fullscreen, and the quality/stream chooser dialogs were exercised. The quality dialog showed Auto and the actual 854 × 480 track.
- Both temporary test entries were removed from the library. The localhost server was stopped and its ADB reverse mapping removed. Existing extension installations and user data were retained.
- AnimeOnsen loaded its catalog. The reported application-level `ClassNotFoundException` was not reproduced during this session. An unrelated `FeatureFlagsImplExport` boot-class-loader warning appeared in Android logs; that warning alone is not evidence of a failed extension.

Screenshots and UI dumps are stored locally under `.gradle/device-tests/`: `browse-pills.png`, `player-portrait-playing.png`, `fullscreen-click.png`, `quality-dialog.png`, and `stream-dialog.png`. They are ignored development artifacts, not uploaded screenshots.

## Provider findings

| Source | Observed result | Meaning |
| --- | --- | --- |
| Mapple, Yuzono 16.8 | Before: `Unable to resolve host "mapple.funmovie"`. After: `HTTP error 403`. Catalog and episode listing loaded. | Mihon's video integration swallowed a hoster error and tried an incompatible legacy URL. Version-aware dispatch fixes that false DNS request. Mapple's original provider rejection remains unresolved. |
| MovieBox, MSR 14.6 | A standalone request using its published request format returned `441`, `UNAUTHORIZED`, `miss token` for search; Popular returned 200. Phone screenshots also show 441 for details/episodes. | This reproduces outside Mihon. The extension's authentication/session flow needs a provider-compatible update. No app-wide authentication or TLS bypass was added. |
| AnimeOnsen, Yuzono 14.10 | Catalog loaded on the phone. | The delayed missing-class report remains unconfirmed. Unchanged APKs now keep their existing source instances/class loaders; extension load failures log their complete exception for future diagnosis. |

MovieBox implementation reviewed: [MSR MovieBox source](https://github.com/msrofficial/anime-extensions/blob/main/src/hi/moviebox/src/eu/kanade/tachiyomi/animeextension/hi/moviebox/MovieBox.kt). Mapple implementation reviewed: [Yuzono Mapple source](https://github.com/yuzono/anime-extensions/blob/master/src/en/mapple/src/eu/kanade/tachiyomi/animeextension/en/mapple/Mapple.kt). Installed Mapple method signatures were also checked against its actual APK to confirm the hoster API.

## Repository checks

| Requested index | Result during this session |
| --- | --- |
| `https://raw.githubusercontent.com/msrofficial/anime-repo/repo/index.min.json` | Responded successfully; legacy JSON with repository metadata. |
| `https://github.com/Secozzi/aniyomi-extensions/raw/repo/index.pb` | Responded successfully; Protobuf index. |
| `https://raw.githubusercontent.com/yuzono/anime-repo/repo/index.min.json` | Responded successfully; legacy JSON with repository metadata. |
| `https://raw.githubusercontent.com/almightyhak/aniyomi-anime-repo/main/index.min.json` | HTTP 404. No replacement URL was assumed or added. |

## Build verification and limits

`:app:spotlessCheck :app:testDebugUnitTest :app:assembleDebug` passed, all 63 tests successful. The shared network helper, both protected Gradle files, and manifest retained their pre-change hashes.

This pass validates the requested layout and basic controls with a progressive video. It does not establish compatibility with every provider, long-running session, adaptive HLS rendition, subtitle format, or codec. No authenticated tracker synchronization was tested.
