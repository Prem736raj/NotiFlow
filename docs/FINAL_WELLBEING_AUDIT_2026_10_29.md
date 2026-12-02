# Digital Wellbeing final-code audit — 29 October 2026

| Module | Spec item | Status | Evidence (file:line and caller) | Notes |
|---|---|---|---|---|
| 1 | UsageStatsManager foreground time | DONE | [WellbeingRepository.kt:49](P:/Projects/NotiFlow/NotiFlow/app/src/main/java/com/premraj/notiflow/wellbeing/data/WellbeingRepository.kt:49); called by [WellbeingScreen.kt:99](P:/Projects/NotiFlow/NotiFlow/app/src/main/java/com/premraj/notiflow/wellbeing/ui/WellbeingScreen.kt:99) | Consent/AppOps checked before and after query; sessions reconstructed locally. |
| 1 | Today total and per-app breakdown | DONE | [WellbeingScreen.kt:162](P:/Projects/NotiFlow/NotiFlow/app/src/main/java/com/premraj/notiflow/wellbeing/ui/WellbeingScreen.kt:162); called by [NotiFlowApp.kt:65](P:/Projects/NotiFlow/NotiFlow/app/src/main/java/com/premraj/notiflow/ui/NotiFlowApp.kt:65) | Repository snapshot reaches displayed totals and app rows. |
| 1 | Hourly bar chart | DONE | [WellbeingScreen.kt:169](P:/Projects/NotiFlow/NotiFlow/app/src/main/java/com/premraj/notiflow/wellbeing/ui/WellbeingScreen.kt:169); called by [WellbeingScreen.kt:47](P:/Projects/NotiFlow/NotiFlow/app/src/main/java/com/premraj/notiflow/wellbeing/ui/WellbeingScreen.kt:47) | Canvas consumes reconstructed hourly buckets; DST regression tests. |
| 1 | Unlock and pickup counts | PARTIAL | [PickupService.kt:32](P:/Projects/NotiFlow/NotiFlow/app/src/main/java/com/premraj/notiflow/wellbeing/capture/PickupService.kt:32); called by [WellbeingScreen.kt:189](P:/Projects/NotiFlow/NotiFlow/app/src/main/java/com/premraj/notiflow/wellbeing/ui/WellbeingScreen.kt:189) | Durable broadcast observations wired. Physical recovery/OEM checks deferred; screen-on is a pickup proxy and downtime is unrecoverable. |
| 1 | Six categories, overrides and productive choices | DONE | [WellbeingSettings.kt:30](P:/Projects/NotiFlow/NotiFlow/app/src/main/java/com/premraj/notiflow/wellbeing/data/WellbeingSettings.kt:30); called by [WellbeingScreen.kt:218](P:/Projects/NotiFlow/NotiFlow/app/src/main/java/com/premraj/notiflow/wellbeing/ui/WellbeingScreen.kt:218) | Category and productivity controls persist to DataStore. |
| 1 | Permission onboarding and decline | DONE | [WellbeingScreen.kt:149](P:/Projects/NotiFlow/NotiFlow/app/src/main/java/com/premraj/notiflow/wellbeing/ui/WellbeingScreen.kt:149); called by [WellbeingScreen.kt:151](P:/Projects/NotiFlow/NotiFlow/app/src/main/java/com/premraj/notiflow/wellbeing/ui/WellbeingScreen.kt:151) | Explanation precedes explicit accept/system settings; access rechecked on resume. |
| 2 | YouTube, Instagram and Facebook short-mode detection | PARTIAL | [Detectors.kt:59](P:/Projects/NotiFlow/NotiFlow/app/src/main/java/com/premraj/notiflow/wellbeing/shortvideo/Detectors.kt:59); called by [ShortVideoAccessibilityService.kt:148](P:/Projects/NotiFlow/NotiFlow/app/src/main/java/com/premraj/notiflow/wellbeing/shortvideo/ShortVideoAccessibilityService.kt:148) | Three profiles wired; installed-version/locale calibration remains open (P1). |
| 2 | Pluggable isolated per-app detector interface | DONE | [Detectors.kt:7](P:/Projects/NotiFlow/NotiFlow/app/src/main/java/com/premraj/notiflow/wellbeing/shortvideo/Detectors.kt:7); called by [ShortVideoAccessibilityService.kt:98](P:/Projects/NotiFlow/NotiFlow/app/src/main/java/com/premraj/notiflow/wellbeing/shortvideo/ShortVideoAccessibilityService.kt:98) | Three separate classes in one file behind the interface; new apps need profile plus XML package wiring. |
| 2 | Count visible change once; debounce and ignore ads/flicker | PARTIAL | [VideoCounterEngine.kt:43](P:/Projects/NotiFlow/NotiFlow/app/src/main/java/com/premraj/notiflow/wellbeing/shortvideo/VideoCounterEngine.kt:43); called by [ShortVideoAccessibilityService.kt:154](P:/Projects/NotiFlow/NotiFlow/app/src/main/java/com/premraj/notiflow/wellbeing/shortvideo/ShortVideoAccessibilityService.kt:154) | 450ms stable samples; authoritative index, label cooldown and ad checks. Fixtures pass; cannot guarantee one-swipe accuracy in actual apps yet. |
| 2 | Separate today/week/month app counters | DONE | [ShortVideoData.kt:102](P:/Projects/NotiFlow/NotiFlow/app/src/main/java/com/premraj/notiflow/wellbeing/shortvideo/ShortVideoData.kt:102); called by [ShortVideoScreen.kt:71](P:/Projects/NotiFlow/NotiFlow/app/src/main/java/com/premraj/notiflow/wellbeing/shortvideo/ShortVideoScreen.kt:71) | Room events flow into per-package calendar totals. |
| 2 | Short versus normal mode time | PARTIAL | [ShortVideoAccessibilityService.kt:160](P:/Projects/NotiFlow/NotiFlow/app/src/main/java/com/premraj/notiflow/wellbeing/shortvideo/ShortVideoAccessibilityService.kt:160); called by [ShortVideoScreen.kt:72](P:/Projects/NotiFlow/NotiFlow/app/src/main/java/com/premraj/notiflow/wellbeing/shortvideo/ShortVideoScreen.kt:72) | Persisted mode checkpoints; estimates rely on detector coverage and cannot recover downtime. |
| 2 | YouTube watch-page opens | PARTIAL | [VideoCounterEngine.kt:24](P:/Projects/NotiFlow/NotiFlow/app/src/main/java/com/premraj/notiflow/wellbeing/shortvideo/VideoCounterEngine.kt:24); called by [ShortVideoScreen.kt:73](P:/Projects/NotiFlow/NotiFlow/app/src/main/java/com/premraj/notiflow/wellbeing/shortvideo/ShortVideoScreen.kt:73) | Navigation click/title/timeout logic tested; live YouTube coverage pending. Opens are not playback completions. |
| 2 | Live foreground notification and Stop | DONE | [LiveCounterService.kt:25](P:/Projects/NotiFlow/NotiFlow/app/src/main/java/com/premraj/notiflow/wellbeing/shortvideo/LiveCounterService.kt:25); called by [ShortVideoScreen.kt:50](P:/Projects/NotiFlow/NotiFlow/app/src/main/java/com/premraj/notiflow/wellbeing/shortvideo/ShortVideoScreen.kt:50) | Running totals and functional Stop wired; bilingual notification instrumentation passed at M6 checkpoint. |
| 2 | Optional floating bubble | PARTIAL | [ShortVideoAccessibilityService.kt:73](P:/Projects/NotiFlow/NotiFlow/app/src/main/java/com/premraj/notiflow/wellbeing/shortvideo/ShortVideoAccessibilityService.kt:73); called by [ShortVideoScreen.kt:85](P:/Projects/NotiFlow/NotiFlow/app/src/main/java/com/premraj/notiflow/wellbeing/shortvideo/ShortVideoScreen.kt:85) | Uses accessibility overlay, not SYSTEM_ALERT_WINDOW; explanation before opt-in. Physical placement/launcher acceptance open. |
| 2 | IDs plus fallback heuristics; debug screen | DONE | [Detectors.kt:39](P:/Projects/NotiFlow/NotiFlow/app/src/main/java/com/premraj/notiflow/wellbeing/shortvideo/Detectors.kt:39); called by [ShortVideoScreen.kt:91](P:/Projects/NotiFlow/NotiFlow/app/src/main/java/com/premraj/notiflow/wellbeing/shortvideo/ShortVideoScreen.kt:91) | Raw structural metadata/event/index/decisions in a 40-entry memory ring. Text/captions excluded; intentional privacy constraint. |
| 3 | Daily, weekly and monthly WorkManager generation | PARTIAL | [ReportWorker.kt:18](P:/Projects/NotiFlow/NotiFlow/app/src/main/java/com/premraj/notiflow/wellbeing/reports/ReportWorker.kt:18); called by [UsageRefreshWorker.kt:29](P:/Projects/NotiFlow/NotiFlow/app/src/main/java/com/premraj/notiflow/wellbeing/capture/UsageRefreshWorker.kt:29) | One scheduled 12-hour worker generates all three completed calendar periods. Real boundary/OEM delivery deferred. |
| 3 | In-app reports/history and optional notifications | DONE | [ReportNotifier.kt:20](P:/Projects/NotiFlow/NotiFlow/app/src/main/java/com/premraj/notiflow/wellbeing/reports/ReportNotifier.kt:20); called by [WellbeingScreen.kt:79](P:/Projects/NotiFlow/NotiFlow/app/src/main/java/com/premraj/notiflow/wellbeing/ui/WellbeingScreen.kt:79) | Opt-in, permission/channel and dedup gates; report destination wired through MainActivity. |
| 3 | Total and productive/unproductive split | DONE | [ReportEngine.kt:60](P:/Projects/NotiFlow/NotiFlow/app/src/main/java/com/premraj/notiflow/wellbeing/reports/ReportEngine.kt:60); called by [ReportsScreen.kt:112](P:/Projects/NotiFlow/NotiFlow/app/src/main/java/com/premraj/notiflow/wellbeing/reports/ReportsScreen.kt:112) | Computed from saved sessions and user productivity choices; estimates inherit OS history gaps. |
| 3 | Top five time-wasting apps | DONE | [ReportEngine.kt:45](P:/Projects/NotiFlow/NotiFlow/app/src/main/java/com/premraj/notiflow/wellbeing/reports/ReportEngine.kt:45); called by [ReportsScreen.kt:124](P:/Projects/NotiFlow/NotiFlow/app/src/main/java/com/premraj/notiflow/wellbeing/reports/ReportsScreen.kt:124) | Filters unproductive apps before take(5). |
| 3 | Short/reel counts per app | PARTIAL | [ReportCountQuality.kt:8](P:/Projects/NotiFlow/NotiFlow/app/src/main/java/com/premraj/notiflow/wellbeing/reports/ReportCountQuality.kt:8); called by [ReportsScreen.kt:129](P:/Projects/NotiFlow/NotiFlow/app/src/main/java/com/premraj/notiflow/wellbeing/reports/ReportsScreen.kt:129) | Versioned current/legacy/unverified counts shown. Real detector accuracy remains unverified; historical counts cannot be repaired. |
| 3 | Pickups, longest continuous session and late-night usage | DONE | [ReportEngine.kt:78](P:/Projects/NotiFlow/NotiFlow/app/src/main/java/com/premraj/notiflow/wellbeing/reports/ReportEngine.kt:78); called by [ReportsScreen.kt:115](P:/Projects/NotiFlow/NotiFlow/app/src/main/java/com/premraj/notiflow/wellbeing/reports/ReportsScreen.kt:115) | Persisted pickups; continuous session and 22:00–06:00 calculation. DST and app-switch tests; pickup observation limitations disclosed. |
| 3 | Previous-period percentage | DONE | [ReportCoverage.kt:9](P:/Projects/NotiFlow/NotiFlow/app/src/main/java/com/premraj/notiflow/wellbeing/reports/ReportCoverage.kt:9); called by [ReportRepository.kt:94](P:/Projects/NotiFlow/NotiFlow/app/src/main/java/com/premraj/notiflow/wellbeing/reports/ReportRepository.kt:94) | Audit fix validates both periods full calendar rows; old payloads suppress unverified comparison. Zero previous total remains unavailable. |
| 3 | Digital Health Score out of 100 | DONE | [ReportEngine.kt:89](P:/Projects/NotiFlow/NotiFlow/app/src/main/java/com/premraj/notiflow/wellbeing/reports/ReportEngine.kt:89); called by [ReportsScreen.kt:117](P:/Projects/NotiFlow/NotiFlow/app/src/main/java/com/premraj/notiflow/wellbeing/reports/ReportsScreen.kt:117) | Transparent non-medical heuristic; unavailable for partial/unknown coverage or zero total. Old saved scores suppressed. |
| 3 | Three personalised tips | DONE | [ReportEngine.kt:11](P:/Projects/NotiFlow/NotiFlow/app/src/main/java/com/premraj/notiflow/wellbeing/reports/ReportEngine.kt:11); called by [ReportsScreen.kt:133](P:/Projects/NotiFlow/NotiFlow/app/src/main/java/com/premraj/notiflow/wellbeing/reports/ReportsScreen.kt:133) | Three deterministic choices based on usage/night/count/session; localized at display/export. |
| 3 | Line, bar, donut and weekday-hour heatmap | DONE | [ReportsScreen.kt:166](P:/Projects/NotiFlow/NotiFlow/app/src/main/java/com/premraj/notiflow/wellbeing/reports/ReportsScreen.kt:166); called by [ReportsScreen.kt:120](P:/Projects/NotiFlow/NotiFlow/app/src/main/java/com/premraj/notiflow/wellbeing/reports/ReportsScreen.kt:120) | Rendered from actual report metrics; semantic descriptions provided. Physical TalkBack/large-font acceptance deferred. |
| 3 | PDF/image export and explicit sharing | DONE | [ReportExport.kt:20](P:/Projects/NotiFlow/NotiFlow/app/src/main/java/com/premraj/notiflow/wellbeing/reports/ReportExport.kt:20); called by [ReportsScreen.kt:156](P:/Projects/NotiFlow/NotiFlow/app/src/main/java/com/premraj/notiflow/wellbeing/reports/ReportsScreen.kt:156) | Explicit confirmation and share chooser; local FileProvider. Prior EN/HI multi-page render checks passed; current coverage wording needs device/export recheck. |
| 4 | Per-app daily time and shorts/reels caps | PARTIAL | [ReductionPolicy.kt:25](P:/Projects/NotiFlow/NotiFlow/app/src/main/java/com/premraj/notiflow/wellbeing/reduction/ReductionPolicy.kt:25); called by [ReductionAccessibilityService.kt:114](P:/Projects/NotiFlow/NotiFlow/app/src/main/java/com/premraj/notiflow/wellbeing/reduction/ReductionAccessibilityService.kt:114) | Wired with v2 count/health checks; real detector/enforcement acceptance deferred. |
| 4 | Full-screen 10-second pause, 5-minute snooze twice, then block | PARTIAL | [ReductionAccessibilityService.kt:161](P:/Projects/NotiFlow/NotiFlow/app/src/main/java/com/premraj/notiflow/wellbeing/reduction/ReductionAccessibilityService.kt:161); called by [ReductionAccessibilityService.kt:116](P:/Projects/NotiFlow/NotiFlow/app/src/main/java/com/premraj/notiflow/wellbeing/reduction/ReductionAccessibilityService.kt:116) | Durable atomic grant budget and full-screen panel tested. Physical call/emergency/Home/Back scenarios pending. |
| 4 | Continuous-short doomscroll alert | PARTIAL | [ReductionEvidence.kt:17](P:/Projects/NotiFlow/NotiFlow/app/src/main/java/com/premraj/notiflow/wellbeing/reduction/ReductionEvidence.kt:17); called by [ReductionAccessibilityService.kt:121](P:/Projects/NotiFlow/NotiFlow/app/src/main/java/com/premraj/notiflow/wellbeing/reduction/ReductionAccessibilityService.kt:121) | Persisted session identity/window/interruption fence and per-app cooldown implemented; actual viewing calibration pending. |
| 4 | Focus/bedtime schedules and grayscale guidance | DONE | [ReductionPolicy.kt:9](P:/Projects/NotiFlow/NotiFlow/app/src/main/java/com/premraj/notiflow/wellbeing/reduction/ReductionPolicy.kt:9); called by [ReductionAccessibilityService.kt:114](P:/Projects/NotiFlow/NotiFlow/app/src/main/java/com/premraj/notiflow/wellbeing/reduction/ReductionAccessibilityService.kt:114) | Schedule checks include overnight start-day logic; grayscale is guidance per spec, not automatic control. |
| 4 | Streaks, badges and configurable 15% weekly goal | DONE | [GoalRepository.kt:16](P:/Projects/NotiFlow/NotiFlow/app/src/main/java/com/premraj/notiflow/wellbeing/reduction/GoalRepository.kt:16); called by [ReductionScreen.kt:84](P:/Projects/NotiFlow/NotiFlow/app/src/main/java/com/premraj/notiflow/wellbeing/reduction/ReductionScreen.kt:84) | Full local-day boundaries retained and validated; partial/invalid/duplicate/zone-mismatched rows cannot earn baseline/streak credit. Partial current-week use remains visible. JVM and actual Room regression pass, including connected Android13 phone. |
| 4 | Home-screen widget totals and short count | PARTIAL | [WellbeingWidget.kt:26](P:/Projects/NotiFlow/NotiFlow/app/src/main/java/com/premraj/notiflow/wellbeing/reduction/WellbeingWidget.kt:26); called by [UsageRefreshWorker.kt:17](P:/Projects/NotiFlow/NotiFlow/app/src/main/java/com/premraj/notiflow/wellbeing/capture/UsageRefreshWorker.kt:17) | Manifest receiver, worker/counter/language updates wired. Uses observed counts; launcher sizing/update/permission-revocation behavior requires acceptance. |
| 5 | Local DNS VPN and bundled domain blocklist | DONE | [LocalDnsVpnService.kt:113](P:/Projects/NotiFlow/NotiFlow/app/src/main/java/com/premraj/notiflow/wellbeing/protection/LocalDnsVpnService.kt:113); called by [ProtectionScreen.kt:99](P:/Projects/NotiFlow/NotiFlow/app/src/main/java/com/premraj/notiflow/wellbeing/protection/ProtectionScreen.kt:99) | Confirmed uncreated-socket protection defect fixed in TlsDnsResolver.kt. Actual API34 VPN probe passes local/system denials plus authenticated allowed A/AAAA over UDP/TCP (13.502s). TLS hostname/trust validation preserved. Physical transitions/offline/OEM cases remain acceptance checks. |
| 5 | Periodic blocklist updates | DONE | [DomainLists.kt:80](P:/Projects/NotiFlow/NotiFlow/app/src/main/java/com/premraj/notiflow/wellbeing/protection/DomainLists.kt:80); called by [ProtectionScreen.kt:190](P:/Projects/NotiFlow/NotiFlow/app/src/main/java/com/premraj/notiflow/wellbeing/protection/ProtectionScreen.kt:190) | Off by default; weekly worker and bounded atomic validator wired. Opt-in Android test passed a real authenticated public download, local validation, cached reload and consent-off refusal in isolated storage. No user list or endpoint changed. |
| 5 | Every browser/incognito coverage | PARTIAL | [LocalDnsVpnService.kt:57](P:/Projects/NotiFlow/NotiFlow/app/src/main/java/com/premraj/notiflow/wellbeing/protection/LocalDnsVpnService.kt:57); called by [ProtectionScreen.kt:116](P:/Projects/NotiFlow/NotiFlow/app/src/main/java/com/premraj/notiflow/wellbeing/protection/ProtectionScreen.kt:116) | P8 ACCEPTED LIMITATION: custom/encrypted DNS, other VPNs, cached connections and inaccessible UI can bypass. Excluded from active completion denominator. |
| 5 | Browser URL/title check, Home, motivational cooldown | PARTIAL | [BrowserProtectionService.kt:42](P:/Projects/NotiFlow/NotiFlow/app/src/main/java/com/premraj/notiflow/wellbeing/protection/BrowserProtectionService.kt:42); called by [ProtectionScreen.kt:186](P:/Projects/NotiFlow/NotiFlow/app/src/main/java/com/premraj/notiflow/wellbeing/protection/ProtectionScreen.kt:186) | Real Chrome synthetic URL interruption verified on API34; other browser versions and supported Custom Tabs pending (P9). No arbitrary WebView coverage claim. |
| 5 | SafeSearch and search-result keyword blocking | PARTIAL | [LocalDnsVpnService.kt:123](P:/Projects/NotiFlow/NotiFlow/app/src/main/java/com/premraj/notiflow/wellbeing/protection/LocalDnsVpnService.kt:123); called by [ProtectionScreen.kt:125](P:/Projects/NotiFlow/NotiFlow/app/src/main/java/com/premraj/notiflow/wellbeing/protection/ProtectionScreen.kt:125) | Provider mappings and local URL/title keyword tests pass; live enforcement depends on P7 and readable browser fields. |
| 5 | Count-only block history, reports and clean streak | PARTIAL | [ProtectionData.kt:13](P:/Projects/NotiFlow/NotiFlow/app/src/main/java/com/premraj/notiflow/wellbeing/protection/ProtectionData.kt:13); called by [ProtectionScreen.kt:149](P:/Projects/NotiFlow/NotiFlow/app/src/main/java/com/premraj/notiflow/wellbeing/protection/ProtectionScreen.kt:149) | Only day/reason/count persisted; transient hashed dedup. Clean streak gates on heartbeat/upstream health, but physical/network validation pending. |
| 5 | PIN/delay/admin and uninstall/anti-bypass | PARTIAL | [ProtectionSettings.kt:128](P:/Projects/NotiFlow/NotiFlow/app/src/main/java/com/premraj/notiflow/wellbeing/protection/ProtectionSettings.kt:128); called by [ProtectionScreen.kt:207](P:/Projects/NotiFlow/NotiFlow/app/src/main/java/com/premraj/notiflow/wellbeing/protection/ProtectionScreen.kt:207) | P11 ACCEPTED LIMITATION: PIN/delay/admin implemented; owner settings, uninstall and force-stop remain available. Excluded from active denominator. |
| 5 | Local disabled alerts and optional partner event | PARTIAL | [ProtectionWork.kt:46](P:/Projects/NotiFlow/NotiFlow/app/src/main/java/com/premraj/notiflow/wellbeing/protection/ProtectionWork.kt:46); called by [ProtectionScreen.kt:214](P:/Projects/NotiFlow/NotiFlow/app/src/main/java/com/premraj/notiflow/wellbeing/protection/ProtectionScreen.kt:214) | Off-default event-only HTTPS transport, consent generation and retries tested. No live recipient endpoint test; force-stop may prevent delivery. |
| 5 | Optional TFLite classifier | MISSING | [SPEC_DIGITAL_WELLBEING.md:111](P:/Projects/NotiFlow/NotiFlow/SPEC_DIGITAL_WELLBEING.md:111); called by [SPEC_DIGITAL_WELLBEING.md:112](P:/Projects/NotiFlow/NotiFlow/SPEC_DIGITAL_WELLBEING.md:112) | DEFERRED by approval; no classifier required now; excluded from active denominator. |
| 6 | Unlock trigger and worst-hour insights | DONE | [InsightEngine.kt:19](P:/Projects/NotiFlow/NotiFlow/app/src/main/java/com/premraj/notiflow/wellbeing/extras/InsightEngine.kt:19); called by [InsightsScreen.kt:97](P:/Projects/NotiFlow/NotiFlow/app/src/main/java/com/premraj/notiflow/wellbeing/extras/InsightsScreen.kt:97) | Real repository/VM UI fixture passed; stored-day coverage and live capture health shown; DST boundary regressions. |
| 6 | Read/walk/breathe replacements when blocking | DONE | [HabitActivity.kt:47](P:/Projects/NotiFlow/NotiFlow/app/src/main/java/com/premraj/notiflow/wellbeing/extras/HabitActivity.kt:47); called by [ReductionAccessibilityService.kt:157](P:/Projects/NotiFlow/NotiFlow/app/src/main/java/com/premraj/notiflow/wellbeing/reduction/ReductionAccessibilityService.kt:157) | Also launched from ProtectionBlockedActivity; preferred selection, background/rotation/Home checks passed. |
| 6 | Weekly time reclaimed versus saved baseline | DONE | [InsightEngine.kt:76](P:/Projects/NotiFlow/NotiFlow/app/src/main/java/com/premraj/notiflow/wellbeing/extras/InsightEngine.kt:76); called by [InsightsScreen.kt:110](P:/Projects/NotiFlow/NotiFlow/app/src/main/java/com/premraj/notiflow/wellbeing/extras/InsightsScreen.kt:110) | Seven full positive recorded days, frozen baseline, zone and non-overlap guards; negative savings shown as extra usage. |
| 6 | Dark mode, Hindi and English | PARTIAL | [WellbeingLocale.kt:34](P:/Projects/NotiFlow/NotiFlow/app/src/main/java/com/premraj/notiflow/wellbeing/extras/WellbeingLocale.kt:34); called by [WellbeingScreen.kt:47](P:/Projects/NotiFlow/NotiFlow/app/src/main/java/com/premraj/notiflow/wellbeing/ui/WellbeingScreen.kt:47) | Complete policy moved to 31 paired resources with saved-language context; paragraphs/headings separately scrollable. Locale audit covers 465 Wellbeing /466 app strings. Final runtime acceptance tracked in the batch verification. Physical font/TalkBack remains open. |
| Play | Prominent disclosure before accessibility and usage access | PARTIAL | [WellbeingScreen.kt:149](P:/Projects/NotiFlow/NotiFlow/app/src/main/java/com/premraj/notiflow/wellbeing/ui/WellbeingScreen.kt:149); called by [ShortVideoScreen.kt:96](P:/Projects/NotiFlow/NotiFlow/app/src/main/java/com/premraj/notiflow/wellbeing/shortvideo/ShortVideoScreen.kt:96) | Source ordering verified for usage, video, reduction, VPN/browser/admin. Policies require contextual disclosure/affirmative consent; no single universal exact wording established. Actual Play acceptance external. |
| Play | Console accessibility declaration/use-case | PARTIAL | [PLAY_DATA_SAFETY_NOTES.md:75](P:/Projects/NotiFlow/NotiFlow/docs/PLAY_DATA_SAFETY_NOTES.md:75); called by [SPEC_DIGITAL_WELLBEING.md:120](P:/Projects/NotiFlow/NotiFlow/SPEC_DIGITAL_WELLBEING.md:120) | P15 EXTERNAL GATE: actual listing/declaration/review unverified; no Console writes authorized. Excluded from active denominator. |
| Play | Privacy policy and approved network exceptions | DONE | [PrivacyScreen.kt:108](P:/Projects/NotiFlow/NotiFlow/app/src/main/java/com/premraj/notiflow/ui/PrivacyScreen.kt:108); called by [NotiFlowApp.kt:79](P:/Projects/NotiFlow/NotiFlow/app/src/main/java/com/premraj/notiflow/ui/NotiFlowApp.kt:79) | In-app and docs disclose local storage, DNS resolver, anonymous updates and generic partner event. This is source consistency, not deployed website/Console certification. |
| Deliverables | Architecture diagram and package structure | DONE | [WELLBEING_IMPLEMENTATION.md:23](P:/Projects/NotiFlow/NotiFlow/docs/WELLBEING_IMPLEMENTATION.md:23); called by [WELLBEING_MODULES_3_6.md:1](P:/Projects/NotiFlow/NotiFlow/docs/WELLBEING_MODULES_3_6.md:1) | Original architecture plus package map below; actual UI→VM→repository/service wiring inspected. |
| Deliverables | Room usage_sessions/short_video_events/daily_stats/blocks | DONE | [WellbeingDatabase.kt:43](P:/Projects/NotiFlow/NotiFlow/app/src/main/java/com/premraj/notiflow/wellbeing/data/WellbeingDatabase.kt:43); called by [WellbeingModule.kt:17](P:/Projects/NotiFlow/NotiFlow/app/src/main/java/com/premraj/notiflow/wellbeing/data/WellbeingModule.kt:17) | All required tables in schema5, matching DAOs and registered migrations1→5. No destructive fallback. |
| Deliverables | Module code, manifest/config and permission flows | DONE | [AndroidManifest.xml:41](P:/Projects/NotiFlow/NotiFlow/app/src/main/AndroidManifest.xml:41); called by [WellbeingScreen.kt:71](P:/Projects/NotiFlow/NotiFlow/app/src/main/java/com/premraj/notiflow/wellbeing/ui/WellbeingScreen.kt:71) | Separate purpose-specific accessibility XMLs referenced in manifest; exact generic filename unnecessary. Runtime gates retained above. |
| Deliverables | Battery/OEM guidance | DONE | [BatteryGuidanceScreen.kt:31](P:/Projects/NotiFlow/NotiFlow/app/src/main/java/com/premraj/notiflow/wellbeing/ui/BatteryGuidanceScreen.kt:31); called by [WellbeingScreen.kt:61](P:/Projects/NotiFlow/NotiFlow/app/src/main/java/com/premraj/notiflow/wellbeing/ui/WellbeingScreen.kt:61) | Settings links and Xiaomi/Vivo/Oppo guidance present; no guarantee services survive. |
| Deliverables | Testing checklist including per-app accuracy | DONE | [SHORT_VIDEO_MODULE.md:153](P:/Projects/NotiFlow/NotiFlow/docs/SHORT_VIDEO_MODULE.md:153); called by [DEVICE_BETA_TEST_MATRIX.md:3](P:/Projects/NotiFlow/NotiFlow/docs/DEVICE_BETA_TEST_MATRIX.md:3) | Checklists exist; execution remains deferred where specified, not implied by document existence. |

