# Module 5 — on-device content protection

Policy: planning=deep; context_depth=dependency; verification_depth=impact;
delegation=none. Existing notification/Wellbeing changes preserved. No publishing.
This is consumer self-management, not device-owner or enterprise enrollment.

```mermaid
flowchart LR
  Consent[Separate VPN / browser / update / partner disclosures] --> Prefs[DataStore options + salted PIN hash]
  DNS[Virtual DNS IP: UDP and TCP] --> VPN[Local VpnService]
  VPN --> Match[Compact local domain index]
  Match --> Deny[NXDOMAIN]
  VPN --> Safe[Optional Google/Bing SafeSearch mapping]
  Safe --> TLS[Authenticated upstream DNS TLS]
  Browser[Browser address / title / exposed headings] --> Match
  Browser --> Keywords[Local keyword check]
  Keywords --> Home[HOME + generic cooldown screen]
  Deny --> Count[Room blocks: day / reason / count only]
  Home --> Count
  Count --> Reports[Local reports]
  Health[Service callbacks + WorkManager health checks] --> Local[Local disable alert]
  Health --> Optional[Opt-in generic HTTPS partner webhook]
  Optional --> Vault[Endpoint encrypted with Android Keystore]
```

Packages: `wellbeing.protection` contains protocol parsers, bounded TCP DNS endpoint,
TLS resolver, compact domain list, two services, Room count repository, DataStore,
PIN/endpoint protection, WorkManager jobs, DeviceAdmin reminder and Material 3 UI.
Entry: Settings → Digital Wellbeing → Content protection.

## Permission and network behavior

VPN, browser Accessibility, list downloads, Device Admin and partner transmission
have separate in-app disclosures. Notification permission is optional. None is
enabled by install. The system VPN/Accessibility/admin approval remains visible.

The virtual IPv4 DNS address alone is routed into the TUN interface. UDP and TCP
DNS are handled locally; IPv6 DNS record answers are supported over that transport.
Other IPv4/IPv6 traffic keeps its existing route. The service protects its TLS
socket; there is no remote VPN gateway. Allowed queries go to Cloudflare DNS at
1.1.1.1:853 using TLS hostname verification. Resolver failures return SERVFAIL for
intercepted queries, without silently switching to unfiltered plaintext DNS.
UDP replies run with a bounded in-flight limit, independently of the TUN reader; a separate bounded TCP queue keeps slow upstream operations from stalling local UDP denials. Writes are serialized at packet boundaries. The upstream resolver necessarily receives allowed query domains and normal
connection metadata. Browser URLs/titles, usage history and block counts are not
sent to it. No analytics SDK or telemetry is introduced.

DNS-level enforcement applies to system-DNS users, including private browsing.
Application DoH/DoT, strict Android Private DNS, direct/cached IPs and existing
connections can bypass it. It occupies Android's single VPN slot. Local DNS names
may be unavailable because allowed queries use the configured public resolver.
Do not suggest Android's 'block connections without VPN' lockdown: this is a DNS
route, not a full traffic tunnel. Always-on auto-start is not declared supported.

SafeSearch maps explicit Google search hosts (common country domains) and Bing /
Edge Bing sidebar hosts to provider strict-resolution hosts. It leaves Google
accounts/docs/mail unaffected. This requests the providers' filtered results; it
is not a guarantee that all results are appropriate or an image classifier.

Browser profiles cover Chrome, Firefox, Brave, Edge, Samsung Internet, Opera and
DuckDuckGo plus selected variants. Only recognized address IDs, title IDs and
exposed WebView titles/headings are read. Passwords/editing address fields are
skipped. Supported Custom Tabs can work through their host browser. Arbitrary
in-app WebViews and hidden incognito fields may not expose an address. Candidate
resource IDs require calibration against actual browser versions and locales.
Keyword checking can cause false positives, so it is configurable. Matching returns
HOME and launches a generic 30-second cooldown; only an aggregate count is saved.

## Storage, updates and controls

Room v3→v4 adds `blocks(day TEXT, reason TEXT, count INTEGER, PRIMARY KEY(day,reason))`.
Reasons are DNS/BROWSER. No per-visit timestamps, domains, page titles, screenshots
or browsing packages are stored. Cross-layer repeat attempts are grouped by a
transient fingerprint for ten seconds. Counts estimate attempts, not unique visits.
Reports include only the summed count; deleting block counts also deletes reports
containing them, including cached export files. Clean time is observed runtime and resets on blocks/heartbeat gaps.

