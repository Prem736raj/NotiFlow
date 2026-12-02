# Development phase status

This file is a status index, not proof. Runtime/build proof must come from CI, tests, and physical-device verification.

| Phase | Status | Current source truth |
|---|---|---|
| 1 | 🟡 Partial | onboarding/access UI exists; device permission/revoke/rebind behavior still needs device verification |
| 2 | 🟡 Partial | listener, SQLite history, duplicate-key upsert exist; posted/removed callbacks now process in arrival order so slow capture cannot overtake removal; OEM/runtime verification remains |
| 3 | ✅ Source-verified | detail/state/pin/VIP/later/delete exist; encrypted archive export and notification-history/VIP/automation-rule restore are wired |
| 4 | ✅ Source-verified | keyword + structured filters implemented; exploratory emulator scale fixture added, controlled device benchmarking still pending |
| 5 | ✅ Source-verified | rules-first classifier only; inactive local-model path was removed rather than shipped as a stub |
| 6 | ✅ Source-verified | priority scoring and 15-min OTP decay verified by unit tests; broader real-world corpus pending |
| 7 | ✅ Source-verified | learned per-source/per-sender corrections and removal controls exist |
| 8 | 🟡 Partial | WorkManager digest exists; exact-clock delivery is not promised and device scheduling remains unverified |
| 9 | ⚠️ Guarded | quiet cancellation exists with VIP/pinned/sensitive/category/confidence guards; OEM/device tests required |
| 10 | 🟡 Partial | WorkManager reminders exist; clear-all cancels work; app-start and archive restore reconcile persisted due times with queued work, retaining a matching running/queued job and replacing obsolete schedules. Posting is serialized with reminder edits to prevent stale alerts after rescheduling. Undo restores workflow state and reminder timestamp together. Timeliness and restart tests on physical devices are required |
| 11 | ✅ Source-verified | VIP sender/app rules exist and current quiet cancellation protects VIP items |
| 12 | 🟡 Partial | smart-action extraction limits web links to well-formed HTTP(S) URLs without user-info and requires destination confirmation; calendar extraction skips dates embedded in links, uses only adjacent times, and rejects invalid dates. JVM regressions cover these cases; broader locale/date and real-device intent handling still need testing |
| 13 | 🟡 Partial | rule-based natural-language interpretation exists; do not describe it as semantic vector search |
| 14 | ⚠️ Guarded | retention/cleanup exists; destructive broad “%off%” deletion was removed. All age-based cleanup rules preserve Later and VIP items even without a pending reminder, plus pinned and scheduled reminders. Linked expense records intentionally outlive automatic notification cleanup per the published policy; explicit notification deletion or Clear All removes linked finances. Android regressions cover these distinctions |
| 15 | 🟡 Partial | in-app offline policy, safe defaults, archive restore, and device-credential app lock exist; DB-at-rest threat model remains |
| 16 | ✅ CI passed | GitHub Actions run 39756707962 passed verify (unit tests, lint, debug/release builds, non-debug certificate check) and instrumented jobs on 22 October 2026; local JVM suite and debug/lint were rechecked 23 October 2026 |
| 17 | Source-verified | keyword automation rules for pin, high priority, and auto-archive are applied during capture; storage/matching tests pass |
| 18 | Source-verified | multi-select Done, one-hour snooze, Archive, and Delete are wired through bulk store operations |
| 19 | Insufficiently tested | aggregate-count home-screen widget compiles and updates from store changes; launcher behavior needs device verification |
| 20 | Source-verified | optional off-by-default WhatsApp media saving: scoped permissions, MediaStore observer + hourly work, app-private copies with SHA-256 dedupe, saved-media viewer with video-frame previews, per-item and bulk delete, and linked-alert navigation; persistence/dedupe/linking proven by emulator-instrumented store tests; view-once media is impossible to save and excluded from export archives; physical-device verification of runtime capture still pending |

## Notification storage verification — 2 November 2026

