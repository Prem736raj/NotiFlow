# Module 2 — local short-video observation

Policy: planning=deep; context_depth=dependency; verification_depth=impact;
delegation=none. Current fix scope (25 October 2026): Module 2 code, accessibility config, paired
English/Hindi resources, tests and this document. The restored root
SPEC_DIGITAL_WELLBEING.md contains the approved network exceptions, deferred
classifier and accepted limitations/external gate. Dependencies, database schema
and other modules are unchanged by this checkpoint. Existing edits are preserved.

```mermaid
flowchart LR
  Disclosure[Compose disclosure / consent] --> Settings[DataStore]
  Access[AccessibilityService visible snapshots] --> Detectors[Per-app detector profiles]
  Detectors --> Engine[Settling / identity / pager debounce]
  Engine --> Repo[Serialized local repository]
  Repo --> Room[(Room v5 events / mode sessions)]
  Room --> UI[Today / Monday-based week / calendar month]
  Room --> Notification[Foreground service + Stop]
  Room --> Bubble[Optional accessibility overlay]
```

Open Digital Wellbeing → Shorts / Reels counter. Accept the detailed disclosure,
then manually enable the service in Android Accessibility settings. Notification
permission is separately requested by Show live notification. The optional bubble
uses TYPE_ACCESSIBILITY_OVERLAY and requires no general draw-over-apps permission.
The service cannot click, swipe, capture screenshots, or perform gestures.
It is not marked as an accessibility tool; Play declaration/review is still required.

Counts are **experimental visible impressions**, not unique videos or playback
completions. Profiles for YouTube, Instagram and Facebook contain candidate IDs;
they have not been calibrated against installed production versions in this session.
Missing IDs/labels and very fast swipes cause undercounts; app updates can break
detection. No production accuracy claim is made. Watch-page opens are a proxy for
YouTube long-form viewing, not verified completed videos or autoplay video counts.

The service inspects at most 250 visible nodes / depth 24 every 500 ms while enabled.
Only the three supported apps are traversed; other foreground packages close the
observed interval. Labels are read only from profile identity, selected navigation,
and known ad-label IDs. Editable/password fields are skipped. Labels never enter
Room, notifications, or debug history. Debug is explicit opt-in, memory-only,
40 sampled records of latest event type/package/resource IDs/mode/index/count
decision, cleared when disabled/disconnected.
No network permission or upload path is introduced.

The same VideoObservationGate used by the service and tests requires two stable
samples at least 450 ms apart, including a stable pager index. Once an index has
been observed, only index changes count subsequent clips: captions arriving before
or after that change cannot count it twice. Consecutive settled indexed clips
under 900 ms apart are allowed. Without an index, changed video labels use a
900 ms debounce; late first metadata/index enriches the entry. Duplicate callbacks,
creator names, likes and comment counters do not add impressions. Missing pager
events after indexed entry deliberately undercount rather than guessing from
labels. Same-caption clips without indices cannot be distinguished. Leaving the
app or locking ends the impression; re-entry is a new visible impression.

Known ad IDs with English/Hindi ad markers are excluded; unknown ad layouts may
escape detection. The production traversal and fixtures share the same label
allowlist/sanitizer, including hidden/editable/password and foreign-package guards.
Profiles use exact resource IDs plus selected-tab/player-token fallbacks. They are
heuristics, not calibrated guarantees. The screen shows the latest available
pager/label signal and warns when neither is usable. These three-app diagnostics
contain booleans/mode/package/time only, stay in memory for review after returning
to NotiFlow, and clear on stop/disconnect. Older detectorVersion=1
history is retained and labelled as estimates; it cannot safely be repaired
without identities. New events use detectorVersion=2.

A YouTube watch-page entry counts once. A consecutive watch page requires a tap
under a supported related-video resource ID and a changed settled title within
ten seconds. Autoplay/title changes without navigation do not add opens. Supported
navigation IDs are in YoutubeShortsDetector.watchNavigationIds; inaccessible links,
same-title videos and unrecognised layouts can be missed. Known miniplayer roots
are excluded. These remain watch-page opens, not playback/completion counts.

