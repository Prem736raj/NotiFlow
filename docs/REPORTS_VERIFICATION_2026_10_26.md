# Module 3 report checkpoint — 26 October 2026

Verification resumed 28 October 2026 after an interrupted build. Final evidence is
recorded below; earlier successful passes alone do not establish this checkpoint.

Approved scope: P4 report count quality/versioning and scheduling/notification acceptance.
Policy: planning=deep, context_depth=dependency, verification_depth=impact,
delegation=none. Changes are scoped to reports, notification navigation, report
resources/tests/docs. No dependencies, Room schema or historical event rows changed.

## Counting and saved-report compatibility

Report payload format 2 records count semantics v2 and per-app total/current/legacy/
unverified breakdowns. ReportCountQuality uses the same persisted SHORT events as
the counter, clipped to [start,end); LONG events are excluded. Versions below 2
are legacy; future versions are unverified. Original totals remain visible, with
explicit quality notes in English/Hindi in the UI and PDF/PNG. Legacy counts cannot
be reliably repaired from saved aggregates. Legacy/future counts do not trigger the
short-cap tip. These labels describe counting rules, not validated live-app accuracy.

Unversioned saved JSON remains readable with quality unknown; it is never silently
upgraded to verified counts. Unsupported report formats fail through the saved-report
error path. Regeneration reads the original available events and records metadata.
Successful DailyStats rows include zero-use days in refresh coverage. Coverage is
still limited by Android history; it does not prove continuous observation.

## Scheduling and optional delivery

Existing consent-gated application startup calls CaptureRecovery.restoreWork,
which calls UsageRefreshWorker.schedule and ReportWorker.schedule. One unique
12-hour periodic report worker generates the completed daily, weekly and monthly
periods. WorkManager can delay execution; this is not an exact midnight alarm.
Turning off usage consent cancels usage/report work. Workers recheck consent and
Usage Access, preserve coroutine cancellation, and bound transient retries.

ReportNotifier is off by default. It checks app opt-in, consent, Android 13+
notification permission, global notification enablement and channel importance before
posting or marking delivery. Delivery is deduplicated by period/start/zone and honors
legacy sent markers. Content is generic/private; no usage values are in notifications.
Each period has its own pending intent. Report notification navigation goes through
MainActivity and the existing app lock, then the same localized report screen.
The notification carries the saved report key (period/start/zone), so tapping it after
a calendar boundary loads that report rather than silently generating a newer one.
Deleted history shows an error; navigation does not reconstruct missing history.
Consumed report extras are removed from the Activity intent so returning with Back
and recreating the Activity does not reopen a previously consumed notification.

## Verification

Final verification completed 28 October 2026 after the last source change.

Command: `.\gradlew.bat assembleDebug lintDebug testDebugUnitTest assembleDebugAndroidTest --continue --console=plain --max-workers=1`.

- BUILD SUCCESSFUL in 4m 1s. Debug and instrumentation APKs built.
- JVM: 201 tests / 26 suites, zero failures/errors/skips. Six new report-quality tests
  cover mixed versions, every period boundary, legacy payloads, future formats and
  invalid count breakdowns, alongside the existing engine/codec regression tests.
- Lint: zero errors, 98 warnings (same count as Module 1 baseline). Existing report
  export UseKtx suggestions remain; no dependency upgrades were made.
- Direct API 34 instrumentation: **OK (16 tests)** in 17.615 seconds. Report tests (8)
  and capture/settings/Room regression tests (8), zero failures.
- Report repository tests cover all three periods, mixed detector versions,
  zero-use refresh coverage, saved-report loading and count-only block aggregation.
- Actual WorkManager execution persisted daily/weekly/monthly reports; startup
  scheduling kept a single unique 12-hour periodic request; consent-off canceled it.
- Notification tests start with POST_NOTIFICATIONS revoked externally, verify off by
  default / denied permission leaves delivery pending, then grant permission and
  verify private notifications, unique period destinations and suppression of repeats.
- The UI destination test opens a saved 2020 weekly report, verifies consumed intent
  extras, returns with Back, recreates the Activity and confirms no replay.
- Native PDF/PNG tests validate English/Hindi output, pagination, final-page content
  and FileProvider access. Inspected both synthetic PNG previews: quality notes,
  per-app total/v2/legacy/unverified counts, charts and final tips are readable.

