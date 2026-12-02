# NotiFlow Privacy Policy — Release Draft

**Status:** release-blocking draft. Before publication, add the legal developer/publisher identity, a monitored privacy contact mechanism, effective date, public non-editable URL, and final APK/SDK transmission verification.

NotiFlow is a notification-management app that can read notifications after the user grants Android Notification Access. This privacy policy explains what information the app accesses, how it is used, where it is stored, and what users can control.

## Data NotiFlow can access

If the user grants Notification Access, NotiFlow can receive notification fields from enabled apps. Depending on the source app, this can include:

- source application/package;
- notification title and message/body text;
- sender or conversation information exposed by Android;
- notification timestamps and status;
- verification codes contained in notification text;
- banking/payment/transaction information contained in notification text, such as amount, merchant or party, account reference, and balance text.

Notification content can contain personal and sensitive information. NotiFlow does not describe this data as anonymous or non-sensitive metadata.

## How notification data is used

NotiFlow uses captured notification content for user-facing features such as:

- local notification history/inbox;
- rules-based categorization and priority;
- search, reminders, VIP rules, automation rules, and digest summaries;
- an optional home-screen widget that displays aggregate alert counts only;
- optional OTP clipboard copying when the user explicitly enables it;
- optional transaction/expense derivation when the user explicitly enables it;
- optional local text-generation/classification only if a production-verified local model feature is enabled in a future release.

Notification Access is used for the notification-inbox product itself, not for advertising or sale of user data.

## On-device storage

Captured notification history is stored in NotiFlow's application-private SQLite database on the device. Automation rules and other settings are stored in application-private preferences. Derived expense records can include financial information from supported transaction notifications.

Android application backup is disabled by the app manifest. That does not mean the SQLite database is cryptographically encrypted at rest; the database is protected primarily by Android's application sandbox. The project must not claim stronger at-rest encryption unless it is actually implemented and verified.

## Off-device transmission

The production-hardening source has no cloud AI fallback and no automatic network model download. Rules-based classification works locally.

Before release, the final merged manifest, release APK/AAB, and all embedded third-party SDK behavior must be inspected to verify whether any user data is transmitted off the device. Google Play Data Safety answers must be based on that final observed build rather than source assumptions.

User-initiated export/share actions intentionally send data to a destination chosen by the user through Android's share/file flows. Those actions are initiated by the user and are separate from background transmission.

## Local AI

NotiFlow does not ship, download, or run a generative AI model. An earlier inactive model path was removed from the production source. Classification uses deterministic on-device rules.

If local AI is introduced later, this policy and the in-app disclosure must be updated before release if data handling changes.

## OTP clipboard feature

OTP auto-copy is off until the user explicitly enables it. When enabled, NotiFlow can place a detected verification code in the Android clipboard.

On supported Android versions the clipboard item is marked sensitive. That flag is a system presentation/privacy hint; it does not make the system clipboard an encrypted vault.

NotiFlow's own auto-copy confirmation notification does not repeat the OTP value.

## Expense/transaction feature

Expense parsing is off until the user explicitly enables it. When enabled, supported notifications can be parsed locally into derived transaction rows.

Turning the feature off stops parsing future notifications. Existing derived rows remain on the device until the user deletes local history. Derived transaction data is inferred from notifications and should not be treated as an authoritative bank/accounting record.

## Reminders and digests

NotiFlow can create its own reminder and digest notifications if the user grants Android notification-posting permission. Generated notifications use private visibility and generic public versions; sensitive preview settings further reduce displayed content where implemented.

Android WorkManager provides approximate background scheduling. NotiFlow does not promise exact-clock delivery.

## Excluded applications

Users can exclude source apps from future capture. The exclusion gate runs before NotiFlow analyzes or persists new notification content from that package.

Excluding an app does not automatically delete history that was captured previously. Existing local data must be deleted separately unless a dedicated “delete existing data” action is provided.

## Data retention and deletion

Optional app limits use a separate Accessibility service that observes app identifiers, shows pause screens over selected apps and can return to Home. It cannot read window content. Limit rules, daily snooze grants, goal targets and derived streaks/badges stay local in DataStore/Room. Users can turn limits off or revoke access at any time. The Wellbeing widget displays aggregate screen time and observed short counts with the usage refresh time.

Daily/weekly/monthly wellbeing reports are generated from local usage records and include app-level usage, observed counters, charts and an informational habit score. They stay on-device. Optional notifications announce availability without showing usage details. Users can explicitly export a report as PDF/image and choose a recipient through Android sharing; that selected file can then leave the device. Clear Wellbeing history removes stored reports; cached export files expire on subsequent exports after one day.