Bundled list: Block List Project, downloaded 24 October 2026 from the public
`main/alt-version/porn-nl.txt` URL. Original header retained; repository LICENSE
included at `assets/protection/BLOCKLIST_LICENSE.txt` (public-domain dedication).
Downloaded file: 953,393 input rows, SHA-256
`5e876678921406025032ac6fa9908cfce98216f6af0f7c0cd8e74a334b232dd4`.
Invalid non-domain rows are excluded; more than 1% invalid, unsorted/duplicate,
oversized or unexpectedly small updates are rejected. Index retains bytes + offsets,
not a million domain String objects. Opt-in weekly HTTPS updates are bounded to
32 MiB / 1.5 million entries, atomically replace the last good list, and send no
browsing history. The public host sees ordinary connection metadata.

PIN: 6–12 digits; random 32-byte salt, PBKDF2-HMAC-SHA256 / 210,000 iterations,
constant-time verification. Off flow waits 60 seconds; five failed guesses impose
a 30-second pause. No plaintext PIN is persisted. This cannot stop system revocation,
force-stop, clear data or uninstall. Optional legacy Device Admin requests no wipe,
lock or password policies: Android adds a deactivate step and displays a reminder.
It cannot enforce NotiFlow's PIN/delay in Android Settings. Normal uninstall is
available after system deactivation. No settings-blocking accessibility tricks.

The user explicitly selected automatic HTTPS partner webhooks as an exception to
local-only operation. It remains off until the end user supplies a trusted endpoint
and consents. Endpoint encrypted with an Android Keystore AES-GCM key; backup off.
Payload contains exactly `{"event":"protection_disabled"}`. No browsing,
usage, counts, device identity or contact book is included. WorkManager sends HTTPS
POST, does not follow redirects, retries transient failures up to five attempts /
24 hours. No event ID or idempotency header is sent; delivery can duplicate a generic event.
Removing or replacing consent invalidates queued work. An already-started request
cannot be recalled; removal/reconfiguration waits for that bounded request.
Existing installations must reconfigure the endpoint to grant the revised event-only consent.
Recipient infrastructure can see ordinary IP/TLS metadata. Force-stop/uninstall or
lost connectivity can prevent/delay delivery; the app cannot guarantee a notification
after it is no longer allowed to run. No real partner messages were sent in development.

## Play and battery acceptance