VideoModeClock checkpoints each confirmed interval (normally every 500 ms) into
the existing mode-session row. A Room transaction writes count decisions and
checkpoints atomically; the engine advances only after success. Repeating a
checkpoint extends the same row without adding duration twice. There is no
ten-second buffer or lossy write queue. Lock, missing root, app/mode change,
wall-clock jump or a sample gap over 1500 ms breaks the interval. Abrupt termination
can still lose observations since the last committed sample; restart never
backfills downtime. Calendar totals clip both ends at local midnight and follow
Monday-based weeks, calendar months, DST and timezone changes.

The live service now returns START_STICKY for ordinary starts and re-reads saved
consent when recreated; Stop persists disabled state and returns START_NOT_STICKY.
The accessibility service attempts to start the live notification when counting
is enabled or rebound. Background-start restrictions can still require the
foreground Show live notification button. Force-stop, permission revocation and
OEM termination can create gaps; no service can guarantee survival. Follow the
in-app battery guidance and the physical-device checklist below. Battery cost of
the polling/checkpoint rate has not been measured on physical hardware.

The existing Room v1→v2 migration adds short_video_events(id,packageName,timestamp,kind,
detectorVersion) and video_mode_sessions(id,packageName,mode,startMs,endMs), retaining
screen-time tables; the existing migration chain continues through v5. This fix
adds no migration or schema change. The Module 2 delete action disables counting
and atomically deletes its events, mode sessions and dependent saved reports.
Screen-time and protection history remain separate. An epoch invalidates samples
already queued before deletion, even if counting is immediately re-enabled. No video
identity, caption, username, URL, screenshot or raw page text is persisted.

Extending support: implement ShortVideoDetector and register it in VideoDetectors;
prefer a ResourceDetector profile with explicit player/identity IDs. Update the
short_video_accessibility_service.xml package allowlist and the disclosure when
adding a package; extend counter presentation for any additional app. Add per-app
synthetic fixtures and calibrate with consented on-device observations. Do not add
broad text logging as a shortcut.

Device acceptance checklist (pending):
- Per app, manually view 100 clips and compare; log app version, locale, device,
  missed counts and overcounts. Repeat with slow and rapid swipes and reverse swipes.
- Ads, loading flicker, refresh, comments, DMs, normal feed, selected Reels tab with
  no player, same creator/different captions, missing caption, and pager-index drift.
- Short→normal, app switches, lock/unlock, split screen, PiP, disconnect/reconnect,
  notification Stop, denied notification permission, overlay off/on, reboot/force-stop.
- Local midnight, Monday and first-of-month boundaries, DST/timezone changes,
  Room migration preserving old data, counts across restart and independent deletion.
- Confirm debug contains no captions/usernames; measure CPU/battery on Pixel,
  Samsung, Xiaomi/Vivo/Oppo; TalkBack and 200% fonts.

References checked 23 October 2026:
- https://developer.android.com/reference/android/accessibilityservice/AccessibilityService
- https://support.google.com/googleplay/android-developer/answer/10964491

Existing Modules 3–6 are documented in WELLBEING_MODULES_3_6.md. The current
fix authorization covers Module 2 only; wait for the user's next instruction.

## Verification — 23 October 2026

- Final Gradle command: `:app:assembleDebug :app:testDebugUnitTest :app:lintDebug :app:connectedDebugAndroidTest --max-workers=2`.
- BUILD SUCCESSFUL; 111 JVM tests including eight new detector/engine tests.
- Android emulator suite passed, including event/session persistence and v1→v2
  migration preserving existing usage history. See the generated connected test XML.
- Debug APK generated; Room schema version 2 exported. Diff whitespace check passed.
- The initial lint run encountered an internal FIR analysis exception. Expression-level
  suppression annotations were moved to the class and final lint passed.
- Actual service binding, overlay behavior, live notification permission paths and
  per-app production accuracy were not exercised in this session. Device checklist
  above remains a release gate. No external app accounts or browsing data were used.

VERDICT: PASS for build and automated regression checks; live detector calibration pending.

## Module 2 fix checkpoint — 25 October 2026

