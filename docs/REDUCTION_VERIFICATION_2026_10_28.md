# Module 4 fix verification — 28 October 2026

Policy: planning=deep; context_depth=dependency; verification_depth=impact;
delegation=none. Scope is the approved P5/P6 fixes and reduction acceptance.
No dependency or schema upgrades; prior network/Play/OEM gates remain unchanged.

| Item | Implementation and executable coverage |
|---|---|
| P5: corrected shorts caps | ReductionEvidence.shortCount filters app, local day, SHORT and version 2. ReductionAccessibilityService calls it for the real limit decision. ReductionEvidenceTest covers boundaries, legacy, wrong app, LONG and future records. |
| P5: health and normal viewing | Service requires enabled/connected/storage healthy and a supported fresh SHORT sample. Confirmed panel stays latched while obscuring samples, but detector loss/history clear/foreground change releases it. ReductionScreen displays English/Hindi status via ViewModel flows. |
| P6: continuous run | Current durable session ID plus Room row, accepted v2 events and a foreground/screen-off fence define the last-ten-minute count. Tests cover long clips, new session, normal mode, stale/future checkpoints, app/screen fences and interval boundaries. |
| P6: rate limit | DataStore atomic per-app claim persists across service restart. Isolated concurrency/reopen/clock-rollback Android tests. |
| Snooze | Atomic persisted grants, max two per app/day, five-minute expiry, ten-second minimum, concurrent-tap rejection and schedule/disabled-rule recheck. Policy and isolated DataStore tests; actual schedule overlay test. |
| Schedule/interruption | Cross-midnight and exclusive end policy tests. Actual accessibility binding, no content capability, ten-second schedule pause, disabled snooze and Home dismissal in ReductionInstrumentedTest. |
| Real panel regression | ReductionEnforcementTest seeds a synthetic persisted v2 impression and confirmed mode metadata; real service/YouTube foreground panel must survive stale sampling and release on counter disable, then leave NORMAL mode usable. This does not validate third-party detector accuracy. |

## Commands and results

Initial run: debug assembly, lint and 208 JVM tests passed, but Android-test
compilation failed at ReductionEnforcementTest.kt:75 because `arrayOf(pkg, stamp)`
inferred an invalid reified intersection type. Fixed to `arrayOf<Any>(pkg, stamp)`;
the final rerun below must establish test APK success. No production assertion or
lint suppression was weakened. A separate real disk close/reopen test was added
for snooze and doom-alert persistence.

A further concurrency review bounded accepted events to the exact persisted
checkpoint end and revalidated current short mode after database reads. Added a
regression for newer-run impressions. A command-line attempt failed before build
execution because PowerShell split an unquoted Kotlin `-P` property; rerun quotes
the complete property. The log is `app/build/module4-command-argument-failure.txt`.

Android 14 `audit34`, read-only clone on dedicated ADB port 5038,
`emulator-5562`, 480×800 with density overridden to 160:

- `ReductionEnforcementTest`: **OK (1 test)**, 18.739 seconds.
- `ReductionInstrumentedTest,ReductionSettingsTest,ShortVideoDatabaseTest`:
  **OK (11 tests)**, 20.657 seconds. Total **12 Android tests**, zero final failures.
- Includes an actual disk DataStore close/reopen, concurrent atomic grants, exact
  alert boundaries/rollback/per-app isolation, actual service no-content capability,
  ten-second scheduled overlay and Home dismissal, durable video rollback/migration.
- First enforcement attempt failed `Own overlay must not clear the confirmed cap`.
  Android events showed YouTube opening GrantPermissionsActivity during the wait;
  leaving for this exempt controller correctly released the cap. Granted YouTube’s
  POST_NOTIFICATIONS in the isolated guest before retrying. The assertion and
  timeout were unchanged. Guest SystemUI was also restarted after boot ANRs;
  no host process or physical device was modified. This fixture requires a stable
  YouTube foreground (complete system permission prompts before running it).
- Inspected `app/build/verification/module4/short-cap.png`: all panel text/buttons
  readable at five seconds; Snooze/Review disabled. Captured during the initial
  run, before the permission-controller transition, so this is layout evidence.
  `short-cap-final.png` captured after the successful run shows Home, not the panel.
- Logs: `app/build/module4-enforcement-first-attempt.txt`,
  `app/build/module4-enforcement-device.txt`, `app/build/module4-regression-device.txt`.
- The owned emulator was closed after verification. Read-only clone changes,
  including YouTube’s permission grant, are discarded. Test options and enabled
  accessibility-service list were restored by the fixtures.

Final command, after the last production and test edits:

```powershell
$env:JAVA_HOME='C:\Program Files\Eclipse Adoptium\jdk-21.0.12.101-hotspot'
.\gradlew.bat assembleDebug lintDebug testDebugUnitTest assembleDebugAndroidTest --continue --console=plain --max-workers=1 '-Dorg.gradle.jvmargs=-Xmx1536m -Dfile.encoding=UTF-8' '-Pkotlin.compiler.execution.strategy=in-process'
```

**BUILD SUCCESSFUL in 7m 58s**, 95 actionable tasks (24 executed, 71 up-to-date).
Debug and Android-test APK assembly passed; lint **0 errors / 98 warnings**;
**209 JVM tests / 27 suites**, zero failures/errors/skips. The reduction-specific
JVM coverage is 16 tests (7 policy + 9 evidence). Final log:
`app/build/module4-verification-final.txt`. Device tests used this final app APK;
the final Android-test packaging task was up-to-date with the already tested APK.