## Scope and interpretation

Source of truth: SPEC_DIGITAL_WELLBEING.md, including the approved network policy, classifier deferral, accepted P8/P11 limits and P15 external gate. Read actual code and caller paths for every row above. The user deferred physical-device testing on 29 October; it is a release gate, not a prerequisite to the code fixes. The latest user authorization covers all remaining software work together and permits checks on the connected phone. Current batch evidence supersedes earlier one-module/wait-for-next checkpoints; see WELLBEING_SOFTWARE_VERIFICATION_2026_10_29.md.

DONE means implemented and connected to a UI/caller with sufficient bounded evidence. PARTIAL includes working implementations whose requested accuracy/coverage is still unverified, not just missing code. Rows are split into 53 acceptance units, so percentages cannot be compared directly with a differently split earlier audit. No claim of Play approval, universal protection or completed field accuracy.

## Completion — DONE only

The four decision rows (P8, P11, deferred classifier and P15) are excluded from the active denominator. Their statuses are preserved above, not forced to DONE. Percentages represent strict acceptance closure, not percentage of code written.

| Module | DONE / active rows | Closure |
|---|---:|---:|
| 1 | 5/6 | 83.3% |
| 2 | 4/9 | 44.4% |
| 3 | 9/11 | 81.8% |
| 4 | 2/6 | 33.3% |
| 5 | 2/6 | 33.3% |
| 6 | 3/4 | 75.0% |
| Play | 1/2 | 50.0% |
| Deliverables | 5/5 | 100.0% |
| Overall including compliance/deliverables | 31/49 | 63.3% |