Initial device run: 15/16 passed; navigation timed out. A diagnostic screenshot showed
System UI ANR over the app, and event logs also showed launcher/Gmail/Play Services/
Chrome ANRs. The 480x800 test display retained 420 dpi despite the emulator argument.
On the disposable emulator only, changed density to 160, font scale to 1.0, guest RAM
from 1024 to 1536 MiB and restarted the hung System UI process. The unchanged
navigation test then passed individually (6.337s) and the complete 16-test set passed.
No assertion was removed or timeout increased to obtain the pass. Guest Wi-Fi was
turned off for the recovered run; reports do not require network access.

Generated evidence:
- `app/build/module3-verification-resumed-final.txt`
- `app/build/module3-device-tests-final.txt`
- `app/build/module3-navigation-recovered.txt`
- `app/build/reports/lint-results-debug.html`
- `app/build/verification/module3/synthetic-english-report.png` / `.pdf`
- `app/build/verification/module3/synthetic-hindi-report.png` / `.pdf`

VERDICT: PASS


## Manual acceptance

1. Open Reports. Select Daily, Weekly, Monthly; check window dates, app totals,
   productivity split, top five, three tips and chart totals against known usage.
2. Open an old saved report: it must show quality unknown. Regenerate from available
   legacy/new events: per-app counts should show total/v2/legacy/unverified and a
   legacy warning. Old counts must not be silently deleted or presented as repaired.
3. Compare fresh v2 report counts with the counter for the same completed period.
   Zero means no recorded events; disabled/interrupted detectors can miss viewing.
4. Enable optional report notifications, allow Android permission, and tap each period
   notification. Check correct report destination, existing app-lock behavior and Back.
5. Deny notification permission or disable the report channel: no notification should
   be marked sent. Restore permission/channel; later worker runs may notify once.
6. Leave consent enabled across a real daily, Monday weekly and month boundary. Check
   eventual report availability/deduplication. Android/OEM battery settings may delay
   delivery. Disable consent and verify scheduled collection stops.
7. Export PDF and image in English and Hindi. Check quality warnings, long labels,
   charts, final tips, pagination and share chooser. Share only after choosing a recipient.
8. Check dark mode, large font, TalkBack and notification launch while app is locked.

Real 12-hour/boundary delivery, OEM restrictions, TalkBack and live detector accuracy
remain physical/elapsed-time acceptance gates; forced worker execution cannot prove them.

Primary reference checked:
https://developer.android.com/develop/background-work/background-tasks/persistent/getting-started/define-work

## Files changed

- [MainActivity.kt](../app/src/main/java/com/premraj/notiflow/MainActivity.kt)
- [NotiFlowApp.kt](../app/src/main/java/com/premraj/notiflow/ui/NotiFlowApp.kt)
- [ReportCountQuality.kt](../app/src/main/java/com/premraj/notiflow/wellbeing/reports/ReportCountQuality.kt)
- [ReportEngine.kt](../app/src/main/java/com/premraj/notiflow/wellbeing/reports/ReportEngine.kt)
- [ReportExport.kt](../app/src/main/java/com/premraj/notiflow/wellbeing/reports/ReportExport.kt)
- [ReportNotifier.kt](../app/src/main/java/com/premraj/notiflow/wellbeing/reports/ReportNotifier.kt)
- [ReportPresentation.kt](../app/src/main/java/com/premraj/notiflow/wellbeing/reports/ReportPresentation.kt)
- [ReportRepository.kt](../app/src/main/java/com/premraj/notiflow/wellbeing/reports/ReportRepository.kt)
- [ReportsScreen.kt](../app/src/main/java/com/premraj/notiflow/wellbeing/reports/ReportsScreen.kt)
- [ReportWorker.kt](../app/src/main/java/com/premraj/notiflow/wellbeing/reports/ReportWorker.kt)
- [wellbeing_strings.xml](../app/src/main/res/values/wellbeing_strings.xml)
- [wellbeing_strings.xml](../app/src/main/res/values-hi/wellbeing_strings.xml)
- [ReportQualityTest.kt](../app/src/test/java/com/premraj/notiflow/wellbeing/ReportQualityTest.kt)
- [ReportInstrumentedTest.kt](../app/src/androidTest/java/com/premraj/notiflow/wellbeing/ReportInstrumentedTest.kt)
- [ReportDeliveryInstrumentedTest.kt](../app/src/androidTest/java/com/premraj/notiflow/wellbeing/ReportDeliveryInstrumentedTest.kt)
- [REPORTS_VERIFICATION_2026_10_26.md](../docs/REPORTS_VERIFICATION_2026_10_26.md)
- [WELLBEING_MODULES_3_6.md](../docs/WELLBEING_MODULES_3_6.md)