- Now, history, Later, digest and search use database pages; dashboard counts and
  insights are computed without keeping the full notification history in a
  persistent in-memory state. Automation-rule previews scan records while
  retaining only a few examples. Loaded pages can still accumulate as the user
  requests more. Expense totals now use database aggregation, and the expense
  transaction list loads one filtered page at a time. Encrypted archive file
  export now streams a consistent database snapshot into the existing v3 format,
  with the existing 32 MiB encoded-size limit. Restore still materializes the
  size-limited archive in memory. Export holds a database transaction while it
  writes and may delay notification writes; large-archive timing is unmeasured.
- `testDebugUnitTest`, `assembleDebug` and `assembleDebugAndroidTest` passed.
  The Android 14 `audit34` emulator passed all 23 tests in
  `NotificationStoreInstrumentedTest`, including paging order, priority expiry,
  expense totals and filters, rule previews, search, migration and reminder recovery. This was a selected
  test class, not the complete instrumentation suite.
- Controlled physical-device 10k/50k/100k history, peak memory and battery benchmarks, fresh visual
  checks of the paged screens, and physical-device acceptance remain pending.
- On 3 November the Android 14 `audit34` emulator passed all three tests in
  `BackupRestorerInstrumentedTest`: streaming a database snapshot into a v3
  archive, restoring existing/imported rows with VIP reconciliation, and
  handling null text in legacy archives. Archive validation now rejects invalid
  text and non-finite or unrepresentable numeric fields before import. JVM
  tests also cover streaming round-trip, wrong passphrase, size rejection and
  incomplete-file cleanup. This does not establish cross-storage atomicity,
  large-archive performance or physical-device behavior.
- On 4 November the same emulator passed all four `BackupRestorerInstrumentedTest`
  tests after import was changed to skip only existing notification keys and
  surface other SQLite constraint failures. The added failure case verifies that
  a valid row earlier in the batch is rolled back and existing history remains.
  Preferences and reminder scheduling still have separate commit boundaries.
- Restore now requests reminder recovery even when a later merge step fails
  after notification rows have committed. Four focused JVM tests cover partial
  restore failure through the coordinator and reminder gate, scheduling failure,
  cancellation, and success; two coordinator tests also pass. Device-level
  interruption and reminder-delivery acceptance remain pending.

## Earlier verification — 25 October 2026

- The newer Wellbeing modules have their own [acceptance ledger](WELLBEING_MODULES_3_6.md).
  The original phase table above does not imply acceptance of those modules.
- After the localization/configuration fixes, the JVM suite executed successfully:
  148 tests in 21 suites, no failures/errors/skips. The locale checker passed all
  399 translatable app strings, including the Android notification-listener label.
- Resumed verification completed with a smaller JVM and one Gradle worker:
  debug APK and Android test APK assembly passed; lint passed with zero errors
  and 98 warnings. All 17 earlier blocking lint findings are resolved. Warnings
  remain and this is not a warning-free result.
- The Android 14 `audit34` emulator suite passed all 31 tests, no failures/errors/
  skips. This includes a new version 4→5 disk migration/reopen regression and
  English/Hindi long-report export checks. Both two-page PDFs and full-height
  PNGs were visually inspected; the Hindi dark habit screen was also inspected.
- Content protection's separate allowed-DNS probe still FAILS: `example.com`
  receives SERVFAIL (RCODE 2). Host TLS probes also reject the upstream certificate
  chain. Physical/OEM testing, live-video accuracy, network acceptance and
  production release gates remain open.
- Commands, artifacts and the next actionable network check are recorded in
  [the resumed verification record](VERIFICATION_2026_10_25.md).

## Earlier local development verification — 23 October 2026

