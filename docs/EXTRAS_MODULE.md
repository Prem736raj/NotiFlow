# Module 6 — local insights, replacement habits and presentation

Implementation date: 24 October 2026. Acceptance evidence is tracked in
[the Modules 3–6 ledger](WELLBEING_MODULES_3_6.md); implementation is not physical-device acceptance.

## Architecture and packages

```mermaid
flowchart TD
  Home[Wellbeing home: language / navigation] --> Presentation[WellbeingPresentationViewModel]
  Presentation --> Preferences[(DataStore: language / preferred habit)]
  Home --> Insights[InsightsScreen / InsightsViewModel]
  Insights --> Repository[InsightRepository]
  Repository --> Engine[InsightEngine: pure calendar and attribution rules]
  Repository --> Room[(Room schema 5)]
  Room --> Sessions[usage_sessions / daily_stats / device_events]
  Room --> Baseline[wellbeing_baseline: one frozen week]
  Interrupts[App-limit and content-block interrupts] --> Habits[HabitActivity / HabitClock]
  Preferences --> Habits
  Preferences --> Locale[English / Hindi resources]
  Locale --> Reports[Reports / native PDF and PNG export]
  Locale --> Services[Live notification / bubble / widget / protection alerts]
```

`wellbeing.extras` owns `InsightEngine`, `InsightRepository`, `InsightsScreen`,
`ExtrasSettings`, `WellbeingLocale`, `HabitActivity` and `HabitClock`.
`wellbeing.reports.ReportPresentation` formats metrics and tips when displayed or
exported. `ReportTips` chooses the same three tips for each language; saved reports
retain their legacy text field for compatibility. No remote translation service is used.

Room migration 4→5 adds:

```sql
CREATE TABLE wellbeing_baseline (
  id INTEGER NOT NULL PRIMARY KEY,
  startDay TEXT NOT NULL,
  endDay TEXT NOT NULL,
  zone TEXT NOT NULL,
  totalMs INTEGER NOT NULL,
  savedAt INTEGER NOT NULL
);
```

The repository uses `id=1`. All prior tables and migrations remain intact.
Baseline replacement is transactional. Clearing Wellbeing usage clears the baseline,
sessions, daily stats, pickup events and saved reports in the same Room transaction.
Video history and protection counters have their own explicit deletion controls.
Deleting the baseline alone leaves usage records intact.

## Insight definitions

- The trigger window covers today plus six preceding local calendar days, ending now.
  An observed unlock is attributed to the first eligible foreground app visible for
  at least one second within the following 60 seconds, stopping at the next unlock.
  An app already visible at unlock can qualify. Duplicate unlock timestamps count once.
  Launchers, system settings/components and NotiFlow are excluded.
- The screen displays matched and observed unlock counts. These records cover the
  pickup service's runtime only. No records are invented for a stopped service.
- The three busiest unproductive hours use existing category/productivity choices
  and actual elapsed milliseconds grouped by the device's local clock hour. DST
  repeated hours contribute to the same labelled hour. This is a correlation estimate,
  not a psychological cause or a motion-based pickup measurement. Hour boundaries
  split at time-zone transitions so non-hour DST rollbacks cannot stall the loop.
  A stored-day count includes partial/zero rows and explicitly does not establish
  complete history. Current collector health is shown separately from historic
  matched/observed unlock counts.
- A baseline requires one nonzero record for each of seven completed calendar days,
  with exact local day boundaries and plausible elapsed totals. Missing, duplicate,
  zero or partial-day records cannot establish a baseline. These validation rules
  cannot prove that Android supplied every event; OS history can still undercount.
- Reclaimed time compares the frozen baseline with the last seven completed days.
  The weeks must not overlap and must use the same time zone. A gap or zone change
  makes the estimate unavailable. Increased usage is shown as more time, not savings.
  Reduced screen time does not prove how that time was spent.

No additional sensor, Accessibility capability, network operation or runtime
permission was added for insights. Existing Usage Access and pickup consent remain
necessary to collect the underlying observations.

## Replacement habits and language

The selected activity appears on app-limit, doomscroll and content-block pauses:
one minute of gentle breathing (four seconds in / six out), two minutes reading,
or a three-minute walk. The activity is a usable elapsed-time prompt with Start,
Restart and Home controls; it does not verify exercise, record sensors or schedule
an alarm. The timer ticks only in STARTED lifecycle state and catches up from
monotonic elapsed time on return. Rotation preserves a running timer. The initial
habit waits for saved preferences rather than briefly displaying a default choice. Back from a blocking interrupt returns
Home. No completion is transmitted.

