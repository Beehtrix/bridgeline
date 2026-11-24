# Bridgeline Debug Diagnostics Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Deliver a separately installable Bridgeline Debug APK with advanced connection diagnostics for issue #11, preserving the original source working tree and installed app.

**Architecture:** Build a dedicated diagnostics variant in an isolated Git worktree. A separate typed core tracing interface feeds a bounded, process-local Android capture store; sensitive destination identities are retained separately and require explicit capture/export choices. Thread per-connection context through DNS, cellular binding, dialing, and tunnels without changing networking decisions.

**Tech Stack:** Existing Kotlin 2.2.20, coroutines 1.10.2, Compose BOM 2026.06.01, AGP 8.13.2, Gradle 8.14.3, JDK 21, JUnit 5, kotlin.test; AndroidX FileProvider from the existing core dependency. No new runtime dependency.

**Spec:** `docs/superpowers/specs/2026-11-23-bridgeline-debug-diagnostics-design.md` (approved; initially stored in the handoff workspace).

## Global Constraints

- Baseline `e6af3c1d6214a00c3565e68278fe9dd09fd6d926`; create branch `feature/issue-11-debug-diagnostics` with `git worktree add` at `C:/source/bridgeline-diagnostics` (a sibling of `C:/source/bridgeline`, not nested inside the markdown-only handoff archive) using the using-git-worktrees skill at execution time.
- Preserve `C:/source/bridgeline` HEAD, branch, tracked/untracked files, and original app installation. Shared Git worktree metadata is expected and allowed by the approved design. Never install, uninstall, stop, or change an existing app without the user's operational direction.
- Debug application ID `com.wifiproxy.app.diagnostics`, label `Bridgeline Debug`, unchanged Kotlin namespace `com.wifiproxy.app`. No merge, push, issue comment, or production release in this task.
- `minSdk 29`, target/compile SDK 36. Copy only the SDK path into the new untracked `local.properties`; do not copy credentials or signing keys from another app.
- Keep public APIs, cellular bound-or-refuse, DNS answers, filter/admission/timeout/tunnel policy, ordinary `ProxyEvent`, and normal/Verbose privacy behavior unchanged.
- Capture: 30 minutes; in-memory only; initially off; no automatic resume after process death/update; monotonic Android elapsedRealtime for expiry and durations.
- Maximum 5,000 events, 4 MiB accounted retained event/detail data, 100 events/sec globally, 20 per client/event-kind/sec; report loss, suppression, and truncation.
- Never retain request paths, queries, tokens, passwords, payloads, exception messages, or destination-bearing stack traces. Optional hostname/IP details are separately consented, cleared on disable/expiry, and redacted on default export.
- Stop only the diagnostic sharing session when needed for its tests. Hardware Wi-Fi Direct and fixed ports prevent running both apps' sharing sessions together; communicate that before a device test.
- Every implementation task uses failing meaningful tests before implementation, focused passing tests afterward, and an explicit-path commit. Keep zero new compiler warnings and no new lint findings.

## Review Focus

1. A DNS completion or export finishing after capture/details disable must not resurrect destination identities (Tasks 2, 6).
2. Simultaneous USB/Wi-Fi connections and happy-eyeballs attempts must never mix identities or event IDs, including across listener restarts (Tasks 3, 4).
3. Floods must bound both metadata and sensitive retention and explicitly disclose missing lifecycle events (Tasks 2, 3).
4. Read/write failures and cancellation must preserve first-failure, response-completeness, FIN/RST, and cleanup semantics (Task 5).
5. A large shared export must avoid Binder limits and remain scoped to app-private paths with package-specific URI grants (Task 6).

## File Organization and Shared Interfaces

New core files under `proxy-core/src/main/kotlin/com/wifiproxy/core/diagnostics/`:

- `DiagnosticTrace.kt`: tracing interfaces, immutable event/field types, no-op and exception-isolating wrappers.
- `DiagnosticIds.kt`: listener/run/connection/attempt identity generation.

New app files under `app/src/main/kotlin/com/wifiproxy/app/diagnostics/`:

- `AdvancedCapture.kt`: pure state machine and bounded event/detail retention.
- `AdvancedDiagnostics.kt`: process singleton, Android monotonic clock, timer, and core sink wiring.
- `DiagnosticExport.kt`: pure snapshot formatting and Android private-file export/cleanup.
- `AdvancedLoggingControls.kt`: controls/banner using existing Compose components.

Core cross-task contracts:

- `enum class DiagnosticListener { WIFI, USB }`.
- `DiagnosticSink.begin(listener: DiagnosticListener, runId: Long, connectionId: Long, peer: InetAddress?): DiagnosticTrace`; disabled sink returns `DiagnosticTrace.NONE`.
- `DiagnosticTrace.event(phase: DiagnosticPhase, fields: DiagnosticFields = DiagnosticFields())`; `destination(host: String)` and `addresses(addresses: List<InetAddress>)` feed only guarded identity retention; `attempt(id: Int): DiagnosticTrace` creates a child context. All producer calls use exception-isolating wrappers.
- `DiagnosticPhase`: RECEIVED, REQUEST, ADMISSION, DNS_START, DNS_END, FILTER, SOCKET_BIND, CONNECT_START, CONNECT_END, TUNNEL_OPEN, TUNNEL_CLOSE, FINISHED, SUPPRESSED. `DiagnosticFields` holds typed enums, port/status/counts, monotonic duration, cache/literal/address-family flags, and validated exception class name; it has no general message/hostname/IP field.
- `FilterDecision(allowed: Boolean, category: FilterCategory?, rule: String?)`; dynamic host/group decisions never embed exact CIDR/address in `rule`.
- New `Egress.resolve(host: String, trace: DiagnosticTrace)` and `Egress.newChannel(trace: DiagnosticTrace)` suspend overloads default to the existing methods. `Dialer.forEgress(..., trace: DiagnosticTrace = DiagnosticTrace.NONE)` keeps existing call sites source-compatible.

App cross-task contracts:

- `AdvancedCapture.start()`, `stop()`, `clear()`, `setIncludeDestinations(enabled: Boolean)`, `isActive(): Boolean`, `snapshot(includeDestinations: Boolean = false): DiagnosticSnapshot`.
- `AdvancedCapture.state: StateFlow<AdvancedCaptureState>` includes active, includeDestinations, expiry elapsed time, event/drop/suppression/truncation counts. Inject wall/elapsed clocks; no Android dependency in the capture store.
- `AdvancedDiagnostics.get(context): AdvancedCapture` owns one capture per process and schedules expiry/temporary export cleanup. It provides `DiagnosticSink` to the service. A default no-op sink preserves tests and ordinary variants.
- `DiagnosticExport.render(snapshot: DiagnosticSnapshot, header: DiagnosticExportHeader): String` and `DiagnosticExport.share(context, includeDestinations: Boolean)` use an immutable generation-stamped snapshot and current capture policy.

The implementer may refine internal field enums/class boundaries, but must update this contract consistently before dependent tasks and preserve the approved behavior.

### Task 1: Isolated Worktree and Separately Installable Variant

**Files:** modify `app/build.gradle.kts`; create `app/src/diagnostics/res/values/strings.xml`, diagnostic launcher badge resources, and `app/src/diagnostics/AndroidManifest.xml` as needed. Copy approved spec and this plan into the new worktree.

**Produces:** build type `diagnostics`, `applicationIdSuffix = ".diagnostics"`, `versionNameSuffix = "-diagnostics"`, debug signing. No `matchingFallbacks`: `proxy-core` is a plain `kotlin-jvm` module with no build types to resolve against, so the setting would be a no-op. BuildConfig flag `ADVANCED_DIAGNOSTICS` is false for existing variants and true only here. Add Git revision and `diagnostics` variant markers to export metadata.

- [ ] Record original HEAD/status and worktree inventory; create the isolated worktree through the required skill, write its untracked SDK configuration, and commit the approved documents there. Use native existing isolation if already present.
- [ ] Add a verification script `scripts/verify-diagnostics-package.ps1` that fails when the diagnostics APK does not identify as `com.wifiproxy.app.diagnostics` with label `Bridgeline Debug`, and checks the original worktree remains at the recorded HEAD/status.
- [ ] Run the script against the absent diagnostic output; confirm the failure identifies the missing artifact.
- [ ] Add the diagnostics build type and label/icon overlay; leave normal applicationId/version properties and release workflow unchanged. Keep new provider declarations in the diagnostics manifest only.
- [ ] Run `. .\scripts\env.ps1` then `.\gradlew.bat :app:assembleDiagnostics`; inspect APK metadata using SDK `aapt` and run the verifier. Expected: separate package/label and original worktree invariant holds.
- [ ] Commit explicit task files: `build(app): add isolated diagnostics APK variant`.

### Task 2: Typed Trace Contract and Bounded Capture Store

**Files:** create the core diagnostics files and app capture/singleton files listed above. Tests: `proxy-core/src/test/kotlin/com/wifiproxy/core/diagnostics/DiagnosticTraceTest.kt`, `app/src/test/kotlin/com/wifiproxy/app/diagnostics/AdvancedCaptureTest.kt`.

**Consumes/produces:** implement the shared trace/capture contracts above; no source producer instrumentation yet. Store destination details separately, keyed by capture/detail generation and connection/attempt IDs. Limit retained host input to 253 characters, address identities to 64 per connection, class names to 128 characters; report all truncations.

