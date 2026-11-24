# Diagnostics implementation record

Approved design and plan: `docs/superpowers/{specs,plans}/2026-11-23-bridgeline-debug-diagnostics*.md`.
Base: `e6af3c1d6214a00c3565e68278fe9dd09fd6d926`.
Worktree: `C:/source/bridgeline-diagnostics`; branch: `feature/issue-11-debug-diagnostics`.
The original checkout is preserved. No merge, push, publication or device installation was performed.

## Implementation and review

Tasks 1–6 implement the separate diagnostics build, bounded process-local capture, filter/admission,
DNS/binding/dial and tunnel tracing, opt-in destination details, and private-file export.
Each task used failing regression tests before implementation; the initial core/app baseline was 217/249 tests.

A fresh, read-only whole-branch review covered base through `10a87a8`.
No critical findings were identified. Both Important findings were accepted and fixed in one pass:

- Startup cleanup: the diagnostics-only Application initializes cleanup even when opening Home only.
  The manifest/startup contract test first failed; a separate JVM test verifies previous-process sensitive
  files are deleted with the new capture disabled. These checks do not execute Android lifecycle callbacks on a device.
- Export publication: final consent validation and synchronous intent publication share the capture
  monitor with expiry/stop/clear/opt-out. URI preparation happens before entering that monitor.
  Tests cover expiry after preflight and revocation concurrent with publication; missing API was RED,
  then both tests passed. The test suite covers the policy operation; Android share-target behavior remains a device check.

No second review was commissioned. The three Minor findings remain deferred below.

## Rulings made, in order

1. Use native PowerShell around the skill's Bash brief/workspace tools on Windows, retaining ledger and
   RED/GREEN evidence. This avoids shell quoting across interpreters; cost: custom ledger orchestration.
2. Preserve SessionServerFactory arity and inject a diagnostics-aware factory in the service.
   Existing test seams stay compatible; cost: future transports need explicit listener identity rather
   than the current loopback/USB versus Wi-Fi classification.
3. Run final verification serially, with a 768 MiB Gradle heap, 256 MiB test heaps, one test fork and
   two advertised processors, after the default parallel build exhausted native JVM memory.
   No repository build defaults changed; cost: slower verification, concurrency stress still relies on explicit tests.
4. Leave side-by-side installation/data preservation, launcher rendering, share-target behavior and
   physical cellular/Wi-Fi checks outstanding because no Android device was connected.
   Automated metadata/manifest/unit checks establish packaging only; cost: device-specific issues may remain.
5. Treat actual TradingView/IBKR connectivity and root cause as the next investigation phase.
   This build collects evidence and introduces no networking-policy fix; cost: application failures may persist.
6. Independently run the full suites/build/lint rather than treating the read-only review as test execution.
   Cost: JVM/loopback verification cannot establish real-device network behavior.

## Deferred minors

- Redacted dial attempts lack a per-attempt address-family field; aggregate DNS family counts remain available.
- SOURCE_REVISION currently requires Git; source archives without Git lack the original build's graceful fallback.
- Concurrent DNS regression completes synchronously with identical answers; strengthen it with distinct,
  reversed asynchronous completions and retained-identity assertions.

## Verification results

The full seven-task verification command completed successfully in 6m 9s:
`:proxy-core:test :app:testDiagnosticsUnitTest :app:testDebugUnitTest :app:assembleDiagnostics :app:lintDiagnostics :app:assembleDebug :app:lintDebug`.
Results: 231 core tests, 268 diagnostics-app tests and 268 ordinary-debug-app tests; zero failures/errors.
Both lint reports match the original baseline's 10 warnings and 1 hint; there are no new Kotlin compiler warnings.
APK metadata confirms the diagnostics-only Application and private FileProvider; ordinary debug excludes both.
The diagnostics APK signature verifies using APK Signature Scheme v2.
Final delivery rebuilds after committing so the embedded SOURCE_REVISION identifies committed source.

## Integration and evidence

Keep this branch/worktree as-is for the separately installable APK, consistent with the authorized scope.
Delivery verification and APK checksum are recorded alongside the handoff artifact.
The final JVM suites, both APK variants and both lint variants passed before delivery.
Existing lint findings are compared by identifier, severity, location and message with the original checkout's report.