`python -X utf8 scripts/check_wellbeing_locales.py`: PASS, 432 Wellbeing / 433
translatable app strings, matching English/Hindi argument signatures.
`git diff --check`: PASS; existing LF→CRLF notices only.
No dependency changes or Room entity/schema changes relative to Module 4 baseline.

Final lint warning inventory (complete text and locations in
`app/build/reports/lint-results-debug.txt` and `.html`):

| Warning ID | Count |
|---|---:|
| UseKtx | 44 |
| PluralsCandidate | 16 |
| GradleDependency | 8 |
| IconLauncherShape | 5 |
| ObsoleteSdkInt | 4 |
| DefaultLocale | 3 |
| UnusedAttribute | 3 |
| ModifierParameter | 3 |
| MonochromeLauncherIcon | 2 |
| HardcodedText | 2 |
| InlinedApi | 1 |
| AndroidGradlePluginVersion | 1 |
| NewerVersionAvailable | 1 |
| FrequentlyChangingValue | 1 |
| Overdraw | 1 |
| NotShrinkingResources | 1 |
| RedundantNamespace | 1 |
| IconLocation | 1 |


## Manual acceptance

1. Settings → Digital Wellbeing → Limits, focus & weekly goals. Review the
   disclosure and enable the separate limits accessibility service. Enable the
   short-video counter separately. Check off/disconnected/stale status in English
   and Hindi, including returning from Android settings.
2. Set a small shorts-only cap for one supported app. Watch confirmed shorts until
   it is reached. Confirm the full-screen panel stays for the entire ten-second
   pause. Home/habit remain available; Review and Snooze unlock only after ten
   seconds. Normal videos should remain usable after leaving the shorts screen.
   Confirm Instagram/Facebook/YouTube counts do not spend each other’s caps.
3. Snooze for five minutes, double-tap rapidly, restart the app/service and verify
   only one grant was spent. After expiry repeat once; after the second expiry
   Snooze must be unavailable. Check local-midnight reset. Normal time caps and
   shorts caps share the same per-app daily grant budget.
4. With a shorts cap panel open, disable/revoke the counter, then re-enable it.
   Confirm release and fresh-sample reactivation. Clear short history and confirm
   the old cap releases. Time limits/schedules must remain independent.
5. Set doom threshold 10. Watch one continuous short-mode run including a clip
   longer than 60 seconds; the clip must not reset prior impressions. Leave the
   app, switch to normal mode, lock/unlock and restart the service separately;
   earlier-run impressions must not bridge into the new run. Verify displayed
   count against recorded impressions in the current ten-minute window. Repeat
   across midnight. Alerts are at most once per app per ten minutes, even after
   restarting the service. A clock rollback conservatively delays the next alert.
6. Set a one-minute time limit with Usage Access/consent. Exercise the actual
   usage boundary and missing-permission state. Create focus/bedtime rules,
   including overnight with selected start days. Active schedules override a
   running snooze; an already open daily panel must not grant a schedule bypass.
7. Check screen-off, Home/Back, notification shade, incoming call, emergency UI,
   launcher/settings, large font, TalkBack, widget sizing/update and OEM battery
   restrictions on physical devices. These are acceptance gates, not established
   by synthetic mode metadata or an emulator build.


VERDICT: PASS for the scoped implementation and final automated checks.
Real third-party app/OEM/physical acceptance remains open; this checkpoint does
not establish complete product acceptance or resolve the earlier DNS/Play gates.
Wait for the user’s "next" before Module 6.


## Changed files relative to this checkpoint’s baseline (16)

- `app/src/androidTest/java/com/premraj/notiflow/wellbeing/ReductionEnforcementTest.kt`
- `app/src/androidTest/java/com/premraj/notiflow/wellbeing/ReductionSettingsTest.kt`
- `app/src/main/java/com/premraj/notiflow/wellbeing/reduction/ReductionAccessibilityService.kt`
- `app/src/main/java/com/premraj/notiflow/wellbeing/reduction/ReductionEvidence.kt`
- `app/src/main/java/com/premraj/notiflow/wellbeing/reduction/ReductionPolicy.kt`
- `app/src/main/java/com/premraj/notiflow/wellbeing/reduction/ReductionScreen.kt`
- `app/src/main/java/com/premraj/notiflow/wellbeing/reduction/ReductionSettings.kt`
- `app/src/main/java/com/premraj/notiflow/wellbeing/shortvideo/ShortVideoAccessibilityService.kt`
- `app/src/main/java/com/premraj/notiflow/wellbeing/shortvideo/ShortVideoData.kt`
- `app/src/main/res/values-hi/wellbeing_strings.xml`
- `app/src/main/res/values/wellbeing_strings.xml`
- `app/src/test/java/com/premraj/notiflow/wellbeing/ReductionEvidenceTest.kt`
- `app/src/test/java/com/premraj/notiflow/wellbeing/ReductionPolicyTest.kt`
- `docs/REDUCTION_MODULE.md`
- `docs/REDUCTION_VERIFICATION_2026_10_28.md`
- `docs/WELLBEING_MODULES_3_6.md`