- [ ] Write tests: `capture expires after 30 minutes including sleep`, `fresh process starts disabled`, `new capture clears prior data`, `late callback cannot restore cleared destinations`, `restarting capture rejects old traces`, and `default snapshots and toString never contain destination secrets`.
- [ ] Write bounds tests asserting `events <= 5000`, `accountedBytes <= 4 * 1024 * 1024`, limits of 100 global and 20 per peer/event-kind per second, capped detail cardinality, and visible loss counts even if a terminal event is suppressed.
- [ ] Run `.\gradlew.bat :proxy-core:test --tests "*DiagnosticTraceTest*" :app:testDiagnosticsUnitTest --tests "*AdvancedCaptureTest*"`; confirm missing-symbol failures.
- [ ] Implement contracts and pure capture state under a short lock; invalidate generations before clearing, sanitize/truncate inputs before retention, and retain no supplied exception message. Advance expiry on all ingress/snapshot reads as well as the Android timer. No observer may throw into the data path.
- [ ] Run the same focused tests; expected PASS and zero warnings. Commit `feat(diagnostics): add bounded capture and private destination storage`.

### Task 3: Admission, Request, and Destination-Filter Tracing

**Files:** modify `ProxyServer.kt`, `DestinationFilter.kt`, and app `SessionController.kt` server factory seam. Add tests in existing `ProxyServerTest.kt`, `DestinationFilterTest.kt`, and a new `DiagnosticProxyTest.kt`.

**Consumes:** DiagnosticSink/Trace from Task 2. **Produces:** `DestinationFilter.decide(address: InetAddress): FilterDecision`; `isAllowed` delegates to the decision. This means tagging each default-blocked range, the P2P-subnet range, and the dynamic host-address ranges with a `FilterCategory` each — restructuring the current flat `List<Cidr>`, not just adding a thin wrapper around `isAllowed`. `ProxyServer` accepts optional sink/listener arguments; its existing ordinary events remain unchanged. Thread one trace explicitly through handler/proxy/open and use an immutable run identifier plus an atomic connection sequence.

- [ ] Add failing tests for received/refused/finished correlation, malformed/local/head-timeout paths without path leakage, two listeners sharing a registry with distinct IDs, disabled/throwing diagnostic sinks preserving responses, and pre-admission flood aggregates.
- [ ] Add table-driven filter tests for public/private/CGNAT/loopback/link-local/multicast/host/group/mapped IPv6, and mixed DNS answers. Assert old allow/block results and no exact dynamic CIDR in redacted decisions.
- [ ] Run focused core tests and confirm missing contract failures.
- [ ] Instrument request kind/port only after parsing; never pass raw request heads or paths to tracing. Record admission and HTTP error statuses with guarded FINISHED cleanup. Use rate-limited aggregates for cap drops; preserve existing counters/channel cleanup. Emit per-address rule/category without retaining addresses unless opted in.
- [ ] Run focused tests, then `:proxy-core:test :app:testDiagnosticsUnitTest`. Commit `feat(diagnostics): trace proxy admission and filter decisions`.

### Task 4: Correlated Cellular DNS, Binding, and Dial Attempts

**Files:** modify core `egress/Egress.kt`, `egress/Dialer.kt`, `ProxyServer.kt`; app `egress/CellularEgress.kt`, `egress/DnsResolutionEngine.kt`; tests `DialerTest.kt`, `DnsResolutionEngineTest.kt`, `DiagnosticProxyTest.kt`.

**Consumes:** trace-aware Egress overloads and per-attempt child traces. **Produces:** per-connection literal/cache/miss and DNS duration/count/family events, binding outcome, attempt start/end/cancel and winning attempt identity. A per-connection dialer/context must replace use of a shared trace-bearing dialer; never store a mutable current trace on Egress or DNS engine.

- [ ] Write failing tests proving simultaneous different-host queries retain the correct IDs; cache-hit, literal, miss, timeout, DNS error, and mixed IPv4/IPv6 results are distinguishable; no message/hostname leaks into general events.
- [ ] Add happy-eyeballs tests with multiple attempts: unique child IDs, binding before connect, loser cancellation/close, winner preservation, and diagnostic callback failure not leaking channels.
- [ ] Run focused tests to confirm missing overload/trace behavior failures.
- [ ] Implement optional tracing through the engine and real Egress; do not add suspension points between channel allocation/binding and return/cleanup. Preserve cache answers/TTL, timeout mapping, address ordering/stagger, and socket ownership. Emit only exception class and typed outcome.
- [ ] Run focused tests plus both full JVM suites. Commit `feat(diagnostics): correlate DNS and cellular connection attempts`.

### Task 5: Detailed Tunnel Lifecycle Without Policy Changes

**Files:** modify `core/io/Tunnel.kt` and `ProxyServer.kt`; tests `TunnelTest.kt` and `DiagnosticProxyTest.kt`.