- First-install experience redesigned as a two-screen flow: a visual product preview and an explicit, scrollable permissions page. The notification listener remains opt-in; optional app alerts can be requested independently. The home screen now has a day-at-a-glance card, direct search access, and a saveable Focus filter for high-priority or pinned notifications. These UI changes were visually checked on an Android emulator at default font scale.
- Latest local debug build and JVM tests passed. The Android emulator instrumentation suite passed on 23 October (12 tests, 0 failures). Real-device UX and permission flows still need validation.
- JVM suite: 95 tests across 14 suites, 0 failures/0 errors/0 skipped on 23 October 2026. Debug APK assembly and lint also passed after the calendar/reminder-picker hardening.
- Android emulator: twelve instrumentation tests passed, including stale-schedule and failed-post protection, exact Undo restoration, WorkManager reconciliation of unchanged versus obsolete reminder due times, cancellation preserving Later state, automatic cleanup protecting Later/VIP items, independent financial retention, and explicit finance-history deletion.
- Undo restores both state and reminder timestamp in one database write; the emulator regression covers Later without a due time, restoring an earlier due time, and returning to Active.
- App startup keeps an already queued or running reminder when its due time matches the store, and replaces an obsolete job when a reschedule was saved but not enqueued before a crash. The emulator checks the WorkManager job identities, but a physical-device restart/force-stop test remains required.
- Home screen visually checked at default and 200% font scale on the `audit34` emulator: the listener status is fully readable and actionable under the title at 200%; the default compact status chip still fits. This is an emulator UI check, not TalkBack or an OEM device sign-off.
- Reminder detail picker now rejects past date/time choices instead of silently adding one day, and sets the calendar picker minimum to today. Smart calendar extraction ignores dates inside web links, rejects invalid dates and associates only a following adjacent time. These still need Android UI and locale verification on devices.
- Canceling a scheduled reminder now clears only the due time; the notification remains in Later until the user marks it Done or moves it elsewhere. An Android store regression checks that its old reminder cannot post.
- Automatic cleanup now preserves user-saved Later tasks and VIP notifications even when their due time is absent; older ordinary notifications and category-specific expired items still clean up. A new emulator regression covers message, OTP, promotion, and delivery retention exceptions. The public policy HTML source was updated, but the hosted Pages copy has not been redeployed from these local edits.
- Financial history intentionally survives automatic notification expiry, as stated in the published privacy policy source. Android regressions now cover all four retention windows while verifying retained finance totals, manual notification deletion, and Clear All. Single-item deletion and Clear All now use SQLite transactions to commit notification and linked expense deletion together.
- The listener now queues posted/removed callbacks in order on a background consumer, preventing asynchronous classification from finishing after an earlier removal. An emulator shell-notification smoke test confirmed a captured record changed from active to inactive on Android snooze/removal; the shell's immediate post-and-snooze burst was largely coalesced before delivery, so it does not prove a high-volume race test. Real app/OEM rapid-update tests remain pending.
- No production signing, Play upload, physical Samsung/Xiaomi/Pixel verification, or real-user beta is complete.
- Device validation instructions and an evidence table are in [DEVICE_BETA_TEST_MATRIX.md](DEVICE_BETA_TEST_MATRIX.md); no physical-device outcomes have been recorded yet.

## Status legend

- ✅ Source-verified: implementation is present and internally consistent in source; may still have separate device gates.
- ⚠️ Guarded: works in source with important safety constraints or known limitations.
- 🟡 Partial: meaningful implementation exists but is not end-to-end complete.
- ❌ Broken: confirmed nonfunctional.
- 🚫 Missing: no implementation.
- 🧪 Insufficiently tested: implementation exists but proof is not adequate.
- ❓ Device verification required: cannot be proven from JVM/source review alone.

## Restore and history-clear ordering

- Restore now checks the history generation while holding the reminder operation
  lock. A restore queued before a confirmed history clear is rejected; a restore
  already in progress finishes before the clear removes the imported records.
- A restore initiated while a confirmed clear is still in progress is also
  rejected with a retry message. Cancellation of the clear releases this guard.
  Seven focused capture/exclusion JVM tests and debug APK assembly passed after
  this change; these are not device-level deletion or restore acceptance tests.
- Overlapping deletion requests now return an actionable status instead of
  throwing when another activity's deletion is still running. Eight focused
  capture/exclusion JVM tests and debug APK assembly passed after this change;
  activity lifecycle behavior still needs device-level verification.
- The focused JVM checks passed: five capture/exclusion ordering tests and four
  restore reminder recovery tests, with no failures or errors. Debug APK assembly
  also passed. These checks do not replace physical-device or release acceptance.