## Remaining acceptance, in priority order

1. P7 live VPN A/AAAA over UDP/TCP now passes. Complete physical offline/reconnect,
   Wi-Fi/mobile transition and recovery cases. The confirmed socket-descriptor
   defect has been fixed without changing TLS trust, hostname checks or resolver.
2. Module2: 100 safe clips per supported app/version/locale, including ads,
   repeated labels, rapid swipes and restarts. No field accuracy claimed yet.
3. P9 browser/private-mode/Custom Tab version matrix and live P10 SafeSearch.
4. Physical pickup/accessibility/FGS recovery, reboot, idle and OEM restrictions.
5. Real cap/doom/schedule viewing behavior and ordinary-call/system-navigation checks.
6. Widget launcher sizes, freshness and permission/deletion behavior.
7. Actual daily/weekly/monthly elapsed report delivery, channels and app-lock navigation.
8. Full navigation, 200% font, TalkBack and large translated policy layout acceptance.
9. A separately authorized controlled partner endpoint, retry/removal and failure
   behavior. No live recipient is contacted by these tests. Public list download
   and cached reload now have passing Android evidence.
10. P15 actual Console declaration, Data Safety, listing and review remain external.
    P8/P11 remain accepted limitations; classifier remains deferred.

Goal metadata and policy localization are implemented in the current software
batch, rather than left as next-module work. The latest verification document
separates passing automated results from these uncompleted acceptance scenarios.

