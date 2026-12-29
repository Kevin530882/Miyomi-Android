# Android cloud sync setup

The Android app uses the Google Apps Script web app in `Code.gs` to read and write
`miyomi-sync-v1.json` in folder `1Xg5qxdQY5geaeTL7FJdGgTg7CSZdCLR6`.
It does not use Google OAuth in the app. Deploying the bridge requires a one-time
Google authorization by the folder owner. The folder URL alone cannot accept uploads.

1. Create a standalone project at https://script.google.com while signed in as the folder owner.
2. Paste `Code.gs` into its editor.
3. In Project settings, add script property `WRITE_KEY` with a long random value.
4. Deploy > New deployment > Web app. Execute as **Me**, access **Anyone**.
   Authorize Drive access and copy the deployment URL ending in `/exec`.
5. In Android: More > Settings > Data and storage > Google Drive sync.
   Enter the deployment URL and the same write key. Save, then press **Sync now**.
6. Enable automatic sync for connected background work (approximately every 15 minutes)
   and app startup. Use Sync now before switching devices. Background execution depends
   on Android's scheduling and battery restrictions.

No deployment or live Drive writes were performed during implementation. The bridge is
restricted to the folder above. Never put the write key in a public repository or file.

## Wire contract for the future iOS client

POST JSON `{folderId, key, document: {version: 1, records: [...]}}`.
The response is `{ok: true, document: ...}` or `{ok: false, error: ...}`.
Follow Google's response redirects. Treat `ok: false` as a failure, even with HTTP 200.

Every record is `{key, value, revision, device}`. Its key is
`{kind: "comic" | "video", sourceId: decimalString, url, unitUrl, field}`.
An empty `unitUrl` denotes a title. URL values are source-specific identity strings;
do not normalize them differently across clients. Source IDs must remain strings.

Fields: title `metadata` and `inLibrary`; unit `metadata`, `bookmark`,
comic `read`/`page`, video `watched`/`position`/`duration`. Metadata contains title/cover
or unit name/number; video title metadata also carries categories and parentUrl.
Positions and durations are milliseconds. Pages are zero-based. Metadata chapter/episode
numbers, seasonNumber and seasonOrder are decimal strings to avoid JSON number
canonicalization differences between Kotlin, JavaScript and Swift.
Video metadata preserves fetchType and parentUrl for season-based sources.

Use per-field logical revisions, incrementing above the largest observed revision.
Merge by `(revision, device)` using ordinal string order; the larger tuple wins.
Keep the same device identifier and durable local baseline across app restarts.
Concurrent edits to the same field resolve deterministically, not by wall-clock time.
False membership/read/watched values are explicit changes and must be retained.
Removing a title must not delete its unit progress records. Do not sync credentials,
scripts, publisher trust, download paths, or downloaded media.

Android tracks source/title/unit identities, including separate season URLs.
The iOS work must map its package-based source identifiers to these stable source IDs.
Comic category synchronization, tracker links, local CBZ/direct-file transfer and
cross-site migration identity links are outside this v1 sync contract.

## Verification after your APK build

- On two Android installs, use the same endpoint/key. Add a comic and a video on A;
  sync A, then B. Confirm library entries and progress appear on B without installing sources automatically.
- Read a chapter / watch an episode on A; sync both. Test exact resume position and bookmarks.
- Mark unread/unwatched on B; sync B then A. Confirm the reset propagates.
- Remove a title on B; sync both. Confirm A removes membership and retains progress.
- Make unrelated changes offline on each device, then sync A/B/A. Confirm both survive.
- Repeat a sync unchanged; confirm no duplicate titles, episodes, or chapters appear.
- Supply the wrong key: an error must appear and local changes must remain available for retry.
- For migration, tap a library video's title, search for a replacement, open it,
  choose Add to library and tap the old entry in Possible duplicates. Confirm the
  Select data to include dialog appears. Exercise Cancel, Copy, Migrate, and season selection.

Device, hosted bridge and cross-platform acceptance require your deployment and builds.
