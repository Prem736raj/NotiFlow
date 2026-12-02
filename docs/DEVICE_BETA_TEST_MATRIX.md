# NotiFlow physical-device and beta acceptance matrix

This is a test script and blank evidence log. **No physical-device tests or beta outcomes are implied by this file.** Record the app build hash, manufacturer, Android version, and observed result before checking a gate complete. Use synthetic test notifications and avoid copying message text, OTPs, names, or finance details into bug reports.

## Devices to recruit

| Class | Device / Android version | Build ID | Tester / date | Status |
| --- | --- | --- | --- | --- |
| Pixel / AOSP | Not tested | — | — | Pending |
| Samsung / One UI | Not tested | — | — | Pending |
| Xiaomi / HyperOS | Not tested | — | — | Pending |
| Older supported Android version (API 26/29, if available) | Not tested | — | — | Pending |

## Repeat this script on each device

1. **Fresh install and consent:** Confirm the disclosure describes Notification Access before opening system permission settings. Decline once, then enable access deliberately. Verify notification/posting permissions are separately explained. Confirm the main screen accurately identifies when listener access is off.
2. **Capture and rebind:** Send a harmless synthetic notification from a second app. Confirm it appears once with the right category and timestamp. Repost/update the same notification key; check for one updated row. Remove it after capture and confirm the stored record is no longer marked active. Repeat with rapid posts, updates and removals while the app is processing other alerts; check that an older queued post never reverses the final removal. Some test utilities coalesce a post removed before Android delivers it, so only count events actually observed by the listener. Turn Notification Access off and back on, then check warning, rebind and new capture. Reboot and test capture again.
3. **Inbox and follow-up:** From Important or All, move a test alert to Later, schedule a reminder, mark it Done, and use Undo. Confirm state survives process restart. Check search, History, and bulk actions with only synthetic alerts.
4. **Reminder reliability:** Schedule separate reminders, then reschedule and cancel some before they are due. Confirm canceling a reminder keeps its notification in Later and the canceled schedule never alerts; Done or Archive must be explicit actions. Record intended versus actual notification arrival time on screen-on and idle devices; do not assume exact-minute delivery. Reboot with a pending reminder. Disable NotiFlow notification alerts, allow a reminder to become due, and confirm Later shows an overdue item without claiming an Android alert was delivered. Re-enable alerts and reschedule.
5. **Sensitive content:** Send synthetic messages formatted as OTP, payment and ordinary chat alerts. Check protective classification, automatic quiet-rule exclusions, sensitive previews on the lock screen, and the public notification version. Never use a real OTP or bank balance for screenshots.
6. **Archive, lock and privacy:** Export and restore an encrypted archive containing a *future* reminder and a duplicate notification key; verify duplicate handling and imported reminder. Verify the wrong passphrase fails visibly. Test device-credential app lock, privacy policy access, local deletion and diagnostics exports for absence of notification text. With automatic cleanup enabled, verify old synthetic Later tasks without reminders, VIP items and pinned items survive while eligible stale ordinary alerts are removed.
7. **Accessibility and optional media:** Repeat permission, Important/Later navigation and quick actions at 200% font scale and with TalkBack. Check optional WhatsApp media saving only after explicit permission; verify the off-by-default path, revocation and delete-all with your own test media. Test the launcher widget if supported.
8. **Battery and stability:** Repeat capture and reminders after normal device idle, battery saver and manufacturer-managed background restrictions. Record what happened; never claim a setting guarantees unrestricted background service. Observe crashes, ANRs, storage growth and unusual battery use over the beta period.
9. **Smart actions and calendar:** With synthetic notifications containing a legitimate HTTPS link, a deceptive `trusted.example@other.example` link, a malformed URL, a date embedded only in a tracking URL, and an explicit event date/time, confirm that only valid web links are offered, opening asks for destination confirmation, and calendar insertion uses the event date/time. Cancel the external app chooser without leaving NotiFlow. From notification details, choose a past reminder date/time and verify that it is rejected with a clear message; choose a future time and confirm it appears in Later.

## Result log (one row per scenario per device)

| Date | Build + device / Android | Step | Expected | Observed (no private content) | Pass / fail / blocked | Issue reference |
| --- | --- | --- | --- | --- | --- | --- |
| — | — | — | — | — | Not run | — |

For reminder timing, additionally record: `scheduled local time`, `actual local time`, `delay in minutes`, `screen state`, `battery mode`, and `post-notification permission state`. A reminder marked overdue in Later is **not** counted as a delivered Android notification. Summarize median and worst observed delay by device only after real measurements exist.

## Beta user tasks and release gates

Ask each consenting tester to complete a first capture, find a previous alert, set and receive a reminder, mark it Done, and revoke access or delete history. Record completion, number of attempts, misunderstandings, and whether the workflow prevented a missed task. Use anonymized, aggregate feedback only.

**Do not mark the production release gate complete** until Notification Access recovery, sensitive-alert protection, reminder delivery, privacy, and app-lock checks have passing physical-device evidence across the target OEMs. Production signing, Play Console review and relevant account-specific closed-testing requirements remain separate gates.