## Wiring and configuration

- Stack confirmed from app/build.gradle.kts: Kotlin, Compose Material3, lifecycle ViewModels, Room/KSP, DataStore, Hilt and WorkManager; minSdk26, compile/target37 as currently configured. No dependency upgrade performed.
- HiltAndroidApp and AndroidEntryPoint Activity/services connect to SingletonComponent providers and constructor-injected repositories/ViewModels. Workers use Hilt application entry points rather than HiltWorker injection; no HiltWorkerFactory is required by this implementation.
- Manifest: INTERNET/ACCESS_NETWORK_STATE only for approved network paths; usage access, POST_NOTIFICATIONS, FGS, special-use and system-exempted permissions. Pickup/LiveCounter use specialUse plus descriptions; VPN uses systemExempted and BIND_VPN_SERVICE, checks VpnService.prepare and explicitly opts out of always-on. Three Accessibility services use BIND_ACCESSIBILITY_SERVICE. Device Admin receiver uses BIND_DEVICE_ADMIN. Widget receiver declared; pickup/unlock receivers are registered dynamically inside PickupService. No boot receiver or guaranteed boot survival claimed.
- Three purpose-specific XMLs are linked by manifest metadata; there is no literal accessibility_service_config.xml. Short counter: window state/content, scroll and click, exactly three app packages. Browser: state/content, 18 allowlisted variants. Reduction: window-state only, no window-content capability, intentionally observes package transitions globally. All declare canPerformGestures=false and isAccessibilityTool=false.
- Bubble uses TYPE_ACCESSIBILITY_OVERLAY. SYSTEM_ALERT_WINDOW and its settings flow are not needed. Optional explanation and explicit switch use the already disclosed accessibility permission.
- Report scheduling is not three separately timed jobs: UI/application recovery → UsageRefreshWorker.schedule → ReportWorker.schedule → unique 12-hour work → every ReportPeriod. Separate daily/monthly worker classes are unnecessary; actual calendar delivery remains open.
- Usage disclosure precedes system Usage Access; counter/reduction/browser dialogs precede accessibility settings; VPN and admin dialogs precede system consent; notification options explain purpose before Android13+ requests. Ordering is inspected source evidence, not certified full Play review.
- Schema5 has all four required tables plus device_events, video_mode_sessions, wellbeing_reports, wellbeing_baseline. Migrations1→2→3→4→5 registered; no destructive fallback. No schema mutation in this checkpoint.
- Network sink search across production Java/Kotlin found TLS DNS forwarding, fixed blocklist HTTPS GET and event-only partner HTTPS POST. Report export uses explicit Android sharing. No analytics SDK/client or usage/browsing upload path found by this source audit; this is not a packet-capture certification.
- Blocked names are matched locally before forwarding. Browser URL/title stay in transient memory; BlockRepository retains short-lived in-memory fingerprints only; persisted blocks have day/reason/count. No production Log/println/printStackTrace found in the Wellbeing package.
- One-swipe uniqueness cannot be promised: stable450ms samples, index authority, caption cooldown and tests reduce duplicate signals; app UI variations can still miss/misclassify content. Counters and mode intervals are durable and per package; missed downtime is not inferred.

