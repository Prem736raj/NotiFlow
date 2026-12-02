# Module 1 capture and recovery checkpoint — 26 October 2026

Scope: approved capture/reliability fixes after Module 2 and Module 5. No dependency,
Room schema, network policy, accessibility detector or protection changes.

## Behavior and callers

- WellbeingScreen shows pickup disclosure before the notification permission request.
  WellbeingViewModel calls CaptureRecovery.start(explicit=true); this is the only
  production path that writes capture=true. MainActivity.onResume restores an
  existing choice only while visible. Application startup restores periodic work only.
- PickupService returns START_STICKY and rechecks saved consent, Usage Access and
  observation choice on every fresh instance, including a null restart intent.
  Service creation never opts the user in. A second start does not register twice.
- UI Stop persists capture=false before stopping; the notification Stop action does
  the same inside the service. Consent revocation clears capture in one DataStore
  edit. Usage Access revocation is checked every two seconds while the observer
  executes and also checked before every persisted device event and in the worker.
- Normal destruction leaves saved intent intact. A later visible app resume may
  recover it. There is no boot foreground-service receiver or force-stop bypass.
- Screen-on and user-present broadcasts are the only sources of pickup/unlock rows.
  Restarts never sample screen state or fabricate events. A bounded queue reports
  overflow as an error rather than silently claiming complete counts.
- Collection status combines saved intent, current permission, service runtime state,
  errors and a 30-second heartbeat (90-second stale threshold). Saved heartbeat and
  restart marker expose possible gaps. Usage refresh time is shown separately.
- Battery help is reachable from the dashboard in English and Hindi. Standard battery
  settings fall back to this app's details; missing handlers show manual instructions.
  OEM advice is general and optional; it does not launch private manufacturer APIs.

## Verification

Final command: `.\gradlew.bat assembleDebug lintDebug testDebugUnitTest assembleDebugAndroidTest --continue --console=plain --max-workers=1`.

- BUILD SUCCESSFUL in 1m 46s; both debug and instrumentation APKs built.
- JVM: 195 tests across 25 suites, zero failures/errors/skips (seven new policy tests).
- Lint: zero errors, 98 existing warnings; issue ID/message/file comparison against
  the pre-change report found no new warnings. No dependency upgrades performed.
- API 34 disposable emulator, direct `am instrument -w -r`: **OK (8 tests)**.
  CaptureSettingsTest (5), CaptureServiceTest (1), WellbeingDatabaseTest (2).
  Device test validated real screen-off/on broadcasts and persisted exactly one
  pickup, repeated-start and recreated-service behavior without synthetic counts,
  saved Stop and Usage Access revocation, consent gates, history metadata clearing,
  battery settings fallback/unavailable handlers, and Room refresh/deduplication.
- Service recreation was deliberately driven with stopService/start; this is **not**
  evidence of actual OS process reclamation or sticky restart delivery.
- Source callers reviewed: MainActivity.onResume, application startup,
  WellbeingScreen → WellbeingViewModel → CaptureRecovery → PickupService,
  and UsageRefreshWorker scheduling/cancel paths.

Logs (generated build outputs): `app/build/module1-verification-final.txt`,
`app/build/module1-device-tests.txt`; lint report `app/build/reports/lint-results-debug.html`.
English/Hindi resources compile. Full visual, large-font, dark-mode and OEM QA remain
in the manual checklist below.

Audit scope: W2 pickup recovery is implemented with the platform limits below; W3
battery guidance is implemented and reachable. Broader VPN/browser recovery and the
previous Module 5 P7/P9 gates retain their prior statuses.


## Remaining limits / physical-device gates

Sticky recovery is an Android best effort, not an uptime guarantee. Force-stop must
be followed by reopening the app; reboot recovery may also require reopening it.
Android scheduling and sleep can delay permission polling/heartbeat. A fresh heartbeat
proves recent service activity, not that every screen event was delivered. Screen-on
is a pickup proxy; events missed while the observer was stopped cannot be recovered.
Restart marker is conservative: an earlier recorded observer session is enough to show
possible gaps, including an intentional stop followed by re-enable.

