# NotiFlow

NotiFlow is an Android notification inbox focused on local-first notification history, rules-based prioritization, reminders, search, and privacy controls.

> Production status: **hardening in progress**. The current source is the source of truth; feature names and earlier phase-completion documents are not proof of runtime behavior.

## Current implementation truth

### Verified in source

- NotificationListenerService-based capture with excluded-package gating.
- Persistent SQLite notification history with update-by-notification-key behavior.
- Rules-first local classification; the core path does not require cloud AI.
- Pin, state, reminder, VIP, learned preference, search, digest, cleanup, and expense-domain code exists.
- Keyword automation rules can auto-pin, raise priority, or archive matching alerts on-device.
- Multi-select bulk triage in the inbox supports Done, one-hour snooze, Archive, and Delete.
- Optional off-by-default "Save WhatsApp media" copies newly received photos/videos from WhatsApp's shared folders into an app-private folder with SHA-256 dedupe, a saved-media viewer, and per-item or bulk delete; view-once media cannot be saved and saved copies are excluded from encrypted exports.
- An optional home-screen widget shows aggregate alert counts only; it never exposes titles, bodies, senders, OTPs, or expense data.
- The privacy policy is embedded in the app and works offline; no external URL is required.
- Group-summary and ongoing/foreground-service notifications are filtered before persistence.
- Quiet-source/category cancellation is restricted to final, high-confidence low-priority promotion/spam/social classifications and protects VIP, pinned, OTP, and payment signals.
- OTP clipboard content is marked sensitive on supported Android versions, and OTP auto-copy is opt-in.
- Android app backup is disabled with `android:allowBackup="false"`.
- Optional inbox app lock delegates to the device screen lock. Separate content protection stores a salted PIN hash for its in-app off flow.
- Encrypted archive export can be restored into local notification history, VIP rules, and automation rules with duplicate-key protection; reminder schedules are not recreated.
- Gradle wrapper files are committed.

### Partial or intentionally constrained

- **Digital Wellbeing:** reports, limits, content protection and extras are implemented with acceptance work still in progress. Unlock/hour insights, a frozen weekly baseline, replacement-habit timers and English/Hindi presentation are described in [Module 6](docs/EXTRAS_MODULE.md). See the [Modules 3–6 evidence ledger](docs/WELLBEING_MODULES_3_6.md) for current test results and unresolved DNS, real-app and physical-device gates.

- **Encrypted archive export:** v3 archives are password-protected and include notification fields, VIP rules, and automation rules. Restore is available in Settings and skips duplicate notification keys; derived expense rows are not included in the archive.
- **Removed surface area:** the non-functional local AI/model path, Focus Mode, Smart Presets, voice reader, unwanted-cleanup prompt, and anti-revoke toggle have been deleted from the app rather than left as misleading toggles.

## Privacy model

Notification content is stored locally in the app database. Classification uses deterministic on-device rules; there is no cloud inference fallback and no model download path. The privacy policy is available offline inside the app.

Optional content protection adds a local DNS VPN and a separate browser Accessibility service. Allowed DNS queries go over authenticated TLS to Cloudflare; optional GitHub list downloads and a user-configured generic protection-disabled HTTPS webhook are separately disclosed. No notification content or usage history is sent. See [protection architecture and limitations](docs/PROTECTION_MODULE.md).

Sensitive controls are opt-in where they create additional derived/exposed data:

- OTP auto-copy: off until explicit user consent.
- Expense parsing: off until explicit user consent.
- WhatsApp media saving: off until explicit consent plus a scoped media permission (READ_MEDIA_IMAGES/READ_MEDIA_VIDEO or Android's partial "select photos" access).
- Automatic cleanup and scheduled digest: off by default.
- Sensitive previews: hidden by default.

Turning expense parsing off stops new derived financial rows; existing derived rows remain until the user deletes local history.

## Build baseline

Current build configuration:

- `compileSdk`: 37
- `targetSdk`: 37
- `minSdk`: 26
- Android Gradle Plugin: 9.4.0
- Kotlin Compose plugin: 2.4.10
- Gradle wrapper: 9.6.0
- Java: 17
- Compose BOM: 2026.09.00
- WorkManager: 2.12.0
- Bundled generative-model runtime: none (local rules-first fallback is active)
- app version: 0.1.0 (versionCode 1)

The wrapper is present: `gradlew`, `gradlew.bat`, `gradle/wrapper/gradle-wrapper.jar`, and `gradle-wrapper.properties`.

## Build and test

From a machine with the Android SDK configured:

```bash
./gradlew clean
./gradlew testDebugUnitTest
./gradlew lintDebug
./gradlew assembleDebug
```

The repository also contains `.github/workflows/android.yml`, which requests unit tests, lint, a debug build, a release bundle, and instrumented Android tests. Release packaging fails unless `KEYSTORE_PATH`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, and `KEY_PASSWORD` are explicitly configured; debug builds do not require them.

## Device verification still required

NotificationListenerService behavior, notification cancellation, clipboard presentation, WorkManager/OEM scheduling, reboot/rebind behavior, and lock-screen behavior require physical-device coverage. The home-screen widget and bulk-selection gestures also need launcher/device verification. At minimum test Android 13, 14, 15, 16, and the newest supported release across AOSP/Pixel plus major OEMs where available.

## Audit

See `AUDIT_FINDINGS.md` for the engineering audit, [the product and growth roadmap](docs/NOTIFLOW_GROWTH_ROADMAP_2026.md) for priorities and metrics, and [release preparation](docs/RELEASE_PREPARATION.md) for safe signing and GitHub Pages deployment instructions.
