# Module 5 fix checkpoint — 26 October 2026

Scope: approved plan B3/B4, P7–P12, browser XML parity and applicable service recovery.
Module 2 changes from the previous checkpoint are preserved. No dependencies,
Gradle configuration, Room schema or other modules were changed in this checkpoint.
This is not a claim that every Module 5 acceptance gate is complete.

## Requirement results

| Item | Result | Evidence / remaining work |
|---|---|---|
| B3 network exception | Implemented | `PartnerTransport` sends exactly `{"event":"protection_disabled"}`. No component, timestamp, event ID or idempotency header. DNS forwarding and opt-in fixed-URL blocklist downloads remain the only other protection network paths. |
| B4 privacy alignment | Implemented | In-app privacy, both public HTML copies, Markdown draft, EN/HI partner disclosure and Play notes agree; effective date updated to 26 October. |
| P7 allowed DNS | PARTIAL — unresolved | Local UDP/TCP denial passes. The separate example.com allowed-DNS probe fails: expected RCODE 0, got 2 (SERVFAIL). See below. No full upstream/network-change acceptance claimed. |
| P8 coverage | Accepted limitation | Matrix in PROTECTION_MODULE.md; private/DoH/Private DNS/cached IP/other VPN/unreadable toolbar limits retained. |
| P9 browser profiles | PARTIAL — device coverage | All seven profile families have fixtures, package parity, URL editing and foreign-ID tests. Real browser interruption verified only on Chrome 113.0.5672.136 / API 34. Firefox, Brave, Edge, Samsung, Opera, DuckDuckGo and Custom Tabs require installed-version device testing. Arbitrary third-party WebViews intentionally remain outside the package allowlist. |
| P10 SafeSearch / keyword logic | Implemented; live gate remains | Explicit Google/Bing mapping fixtures, unrelated-service exclusions, A/AAAA family checks, encoded Hindi and later-title tests pass. Upstream error responses are preserved instead of converted into empty successes. Actual provider response enforcement depends on the unresolved P7 gate. |
| P11 anti-bypass | Accepted limitation | Existing PIN/delay/lockout checked; ordinary Android deactivation/uninstall/force-stop/time changes remain owner controls. Admin enable callback re-arms repeated disable alerts. |
| P12 partner delivery | Implemented; live delivery unverified | Event-only transport fixtures verify body, redirects, timeouts and cleanup. Expiry/retry boundaries tested. Keystore consent generation invalidates old/removed/replaced consent. Started sends cannot be recalled; removal/reconfiguration waits for that send. No real partner endpoint contacted. Retries may duplicate the generic event. |
| W1 XML package parity | Verified | Unit test compares all 18 allowed packages to browser_protection_service.xml and confirms no gestures. Existing manifest has BIND_VPN_SERVICE/systemExempted, BIND_ACCESSIBILITY_SERVICE, Device Admin binding and needed permissions. No manifest change needed. |
| W2 recovery / health | Implemented; runtime gates remain | START_STICKY plus saved-opt-in and Android-permission checks. Upstream-unverified/active/unavailable states and healthy-streak gating. Ordinary process-kill recovery, reboot, mobile/Wi-Fi transitions, offline recovery and OEM restrictions still require manual device testing. No boot/always-on/force-stop guarantee. |
| Count storage | Verified | Room schema count-only test, cross-layer dedup, and close/reopen database persistence test; no test identity present in the reopened database file. |
| Optional classifier | Deferred | Approved TFLite phase 2 deferral; no classifier added. |
| P15 Play Console | External gate | Actual Console declarations, final release Data Safety review and submission outcome remain required. |

## Build, lint and tests

| Check | Observed result | Evidence |
|---|---|---|
| assembleDebug | PASS | module5-final-validation.txt, BUILD SUCCESSFUL in 1m 33s (production build also passed in 7m 24s) |
| lintDebug | PASS: 98 warnings, 0 errors, 0 new issues vs baseline | app/build/reports/lint-results-debug.html and XML |
| testDebugUnitTest | PASS: 188 tests / 24 suites; 0 failures, errors or skips | app/build/test-results/testDebugUnitTest |
| assembleDebugAndroidTest | PASS | module5-final-validation.txt |
| Final device run against latest APK | PASS: OK (8 tests), 88.252 s | module5-final-instrumentation.txt |
| Fresh Chrome setup after clearing only its temporary test profile | PASS: OK (1 test), 16.073 s | module5-chrome-first-run.txt |
| Allowed DNS probe | FAIL: 1 test / 1 failure, RCODE 2 instead of 0 | module5-allowed-dns-probe.txt |