## Final-audit report coverage fix — 29 October 2026

Decision: fix Module 3 only in this checkpoint. ReportRepository previously counted
any DailyStats row as complete, including positive partial-day records. Added
ReportCoverage.completeDays: one row per local date, exact local midnight start
and next-midnight end, and a total between zero and the real elapsed day length.
Current and previous period coverage feed the existing score/comparison guards.
Full-day zero-use rows remain recorded coverage; OS gaps can still undercount.

Report payloads now carry coverageVersion independently of countVersion. Older or
unknown coverage versions remain readable with raw metrics, but score/comparison
are unavailable. The localized coverage explanation asks for regeneration; old
records are not silently rewritten. No Room migration or dependency change.

The new legacy-score regression failed before the fix: 7 tests / 1 failure,
ReportQualityTest.kt:50. After the fix, the complete command passed:

```powershell
$env:JAVA_HOME='C:\Program Files\Eclipse Adoptium\jdk-21.0.12.101-hotspot'
.\gradlew.bat assembleDebug lintDebug testDebugUnitTest assembleDebugAndroidTest --continue --console=plain --max-workers=1 '-Dorg.gradle.jvmargs=-Xmx2048m -Dfile.encoding=UTF-8' '-Pkotlin.compiler.execution.strategy=in-process'
```

BUILD SUCCESSFUL in **8m 55s**, 95 tasks (36 executed, 59 up-to-date).
**220 JVM tests / 28 suites**, zero failures/errors/skips. Lint **0 errors / 98
warnings**. Locale audit passes **434 Wellbeing / 435 app strings**. Logs:
`app/build/final-audit-report-reproducer.txt`, `final-audit-verification.txt`;
full warning messages/locations: `app/build/reports/lint-results-debug.html` / XML.

Fresh isolated API34 AVD notiflow_module6_29, read-only emulator-5562, boot45.952s,
480×800/density160, ADB5038. Disabled Play services and restarted SystemUI only in
this disposable guest based on the prior M6 boot-ANR diagnosis. This is qualified
emulator evidence, not normal-GMS or physical acceptance. No physical phone was
used. ReportInstrumentedTest (6) plus ReportDeliveryInstrumentedTest (3) passed:
**OK (9 tests), 11.924 seconds**, no failures. The new Room test verifies current
partial, complete, previous partial and legacy persisted reports with EN/HI
explanations. Existing tests verify PDFs, expanding image exports, notification
navigation/permissions and unique scheduled worker registration/generation.
Actual elapsed boundary delivery and OEM behavior are still unverified.

Exported English/Hindi PNGs were inspected, including the revised full-day wording,
long labels, quality warning, charts, three tips and sharing footer. No visible
clipping/overlap; synthetic fixture values do not establish real-history accuracy.
Artifacts: `app/build/verification/final-audit/synthetic-english-report.png` and
`synthetic-hindi-report.png`. Owned emulator closed after collecting results.

Manual checks for later:
1. Open an old saved report. It should explain unvalidated coverage and withhold
   score/comparison. Raw usage/charts remain readable. Regenerate if history exists.
2. Generate a period with a partially collected day. Full-day coverage must exclude
   it and the score/comparison must be unavailable. Yesterday's refresh can fill a
   row from available OS history, so do not assume it remains partial after refresh.
3. Generate two fully refreshed periods; compare totals/percentage against recorded
   sessions. A zero previous total must not produce division-by-zero/infinite change.
4. Export in English/Hindi and check coverage wording, pagination and sharing.
5. Later verify real scheduled boundary delivery, notification app-lock navigation,
   font/TalkBack and OEM restrictions on a physical phone.

This audit also found Module 4 goal boundary validation and English-only privacy
content; these are separate next module fixes. P7 DNS remains unresolved. See
FINAL_WELLBEING_AUDIT_2026_10_29.md for all 53 rows and deferred physical gates.

VERDICT: PASS
