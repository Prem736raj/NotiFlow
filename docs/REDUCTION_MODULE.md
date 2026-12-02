# Module 4 — limits, focus and habits

Entry: Settings → Digital Wellbeing → Limits, focus & weekly goals.

```mermaid
flowchart LR
  UI[Compose settings + Hilt ViewModel] --> DS[DataStore rules and daily snoozes]
  AS[Separate accessibility service: package changes only] --> Policy[Pure ReductionPolicy]
  DS --> Policy
  Usage[Consented UsageStats estimate] --> Policy
  Shorts[Module 2 observed short-mode events] --> Policy
  Policy --> Pause[Accessibility overlay: 10-second pause / Home]
  Pause --> DS
  Room[Room daily_stats + video events] --> Goal[Baseline / streak / badges]
  Room --> Widget[RemoteViews home widget]
  Work[UsageRefreshWorker] --> Room
```

The `wellbeing.reduction` package contains policy, DataStore settings, service,
Compose screen and widget. The service has `canRetrieveWindowContent=false` and
cannot perform gestures. It does not change the Module 2 service's read-only
disclosure. A separate prominent disclosure precedes opening Accessibility settings.
Google Play requires the API declaration and review; there is no universal exact
disclosure sentence that grants approval. The app-specific explanation describes
actual data and actions. See [Google's policy](https://support.google.com/googleplay/android-developer/answer/10964491).

Daily caps use 0 for disabled. Time caps apply to the whole app; short caps apply
only when a fresh Module 2 sample confirms supported short mode. Only accepted
semantics-v2 SHORT events for that app and local day count toward caps; historical
legacy estimates remain visible in reports but do not trigger these limits. Disabled,
disconnected or failed counter storage pauses short enforcement. A confirmed cap
stays latched while its own overlay obscures sampling; disabling the counter,
losing its service, deleting the counted history, leaving the app or screen-off
releases that panel. Normal viewing remains available after dismissal.
The screen shows separate English/Hindi detector availability states. Time checks require Usage Access and Wellbeing consent.
Checks run roughly every two seconds while interactive/unlocked and a package has
been observed; Android event delays and service termination can delay enforcement.
Only apps selected by the user are eligible. System settings, own app, System UI,
launcher and default dialer are excluded. The overlay always offers Home, and
offers rule review after the pause. It never prevents disabling a system permission.

The ten-second pause uses elapsed time. Each app shares two persisted five-minute
snoozes across its daily time/short caps. Grants reset on the local calendar day;
focus/bedtime override snoozes. Concurrent taps cannot spend a second grant while
the first is active. A grant rechecks current enabled rules, schedule priority and
the ten-second pause inside the same DataStore edit. After two grants there is no Continue action for
a daily cap. This is user-controlled blocking while permission/service remain
enabled, not device-owner enforcement. Focus/bedtime support selected start days,
app lists and cross-midnight local schedules; start inclusive, end exclusive.

Doomscroll alerts count accepted v2 SHORT impressions in the current persisted
SHORT-mode session, clipped to the last ten minutes. The live surface carries the
exact Room session ID only after its checkpoint is durable. Long clips do not
reset continuity while mode checkpoints remain fresh. App transitions, normal
mode, lock/screen-off, observation gaps and process restarts break the run. A local
foreground/screen-off fence excludes pre-interruption events even when a brief
app switch falls between Module 2 sampling ticks. Events before midnight still
count if they belong to this run and the last ten minutes. No identities or URLs
are stored. At most one alert per app per ten minutes is claimed atomically in
DataStore, including after a service restart. Clock rollback conservatively delays
the next alert until the saved timestamp plus ten minutes. Counts are observed
impressions, not attention or guaranteed third-party detector accuracy.

The goal defaults to 15% below the previous completed Monday–Sunday week's mean.
All seven baseline days require positive recorded usage. Missing/zero days are
unknown; they cannot award a perfect streak. Only completed days count; badges
derive from 3/7/30 consecutive days under the current target. Targets can change at
the start of a week. Baseline import queries only history Android still provides.

Widget updates use cached local records, background refresh work and short-event
writes, throttled to 30 seconds during active collection. Android's scheduled widget
updates have a [30-minute minimum](https://developer.android.com/develop/ui/views/appwidgets/advanced).
It displays the usage refresh time, opens NotiFlow on tap, and clears displayed
usage when consent is disabled. It does not imply uninterrupted live observation.

Battery: no wake lock, no exact alarms, no boot-time auto-enabling. Checks pause on
screen-off/lock. On Xiaomi/Vivo/Oppo and similar devices, explain App info → Battery
→ Unrestricted / Allow background activity and vendor autostart options only if
observation is being killed. Settings names vary; request changes from the user,
never silently bypass Android battery controls. Two enabled accessibility services
and usage queries consume battery; measure on physical phones before release.

Validation checklist:
- [ ] Physical Android 8/13/14/latest: service enable, disable, force-stop and restart.
- [ ] Time cap at threshold; loss/regrant of Usage Access; midnight and timezone change.
- [ ] Per-app short cap in Shorts/Reels, then normal mode; missing detector data.
- [ ] Ten seconds cannot be skipped; two snoozes survive process death; third refused.
- [ ] Focus/bedtime cross midnight, weekday selection and exclusive end.
- [ ] Home/Back, notification shade, incoming call, emergency UI, launcher and settings.
- [ ] Widget sizing, refresh timestamp, collection-off/deletion and OEM launcher.
- [ ] Physical battery measurements on Xiaomi/Vivo/Oppo; no survival claim from AVDs.

Automated policy and emulator evidence is recorded in WELLBEING_MODULES_3_6.md.


## Approved fix checkpoint — 28 October 2026

Scope: P5 corrected count/health enforcement; P6 persisted-session continuity;
limit/snooze/schedule/interruption regression checks. No dependencies or Room
schema changed. The Module 2 changes expose only a read-only session lookup and
durable current-session metadata; detector heuristics remain unchanged.

Verification commands and final observed results are recorded in
[REDUCTION_VERIFICATION_2026_10_28.md](REDUCTION_VERIFICATION_2026_10_28.md).
Real YouTube/Instagram/Facebook versions, widget/OEM behavior, incoming calls,
TalkBack and physical battery survival retain manual acceptance gates.