| Requirement / audit gap | Implementation and evidence to verify | Acceptance state |
| --- | --- | --- |
| B1: one swipe counted twice | VideoCounterTest regression: index 0/A → index 1/A → late B counts only twice in total; engine trial copied before persistence | PASS: executed automated checks below |
| Per-app pluggable detection and ad/refresh filtering | ResourceDetector shared sanitizer, three profiles, VideoObservationGate; VideoCounterTest fixtures cover each profile and fallback | Synthetic coverage; production calibration pending |
| Today/week/month and per-app separation | VideoTotalsCalculator and its boundary/DST/timezone fixtures | PASS: executed automated checks below |
| B2: consecutive YouTube page opens | Navigation click plus changed title, timeout and autoplay tests; service TYPE_VIEW_CLICKED wiring | Supported profiles only; live YouTube acceptance pending |
| Mode timing/process death | VideoModeClock tests; ShortVideoDatabaseTest checkpoint/reopen and transaction rollback tests | PASS: executed automated checks below |
| Live notification, bubble, opt-in and debug | Existing Compose entry/disclosure → DataStore → bound accessibility service → Room → notification/bubble; scoped XML and START_STICKY recreation; English/Hindi warnings and safe debug decisions | PASS: emulator notification language/Stop; physical bubble/rebind checks OPEN |
| P1: per-app calibration | 100-clip checklist with app version, locale and missed/extra counts for all three apps | OPEN; neither synthetic tests nor a stock emulator establish production accuracy |

The older verification record above describes the 23 October implementation, not
this fix checkpoint. Current executed results are recorded below.

### Manual checks for this fix checkpoint

1. Install the debug APK. Open Digital Wellbeing → Shorts / Reels counter.
   Check that the disclosure is shown before Android Accessibility settings;
   decline first, then agree and enable only the short-video counting service.
2. For each supported app/version/locale, record the starting counter, enter
   Shorts/Reels, view 100 clips slowly, and compare the delta (first entry is an
   impression). Repeat reverse swipes, faster swipes, refresh and ads. One settled
   indexed change must not add another count when its caption arrives later.
   Record misses/extra counts and app versions; do not claim accuracy from fixtures.
3. Verify that other apps' counters do not increase. Remain in short mode for
   90 seconds and normal mode for 90 seconds; check the separate mode totals.
   Lock the phone or leave the app; those gaps must not be backfilled.
4. In YouTube, open A, tap a supported related-video link to B, then C without
   going home. Compare watch-open deltas. Title changes/autoplay without a tap
   must not add a new open. Unrecognised link layouts remain a calibration gap.
5. Enable the live bubble and notification; check per-app updates. Deny
   notification permission and check that the screen explains the service state.
   Use notification Stop; counting and the bubble must stop and remain disabled
   on reopening. Re-enable explicitly before continuing other checks.
6. Enable debug, use the supported apps, and return to inspect event type,
   package, resource IDs, mode, index and count decisions. There must be no
   captions, usernames, passwords, URLs or page text in debug or persisted rows.
7. Kill/reopen the process and verify committed counts/time remain and downtime
   is excluded. Force-stop requires manual reopening; START_STICKY is best effort,
   not an OEM survival guarantee. Exercise rebind and the app's battery guidance.
8. Stop/delete video history, re-enable immediately and verify deleted counts
   do not return. Check English/Hindi, dark mode and large text. Existing version-1
   events should show the historical-estimate warning before deletion.

Physical-app checks and battery measurements remain OPEN until actually performed.

### Executed verification for the 25 October fix checkpoint

Automated contract: compile/package the application and Android tests; full JVM
suite; lint with no new warnings/errors; real Room persistence, migration,
rollback/deletion and live-notification checks on Android 14; scoped XML and
English/Hindi keys; preserve unrelated source, schemas and dependencies.

- Final command: `.\gradlew.bat assembleDebug lintDebug testDebugUnitTest assembleDebugAndroidTest --continue --console=plain --max-workers=1`.
- `BUILD SUCCESSFUL in 13m 39s`; 95 actionable tasks, 32 executed and 63 up-to-date.
  Log: `app/build/module2-final-gradle.txt`.