Actual process reclamation, reboot, restricted battery mode and Xiaomi/Vivo/Oppo
behavior require device verification. No claim of guaranteed survival, OEM approval,
Play acceptance or completion of earlier Module 5 external gates is made.

## Manual test steps

1. Open Digital Wellbeing; read disclosure, grant Usage Access, then separately enable
   pickup observation. Confirm ongoing notification (or Android Active apps if denied).
2. Lock/wake/unlock three times. Refresh the dashboard: pickups/unlocks increase only
   for observed events. Repeatedly open the app; it must not add events on its own.
3. Stop from the dashboard, leave/reopen the app: observation remains off. Repeat using
   notification Stop. Re-enable explicitly; it must work without duplicate receivers.
4. With observation active, revoke Usage Access in Settings. Return: no live collection.
   Re-grant access alone must not enable pickup observation; explicitly enable again.
5. Turn off usage consent; reopen. Neither pickup intent nor usage totals are restored.
6. On a test device, kill the ordinary process without force-stop, then separately test
   force-stop and reboot. Record actual recovery; after reopening, the screen must show
   possible gaps and never invent missing pickup/unlock events.
7. Open Collection and battery help, test both settings buttons and Back. Repeat in
   Hindi, dark mode and large font. On Xiaomi/Vivo/Oppo review available OEM settings;
   labels differ by model. Battery restriction can still interrupt collection.

Primary Android references checked 26 October 2026:
- https://developer.android.com/reference/android/app/Service
- https://developer.android.com/develop/background-work/services/fgs/restrictions-bg-start
- https://developer.android.com/topic/performance/background-optimization
- https://developer.android.com/reference/android/provider/Settings

## Files changed in this checkpoint

- [MainActivity.kt](../app/src/main/java/com/premraj/notiflow/MainActivity.kt)
- [NotiFlowApplication.kt](../app/src/main/java/com/premraj/notiflow/NotiFlowApplication.kt)
- [CapturePolicy.kt](../app/src/main/java/com/premraj/notiflow/wellbeing/capture/CapturePolicy.kt)
- [CaptureRecovery.kt](../app/src/main/java/com/premraj/notiflow/wellbeing/capture/CaptureRecovery.kt)
- [PickupService.kt](../app/src/main/java/com/premraj/notiflow/wellbeing/capture/PickupService.kt)
- [UsageRefreshWorker.kt](../app/src/main/java/com/premraj/notiflow/wellbeing/capture/UsageRefreshWorker.kt)
- [WellbeingRepository.kt](../app/src/main/java/com/premraj/notiflow/wellbeing/data/WellbeingRepository.kt)
- [WellbeingSettings.kt](../app/src/main/java/com/premraj/notiflow/wellbeing/data/WellbeingSettings.kt)
- [BatteryGuidanceScreen.kt](../app/src/main/java/com/premraj/notiflow/wellbeing/ui/BatteryGuidanceScreen.kt)
- [WellbeingScreen.kt](../app/src/main/java/com/premraj/notiflow/wellbeing/ui/WellbeingScreen.kt)
- [WellbeingViewModel.kt](../app/src/main/java/com/premraj/notiflow/wellbeing/ui/WellbeingViewModel.kt)
- [wellbeing_strings.xml](../app/src/main/res/values/wellbeing_strings.xml)
- [wellbeing_strings.xml](../app/src/main/res/values-hi/wellbeing_strings.xml)
- [CapturePolicyTest.kt](../app/src/test/java/com/premraj/notiflow/wellbeing/CapturePolicyTest.kt)
- [CaptureSettingsTest.kt](../app/src/androidTest/java/com/premraj/notiflow/wellbeing/CaptureSettingsTest.kt)
- [CaptureServiceTest.kt](../app/src/androidTest/java/com/premraj/notiflow/wellbeing/CaptureServiceTest.kt)
- [WELLBEING_IMPLEMENTATION.md](../docs/WELLBEING_IMPLEMENTATION.md)
- [CAPTURE_VERIFICATION_2026_10_26.md](../docs/CAPTURE_VERIFICATION_2026_10_26.md)