## Accessibility disclosure readability

- The short-video and limits accessibility disclosures now scroll their long
  explanations, matching the protection disclosure. Debug APK assembly passed.
- On the Android 14 `audit34` emulator at 200% font size, both English dialogs
  scrolled to their final sentence with the agree and decline actions visible.
  Screenshots are in `app/build/notiflow-disclosure-end.png` and
  `app/build/notiflow-limit-end.png`. This is not TalkBack, Hindi, or physical-device
  acceptance of the permission journeys.

## History deletion localization

- The history deletion entry, confirmation, progress/result messages and restore
  conflict/partial-failure messages have English and Hindi resources. The
  deletion explanation is scrollable. Debug APK assembly and the resource
  coverage/format-argument checker passed (480 translatable resources).
- This is a partial core localization change: other Settings text remains
  hard-coded in English. Native Hindi review, large-text layout and
  TalkBack/device checks of these deletion messages remain open.

## Encrypted archive localization

- Export and restore controls, passphrase prompts, archive scope and merge
  explanation, result counts, and common archive errors have English and Hindi
  resources. Authentication failures explicitly allow for damaged ciphertext.
  Cancellation now propagates instead of being displayed as an archive failure.
- Debug APK assembly, ten `BackupExporterTest` JVM tests, and the resource
  coverage/format-argument checker (505 translatable resources) passed. These
  tests do not verify translated layouts, native Hindi quality, share-sheet
  behavior, or an end-to-end restore on a device.

## Diagnostic sharing localization

- The diagnostic review, metadata disclosure, sharing chooser and failure
  messages have English and Hindi resources. The disclosure states that the
  exported JSON itself is in English. Sharing failures are visible within the
  review dialog; cancellation during report preparation propagates.
- Debug APK assembly, four `DiagnosticsExporterTest` JVM tests and resource
  coverage/format checking (514 translatable resources) passed. The locale
  check does not audit Settings literals. Hindi wording and the preview and
  share flow still require native review and device accessibility checks.

## Capture and exclusions localization

- Capture access status and actions, reminder alert access, exclusion controls
  and exclusion accessibility labels now have English and Hindi resources. The
  explanation distinguishes future capture from existing saved history.
- Debug APK assembly, eight `NotificationExclusionTest` JVM tests, and resource
  coverage/format checking (543 translatable resources) passed. The tests cover
  exclusion logic rather than translated UI; Hindi review, large-text layout,
  TalkBack and device verification remain open. Other Settings content remains
  untranslated.

## Privacy settings localization

- Privacy switches, retention controls and the policy entry have English and
  Hindi resources. The retention explanation now describes category-specific
  early cleanup, protected items and separately retained derived expenses.
- Debug APK assembly and resource coverage/format checking (560 translatable
  resources) passed. Cleanup behavior was inspected in `NotificationStore`;
  this change did not run device UI or cleanup acceptance tests. Native Hindi,
  large-text and TalkBack review remain open, as do other Settings translations.

## Exclusion dialog at large text size

- The exclusion dialog now scrolls its explanation, search and app list as one
  region and accounts for the on-screen keyboard. Previously the keyboard
  covered the list and Done action in the checked large-text scenario.
- Debug APK assembly passed. On the Android 14 `audit34` emulator, with Hindi
  and 200% text, the keyboard no longer covered Done; scrolling exposed a
  Chrome search result, and its exclusion was applied and reversed. Screenshots
  are in `app/build/exclusion-keyboard-before.png` and
  `app/build/exclusion-result-after.png`. This is not TalkBack, native language,
  other screen size, physical-device or full capture-behavior acceptance.

## Manual exclusion entry

- Single-word app searches such as `chrome` no longer offer an unqualified
  manual exclusion; the Android framework package remains an explicit
  exception. Manual entries require a qualified name and are labeled as
  unverified because package visibility can prevent confirming installation.
- Debug APK assembly, two manual-entry validation tests, eight exclusion logic
  tests, and English/Hindi resource coverage/format checking passed. These
  tests do not verify translated UI layout or native Hindi wording.

## Automation rule localization

