# Bridgeline Debug: Advanced Network Diagnostics

Date: 2026-11-23
Status: Approved by the user after review
Related issue: https://github.com/Mahtab-Labs-AI/bridgeline/issues/11
Source baseline: `e6af3c1d6214a00c3565e68278fe9dd09fd6d926` (`develop`)

## Intent and decisions

Build a separate troubleshooting APK to explain why TradingView and IBKR cannot connect through Bridgeline. The user chose a separate debugging package and asked that the original remain untouched. Advanced logging is the first milestone; protocol changes and application fixes follow evidence from real-device reproduction.

The proposed implementation uses an isolated checkout, a dedicated diagnostics build variant, application ID `com.wifiproxy.app.diagnostics`, and app label **Bridgeline Debug**. These are implementation proposals, not additional user requirements. Keep the Kotlin namespace unchanged to avoid renaming source packages. Add a visible Debug badge to the existing launcher icon using Android resources.

The isolated checkout is a `git worktree add` from the existing `bridgeline` checkout, not a second `git clone`: it gives a fully separate working tree (satisfying "original source and installation remain untouched") while sharing the `.git` object store. Like any fresh checkout, it needs its own untracked `local.properties` (SDK path) before it can build.

This draft lives in the handoff workspace so writing it does not modify the source checkout. After design approval, copy it into the isolated checkout's `docs/superpowers/specs/` and commit it there. Do not merge or publish diagnostic changes to the original release line as part of this task.

## Approaches considered

1. **Advanced mode in the ordinary APK:** reusable, but changes the installed product; not selected because the user requested a separate debugging package.
2. **Separate troubleshooting APK:** selected by the user. Derive it from the same source in an isolated checkout, preserving the original installation and source working tree.

A second Android application module would duplicate app wiring without improving this investigation. A diagnostics variant in the isolated checkout is the proposed build mechanism.

## Scope and isolation

- Deliver an installable, debug-signed APK and its version, source revision, package ID, checksum, and build/test results.
- Installing the diagnostics APK must not replace, uninstall, migrate, or modify the original app or its data. Permissions, preferences, slot records, and Keystore access belong to the distinct app UID.
- Do not read the original app's private data. Configure Wi-Fi credentials and grant permissions in the debugging app separately.
- Stop sharing in the original before starting the debugging app. Wi-Fi Direct groups and fixed listener ports are system resources; separate package IDs do not allow two simultaneous sharing sessions.
- Keep proxy routing, DNS answers, destination filtering, admission, timeout values, and tunnel failure policy unchanged. Do not intercept TLS or inspect payloads.
- Do not prepare the laptop kit during this investigation. Its existing shared Downloads destination is outside the app-private isolation boundary.
- The APK is for manual troubleshooting; no Play Store deployment or production release is included.

## First capture and diagnostic questions

Reproduce one application at a time on the Samsung tablet, recording exact host/client models, OS/app versions, transport, proxy endpoint, error, and test start time. Compare native TradingView, TradingView in Chrome, IBKR, and an ordinary browser request; use ordinary Wi-Fi as a working baseline where available.

For each connection that reaches the proxy, answer:

1. Was it accepted and admitted, and was it CONNECT or HTTP forwarding?
2. Was the destination a numeric literal, a DNS cache hit, or a cellular DNS query?
3. Which address families were returned, how many addresses were allowed/blocked, and why?
4. Did cellular socket binding and each upstream connection attempt succeed?
5. Did the tunnel establish, transfer data, time out, get cancelled, or fail a specific read/write?

The host cannot reliably identify the originating application from a client's IP. Absence of events is not proof of proxy bypass, especially when capture is disabled or events are suppressed. No UDP diagnosis is inferred without evidence.

## Capture controls and lifetime

The dedicated APK has an **Advanced logging** control in Settings and a capture-status banner in Diagnostics. Capture is off initially and starts only on an explicit user action. It takes effect during an active sharing session and automatically stops after 30 minutes. Starting a new capture clears the previous advanced capture and creates a new capture generation.

Capture deadlines, rate-limit windows, and durations use a monotonic Android clock that includes sleep. Human-readable timestamps use wall time. Advanced capture does not resume automatically after process death or an app update. This timing behavior belongs to the diagnostic path; do not change the existing Verbose feature's timing in this task.

Exact destination hostnames and resolved IPs require a separate **Include destination details** opt-in. It is off initially and resets for each capture. Turning it off, stopping capture, or reaching expiry removes previously captured destination identities from in-app storage. Preserve redacted lifecycle metadata for export until a new capture, Clear, or process exit. Explain that saved/shared exports cannot be recalled.

No capture data is uploaded automatically. Never capture request paths, query strings, authentication/proxy headers, tokens, Wi-Fi credentials, request/response bodies, exception messages, or stack traces containing destinations.

## Structured event pipeline

