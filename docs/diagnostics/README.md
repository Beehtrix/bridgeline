# Bridgeline Debug

This troubleshooting branch builds a separate APK for [issue #11](https://github.com/Mahtab-Labs-AI/bridgeline/issues/11).
It does not replace the original Bridgeline app.

## Build and installation

```powershell
. ./scripts/env.ps1
./gradlew.bat :proxy-core:test :app:testDiagnosticsUnitTest :app:testDebugUnitTest :app:assembleDiagnostics :app:lintDiagnostics :app:assembleDebug :app:lintDebug
./scripts/verify-diagnostics-package.ps1
```

Output: `app/build/outputs/apk/diagnostics/app-diagnostics.apk`.
Package: `com.wifiproxy.app.diagnostics`. Launcher label: **Bridgeline Debug**, with a yellow D badge.
Install the diagnostics APK on the Android host phone. Keep the original installed.
The two apps have separate settings, permissions and Keystore access; no settings are migrated.

Only one app may run sharing at a time. Stop sharing in the original before starting Debug, because the phone's Wi-Fi Direct radio and listener ports are shared system resources. Configure the Debug app separately using its Setup check and Settings. For a Wi-Fi-only test, turn USB sharing off so its reserved seat does not consume the default one-device limit. If using a host VPN, exclude **Bridgeline Debug** specifically or follow the app's VPN warning.

## Capture a connection failure

1. In Debug Settings, enable **Advanced logging**. Capture starts empty and ends automatically after 30 minutes.
2. If identifying a refused destination is necessary, separately enable **Include destination details** before reproducing the problem.
3. On the client tablet, reproduce one app at a time: TradingView native, TradingView in Chrome, IBKR, then an ordinary browser request. Record exact test times, app/device versions, proxy configuration and visible errors. Compare ordinary Wi-Fi as a working baseline where available.
4. Open Debug Diagnostics. It shows retained, dropped, suppressed and truncated event counts. **Export advanced log** shares a redacted text attachment by default.
5. While destination capture is still active, **Export with destination details…** offers a separate confirmation for sharing captured hostnames/IPs. Export before stopping/expiry if those details are needed.
6. Stop capture or turn destination details off to clear identities. **Clear** discards the capture and invalidates pending callbacks; if capture is running it continues as a new generation with destination capture off.

Capture traces new proxy connections, not historical connections already established before it started. Stop/reopen the client app or reconnect it to reproduce a fresh connection.

## Data and interpretation

Ordinary logging and ordinary Export remain redacted. Advanced capture never records bodies, credentials, request paths, query strings, tokens, exception messages or destination-bearing stack traces. Optional hostname/IP capture is the explicit privacy exception in this separate debug package; it is off by default, process-local and never restored after a process restart.

Events use capture/listener/run/connection IDs; dial attempts have child IDs. DNS events distinguish literals, cache hits and actual queries. Filter events identify categories/static rules, allowed counts and address indexes without revealing dynamic host/group addresses in redacted exports. Tunnel events distinguish read/write, client/upstream, failure class, cancellation, transfer counts, inactivity and total duration.

Advanced data is held in bounded memory (5,000 events and 4 MiB accounted retained data; not a total JVM heap estimate). Rate limits are 100 events/sec globally and 20 per client/event-kind/sec. Loss/suppression/truncation counts are included in exports; absence of an event alone does not prove an app bypasses the proxy.

Exports use app-private temporary files and a diagnostics-only FileProvider with temporary read permission. Sensitive owned files are cleaned after destination opt-out/capture stop/expiry; stale files are removed on next startup. Saved or shared recipient copies cannot be recalled. No data is uploaded automatically.

## Scope and outstanding device checks

The instrumented build preserves cellular binding, DNS answers/cache policy, filter/admission rules, tunnel timeouts and FIN/RST behavior. It does not add UDP, SOCKS5 or VPN routing, identify the app behind a client's IP, or claim to fix TradingView/IBKR.

Automated JVM/loopback tests are not real application reproduction. Before declaring the connectivity investigation resolved, verify side-by-side installation, the launcher/screens and share attachment on real hardware, then collect the application-specific capture. No test device was attached during initial implementation.