- The rule editor, preview, action explanations, list and accessible toggle and
  delete labels have English and Hindi resources. The editor also applies IME
  insets to accommodate the keyboard. Rule matching behavior is unchanged.
- Dismissing the editor now clears the unsaved draft, consistently with Cancel.
  Debug APK assembly, nine `AutomationEngineTest` JVM tests, and resource
  coverage/format checking (586 translatable resources) passed. On the Android
  14 `audit34` emulator with Hindi and 200% text, Cancel and Create remained
  visible above the keyboard, and reopening after Back showed an empty keyword.
  This check did not exercise rule creation, TalkBack, other screen sizes or
  physical devices; native Hindi review remains open.

## First-capture guidance

- When notification access is enabled and the listener is connected but no
  successful capture has been recorded, the main inbox shows a waiting state
  and a link to capture diagnostics. The diagnostic distinguishes connection
  from an observed save and explains excluded and unsupported notifications.
  The saved health timestamp persists across sessions, so Settings no longer
  describes a missing timestamp as a session-only observation.
- `assembleDebug` and `testDebugUnitTest` passed, and the English/Hindi resource
  coverage and format check passed for 591 translatable strings. No device was
  connected for this change: first capture, revocation, layout, TalkBack and
  native Hindi review still require device acceptance.

## Listener processing health — 2026-11-11

- An exception while processing a notification event now records a local
  aggregate issue count and timestamp, and shows an attention state rather than
  relying on listener connection alone. A later confirmed capture clears the
  active warning but retains the issue history; it does not recover an event.
  Exception text and notification content are not written to this health data.
- User-shared diagnostics include the coarse issue metadata. The in-app and
  local public-policy sources explain its retention after history deletion;
  the public source has not been deployed.
- Focused JVM tests cover persistence, clock changes, count saturation and the
  redacted report fields. Listener fault injection, UI/accessibility, and the
  physical-device capture matrix remain open.

## Capture with optional expense failure — 2026-11-11

- Expense parsing and persistence now use a savepoint inside the notification
  transaction. If that optional work fails and the database can still commit,
  the notification is retained, any previous expense is preserved, and the
  listener records a processing issue. A notification update that affects no
  row is now reported as a failure instead of returning an apparent success.
- Two API 34 emulator tests passed with injected SQLite faults, and seven
  related capture/expense regressions passed. These tests use isolated synthetic
  databases; they do not prove listener delivery, behavior under actual storage
  exhaustion, or physical-device acceptance.

## Reminder timing guidance — 2026-11-05

- Later cards show the stored requested reminder date and time. The Later view
  and notification detail explain that Android may delay delivery and that
  alerts must be enabled. Quick and bulk actions say a reminder was requested,
  rather than claiming that background scheduling has already succeeded.
- These are source and copy changes; they do not establish reminder delivery
  tolerance, posting permission behavior, TalkBack or physical-device layout.
  The device timing study and first-use acceptance remain open.

## Search recovery states — 2026-11-05

- Empty searches distinguish an empty inbox from no matching results, show
  selected manual filters, and offer one action to clear the query and filters.
  Inferred-filter chips scroll horizontally. Search and app-filter loading
  failures show retry actions; coroutine cancellation is still propagated.
- Debug assembly, unit tests and lint passed, along with English/Hindi resource
  coverage for 620 strings. These checks did not exercise the new states,
  large-text layout, TalkBack or retry interactions on a device.

## Archive share failure — 2026-11-05

- The export dialog now reports failure to open Android's share sheet without
  claiming success or leaving its creating state stuck. A failed launch makes
  a best-effort attempt to delete the temporary encrypted file; a successful
  launch keeps it available to the selected receiving app.
- Debug assembly, unit tests and lint passed. Four focused JVM tests cover
  launch success, launch failure, cancellation and creation failure. The actual
  share sheet, receiver behavior, physical-device restore and interrupted
  cross-store restore acceptance have not been established by these tests.

## Encrypted archive restore scenario — 2026-11-05