Introduce a dedicated advanced diagnostic event path; keep ordinary `ProxyEvent`, standard/verbose logs, and their privacy expectations intact.

- Each capture generation and received connection has an opaque ID. Qualify IDs by server run/listener so Wi-Fi and USB events cannot collide. Happy-eyeballs attempts have child attempt IDs.
- Assign correlation before admission; include refusal paths, malformed requests, and head timeouts. Off-link peers remain anonymized. For pre-admission cap drops, record rate-limited aggregates rather than promising one retained line per dropped socket.
- Pass trace context explicitly through resolution, binding, dialing, and tunnel operations. Never use a global current-connection variable or thread-local context; coroutines and concurrent DNS requests make them incorrect.
- Events contain typed fields: phase, elapsed time, address family/counts, cache status, decision category, response status, operation, side, exception class, and counters. Context can be passed using optional diagnostic seams; existing Egress implementations must retain their behavior.
- Use a separate guarded store for optional hostname/IP details. General event formatting and `toString()` must never reveal these values. Disabling details invalidates the detail generation before clearing the store, so late DNS completions cannot reinsert identities.
- Listener/connection tracing also records an unconditional connection-finished event when capture permits it, including failures before tunnel establishment. Tunnel-open and tunnel-close are distinct phases.
- Preserve the existing first-failure/response-completeness semantics in `Tunnel`; enrich diagnostic metadata with read/write operation, client/upstream side, exception class, and last-activity duration. Cancellation is distinct from a peer I/O failure.
- Diagnostic failures must be caught and cannot influence admission, socket ownership, cancellation, or network results. No disk I/O or heavy formatting on the selector thread.

## Destination decisions

Expose a structured filter decision, preserving exactly the current allow/block result, including IPv4-mapped IPv6 normalization. Categories distinguish reserved, private, CGNAT, loopback, link-local, multicast, group subnet, and host-owned addresses.

Record the matching static rule and applicable category. Host-owned and dynamic group rules use category labels in redacted logs, because an exact /32 or /128 would itself expose an address. Mixed DNS results retain the existing behavior: try allowed addresses, refuse only if none remain. Do not add an application/domain allowlist or relax any blocked range.

## Storage, rate limiting, and export

Advanced capture uses bounded in-memory storage, not an unbounded file. Proposed defaults: at most 5,000 events, 4 MiB of accounted retained data including optional destination details, 100 events/second globally, and 20 per client/event-kind/second. Cap field lengths and diagnostic detail cardinality; record truncation and suppression counts. These are retention limits, not an exact total heap guarantee.

An export snapshot contains capture metadata, source/app version, transport/listener, connection IDs, phases, filter categories, timing, outcomes, and explicit loss/suppression counts. Export defaults to redacted data. Including destination details requires a fresh explicit export choice while those details are still available. Ordinary Export remains redacted.

For larger captures use an app-private temporary text file shared through a package-specific FileProvider with a temporary read grant; avoid Binder-size truncation from `EXTRA_TEXT`. Redacted files are also app-private. Sensitive export requires destination-capture opt-in, is never created implicitly, and app-owned temporary export files are deleted on capture expiry/disable or the next startup. Revoking capture cannot erase copies already saved by a recipient. Verify sharing with at least one normal Android share target.

Source documentation and in-app copy must identify the diagnostic package's explicit exception to the ordinary app's no-destination-logging promise. Do not alter documentation in the untouched original checkout.

## Verification and delivery

- Prove application ID, launcher label, FileProvider authority, and output APK filename identify the debugging package; inspect the built merged manifest and APK metadata.
- Tests cover capture enable/disable/expiry, process-start defaults, destination opt-in and clearing under concurrent callbacks, redacted/default exports, exception-message exclusion, and storage/rate limits.
- Filter regression tests cover public/private/CGNAT/host/group addresses, mapped IPv6, blocked literals, and mixed DNS answers with unchanged allow/block decisions.
- Trace tests cover simultaneous connections, happy-eyeballs attempts, DNS cache hits/misses, literal destinations, admission refusals, connection/tunnel failures, cancellation, and event correlation across listeners/restarts.
- Run core tests, diagnostics-variant JVM tests, assemble, and lint with zero new Kotlin warnings. Keep existing tests passing; do not claim a real-device reproduction from loopback tests.
- Confirm source checkout status is unchanged from the baseline. If a host device is available, verify both packages remain installed and the original's data is preserved, then reproduce applications with the original session stopped. Otherwise report the hardware checks as outstanding.
- The next phase is a reviewed implementation plan, followed by building the APK. Capturing real-device evidence and deciding networking fixes remain separate from claiming the diagnostics implementation is complete.

## Builder decisions

The implementer may choose class names, optional diagnostic interface shapes, safe field-size caps, and small Settings/Diagnostics UI arrangements consistent with existing Compose components. Capture policy, package isolation, export defaults, filter invariance, and the separation of identities from ordinary log text are requirements of this proposed design.
