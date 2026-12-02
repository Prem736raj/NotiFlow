# Digital Wellbeing implementation

This document records Module 1. Subsequent user authorization covers Modules 2–6;
see WELLBEING_MODULES_3_6.md for the current acceptance ledger.

Update: Module 2 has since been authorized and implemented as an experimental
counter; see [SHORT_VIDEO_MODULE.md](SHORT_VIDEO_MODULE.md) for the version-2 schema,
architecture, verification evidence and remaining live-app calibration gates.

Policy record: planning=deep, context_depth=dependency, verification_depth=impact,
delegation=none; reasons: new sensitive permission, independent database, shared build.
Write scope: app build/config, application/entry activity, wellbeing packages,
navigation/settings entry, wellbeing tests, schemas and documentation.

Decision: use a separate Room database so existing notification history is preserved.
Use DataStore for consent/category overrides. Hilt injects the repository/ViewModel.
WorkManager refreshes locally every 15 minutes while enabled; it is not a live timer.
An explicitly started foreground service observes screen-on/unlock broadcasts.
Its stop action stops pickup observation; the dashboard's turn-off action also cancels scheduled refresh. Historical data stays until
the user clears Wellbeing history. This Module 1 baseline introduced no network permission, telemetry or upload. Module 5 now adds INTERNET for separately disclosed encrypted DNS, optional list updates and optional generic partner alerts; see PROTECTION_MODULE.md.

```mermaid
flowchart TD
  UI[Compose disclosure / dashboard / categories] --> VM[Hilt ViewModel]
  VM --> Repo[WellbeingRepository]
  Repo --> OS[UsageStatsManager / AppOps]
  Repo --> DB[(Room wellbeing.db)]
  Repo --> Prefs[(DataStore consent / categories)]
  Worker[WorkManager refresh] --> Repo
  Receiver[Foreground service broadcast receiver] --> Repo
  DB --> UI
```

Packages: `wellbeing.data` (Room, settings, repository, DI), `wellbeing.domain`
(pure event reconstruction/aggregation), `wellbeing.capture` (receiver service and
refresh worker), `wellbeing.ui` (MVVM + Material 3).

Room schema 5 now includes usage_sessions(packageName,startMs,endMs),
daily_stats(day,startMs,endMs,totalMs), device_events(timestamp,kind),
short_video_events(id,packageName,timestamp,kind,detectorVersion),
video_mode_sessions(id,packageName,mode,startMs,endMs),
wellbeing_reports(reportKey,createdAt,payload), blocks(day,reason,count), and
wellbeing_baseline(id,startDay,endDay,zone,totalMs,savedAt). Browser URLs, page
titles, screenshots and raw accessibility text are never persisted in blocks.
See PROTECTION_MODULE.md and EXTRAS_MODULE.md for current module details.

Usage reconstruction uses foreground/background and screen-off events with a
one-day lookback for midnight carry-over, clipped to local calendar-day boundaries.
The chart uses elapsed hour segments (including DST) grouped by local hour labels.
Incomplete OS event history and OEM reporting can undercount. Split-screen usage
is attributed to the latest resumed app, so totals do not double-count.
Screen-on is a pickup proxy, not physical motion detection. Unlock count means
ACTION_USER_PRESENT observations. Counts cover only foreground-service runtime;
they are not extrapolated to periods when Android stopped the service. Sticky recovery is best effort after ordinary process death; reopen the app after
force-stop or reboot. Explicit Stop and permission revocation persist observation off. API 26+; existing compile/target API 37 retained.

Battery: a two-second permission check and 30-second persisted heartbeat run only during
opted-in observation. No wakelock, boot foreground-service start or accessibility service in Module 1.
The dashboard links to bilingual battery guidance and standard system settings.
On Xiaomi/Vivo/Oppo/Samsung, users may choose unrestricted battery/background
operation in system App info if counts stop. Explain the battery cost and optional
auto-start setting; never promise uninterrupted collection. WorkManager is deferrable.
The specialUse foreground-service declaration requires Play Console review.

Permission flow: separate in-app explanation, explicit accept, then system Usage
Access settings. Decline remains usable. Pickup capture has a separate explanation
and ongoing notification; notification permission requested on Android 13+.
Returning from system settings rechecks access; revocation clears displayed usage
and the worker stops reading. Accessibility/VPN/overlay/admin are later modules.
Google requires contextual disclosure and affirmative consent, not a single universal
verbatim disclosure for this feature. No Play approval is claimed.

Testing checklist:
- Deny/allow/revoke usage access; return from settings without granting; verify no stale total.
- Switch A→B, same-app activity transitions, repeated resumes, screen-off, midnight,
  DST, empty events and active session at query end; verify deterministic unit tests.
- Compare a timed five-minute app session to Android Digital Wellbeing on API 26/34/37.
- Toggle category/productive flag, restart, verify persistence and unchanged duration.
- Start pickup capture, lock/unlock three times, compare observed counters; stop from
  notification, ensure no receiver callbacks remain; usage refresh continues until usage is turned off.
- Force-stop/reboot/OEM battery restriction: show collection stopped, never invent counts.
- Clear Wellbeing history; verify notification inbox data survives.
- TalkBack, dark theme, 200% fonts, permission screen and chart text alternatives.
- Future Module 2: per-app 100-video manual count, repeated events, ads, flicker,
  back navigation, app update/resource ID drift, screen-off and split-screen.

Sources checked 23 October 2026:
- https://developer.android.com/reference/android/app/usage/UsageStatsManager
- https://support.google.com/googleplay/android-developer/answer/11150561
- https://dagger.dev/hilt/gradle-setup
- https://developer.android.com/jetpack/androidx/releases/room
- https://developer.android.com/jetpack/androidx/releases/datastore

## Verification evidence — 23 October 2026

- Final Gradle run: `:app:testDebugUnitTest :app:assembleDebug :app:lintDebug :app:connectedDebugAndroidTest`, BUILD SUCCESSFUL.
- 103 JVM tests, zero failures (including eight new timeline tests).
- 14 Android emulator tests, zero failures/errors (including two new Room/DataStore tests).
- API 34 emulator smoke: first-install decline path, Settings entry, complete
  Wellbeing disclosure, Usage Access settings launch, granted dashboard, hourly
  chart semantics, separate pickup disclosure and notification permission dialog.
- Foreground pickup service confirmed by dumpsys with foreground notification
  ID 6801 and specialUse type; observed unlock/screen-on records changed after
  sleep/wake/unlock. Stop control removed the service. Usage Access restored to
  default and notification permission revoked after testing. No runtime crash
  appeared in AndroidRuntime error logs during the smoke.
- At that Module 1 checkpoint, the merged debug manifest contained no INTERNET permission (superseded by Module 5 protection network features). `git diff --check` passed.
- Unverified: physical pickup/counter accuracy, OEM background survival, long-term
  battery use, API 26/37 runtime behavior, TalkBack and store approval. UI hierarchy
  was checked on the existing emulator; no production-release claim is made.
- Future modules remain deferred. The short-video and blocks schema contracts above
  will become versioned Room entities with their owning modules.

VERDICT: PASS (Module 1 build, automated regressions, and bounded emulator smoke).