- An API 34 emulator test now exports a synthetic encrypted snapshot, rejects
  an incorrect passphrase and a tampered payload without changing the target,
  then restores a future reminder while preserving a newer duplicate. It
  verifies that reconciliation receives the imported row's new local ID and
  due time, and that repeated import does not duplicate the notification.
- All five `BackupRestorerInstrumentedTest` tests passed. The scenario records
  the reconciliation inputs in a test callback; it does not enqueue or deliver
  a real WorkManager reminder. Physical devices, interrupted cross-store restore,
  and the complete data-loss acceptance matrix remain open.

## Optional media disclosure — 2026-11-05

- Enabling media saving now presents a separate explanation and affirmative
  choice before using an existing grant or requesting Android access. The
  explanation and local policy source state that a first scan can include
  existing accessible files. Saved-media controls remain accessible when the
  feature is off, and permission-denial guidance is visible in that state.
- Deletion now attempts to remove each private file before its database row,
  preserves failed rows for retry, reports partial failure, and refuses paths
  outside the private media directory. Scans and deletion share a mutex; queued
  scans recheck access and the enabled setting after acquiring it. The API 34
  emulator passed three saved-media store tests, including simulated partial
  failure, retry, a missing file and an outside path. This is not physical-device
  or concurrent scan/deletion acceptance evidence.
- Clear all now also removes untracked direct files from the dedicated private
  media directory after confirmation, even when no database rows exist. It
  leaves referenced files, links and unexpected directories alone and reports
  failures. Five API 34 emulator tests passed, including isolated orphan,
  tracked failure and retry cases. Physical-device and concurrent scan/deletion
  acceptance remain open. While media saving is enabled, a later scan may copy
  an accessible original again; the confirmation and result explain this.
- Debug assembly, unit tests and `lintDebug` passed. The resource checker
  passed for 598 English/Hindi strings. These checks do not exercise the
  permission dialog or saved-media controls on a device.
- The updated public-policy files are local source changes only; publishing
  them, final media permission scope, Play review and physical-device consent,
  partial-access, revocation and deletion checks remain open.

## Media opt-out during a scan — 2026-11-11

- Opt-out invalidates earlier scan requests and disables the preference before
  waiting for the shared scan/deletion gate. The switch displays a stopping
  state until active media work leaves that gate. Scans run on the IO dispatcher
  and check consent, request generation and media access during copy; an
  interrupted temporary copy is discarded on the normal stop path. A scan
  already at its final commit may finish before the stopping state clears.
- Four focused JVM tests passed for gate waiting, stale request invalidation,
  opt-out during a read and the copy size limit. All five existing saved-media
  store/deletion tests passed on the API 34 emulator. These do not simulate
  actual Android permission revocation during an active MediaStore copy or
  prove OEM behavior; physical-device acceptance remains open.

## Media scan retry and commit handling — 2026-11-11

- Database insertion distinguishes known hash/URI duplicates from unexpected
  failures. An incomplete or capped scan retains its prior watermark and the
  periodic worker requests a retry. Errors are reported rather than presented
  as an empty successful scan.
- File promotion and record insertion finish together across coroutine
  cancellation. If an insertion throws after a possible commit, the private
  copy is retained unless the database confirms it is unreferenced; unknown
  outcomes remain eligible for the explicit untracked-file cleanup. This does
  not make filesystem and database changes atomic across process death.
- Five focused JVM commit/watermark tests and six saved-media Android emulator
  tests passed, including a simulated SQLite failure and retry. Actual
  MediaStore failures, low-storage behavior, process interruption and physical
  device acceptance remain open.

## Listener reconnect handling — 2026-11-11

- Manual and automatic reconnect attempts share a synchronized cooldown based
  on Android elapsed time, so wall-clock changes and concurrent requests cannot
  bypass or indefinitely extend the cooldown. Automatic retries remain bounded.
- Settings no longer identifies every unsuccessful request as a cooldown, and
  explains that Android controls when the listener reconnects.
- Focused unit tests cover shared cooldown, bounded retries and concurrent
  requests. Device-level access revocation and listener reconnect behavior
  still require physical-device acceptance testing.

## Capture recovery localization — 2026-11-11