## Testing coverage and gaps

| Area | Tests present | No completed test evidence for |
|---|---|---|
| Screen time | UsageTimelineTest, CapturePolicyTest, CaptureSettingsTest, CaptureServiceTest, WellbeingDatabaseTest | Physical OEM survival, actual cross-app accuracy and all permission/navigation sequences |
| Video | VideoCounterTest, VideoModeClockTest, VideoTotalsCalculatorTest, ShortVideoDatabaseTest | Real 100-clip calibration for each app/version/locale; overlays across launchers |
| Reports | ReportEngineTest, ReportQualityTest, new ReportCoverageTest, ReportInstrumentedTest, ReportDeliveryInstrumentedTest | Actual elapsed boundary scheduling and physical TalkBack/font/app-lock combinations |
| Reduction | ReductionPolicyTest, ReductionEvidenceTest, ReductionSettingsTest, ReductionEnforcementTest, ReductionInstrumentedTest | Real viewing/call/emergency/OEM behavior; goal metadata now covered by GoalCoverageTest and GoalCoverageInstrumentedTest |
| Protection | ProtectionProtocolTest, ProtectionRecoveryTest, TcpDnsBridgeTest, ProtectionInstrumentedTest | Other browser versions, actual partner endpoint, offline/network-transition recovery and packet-capture privacy proof; live DNS/public update now pass |
| Extras | InsightEngineTest, ExtrasInstrumentedTest, HabitAcceptanceTest, InsightsScreenAcceptanceTest | Physical full navigation, font and TalkBack; policy runtime evidence in latest batch verification |
| Compliance | Source/resource/config inspection, locale script, lint | Play submission outcome; no test can substitute for Console review |