- JVM: **169 tests, 23 suites, 0 failures, 0 errors, 0 skipped** (baseline 148).
  Module 2 JVM coverage: 21 counter/profile/settling cases, 5 mode-clock cases,
  3 period/interval/DST/timezone cases. See `app/build/reports/tests/testDebugUnitTest/index.html`.
- Lint: **0 errors, 98 warnings, 0 new warnings** compared by rule, message and
  file/column against the pre-change report. Exact locations/messages are in
  `app/build/reports/lint-results-debug.xml` and `.html`. No dependency upgrades.
- Android 14/API 34 emulator: **OK (6 tests), 0 failures**. Five
  ShortVideoDatabaseTest cases verify atomic rollback, stale-write rejection
  after deletion, v1→v5 migration, checkpoint/reopen durability and independent
  video-history deletion. The existing live-counter notification test verifies
  Hindi/English updates and the Stop action's persisted opt-out.
- Android tests were executed directly with ADB port 5038 after Gradle's
  connected runner used the wrong ADB server: it printed `device
  'emulator-5554' not found` despite returning BUILD SUCCESSFUL and running no
  tests. That Gradle result is **not** counted as device verification.
  The direct execution log is `app/build/module2-instrumentation-final.txt`.
  Reproduction after installing the two generated debug APKs:

```powershell
& "$env:LOCALAPPDATA/Android/Sdk/platform-tools/adb.exe" -P 5038 -s emulator-5554 shell am instrument -w -r -e class 'com.premraj.notiflow.wellbeing.ShortVideoDatabaseTest,com.premraj.notiflow.wellbeing.ExtrasInstrumentedTest#liveCounterNotificationFollowsSavedLanguageAndKeepsStopAction' com.premraj.notiflow.test/androidx.test.runner.AndroidJUnitRunner
```

- Before/after evidence: the indexed-swipe/late-caption regression failed against
  the old engine (`AssertionError`, previously VideoCounterTest.kt:12) and passed
  in the final suite. The queued-observation/delete regression failed on the
  first device run (`ShortVideoDatabaseTest.kt:42`, 1 failure of 6) and passed
  after the epoch fix. Its original output remains in
  `app/build/module2-instrumentation-before.txt`. An intermediate compile used
  an incomplete in-flight source snapshot and reported unresolved
  VideoObservationGate; verification was restarted after source edits stopped.
- Static checks passed: XML events/package allowlist and disabled gesture
  capability, paired and unique English/Hindi short-video resource keys, and
  the restored spec preserves the pasted requirements before the amendments.
- Hash comparison with the pre-edit baseline found 12 modified and 6 new source,
  test, resource and documentation files including the restored spec, no deleted
  files, and no changes to unrelated tracked/untracked source, build dependency
  definitions or exported Room schemas. Generated build/test outputs are extra.

Existing lint warning counts:

| Rule | Count |
| --- | ---: |
| DefaultLocale | 3 |
| InlinedApi | 1 |
| UnusedAttribute | 3 |
| AndroidGradlePluginVersion | 1 |
| GradleDependency | 8 |
| NewerVersionAvailable | 1 |
| ModifierParameter | 3 |
| PluralsCandidate | 16 |
| ObsoleteSdkInt | 4 |
| FrequentlyChangingValue | 1 |
| Overdraw | 1 |
| NotShrinkingResources | 1 |
| RedundantNamespace | 1 |
| IconLauncherShape | 5 |
| MonochromeLauncherIcon | 2 |
| IconLocation | 1 |
| UseKtx | 44 |
| HardcodedText | 2 |

VERDICT: PASS

This is the automated fix-checkpoint verdict. Full Module 2 release acceptance
remains OPEN/PARTIAL: 100-clip calibration on actual installed versions of all
three apps, unknown ad/refresh layouts, unsupported watch-page links, bubble and
accessibility rebind behavior, OEM kill/reboot behavior, and physical-device
battery measurements have not been verified. No universal accuracy or service
survival claim is made. Stop here and wait for the user's "next".