Optional short-video counting requires separate in-app consent and Android Accessibility approval. Visible screen structure and limited labels in YouTube, Instagram and Facebook are processed transiently to estimate impressions and mode duration. Only app identifiers, event times, counts and mode intervals are stored locally. Labels, usernames, captions, URLs and screenshots are not saved or uploaded. Optional debug is memory-only resource IDs/event metadata. Users can stop counting, revoke Accessibility or delete video history independently in Digital Wellbeing. An optional accessibility overlay shows totals; a foreground notification offers a stop action.

Optional Digital Wellbeing reads Android app identifiers and foreground-activity timestamps only after in-app consent and Usage Access approval. Optional pickup observation records screen-on and unlock event times through a visible foreground service. Data stays in a separate application-private Room database; consent and category preferences use DataStore. No usage data is uploaded or shared. Users can stop collection and delete Wellbeing history independently of notification history. Android maintains its own system usage history and enabling Wellbeing again can import today's usage.

NotiFlow provides local-history deletion controls. “Clear all” removes NotiFlow's notification database content and derived expense rows and cancels reminder work associated with deleted history.

Additional retention/cleanup behavior may remove old low-value notification records according to app settings. Automatic cleanup preserves pinned, VIP, Later, and scheduled-reminder items. Derived financial transactions remain in the local expense history when their source notifications expire automatically, as explained by the public policy. Explicitly deleting a notification also deletes its linked transaction, and Clear All removes notification and expense history together.

Before release, all deletion paths must be device/integration-tested for notification rows, expense rows, learned rules where applicable, and WorkManager jobs.

## Encrypted exports/backups

Backup export requires a user-provided passphrase; NotiFlow does not use a universal built-in backup password.

The current version-3 archive includes notification fields (including pending reminder due times), VIP rules, and automation rules. Notification rows are imported in one database transaction and duplicate notification keys are skipped. Rules and reminder scheduling are applied separately, so an interrupted restore may be partial; the app reports an incomplete restore and it can be retried. Pending reminder work is reconciled after import and app startup; restored due reminders may alert shortly afterward if Android allows notification posting. Derived expense rows are exported separately as CSV and are not included in the encrypted archive.

The optional home-screen widget displays aggregate counts only. It never receives notification titles, message bodies, senders, OTP codes, or expense details.

## Data sharing and sale

NotiFlow does not sell personal or sensitive user data.

The source does not intentionally share captured notification content with advertising or analytics services. This statement must be re-verified against the final release build and all transitive SDKs before publication.

## Children

The current product is not designed or validated as a child-directed service. If the Play target audience changes, Families/SDK requirements require a separate review.

## Security

Security measures currently include Android application sandboxing, disabled Android app backup, a non-exported notification listener and file provider, an exported home-screen widget receiver that exposes only aggregate counts, immutable PendingIntents where used, sensitive clipboard marking where supported, guarded destructive notification cancellation, optional device-credential app lock, and authenticated AES-GCM for password-protected export.

No security mechanism eliminates all risk. Device compromise, root access, screen/notification exposure, clipboard behavior, and user-initiated sharing can affect confidentiality.

## Policy/contact information required before publication

Before this document becomes the published Play privacy policy, add:

- legal developer or company name matching the Play listing;
- monitored privacy/support contact;
- effective date and update date;
- public, active, non-geofenced, non-editable web URL;
- final verified Data Safety declarations;
- any third-party SDK/model notices required by the final build.

## User choices

Wellbeing insights derive unlock-to-app matches and hourly usage patterns from
existing on-device records. An explicitly saved seven-day baseline contains dates,
time zone and a total, used to estimate later screen-time changes. It can be deleted
independently and is also removed when Wellbeing history is cleared. Language and
preferred replacement activity are local preferences. Breathing/reading/walking
timers do not use sensors or upload completions. No new observations are collected
for these insights.

Users can decline Notification Access and continue into the app with capture-dependent features unavailable. Optional OTP copying, expense derivation, notification posting, and future local AI capabilities are separate controls and must not silently override a user's explicit choice.

## Optional content protection network exception (24 October 2026)

The APK now declares INTERNET for protection features. The local DNS VPN forwards allowed queries over authenticated TLS to Cloudflare (query names and normal network metadata are visible to that resolver); it has no remote VPN gateway. Browser URLs/titles are matched transiently on-device. Only daily reason/count aggregates are persisted. Optional weekly HTTPS GitHub list downloads contain no browsing data.

The user explicitly authorized an opt-in trusted-partner HTTPS webhook. Its payload is limited to a generic protection-disabled event. No browsing, usage, count, contact or device identifiers are sent. Endpoint URLs are encrypted with Android Keystore. Removing consent cancels queued work; delivery cannot be guaranteed after uninstall/force-stop. Disclose recipient network metadata, DNS bypass limitations, and update Play declarations before release. The protection PIN is a salted PBKDF2 hash distinct from the device-credential inbox lock.