## Play policy references

Checked 29 October 2026: [AccessibilityService requirements](https://support.google.com/googleplay/android-developer/answer/10964491), [disclosure and consent](https://support.google.com/googleplay/android-developer/answer/11150561), [VpnService requirements](https://support.google.com/googleplay/android-developer/answer/12564964). These require contextual explanation, affirmative consent and applicable declarations. No universal sentence is treated as automatic approval. P15 remains external.

## Extra implementation beyond the named requirements

Separate device-event, video-mode, saved-report and baseline tables support the specified features. Additional consent-generation invalidation, event payload versioning, stored-count quality labels, capture health, coverage warnings, PIN guess lockout and bounded transport retries improve correctness/privacy. Existing notification inbox, media saving, expense extraction, encrypted notification export, reminders and app lock predate/lie outside this Wellbeing spec and were preserved. No TikTok/Snapchat/Moj detector or classifier is claimed.

## Questions for later acceptance

No answer is needed to continue this authorized software batch. Later: which Android/OEM phones and installed browser/video versions will you test; can allowed Cloudflare authenticated DNS be tested on an unrestricted network; will partner alerts be used and what controlled endpoint is authorized; who will complete Play Console declarations? Do not provide private endpoint credentials in the audit.

## Project map

Production packages under com.premraj.notiflow.wellbeing:
- `capture`: `CapturePolicy.kt`, `CaptureRecovery.kt`, `PickupService.kt`, `UsageRefreshWorker.kt`
- `data`: `WellbeingDatabase.kt`, `WellbeingModule.kt`, `WellbeingRepository.kt`, `WellbeingSettings.kt`
- `domain`: `LocalHourBoundary.kt`, `UsageTimeline.kt`
- `shortvideo`: `Detectors.kt`, `LiveCounterService.kt`, `ShortVideoAccessibilityService.kt`, `ShortVideoData.kt`, `ShortVideoScreen.kt`, `VideoCounterEngine.kt`, `VideoModeClock.kt`, `VideoObservationGate.kt`, `VideoTotalsCalculator.kt`
- `reports`: `ReportCountQuality.kt`, `ReportCoverage.kt`, `ReportEngine.kt`, `ReportExport.kt`, `ReportNotifier.kt`, `ReportPresentation.kt`, `ReportRepository.kt`, `ReportsScreen.kt`, `ReportWorker.kt`
- `reduction`: `ReductionAccessibilityService.kt`, `ReductionEvidence.kt`, `GoalRepository.kt`, `ReductionPolicy.kt`, `ReductionScreen.kt`, `ReductionSettings.kt`, `WellbeingWidget.kt`
- `protection`: `BrowserProfiles.kt`, `BrowserProtectionService.kt`, `DnsProtocol.kt`, `DomainLists.kt`, `DomainPolicy.kt`, `LocalDnsVpnService.kt`, `PartnerTransport.kt`, `ProtectionBlockedActivity.kt`, `ProtectionData.kt`, `ProtectionScreen.kt`, `ProtectionSettings.kt`, `ProtectionWork.kt`, `TcpDnsBridge.kt`, `TlsDnsResolver.kt`
- `extras`: `ExtrasSettings.kt`, `HabitActivity.kt`, `InsightEngine.kt`, `InsightRepository.kt`, `InsightsScreen.kt`, `WellbeingLocale.kt`
- `ui`: `BatteryGuidanceScreen.kt`, `WellbeingScreen.kt`, `WellbeingViewModel.kt`

Integration files: MainActivity.kt, NotiFlowApplication.kt, ui/NotiFlowApp.kt, ui/SettingsScreen.kt, ui/PrivacyScreen.kt, ui/Theme.kt, app/build.gradle.kts, AndroidManifest.xml. Resources: values/values-hi wellbeing_strings.xml, three service XMLs, protection_device_admin.xml, wellbeing_widget_info.xml/layout; protection assets and license; Room schema versions1–5. Test files are inventoried below.

```mermaid
flowchart TD
  Settings --> Dashboard[WellbeingScreen]
  Dashboard --> Screens[Counter / Reports / Reduction / Protection / Insights]
  Screens --> VM[Hilt ViewModels]
  VM --> Repo[Local repositories]
  Repo --> DB[(Room schema5)]
  Repo --> Prefs[(DataStore)]
  OS[Usage / broadcasts / Accessibility] --> Services[Capture / video / limits / browser]
  Services --> Repo
  Workers[Usage / reports / protection workers] --> Repo
  VPN[Local DNS VPN] --> Blocklist[Local list]
  VPN --> TLS[Allowed DNS to documented Cloudflare TLS]
  Prefs --> Optional[Opt-in list GET / generic partner POST]
```

Related test inventory:
- `app/src/test/java/com/premraj/notiflow/wellbeing/CapturePolicyTest.kt`
- `app/src/test/java/com/premraj/notiflow/wellbeing/InsightEngineTest.kt`
- `app/src/test/java/com/premraj/notiflow/wellbeing/ProtectionProtocolTest.kt`
- `app/src/test/java/com/premraj/notiflow/wellbeing/ProtectionRecoveryTest.kt`
- `app/src/test/java/com/premraj/notiflow/wellbeing/ReductionEvidenceTest.kt`
- `app/src/test/java/com/premraj/notiflow/wellbeing/ReductionPolicyTest.kt`
- `app/src/test/java/com/premraj/notiflow/wellbeing/ReportCoverageTest.kt`
- `app/src/test/java/com/premraj/notiflow/wellbeing/ReportEngineTest.kt`
- `app/src/test/java/com/premraj/notiflow/wellbeing/ReportQualityTest.kt`
- `app/src/test/java/com/premraj/notiflow/wellbeing/TcpDnsBridgeTest.kt`
- `app/src/test/java/com/premraj/notiflow/wellbeing/UsageTimelineTest.kt`
- `app/src/test/java/com/premraj/notiflow/wellbeing/VideoCounterTest.kt`
- `app/src/test/java/com/premraj/notiflow/wellbeing/VideoModeClockTest.kt`
- `app/src/test/java/com/premraj/notiflow/wellbeing/VideoTotalsCalculatorTest.kt`
- `app/src/androidTest/java/com/premraj/notiflow/wellbeing/CaptureServiceTest.kt`
- `app/src/androidTest/java/com/premraj/notiflow/wellbeing/CaptureSettingsTest.kt`
- `app/src/androidTest/java/com/premraj/notiflow/wellbeing/ExtrasInstrumentedTest.kt`
- `app/src/androidTest/java/com/premraj/notiflow/wellbeing/HabitAcceptanceTest.kt`
- `app/src/androidTest/java/com/premraj/notiflow/wellbeing/InsightsScreenAcceptanceTest.kt`
- `app/src/androidTest/java/com/premraj/notiflow/wellbeing/ProtectionInstrumentedTest.kt`
- `app/src/androidTest/java/com/premraj/notiflow/wellbeing/ReductionEnforcementTest.kt`
- `app/src/androidTest/java/com/premraj/notiflow/wellbeing/ReductionInstrumentedTest.kt`
- `app/src/androidTest/java/com/premraj/notiflow/wellbeing/ReductionSettingsTest.kt`
- `app/src/androidTest/java/com/premraj/notiflow/wellbeing/ReportDeliveryInstrumentedTest.kt`
- `app/src/androidTest/java/com/premraj/notiflow/wellbeing/ReportInstrumentedTest.kt`
- `app/src/androidTest/java/com/premraj/notiflow/wellbeing/ShortVideoDatabaseTest.kt`
- `app/src/androidTest/java/com/premraj/notiflow/wellbeing/WellbeingDatabaseTest.kt`

## Current checkpoint verification

Report fix verification: **BUILD SUCCESSFUL in 8m 55s**, assembleDebug,
lintDebug, testDebugUnitTest and assembleDebugAndroidTest. **220 JVM tests / 28
suites**, zero failures/errors/skips. **9 Android report/repository/delivery tests
passed in11.924s** on isolated API34 guest; Play services disabled after the prior
M6 ANR diagnosis, physical phone untouched. Lint **0 errors /98 warnings**; locale
**434 Wellbeing /435 translatable app strings PASS**. EN/HI exported PNGs visually
reviewed: revised coverage wording, charts, labels, tips and footer readable.

The legacy-score regression failed before the fix (7 tests /1 failure at
ReportQualityTest.kt:50), then passed unchanged. New coverage tests cover partial
current/previous periods, DST, invalid totals/date/zone/duplicates, old/future
coverage versions and actual Room report loading/persistence. No dependency/schema
upgrade. Logs: app/build/final-audit-verification.txt, final-audit-report-reproducer.txt,
final-audit-report-device.txt; full lint messages and locations in
app/build/reports/lint-results-debug.html and .xml. Current host TLS failure is
recorded in app/build/final-audit-dns-host.txt. Earlier module device counts are
historical checkpoint evidence, not a fresh full connected-suite run.

After the successful Gradle exit, its daemon later logged a registry-cleanup
IllegalStateException (file contention handler closed); no live daemon remained.
The guarded cleanup command therefore stopped no process. This host cleanup
exception is not a failing build/test result; it is preserved in
~/.gradle/daemon/9.6.0/daemon-23572.out.log. No identical failed build was retried.

Scoped report fix automated verification: VERDICT: PASS.
Full product acceptance: VERDICT: FAIL -- P7 remains unresolved (prior VPN probe
expected RCODE0, actual2; current host CERTIFICATE_VERIFY_FAILED), and the listed
software/physical/Play acceptance gates remain open.


## Latest software batch

The user superseded the one-module workflow and authorized the connected phone.
Goals, bilingual policy/accessibility layout and the real VPN socket defect are
implemented. Full commands, test failures and subsequent results, changed files,
APK identity and device qualifications are maintained in
[the current verification](WELLBEING_SOFTWARE_VERIFICATION_2026_10_29.md).
Use [the consolidated acceptance checklist](PHYSICAL_DEVICE_WELLBEING_CHECKLIST.md)
for remaining live-device scenarios. No dependency/schema upgrade or recipient
alert was performed.

## Additional related-file inventory

- `app/src/main/AndroidManifest.xml`
- `app/build.gradle.kts`
- `build.gradle.kts`
- `app/src/main/res/layout/wellbeing_widget.xml`
- `app/src/main/res/values/wellbeing_strings.xml`
- `app/src/main/res/values-hi/wellbeing_strings.xml`
- `app/src/main/res/xml/short_video_accessibility_service.xml`
- `app/src/main/res/xml/reduction_accessibility_service.xml`
- `app/src/main/res/xml/browser_protection_service.xml`
- `app/src/main/res/xml/protection_device_admin.xml`
- `app/src/main/res/xml/wellbeing_widget_info.xml`
- `app/src/main/res/xml/file_paths.xml`
- `app/src/main/res/xml/data_extraction_rules.xml`
- `app/src/main/assets/protection/adult-domains.txt`
- `app/src/main/assets/protection/BLOCKLIST_LICENSE.txt`
- `app/schemas/com.premraj.notiflow.wellbeing.data.WellbeingDatabase/1.json`
- `app/schemas/com.premraj.notiflow.wellbeing.data.WellbeingDatabase/2.json`
- `app/schemas/com.premraj.notiflow.wellbeing.data.WellbeingDatabase/3.json`
- `app/schemas/com.premraj.notiflow.wellbeing.data.WellbeingDatabase/4.json`
- `app/schemas/com.premraj.notiflow.wellbeing.data.WellbeingDatabase/5.json`


## Files changed in this checkpoint (12)

- [ReportQualityTest.kt](P:/Projects/NotiFlow/NotiFlow/app/src/test/java/com/premraj/notiflow/wellbeing/ReportQualityTest.kt)
- [wellbeing_strings.xml](P:/Projects/NotiFlow/NotiFlow/app/src/main/res/values/wellbeing_strings.xml)
- [wellbeing_strings.xml](P:/Projects/NotiFlow/NotiFlow/app/src/main/res/values-hi/wellbeing_strings.xml)
- [ReportEngine.kt](P:/Projects/NotiFlow/NotiFlow/app/src/main/java/com/premraj/notiflow/wellbeing/reports/ReportEngine.kt)
- [ReportPresentation.kt](P:/Projects/NotiFlow/NotiFlow/app/src/main/java/com/premraj/notiflow/wellbeing/reports/ReportPresentation.kt)
- [ReportRepository.kt](P:/Projects/NotiFlow/NotiFlow/app/src/main/java/com/premraj/notiflow/wellbeing/reports/ReportRepository.kt)
- [ReportInstrumentedTest.kt](P:/Projects/NotiFlow/NotiFlow/app/src/androidTest/java/com/premraj/notiflow/wellbeing/ReportInstrumentedTest.kt)
- [REPORTS_VERIFICATION_2026_10_26.md](P:/Projects/NotiFlow/NotiFlow/docs/REPORTS_VERIFICATION_2026_10_26.md)
- [WELLBEING_MODULES_3_6.md](P:/Projects/NotiFlow/NotiFlow/docs/WELLBEING_MODULES_3_6.md)
- [ReportCoverage.kt](P:/Projects/NotiFlow/NotiFlow/app/src/main/java/com/premraj/notiflow/wellbeing/reports/ReportCoverage.kt)
- [ReportCoverageTest.kt](P:/Projects/NotiFlow/NotiFlow/app/src/test/java/com/premraj/notiflow/wellbeing/ReportCoverageTest.kt)
- [FINAL_WELLBEING_AUDIT_2026_10_29.md](P:/Projects/NotiFlow/NotiFlow/docs/FINAL_WELLBEING_AUDIT_2026_10_29.md)

## Lint warning inventory

| Warning ID | Count |
|---|---:|
| DefaultLocale | 3 |
| InlinedApi | 1 |
| UnusedAttribute | 3 |
| AndroidGradlePluginVersion | 1 |
| GradleDependency | 8 |
| NewerVersionAvailable | 1 |
| ModifierParameter | 3 |
| PluralsCandidate | 16 |
| ObsoleteSdkInt | 4 |
| FrequentlyChangingValue | 1 |
| Overdraw | 1 |
| NotShrinkingResources | 1 |
| RedundantNamespace | 1 |
| IconLauncherShape | 5 |
| MonochromeLauncherIcon | 2 |
| IconLocation | 1 |
| UseKtx | 44 |
| HardcodedText | 2 |