All module5-*.txt logs referenced above are under app/build/. The final Gradle
command was:

```
.\gradlew.bat assembleDebug lintDebug testDebugUnitTest assembleDebugAndroidTest --continue --console=plain --max-workers=1
```

The last device-run attempt after the long Gradle check found emulator-5562 absent
and executed no tests; it is not a successful test run. A new isolated read-only
API 34 emulator then ran the final eight assertions successfully. No actual partner
endpoint or adult page was opened. The dedicated emulator was stopped after QA. Chrome version in this test image is
113.0.5672.136; other installed-version browser and OEM acceptance is not claimed.

The deliberate privacy reproducer failed against the old four-field payload.
A second reproducer confirmed a 65535-byte upstream answer threw an
IllegalArgumentException in the UDP builder. The fix returns a TC response for
classic/EDNS limits (EDNS capped at 1232) instead of stopping the tunnel; three
new regression tests cover oversized, negotiated and malformed-EDNS cases.
An intermediate build failed with `Unresolved reference 'PartnerTransport'` because
a new file was added while Gradle had already captured its sources; the subsequent
complete source snapshot builds passed. One new UnusedResources warning was fixed
by removing the obsolete active-status string in both languages.

Initial device run: 6/7 passed; Chrome timed out at 45 seconds. The small emulator
screen was 480x800 at 420 dpi. After changing only this dedicated test device to
160 dpi, the single Chrome test passed (`OK (1 test)`, 22.7 s) and all seven passed
(`OK (7 tests)`, 58.891 s). No production code change was needed for this retry. A later completely fresh
160-dpi image still timed out during its first Chrome run (7/8 passed), so density
was not established as the sole cause. The harness now explicitly finishes Chrome
setup before submitting its VIEW intent, and uses a benign IANA example URL with
only a synthetic keyword fragment. The fragment never reaches the server. The final full suite passed all eight
tests, and a separate Chrome-only run after clearing its test-emulator profile
passed on the first fresh launch (16.073 s).
A direct shell browser inspection was rejected by automatic approval review;
that navigation was not executed. No real adult-content page was requested.

Use direct ADB instrumentation on port 5038. Do not treat a Gradle connected-test
success with no executed tests as proof. Require `OK (N tests)` in runner output.

## Unresolved allowed-DNS evidence

`app/build/module5-allowed-dns-probe.txt`: actual VPN, local denial checks first,
then an allowed example.com A query through the published VPN. Result:

```
java.lang.AssertionError: Allowed DNS must resolve through authenticated TLS:
2131493047 expected:<0> but was:<2>
Tests run: 1, Failures: 1
```

Host probes with normal certificate verification also failed:
- 1.1.1.1:853 / cloudflare-dns.com: self-signed certificate in chain.
- 1.1.1.1:443 / cloudflare-dns.com: unable to get local issuer certificate.
- Official alternate SNI one.one.one.one, 1.1.1.1:853 and 1.0.0.1:853:
  self-signed certificate in chain (`module5-alternate-tls-probe.txt`).

These observations show the host trust/network environment is unsuitable for the
verified TLS path. They do not establish that the emulator failure has exactly the
same cause, nor exclude remaining resolver defects. No trust/hostname checks were
weakened and no plaintext fallback or alternate undocumented resolver was added.
P7 is not relabeled as an accepted limitation or as DONE.

Required next P7 evidence on a network/device with working authenticated upstream
access: successful allowed A/AAAA over the UDP/TCP VPN path, SafeSearch mappings,
large responses, offline/timeouts followed by recovery, and Wi-Fi/mobile transitions.
The stream fixtures cover bounded retry, stale sockets, response question/type validation and ID preservation,
large framed replies and synthetic TLS handshake failures, not all real network behavior.

## Manual acceptance steps

1. Install the debug APK and open Digital Wellbeing → Protection. Confirm VPN,
   browser, administrator, updates and partner controls show separate disclosures
   before any Android permission/consent request. Declining must leave that feature off.
2. Enable only VPN. On a network with authenticated Cloudflare DoT access, resolve
   example.com (A and AAAA) and verify normal use. For blocked-list verification use
   a DNS lookup only, not an adult page. Expect local NXDOMAIN and a count increase.
   Test UDP and TCP DNS paths independently, including after a network transition.
3. Turn connectivity off and back on. Local blocked DNS must still be denied.
   Allowed failures must show unavailable and must not count as verified healthy
   protection. A successful later query should restore the active state. This gate
   has NOT passed in the development environment.
