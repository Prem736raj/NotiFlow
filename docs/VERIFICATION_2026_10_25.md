# Resumed verification - 25 October 2026

Scope: resume the interrupted lint/build/device verification, preserve existing
dirty work, close executable Module 6 acceptance gaps, and record unresolved gates.
This is a local development record, not release or physical-device acceptance.

Policy: planning=compact; context_depth=dependency; verification_depth=impact;
delegation=none. Writes: Wellbeing Android acceptance tests and these status docs.
The app's previous source fixes were already present. No new product feature,
commit, release signing, publishing or real partner transmission was performed.

## Results

| Check | Observed result |
|---|---|
| Debug APK + test APK assembly | BUILD SUCCESSFUL in 1m 24s (includes lint) |
| Fresh JVM execution | 148 tests in 21 suites; zero failures/errors/skips; 15s |
| Initial full Android 14 suite | 30 tests; zero failures/errors/skips; 1m 32s |
| Expanded full Android 14 suite + lint | 31 tests; zero failures/errors/skips; BUILD SUCCESSFUL in 1m 31s |
| Lint | 0 errors, 98 warnings; all 17 previously blocking errors resolved |
| English/Hindi resource audit | 399 translatable app strings, including 398 Wellbeing strings; parity/display literal checks passed |
| Visual export/habit inspection | Both languages' long PDF/PNG exports and Hindi dark breathing screen inspected |
| Final test-source compiler check | BUILD SUCCESSFUL in 18s after indentation cleanup |
| Emulator cold launch | MainActivity Status: ok; onboarding renders with visible setup action |
| Separate allowed-DNS test | FAIL: expected RCODE 0, received SERVFAIL / RCODE 2 |
| Host TLS diagnostic | Certificate validation failed on both configured-upstream ports tested |

The expanded Android run follows the semantic test edits; a subsequent report-test
edit changes indentation only. Product source remained unchanged throughout this resume.
Warnings remain in source/resources/dependency/style findings and are not suppressed.
The previous reported warning count was 95; the completed resumed lint reports 98.

## Reproduce locally

Run in PowerShell from `P:\Projects\NotiFlow\NotiFlow`. These command-line heap
overrides avoid the project's 4 GB default; they do not change `gradle.properties`.

```powershell
.\gradlew.bat :app:assembleDebug :app:lintDebug :app:assembleDebugAndroidTest --console=plain --no-daemon --max-workers=1 '-Dorg.gradle.jvmargs=-Xmx1536m -XX:MaxMetaspaceSize=512m -Dfile.encoding=UTF-8' '-Pkotlin.compiler.execution.strategy=in-process'
.\gradlew.bat :app:testDebugUnitTest --rerun --console=plain --no-daemon --max-workers=1 '-Dorg.gradle.jvmargs=-Xmx1024m -XX:MaxMetaspaceSize=512m -Dfile.encoding=UTF-8' '-Pkotlin.compiler.execution.strategy=in-process'
python -X utf8 scripts/check_wellbeing_locales.py
```

The existing `audit34` AVD was booted without wiping its data, with 1536 MB RAM,
two cores and SwiftShader, on serial `emulator-5554`. ADB server uses port 5038.

```powershell
$env:ANDROID_SERIAL='emulator-5554'
$env:ANDROID_ADB_SERVER_PORT='5038'
$env:ADB_SERVER_SOCKET='tcp:localhost:5038'
.\gradlew.bat :app:connectedDebugAndroidTest :app:lintDebug --console=plain --no-daemon --max-workers=1 '-Dorg.gradle.jvmargs=-Xmx1024m -XX:MaxMetaspaceSize=512m -Dfile.encoding=UTF-8' '-Pkotlin.compiler.execution.strategy=in-process' '-Pandroid.testInstrumentationRunnerArguments.reportPreview=true' '-Pandroid.testInstrumentationRunnerArguments.extrasPreview=true' '-Pandroid.injected.androidTest.leaveApksInstalledAfterRun=true'
```

The runner kept the installed app/test APKs and generated optional synthetic
previews in app-private files. No physical Android device was connected.

## Evidence files (local build outputs, not tracked)

- `app/build/test-results/testDebugUnitTest/TEST-*.xml`: JVM totals.
- `app/build/outputs/androidTest-results/connected/debug/TEST-audit34(AVD) - 14.xml`:
  complete 31-test result, with per-test logcat alongside it.
- `app/build/reports/lint-results-debug.html` and `.xml`: 0 errors / 98 warnings.
- `app/build/verification/synthetic-{english,hindi}-report.{pdf,png}`: long-label,
  unavailable-comparison, three-counter fixtures; each PDF has two pages.
- `app/build/verification/synthetic-{english,hindi}-report-page-{1,2}.png`:
  Poppler renders inspected on both pages, including final suggestions/footer.
- `app/build/verification/synthetic-report-preview.png`: standard English layout.
- `app/build/verification/synthetic-hindi-habit.png`: dark breathing timer UI.
- `app/build/verification/resumed-launch.png`: inspected welcome screen after cold launch.
- `app/build/verification/protection-upstream-resume-probe.txt`: separate failed
  allowed-domain test, preserved independently of the passing default regression.
- `app/build/verification/upstream-host-tls-resume.txt`: host certificate failures.

Report fixtures are synthetic layout stress data, not measurements of user activity.
Their copied aggregate values are not an accuracy reference for their artificial
long-label app lists. No real message text, browsing history or partner endpoint
is included in these previews.

## Exact next step and remaining acceptance

First retry the allowed-domain probe on a network/device with a valid authenticated
upstream trust path. Do not bypass TLS/hostname checks or silently use plaintext DNS.

```powershell
& "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe" -P 5038 -s emulator-5554 shell am instrument -w -r -e class 'com.premraj.notiflow.wellbeing.ProtectionInstrumentedTest#actualVpnReturnsBlockedDnsForUdpAndTcpWithoutOpeningAdultContent' -e protectionNetworkProbe true com.premraj.notiflow.test/androidx.test.runner.AndroidJUnitRunner
```

Require the instrumentation output itself to report `OK (1 test)`; adb can exit 0
even when a JUnit assertion fails. Preserve failures. A passing probe still requires
allowed browsing, live SafeSearch, large answers/TCP, IPv6 and network-transition
acceptance. Then follow `DEVICE_BETA_TEST_MATRIX.md` and module checklists for
real-app video accuracy, scheduled reports/reminders, permission/rebind recovery,
TalkBack/large fonts, other habits, launcher widget sizing and OEM endurance.
Production signing, Play Console and beta gates remain open.

User preference for future continuation: pause at 93% used (7% remaining) in the
five-hour usage window, finish or revert the active edit, leave an exact handoff,
and wait for explicit confirmation after reset.

VERDICT: FAIL -- complete product acceptance is not achieved: allowed DNS returned
`expected:<0> but was:<2>` and physical/network/release gates remain open.