The Wellbeing home offers System / English / Hindi. The setting and preferred habit
survive process restart through DataStore. Compose, standalone pause activities,
native limit interrupts, live notification/bubble, report notifications/exports and
widget use resources for their own presentation. Changing language refreshes the
widget and live counter. Android-owned permission screens and administrator prompts
follow Android's system language. Their service labels/descriptions have Hindi resources.
App names, package/resource IDs and detector debug values remain technical identifiers.
The older notification-inbox UI is outside this module's bilingual coverage.

Existing System / Light / Dark / AMOLED controls remain in app settings. Habit and
content-block activities honor those settings and dynamic colors. Native service
overlays and the RemoteViews widget retain their high-contrast dark surface.

Report exports use Android `StaticLayout` for shaped, measured text. PDFs paginate
between blocks; PNG height grows to include content (bounded to 16,000 pixels, with
a PDF option for larger content). The native Android share chooser appears only
after the report-sharing disclosure and explicit action.

## Battery and privacy

Insight calculations run on demand from stored records. Presentation preference
flows do not poll. The timer ticks only while composed and derives time from the
monotonic clock. Existing service/battery limitations are described in
[the reduction notes](REDUCTION_MODULE.md) and [protection notes](PROTECTION_MODULE.md).
On Xiaomi/Vivo/Oppo, users may choose unrestricted battery/background operation
from App info if observation stops; this can increase battery use and is optional.
Force-stop, reboot, OEM restrictions and revoked access can still create gaps.

Derived unlock/hour insights, the saved baseline, language and preferred habit stay
on-device. No URLs, screenshots or notification message bodies enter insights.
The separately consented Module 5 generic HTTPS accountability event remains the
user-authorized network exception. No partner delivery is triggered by this module.

## Acceptance checklist

- [x] Run unit tests: unlock attribution, next-unlock cutoff, flicker exclusion,
  DST buckets, complete/non-overlapping weeks, negative savings and timer phases.
- [x] Run Room/DataStore tests: migration preservation, frozen baseline, failed
  replacement, usage clear versus independent protection counts, language reopen.
- [x] Run UI/service tests: Hindi breathing Start and rotation, dark preference,
  language changes in the live notification, and its functional Stop action.
- [x] Generate and inspect English/Hindi PDF/PNG with long app labels, null comparison,
  five apps, all video counters and all three tips. Confirm final page/footer exists.
- [x] Run `python -X utf8 scripts/check_wellbeing_locales.py`: key and argument parity,
  including all translatable app labels (399 strings, 25 October 2026).
- [ ] Review Hindi layouts at large font size and on a small physical phone; test
  TalkBack labels, preferred read/walk activities and returning Home from interrupts.
- [ ] Verify launcher widget sizing/update times and system language changes on
  physical devices; test notification denial and OEM background restrictions.

Automated and rendered evidence must be recorded after the final relevant edits.
Unchecked items above are not implied by a successful build.

25 October resumed acceptance: 148 JVM tests and 31 full Android 14 emulator
tests passed; lint zero errors / 98 warnings. The added disk regression starts
from a frozen version-four schema, preserves usage, day totals, unlocks, video
events/sessions, saved reports and block counts through migration 4→5, then checks
baseline persistence after close/reopen and independent deletion scopes.
Both English/Hindi stress PDFs (two pages each) and PNGs were inspected with five
long app names, unavailable comparison, all three counters, tips and final footer.
The Hindi breathing screen was inspected in dark mode. These are synthetic
layout/emulator checks; physical phone, TalkBack, read/walk interruption and OEM
checks remain open. Reproduction commands: [verification record](VERIFICATION_2026_10_25.md).


## Approved Module 6 fix checkpoint — 28–29 October 2026

Current changes fix a reproduced non-advancing half-hour DST boundary, expose
stored-day and current capture health in Insights, refresh when returning from
settings, and suspend habit timer ticks while backgrounded. See
[Module 6 verification](EXTRAS_VERIFICATION_2026_10_28.md) for final results and
remaining acceptance gates. Earlier dated results above remain historical evidence.

The resumed checkpoint uses `domain.LocalHourBoundary` in usage refresh, insights
and report charts. This shared dependency fix is necessary because opening Insights
refreshes usage before calculating its own hourly patterns. Regression tests retain
both occurrences of repeated hours and cover half-hour and two-hour clock shifts.