Google does not provide a universal exact disclosure sentence granting compliance.
Use accurate app-specific disclosures plus the Accessibility and VPN declarations,
listing description, review video and final Data Safety answers. These are release
gates, not proved by compilation. Source references checked 24 October 2026:
- [VPN setup and user controls](https://developer.android.com/develop/connectivity/vpn)
- [VPN policy](https://support.google.com/googleplay/android-developer/answer/12564964)
- [Foreground-service types](https://developer.android.com/develop/background-work/services/fgs/service-types)
- [Legacy administrator limits](https://developer.android.com/work/device-admin)
- [Google SafeSearch mapping](https://support.google.com/websearch/answer/186669)
- [Bing strict DNS mapping](https://support.microsoft.com/en-us/bing/blocking-explicit-content-with-safesearch)
- [Block List Project license](https://github.com/blocklistproject/Lists/blob/main/LICENSE)

No wake lock, no silent battery-exemption request. The DNS loop polls with a bounded
wait; browser checks pause when locked/screen-off. Explain App info → Battery →
Unrestricted / Allow background activity and vendor autostart options if Xiaomi,
Vivo or Oppo stops observation. Ask the device owner to choose these settings.

Device checklist (not all verified):
- [ ] Stock Android 26/33/34/latest: VPN grant, revoke, stop, service death, force-stop.
- [ ] Blocked DNS UDP + TCP; split TCP frames, retransmissions, window flow control.
- [ ] Allowed resolution, authenticated TLS failure, offline mode and network changes.
- [ ] A/AAAA/HTTPS record types, SafeSearch Google/Bing and unrelated host integrity.
- [ ] IPv6 web traffic, strict Private DNS, app DoH, cached/direct IP bypass indicators.
- [ ] Each supported browser: normal/private, URL editing, redirects, titles, search headings.
- [ ] PIN wait + lockout + process death; Android admin deactivate/uninstall stays available.
- [ ] Count-only persistence/deletion, no URL/text in crash/debug/log/report paths.
- [ ] Generic webhook body, TLS validation, redirects rejected, retries, opt-out cancellation.
- [ ] Physical battery/OEM survival and incoming calls/lock-screen behavior.

Phase 2 TFLite image classification is optional and not shipped in this phase.
It requires a separately evaluated licensed model, explicit screen-capture disclosure,
false-positive testing and a capture design. No model or fake classification result
is packaged. Module 6 remains in the active goal after Module 5 acceptance work.

## Automated acceptance progress

Protection-only Android 14 emulator run passed all four tests (BUILD SUCCESSFUL
in 1m 7s): actual blocked UDP and TCP DNS, shutdown release, Chrome keyword on a
reserved example.com host followed by HOME and the visible cooldown, aggregate-only
Room persistence/deduplication/deletion, PIN delay/lockout and encrypted endpoint.
No adult content was opened and no partner endpoint was contacted. The test uses
explicit emulator permission setup; it does not substitute for manual consent UX.

Failures before this pass exposed lifecycle shutdown, asynchronous HOME ordering,
and upstream DNS blocking the reader; these were fixed rather than hiding tests.
Compose accessibility assertions traverse virtual nodes instead of relying on the
platform text-search shortcut. Final regression/network results are recorded below.

Allowed-domain network probe: the opt-in instrumentation argument
`protectionNetworkProbe=true` requires example.com to resolve through authenticated
upstream DNS. It failed with SERVFAIL on this development network (expected RCODE 0,
received 2). The failure is retained at app/build/verification/protection-upstream-probe.xml.
This verifies the observed fail-closed result, not successful allowed browsing.
Do not disable certificate/hostname validation to make the test green. Repeat on
an unrestricted physical network; allowed DNS, IPv6, SafeSearch provider responses
and network transitions remain release gates. Wire test sockets bind to the published
VPN to avoid stale raw-socket default-network routing during establishment; the
normal system-resolver path is asserted separately.

Lint eligibility note: the SDK's ForegroundServicePermission check required an
exact-alarm permission for systemExempted even though Android's official service-type
documentation separately permits configured VPNs. The manifest suppresses only that
one service's finding, links the platform rule, and declares the actual VPN FGS
permission. No unrelated exact-alarm permission was added. The service checks
VpnService.prepare before startForeground, then rechecks before establishing the
tunnel. The previous full device run passed 25/25 tests before this final guard and
scroll-layout adjustment; final results follow. Disclosure bodies and the cooldown
now scroll so large font sizes can keep actions reachable.

Final regression command (after the VPN FGS guard and scroll fixes):
`./gradlew.bat :app:assembleDebug :app:testDebugUnitTest :app:lintDebug :app:connectedDebugAndroidTest --console=plain --max-workers=2`
passed in 2m 14s: 139 JVM tests / 25 Android tests, zero failures. Lint zero errors
and 90 warnings. git diff --check passed. Ordinary system DNS filtering, explicit
UDP/TCP denials, Chrome cooldown, aggregate persistence and report period filtering
are covered. The separate allowed-DNS probe above remains a failed network acceptance
gate; physical/OEM, other browsers/private modes, large DNS answer fallback and
real partner delivery have not been proved.

25 October resumed verification: the default complete Android 14 suite passed
31 tests, including blocked UDP/TCP DNS, system-resolver denial and Chrome cooldown.
The separate opt-in allowed-domain probe still failed (RCODE 2 / SERVFAIL instead
of 0). Host-side TLS checks to the configured upstream independently failed
certificate validation: self-signed certificate in chain on 853; missing local
issuer on 443. This supports inspecting the network trust path; it does not rule
out resolver defects. No TLS/hostname check was weakened and no plaintext fallback
was added. See [the verification record](VERIFICATION_2026_10_25.md) for commands,
failure evidence and the next acceptance gates. Module 6 automated and rendered
checks have now passed; its physical acceptance remains separate.


## Approved Module 5 checkpoint — 26 October 2026

Current network policy is the amended root specification: Cloudflare DNS forwarding,
optional GitHub list downloads, and explicitly consented event-only partner alerts.
No browsing/usage records or counters are sent. Blocked DNS is answered locally
before the resolver is called. Both public HTML policies, the Markdown policy,
in-app policy and English/Hindi partner disclosures describe this policy.

The DNS service requests sticky recovery only after system permission validation;
its coroutine rechecks persisted opt-in before establishing a route. A routine
process kill may be recovered by Android. Force-stop, revocation, competing VPNs,
OEM restrictions and reboot are not promises of recovery. Always-on remains
unsupported. Reopen Protection and explicitly reconnect after these cases.
A local route starts as upstream-unverified. A valid successful upstream response
changes it to active; failures show unavailable and do not advance a clean streak.
VPN/browser activation and the Device Admin enable callback re-arm disable alerts
for the next enabled session, independently of the periodic heartbeat.
A stale TCP/TLS connection reconnects once. TLS trust/hostname failures never
fall back or disable validation. Responses must match ID, question, type and class. UDP replies honor classic
512-byte or recognized EDNS limits (capped at 1232); larger replies return TC
with the original question so clients can retry through the full TCP bridge.
A 65535-byte upstream DNS answer no longer throws in the UDP packet builder.
Lists are size-bounded on cache reads as well as downloads; updates recheck consent
before starting and before replacing the last good list. A download already begun
can finish transferring after opt-out, but its result will be discarded.

### P8 — accepted limitation / browser matrix

| Configuration | Implemented coverage | Evidence / limit |
|---|---|---|
| Chrome | URL/title profile; Chrome-owned Custom Tabs | Profile fixtures; device probe recorded separately below |
| Firefox | Mozilla URL/edit toolbar profiles | Fixture only; installed-version device acceptance remains |
| Brave | URL toolbar profile | Fixture only; installed-version device acceptance remains |
| Edge | URL toolbar profile | Fixture only; installed-version device acceptance remains |
| Samsung Internet | Location/URL toolbar profile | Fixture only; installed-version device acceptance remains |
| Opera | URL/address field profiles | Fixture only; installed-version device acceptance remains |
| DuckDuckGo | Omnibar profiles | Fixture only; installed-version device acceptance remains |
| Browser-owned Custom Tabs | Same package and known visible toolbar IDs | No separate generic WebView claim |
| Arbitrary in-app WebViews | Outside accessibility package allowlist | DNS only when using intercepted DNS |
| Incognito/private | DNS independent of normal/private mode | Accessibility may conceal URL/title; no universal guarantee |
| Private DNS / browser DoH / cached IP / IP literals | Can bypass DNS interception | Accessibility is best effort, not a replacement for network coverage |
| Another VPN / force-stop / revoked permission | Filtering can be absent | User controls take precedence; reconnect explicitly |

Focused editable address fields suppress the whole browser snapshot, including old
page titles. Foreign resource IDs cannot supply a URL. Empty duplicate toolbar nodes
do not erase the first visible address. Visible title/keyword matching remains a
heuristic and can produce false positives. No page image classifier is included.

### P10 — provider mapping references

Mappings remain limited to explicit Google search domains and Bing search hosts.
They do not redirect Google accounts, Gmail, Docs or unrelated services. Current
provider guidance checked 26 October 2026:
- [Cloudflare DNS over TLS](https://developers.cloudflare.com/1.1.1.1/encryption/dns-over-tls/)
- [Google SafeSearch network mapping](https://support.google.com/websearch/answer/510)
- [Bing strict SafeSearch and Edge sidebar mapping](https://support.microsoft.com/en-us/bing/blocking-explicit-content-with-safesearch)

Mapping/configuration tests cannot prove every result is appropriate. Encrypted DNS
bypass and provider filtering accuracy remain limits, as does live upstream access.

### P11 / P15 / classifier

P11 remains an accepted limitation: PIN, 60-second in-app delay, guess lockout and
Device Admin reminder do not control Android Settings, uninstall, safe mode,
force-stop, time changes or owner actions. No accessibility settings-blocking tricks.
P15 remains an external gate: actual Play Console declarations/submission/review
are required. Optional TFLite NSFW classification remains deferred by approval.

### Verification

See `docs/PROTECTION_VERIFICATION_2026_10_26.md` for this checkpoint's actual build,
lint, JVM and device results. Earlier dated evidence above is historical, including
the unsuccessful allowed-DNS probe, and is not superseded without a passing probe.
