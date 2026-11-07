# Video extension review, 2026-11-06

This is an upstream repository/source-code and issue review, not a certification of error-free playback. The user requested this list independently of their phone. Repository indexes describe available packages; they do not contain a working/broken flag or guarantee audio/subtitle availability for individual titles.

Requirements: anime may be English-dubbed or original audio with English captions; movies/TV may have English audio or other audio with English captions. A source's `en` catalog language alone does not prove that its streams satisfy these requirements.

## Candidates matching the requested content

| Repository | Extension/version in current index | Use and conditions | Evidence scope |
| --- | --- | --- | --- |
| Yuzono | MoviesMod 16.4 | Movies/TV; select English or dual-audio releases and their English audio track. Other releases require an actual English subtitle track. | Published candidate; no matching open issue title found in the reviewed backlog. Individual audio/caption tracks and playback remain unverified. |
| Yuzono | KissKH 16.10 | Primarily Asian films/TV. Eligible when the selected episode provides English subtitles; English audio is not assumed. | Source explicitly fetches subtitle tracks and passes them to HLS extraction. No matching open issue title found. Availability depends on the title. |
| Yuzono | AnimeOnsen 14.10 | Subtitled anime; choose English subtitles. | Source explicitly exposes external subtitle tracks and a preferred-subtitle-language setting. No matching open issue title found. |
| Yuzono | KickAssAnime 14.63 | Anime; choose English dub or an English-subtitled Japanese stream. | Source provides per-title languages and preferred/secondary audio language, including English. No matching open issue title found. Subtitle availability must still be checked on the chosen stream. |
| Yuzono | AnimeGG 14.2 | Anime; choose SUBBED or DUBBED rather than RAW, subject to the actual language. | Source labels these stream variants and offers a preferred-language setting. No matching open issue title found. Hardcoded subtitles may not appear in a player's CC menu. |
| Secozzi | Jellyfin 17.2 | Your configured server/library; use English audio or English subtitles. | Source/library/account setup required. Subtitle support exists; this is not a ready-made public catalog. |
| Secozzi | Torbox 17.2 | Your configured account's media, with suitable audio/subtitles. | Account/API key and suitable cached media required; no blanket subtitle or playback guarantee. |

These are candidates to try, not sources independently verified end to end in this custom Mihon release. Absence of an open report does not establish compatibility. The Yuzono review inspected 217 open issues and compared relevant titles, not every issue comment or every provider stream.

## Sources excluded from the initial shortlist

- MSR publishes Toonstream 14.5, AnimeDubHindi 14.4, and MovieBox 14.6. Its README calls them working, but the first two are Hindi-oriented and sufficient English audio/caption coverage was not established. MovieBox has an independently reproduced 441 authentication error. A maintainer's README status is not runtime proof.
- AniZone has an open listing/StackOverflowError report, even though a particular title played successfully during the earlier device checks in this session.
- Mapple has a validated playback failure report and previously returned HTTP 403 in this app.
- AnimePahe has an open download failure report. This does not imply every streaming title fails, but it does not meet an error-free requirement.
- UHD Movies and PinoyMoviePedia have validated open video-availability reports. WcoAnimeSub's own source code disables text search because the site search is broken.
- Secozzi's Stremio 17.2 is marked as a torrent extension in its Protobuf index. This app currently filters torrent extensions out; do not recommend it as supported by this build. Its JSON index is a placeholder, so use the supplied `index.pb` URL.

## Primary references

- [Yuzono current index](https://raw.githubusercontent.com/yuzono/anime-repo/repo/index.min.json), [open issues](https://github.com/yuzono/anime-extensions/issues).
- [MSR current index](https://raw.githubusercontent.com/msrofficial/anime-repo/repo/index.min.json), [maintainer status](https://github.com/msrofficial/anime-extensions).
- [Secozzi Protobuf index](https://github.com/Secozzi/aniyomi-extensions/raw/repo/index.pb), [setup](https://github.com/Secozzi/aniyomi-extensions).
- [MoviesMod source](https://github.com/yuzono/anime-extensions/blob/master/src/en/moviesmod/src/eu/kanade/tachiyomi/animeextension/en/moviesmod/MoviesMod.kt), [KissKH source](https://github.com/yuzono/anime-extensions/blob/master/src/en/kisskh/src/eu/kanade/tachiyomi/animeextension/en/kisskh/KissKH.kt).
- [AnimeOnsen source](https://github.com/yuzono/anime-extensions/blob/master/src/all/animeonsen/src/eu/kanade/tachiyomi/animeextension/all/animeonsen/AnimeOnsen.kt), [KickAssAnime source](https://github.com/yuzono/anime-extensions/blob/master/src/en/kickassanime/src/eu/kanade/tachiyomi/animeextension/en/kickassanime/KickAssAnime.kt), [AnimeGG source](https://github.com/yuzono/anime-extensions/blob/master/src/en/animegg/src/eu/kanade/tachiyomi/animeextension/en/animegg/AnimeGG.kt).
- Open reports: [AniZone #1241](https://github.com/yuzono/anime-extensions/issues/1241), [Mapple #1196](https://github.com/yuzono/anime-extensions/issues/1196), [AnimePahe #975](https://github.com/yuzono/anime-extensions/issues/975), [UHD Movies #484](https://github.com/yuzono/anime-extensions/issues/484), [PinoyMoviePedia #485](https://github.com/yuzono/anime-extensions/issues/485).

Local upstream snapshots are ignored artifacts under `.gradle/video-source-investigation/`. Review results can change after source or provider updates.