**Consumes:** per-connection trace. **Produces:** trace-only failure metadata with operation READ/WRITE, side CLIENT/UPSTREAM, exception class, idle duration, response completeness, byte counts, and monotonic tunnel duration. Ordinary `TunnelEnd`/`ProxyEvent` behavior remains intact.

- [ ] Add failing tests for client/upstream read/write failures, first-failure preservation, response completeness after a write failure, IDLE vs total lifetime, cancellation/stop/revoke, and paired tunnel-open/close IDs.
- [ ] Run focused tests and confirm missing detailed events.
- [ ] Extend tracing at existing pump result/finalization boundaries; preserve per-direction cancellation and draining, FIN/RST decisions, and no extra reads/writes. Catch tracing failures independently; always record connection finish when capture/rate limits permit.
- [ ] Run `:proxy-core:test`, including existing abort/truncation tests. Commit `feat(diagnostics): expose tunnel operation and failure details`.

### Task 6: Settings Controls and Safe File Export

**Files:** create `diagnostics/AdvancedLoggingControls.kt`, `DiagnosticExport.kt`, and diagnostics-only `res/xml/diagnostic_file_paths.xml`; modify Settings/Diagnostics screens, service/repository wiring, diagnostics manifest, and singleton from Task 2. Tests: `DiagnosticExportTest.kt`, `AdvancedCaptureTest.kt`; extend normal verbose privacy tests as necessary.

**Consumes:** capture state, snapshot, and BuildConfig flag. **Produces:** Settings start/stop plus separate destination opt-in; Diagnostics capture status, counts, clear, redacted export, and explicitly selected destination export. FileProvider authority `${applicationId}.diagnosticfiles` exposes only `cacheDir/diagnostics/exports/`.

- [ ] Write failing formatter/cleanup tests for redacted defaults, opt-in-only destination inclusion, illegal fields absent, >1 MiB exports not silently truncated, expired snapshots rejected, and export completing after disable deleted rather than published.
- [ ] Add capture generation-race tests covering details toggle, Clear/new capture, timer expiry, and pending sensitive export; old callbacks/files cannot resurrect identities.
- [ ] Run focused app tests and confirm missing symbols/behavior.
- [ ] Wire a default no-op sink through the existing service/controller factories; enable the process capture singleton only for diagnostics builds. Keep normal log/ordinary Export text and privacy intact. Implement controls using existing Compose styling and the approved design's exact policy.
- [ ] Write snapshots off Main to app-private temporary files; validate generation again before publication. Share using a content URI, temporary read grant, and ClipData; never a `file://` URI. Cleanup sensitive owned files on capture/details disable, expiry, and startup, tolerating already-open recipient copies. Namespace export filenames by capture generation, never destinations.
- [ ] Run app JVM suites and `:app:lintDiagnostics :app:assembleDiagnostics :app:assembleDebug`; inspect both manifests to confirm the normal variant has neither provider nor advanced UI. Commit `feat(app): add diagnostic capture controls and redacted file export`.

### Task 7: Whole-Change Review, Verification, and APK Delivery

**Files:** update isolated checkout README and spec notes for debug installation/use; add `docs/diagnostics/README.md`; create final APK/checksum artifacts in the handoff workspace only.

- [ ] Document original app remains installed, separate permissions/settings, one sharing session at a time, 30-minute capture, destination opt-in, export choices, and real-device reproduction matrix. Never imply missing events prove bypass or that tests reproduce actual IBKR/TradingView sessions.
- [ ] Run fresh `.\gradlew.bat :proxy-core:test :app:testDiagnosticsUnitTest :app:testDebugUnitTest :app:assembleDiagnostics :app:lintDiagnostics :app:assembleDebug :app:lintDebug`. Confirm exit code, test totals, and absence of new `w:` warnings/lint findings. Do not broaden testing once these pass unless review changes require it.
- [ ] Use the execution workflow's required independent whole-change reviewer to check spec compliance, isolation, races, privacy, backpressure, and preserved networking policies. Resolve material findings and rerun affected/full required checks.
- [ ] Inspect APK package, version, label, provider authority, and badge; run `scripts/verify-diagnostics-package.ps1`. Record original checkout status/HEAD again. Commit documentation by explicit paths.
- [ ] Copy the final artifact to `C:/source/android-wifi-proxy-handoff/artifacts/Bridgeline-Debug-<version>.apk` and record SHA-256, package/version, source revision, and validation results beside it. No original APK replacement.
- [ ] If an authorized test device is connected, verify side-by-side installation and a normal Android share target without modifying the original app's data. If hardware is unavailable or the original is sharing, report those checks as outstanding rather than claim completion of real-device diagnosis.
- [ ] Deliver the APK link, brief install/capture instructions, verified checks, and hardware limitations. Keep this as diagnostic tooling completion; app connectivity root causes still require capture evidence.