- Home capture-access guidance, disconnected state, reconnect feedback, listener
  health dialog and Settings listener status now use English and Hindi resources.
  Capture timestamps use the device locale instead of a fixed US date format.
- Debug assembly and the JVM unit suite passed; the locale checker verified all
  652 translatable app strings and their format arguments. Other core screens
  still contain hard-coded English, and Hindi review, large-font layouts and
  TalkBack/device checks remain open.

## Missing notification content — 2026-11-11

- Notification detail distinguishes an empty saved message from a masked
  sensitive preview. It explains that the source or Android may not have
  provided text, without asserting a cause or promising recovery, and points
  the user to the source app. English and Hindi text are provided.
- Debug assembly, the JVM unit suite and the locale checker passed (654
  translatable app strings). Actual OS-redacted examples and translated layouts
  have not been verified on a device.

## Demo inbox — 2026-11-11

- The first-capture waiting card, access-off card and More menu open a clearly
  labeled demo with fictional examples, search, Later and an explicitly simulated
  reminder. All practice state is local to the dialog and is discarded on close;
  it does not write notification history or enqueue reminders. The onboarding
  illustration is labeled as an example. English and Hindi strings are included.
- Debug assembly, JVM tests and the resource coverage/format checker passed
  (678 translatable strings). Device visual, large-font, TalkBack and observed
  user-task validation remain open; this practice view is not a real reminder.
- `lintDebug` also passed after fixing configuration-aware reconnect messages;
  the successful run followed an analyzer failure during concurrent editing.

### Demo interaction check — 12 November 2026

- The API 34 audit34 emulator was configured for Hindi and 200% font scale.
  In the preceding session, UI hierarchy and interactions showed the access-off
  demo entry, scrollable sample list, moving the school example to Later,
  selecting a practice reminder, and showing that example in Later with the
  explicit no-alert message. These are interaction observations, not a full
  visual-layout review or TalkBack test.
- A fresh session on 12 November reopened the Hindi demo, but repeated System UI
  unresponsive dialogs under host memory pressure prevented a reliable
  close/reopen reset check. The emulator was stopped. Reset, search interactions,
  English layouts, native-language review, TalkBack and physical devices remain
  unverified.

## Reminder notification privacy and language — 12 November 2026

- Reminder notifications now use English/Hindi resources for generic public
  and sensitive text, source titles and missing previews. Sensitive detection is
  unchanged and remains best effort. The public lock-screen version stays generic.
- Two focused JVM tests cover content selection for detected verification and
  financial alerts, category overrides, normal alerts and the preview opt-out.
  Debug assembly, the full JVM suite and the 684-string locale checker passed.
  Android notification rendering, lock-screen configuration and actual delivery
  still require device verification; previously posted notifications are not
  retroactively rewritten when the preview setting changes.

## Later queue groups — 12 November 2026

- Later now labels the existing due-time ordered pages as due/overdue,
  upcoming and no reminder set. Headers are based on the complete loaded list,
  so continuing a group on the next loaded page does not repeat its header.
  The boundary uses the existing 30-second foreground clock refresh; a due
  label can therefore appear up to roughly 30 seconds after its requested time.
- Two JVM tests cover the exact due boundary, missing due times and transition
  as the clock advances. Debug assembly, the JVM suite and the locale checker
  passed (687 translatable strings). Layout, screen-reader behavior, paging
  interaction and time-change behavior remain to be verified on devices.

## Selected-history deletion feedback — 12 November 2026

- Bulk deletion now waits for the deletion call before reporting success,
  disables repeated confirmation while it runs and reports possible partial
  completion on failure. The confirmation identifies linked expense deletion,
  reminder cancellation, the unaffected source app and the lack of undo.
  Single-item confirmation now describes the same scope. English/Hindi text is
  provided and both explanations scroll.
- Debug assembly and the JVM suite passed before the final scroll-only change;
  debug assembly passed again afterward. The locale checker passed for 695
  strings. The failure dialog, large-font layout and device behavior have not
  been exercised. Single-item deletion still navigates before its asynchronous
  operation finishes, so its failure reporting remains open.

