# Miyomi PiP hotfix

2026-11-29. Local changes on `main`, HEAD `3a3b6f7dc`. Existing Round 5 and
other working-tree changes were preserved. No commit or publication was made.

## Cause and history

The new button path called `enterPictureInPictureMode(params)` and, immediately
after success, `startActivity(MainActivity)` with `REORDER_TO_FRONT | NO_ANIMATION`.
It did not specify NEW_TASK. This is S3: app navigation competing with PiP entry,
rather than a shared-session observer relaunching playback.

Android's ActivityStarter selects the source Activity's task for this kind of
launch, and REORDER_TO_FRONT searches that target task's history. PiP moves the
top playback Activity into the pinned window; it does not require launching the
underlying app Activity again. Miyomi's MainActivity.onCreate also immediately
finishes a non-root instance (`if (!isTaskRoot) { finish(); return }`). Launching
MainActivity from the player therefore can put another MainActivity in the
player's task and then finish it, exposing the player again. The extra launch is
the concrete regression in the button-only path and explains why older Home-entry
PiP did not have this conflict. This is a source/platform trace, not a device
reproduction or proof of a particular Xiaomi framework's callback sequence.

Platform references:

- [ActivityStarter task selection and reorder handling](https://android.googlesource.com/platform/frameworks/base/+/ff7bc1e80336c6378c9a43ae8ec04bd8d50d5379/services/core/java/com/android/server/wm/ActivityStarter.java), computeTargetTask and recycleTask.
- [Android PiP guidance](https://developer.android.com/develop/ui/views/picture-in-picture), especially the underlying Activity and lifecycle sections.

There is **no introducing commit in this checkout**. `git log -S enterFloatingWindow`
for VideoPlayerActivity has no result: that function, the button change, manifest
landscape/singleTop attributes and session extraction were all uncommitted Round 5
changes. `git diff HEAD` locates their introduction. HEAD `3a3b6f7dc` still has the
old orientation-toggle button and Home-only PiP entry. The last committed change
to the player is `447d157e3`; `9bf71ccff` added the existing PiP manifest support
and configChanges. `6243e110d` initially introduced runtime orientation handling.
MainActivity was last changed in `7d138c625` and has no working-tree change.
Assigning this regression to one of those commits would be inaccurate.

## Before the hotfix

Button: Media3 fullscreen-button listener -> enterFloatingWindow(showApp=true)
-> platform PiP -> start/reorder MainActivity.

Home: Android 12+ automatic entry from setAutoEnterEnabled(canEnterPiP); older
Android -> onUserLeaveHint -> enterFloatingWindow(showApp=false). No overlay API.

The host is VideoPlayerActivity, a separate Activity initially launched in the
same app task. There is no separate task affinity or NEW_TASK player launch.

| Manifest attribute | Value (retained) |
| --- | --- |
| supportsPictureInPicture | true |
| resizeableActivity | true |
| configChanges | orientation, screenSize, smallestScreenSize, screenLayout, keyboardHidden |
| launchMode | singleTop |
| screenOrientation | sensorLandscape |
| taskAffinity | absent; inherits the application's affinity |
| excludeFromRecents | absent; default false |
| noHistory | absent; default false |
| autoRemoveFromRecents | absent; default false |

Orientation writes existed in onCreate, onNewIntent and PiP-exit callback. None
existed in onPause, onStop, onDestroy or a Compose dispose. There was no previous
orientation-restoration helper. The fullscreen Boolean/toggle had already been
removed by Round 5. onCreate enabled edge-to-edge, disabled decor fitting and set
cutout mode; these configure the window, not requestedOrientation. System bars
were hidden onCreate, configuration changes, focus gain and PiP exit. Session
events set/clear KEEP_SCREEN_ON. No other orientation writer or window-change
effect exists in the player/session or MainActivity.

Parameters used ExoPlayer.videoSize, pixel aspect ratio and a clamped Rational;
unknown height fell back to 16:9, but zero width and nonfinite pixel ratios did
not. A global visible surface/view rect supplied sourceRectHint. RemoteAction
already used valid Android play/pause icons and an immutable getBroadcast
PendingIntent, received by a non-exported receiver. Titles/icons followed
playWhenReady. Entry exceptions were not caught; a false result was silent.

## Suspect findings and exact changes

| Suspect | Finding / hotfix |
| --- | --- |
| S1 recreation | Required manifest flags already present. No evidence density changes caused the symptom; manifest retained. |
| S2 orientation | Not proven as the initiating fault. All runtime writes now go through a guard excluding entry, PiP and finishing. Normal-window onCreate/onResume/onNewIntent can apply landscape; PiP callbacks do not. No restore-on-pause/dispose added. Each Activity owns its orientation, so MainActivity has no orientation to restore here. |
| S3 foreground navigation | Removed the successful-entry startActivity/reorder entirely. Existing screen underneath is revealed by Android. MainActivity has no player-session observer; Details/Home/Library launches are user actions. Player intent reorder/singleTop flags remain only for those explicit Play/Resume actions. |
| S4 teardown | No onPause teardown. Added a tested stop policy: entry/configuration retains, ordinary background pauses, real finish closes, stopped PiP on an interactive unlocked screen closes. Screen-off/lock retain. A remembered PiP state covers dismissal callback ordering. Destroy closes only on a real non-configuration finish. Removed the PiP-exit CREATED-state finish heuristic. |
| S5 parameters/timing | One explicit entry function for button and Home on all supported versions; automatic entry disabled to avoid a second entry mechanism. Require resumed/not finishing, feature and app-op permission; check Boolean result; show a reason for rejection/exception. Use actual size with finite positive validation, 16:9 fallback, safe integer clamping; use only nonempty visible rects. Retain immutable broadcast actions. |
| S6 forced fullscreen | No leftover portrait/fullscreen state. Immersive updates now return during entry/PiP. Runtime landscape writes centralized and guarded. |
| S7 OEM/permission | Feature/app-op checks retained and disabled-permission explanation retained. No evidence establishes a Xiaomi restriction. No custom overlay proposed or implemented. |
| S8 rendering | Same AndroidView/surface and session player retained; no prepare, load or release added to mode changes. PiP preparation hides gesture feedback/level/scrub overlays and controls, disables gestures and uses FIT. Expansion restores session zoom and control visibility. |

The entry function does not navigate, change orientation, flip fullscreen state,
pause, prepare or replace the player. Only Android's expansion or an explicit
user Play/Resume request brings it forward. Shared-session persistence, scrubbing,
pinch thresholds and brightness/volume gesture behavior outside PiP are retained.

## Verification

Eight new JVM tests cover actual and pixel-adjusted aspect ratio, both clamp
boundaries, zero/negative/unknown dimensions, NaN/infinite/zero/negative pixel
ratios, orientation guards, entering PiP, dismissal, lock/screen-off, configuration
changes, ordinary background, normal Back/real finish and destroy decisions.
Existing VideoPlayerSession tests cover retained player identity, no re-prepare,
paused state, pending loads, closure and process restoration.

Validation command:

```powershell
. .\.gradle\setup\env.ps1
.\gradlew.bat :app:spotlessApply :app:spotlessCheck :domain:testDebugUnitTest :core:common:testDebugUnitTest :app:testDebugUnitTest :app:assembleDebug -Preplace-debug=true --max-workers=1 --console=plain
```

Debug build: **BUILD SUCCESSFUL** (11m 48s).
Unit tests: **320 tests / 47 suites; zero failures, errors or skips**:
app 205/41, domain 93/5, core/common 22/1. All eight new PiP tests passed.
Authoritative log: `.gradle/pip-hotfix-validation.log`.
Final `:app:spotlessApply :app:spotlessCheck`: **BUILD SUCCESSFUL** (14s); formatting only after compilation/testing, with no semantic changes. Log: `.gradle/pip-hotfix-format-final.log`.
`git diff --check` is clean.
Graph refreshed with `graphify update .`; unsupported file types mean the graph
does not cover the entire repository.

The JVM tests validate numeric/decision logic and session behavior, not Android's
task manager or a rendered PiP transition. No runtime verification, installation,
device setup or release build is part of this hotfix. Device/OEM behavior and
the reported visual outcome cannot be confirmed without running the app; no
device-testing request is made.