4. With VPN off, enable browser Accessibility after its disclosure. Open the
   reserved synthetic URL https://example.com/#xxx in Chrome. Expect Home, the
   generic motivational cooldown and a BROWSER count; no adult content is needed.
   Repeat with each listed browser/version, private mode and browser-owned Custom
   Tabs. Treat inaccessible toolbars and arbitrary app WebViews as documented limits.
5. While an address is focused, type a matching keyword and then replace it with
   example.com before committing. The stale page title must not interrupt typing.
   Commit a synthetic matching address to verify normal checks resume.
6. Reopen the app and confirm blocked counts persist. Clear protection history and
   verify counts/derived saved reports clear. Inspect the blocks table: only day,
   reason and count; no URL, title or screenshot columns.
7. Configure a PIN. Request stop; check the 60-second in-app delay, wrong PIN,
   five-guess lockout and correct PIN. Enable/deactivate Device Admin twice and
   confirm each enabled session can produce a fresh generic disable alert. Android
   Settings/uninstall controls must remain available.
8. For partner testing use only an HTTPS endpoint you and the intended recipient
   control, after consent. Setup sends nothing. A disable should send exactly
   {"event":"protection_disabled"}; no custom identity/idempotency header. Test
   2xx, 302 (must not follow), 401, 429, 503 and network failure. Retries can repeat
   the event. Remove/replace endpoint while work is queued: old work must not be
   delivered to the new endpoint. A send already started cannot be recalled.
   Existing installations must reconfigure the endpoint to grant revised consent.
9. Opt into list updates; verify a valid list replaces atomically and failed,
   malformed, oversized or opted-out updates preserve the old list. Confirm weekly
   unique WorkManager scheduling. The public download itself was not exercised in
   this checkpoint; validators/cache byte bounds are covered by JVM tests.
10. With VPN enabled, kill only the app process (not force-stop) and observe Android
    restart behavior and saved intent. Separately revoke access/force-stop/reboot:
    reopen and reconnect explicitly. Repeat on target Xiaomi/Vivo/Oppo devices.
11. Check Protection in English/Hindi and light/dark themes. Review the revised
    event-only disclosure and upstream-unverified/unavailable status. This checkpoint
    does not certify full-app Hindi/theme coverage; Module 6 remains later work.

## Source files changed

Generated APKs, Gradle outputs, test fixture files and logs are excluded.

- `app/src/test/java/com/premraj/notiflow/wellbeing/ProtectionProtocolTest.kt`
- `app/src/test/java/com/premraj/notiflow/wellbeing/ProtectionRecoveryTest.kt`
- `app/src/main/res/values/wellbeing_strings.xml`
- `app/src/main/res/values-hi/wellbeing_strings.xml`
- `app/src/main/java/com/premraj/notiflow/ui/PrivacyScreen.kt`
- `app/src/main/java/com/premraj/notiflow/wellbeing/protection/BrowserProfiles.kt`
- `app/src/main/java/com/premraj/notiflow/wellbeing/protection/BrowserProtectionService.kt`
- `app/src/main/java/com/premraj/notiflow/wellbeing/protection/DnsProtocol.kt`
- `app/src/main/java/com/premraj/notiflow/wellbeing/protection/DomainLists.kt`
- `app/src/main/java/com/premraj/notiflow/wellbeing/protection/DomainPolicy.kt`
- `app/src/main/java/com/premraj/notiflow/wellbeing/protection/LocalDnsVpnService.kt`
- `app/src/main/java/com/premraj/notiflow/wellbeing/protection/PartnerTransport.kt`
- `app/src/main/java/com/premraj/notiflow/wellbeing/protection/ProtectionSettings.kt`
- `app/src/main/java/com/premraj/notiflow/wellbeing/protection/ProtectionWork.kt`
- `app/src/main/java/com/premraj/notiflow/wellbeing/protection/TlsDnsResolver.kt`
- `app/src/androidTest/java/com/premraj/notiflow/wellbeing/ProtectionInstrumentedTest.kt`
- `docs/PLAY_DATA_SAFETY_NOTES.md`
- `docs/privacy-policy.html`
- `docs/PRIVACY_POLICY_DRAFT.md`
- `docs/PROTECTION_MODULE.md`
- `docs/PROTECTION_VERIFICATION_2026_10_26.md`
- `docs/privacy-policy/index.html`


VERDICT: FAIL — Module 5 acceptance remains incomplete because P7 allowed DNS fails;
build, lint, JVM regression and the reported local device checks pass. P9 installed-version
coverage and service recovery/network-transition checks remain manual validation gates.