## Single-item deletion feedback — 12 November 2026

- The detail view waits for its deletion operation and keeps the confirmation
  open with an in-progress state. It retains the detail while the database
  revision changes, and reports possible partial deletion on an exception;
  the recovery action returns to history for review. The user can still leave
  the screen while an accepted non-cancellable operation finishes.
- Debug assembly, the JVM suite and the locale checker passed (697 strings).
  The `lintDebug` run was still active when this note was written. Neither the
  failure/navigation UI nor actual WorkManager cancellation completion has
  been verified on a device; cancellation is requested asynchronously.
- The previously pending full lint run passed. A follow-up holds the detail
  snapshot after a failed delete as well as during deletion, so a late database
  revision cannot replace its partial-failure dialog. Debug assembly and JVM
  tests passed again after that follow-up; lint was not rerun after this small
  state change. An injected failure with a late revision still needs a UI test.

## Deletion reminder cancellation — 12 November 2026

- Single, bulk and clear-all history deletion now wait for WorkManager to
  acknowledge cancellation, with a ten-second bound. Bulk requests are issued
  before waiting, and already-posted reminders are dismissed even if awaiting
  cancellation fails. A failure is reported as potentially partial because the
  history transaction may already have committed. A worker also checks the
  authoritative database before posting; an acknowledgement does not prove a
  running worker was stopped immediately.
- Debug and Android test APK assembly and the JVM suite passed. On API 34,
  `ReminderCancellationInstrumentedTest` passed its isolated one-test scenario:
  two selected reminder jobs were canceled while a third remained queued. It
  does not prove failure/timeout handling, actual alert delivery, concurrent
  worker cancellation or physical-device behavior.

## Automation and user-state ordering — 12 November 2026

- Pin/archive rules now apply through a conditional database update under the
  store mutation lock. A rule delayed after capture cannot move an item the user
  has already placed in Later or Done; archive still takes precedence over pin.
- Debug and Android test APK assembly and the JVM suite passed. The API 34
  emulator passed one isolated store test for Later/reminder and Done
  preservation, active pinning and archive precedence. This validates the
  conditional store behavior, not live notification-listener timing or physical
  device acceptance. An unused import was removed after the builds.

## Selected deletion rollback — 12 November 2026

- The API 34 emulator passed `SelectedDeletionInstrumentedTest`: a SQLite
  trigger aborted the second selected deletion after the first began, and the
  transaction preserved all three notification and linked expense rows. After
  removing the trigger, retry deleted the selected pair and preserved the
  unselected entry and its expense. The test APK compiled successfully.
- This is a controlled database failure, not a full UI failure test, real disk
  exhaustion, concurrent process interruption or WorkManager cancellation proof.

## Ignored row deletion handling — 12 November 2026

- Single, bulk and clear-all history deletion now count matching rows and
  verify the SQLite deletion count inside the transaction. An ignored delete
  raises an error and rolls back related notification and expense changes;
  deleting an already-missing item remains a no-op. The extra count queries add
  work to deletion; large-history cleanup performance has not been measured.
- Debug and Android test APK assembly and the JVM suite passed. Two API 34
  emulator tests passed for explicit SQLite abort, ignored notification and
  expense deletions, rollback, selected/unselected preservation and retry.
  Fault-injection triggers do not prove behavior under real storage failure,
  process death, UI error handling or physical-device conditions.

## Bulk triage result handling — 12 November 2026

- Bulk Done, Archive and one-hour snooze wait for their store operation before
  showing feedback. The actions are disabled while running; exceptions report
  possible partial changes. A saved snooze whose WorkManager enqueue failed
  now reports recovery rather than implying scheduling completed. Done and
  Archive await WorkManager cancellation acknowledgement.
- Bulk state/reminder writes verify that existing selected rows were updated;
  ignored writes roll back the transaction. Missing IDs remain no-ops. Debug and
  Android test APK assembly, the JVM suite and the 701-string locale checker
  passed. Three isolated API 34 store tests passed, including ignored-update
  rollback and unselected-item preservation. UI error, process interruption,
  actual reminder delivery and physical-device behavior remain unverified.
