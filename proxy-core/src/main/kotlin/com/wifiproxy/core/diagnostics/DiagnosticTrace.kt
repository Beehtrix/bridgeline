package com.wifiproxy.core.diagnostics

import java.net.InetAddress

enum class DiagnosticListener { WIFI, USB }
enum class DiagnosticPhase {
    RECEIVED, REQUEST, ADMISSION, DNS_START, DNS_END, FILTER, SOCKET_BIND,
    CONNECT_START, CONNECT_END, TUNNEL_OPEN, TUNNEL_FAILURE, TUNNEL_RESULT, TUNNEL_CLOSE, FINISHED, SUPPRESSED,
}
enum class DiagnosticOutcome { ALLOWED, BLOCKED, OK, FAILED, CANCELLED, TIMEOUT, REFUSED, EOF, IDLE }
enum class DiagnosticCache { LITERAL, HIT, MISS }
enum class DiagnosticOperation { READ, WRITE, RESOLVE, BIND, CONNECT, HEAD }
enum class DiagnosticSide { CLIENT, UPSTREAM }
enum class FilterCategory { RESERVED, PRIVATE, CGNAT, LOOPBACK, LINK_LOCAL, MULTICAST, GROUP, HOST, CUSTOM }

/** Only structured metadata. No arbitrary log message, exception message, request path or identity. */
data class DiagnosticFields(
    val port: Int? = null,
    val winner: Boolean? = null,
    val refusal: com.wifiproxy.core.ProxyEvent.RefusalReason? = null,
    val addressIndex: Int? = null,
    val tunnelEnd: com.wifiproxy.core.io.TunnelEnd? = null,
    val abort: com.wifiproxy.core.ProxyEvent.TunnelAbort? = null,
    val kind: Kind? = null,
    val status: Int? = null,
    val outcome: DiagnosticOutcome? = null,
    val durationMs: Long? = null,
    val addressCount: Int? = null,
    val allowedCount: Int? = null,
    val ipv4Count: Int? = null,
    val ipv6Count: Int? = null,
    val cache: DiagnosticCache? = null,
    val category: FilterCategory? = null,
    val rule: String? = null,
    val operation: DiagnosticOperation? = null,
    val side: DiagnosticSide? = null,
    val exceptionClass: String? = null,
    val upBytes: Long? = null,
    val downBytes: Long? = null,
    val idleMs: Long? = null,
    val responseComplete: Boolean? = null,
) {
    enum class Kind { CONNECT, FORWARD, LOCAL, MALFORMED }
}

interface DiagnosticTrace {
    fun elapsedMs(): Long = System.nanoTime() / 1_000_000
    fun event(phase: DiagnosticPhase, fields: DiagnosticFields = DiagnosticFields())
    /** Identities go exclusively to separately guarded storage, never to ordinary event fields. */
    fun destination(host: String)
    fun addresses(addresses: List<InetAddress>)
    fun attempt(id: Int): DiagnosticTrace

    companion object {
        val NONE: DiagnosticTrace = object : DiagnosticTrace {
            override fun event(phase: DiagnosticPhase, fields: DiagnosticFields) {}
            override fun destination(host: String) {}
            override fun addresses(addresses: List<InetAddress>) {}
            override fun attempt(id: Int): DiagnosticTrace = this
        }
    }
}

fun interface DiagnosticSink {
    fun begin(listener: DiagnosticListener, runId: Long, connectionId: Long, peer: InetAddress?): DiagnosticTrace
    companion object {
        val NONE = DiagnosticSink { _, _, _, _ -> DiagnosticTrace.NONE }
    }
}

/** Observers must never affect channel ownership or the networking policy they describe. */
fun DiagnosticTrace.safe(): DiagnosticTrace {
    if (this === DiagnosticTrace.NONE) return this
    val delegate = this
    return object : DiagnosticTrace {
        override fun elapsedMs(): Long = runCatching { delegate.elapsedMs() }.getOrElse { System.nanoTime() / 1_000_000 }
        override fun event(phase: DiagnosticPhase, fields: DiagnosticFields) { runCatching { delegate.event(phase, fields) } }
        override fun destination(host: String) { runCatching { delegate.destination(host) } }
        override fun addresses(addresses: List<InetAddress>) { runCatching { delegate.addresses(addresses) } }
        override fun attempt(id: Int): DiagnosticTrace =
            runCatching { delegate.attempt(id).safe() }.getOrDefault(DiagnosticTrace.NONE)
    }
}

fun DiagnosticSink.safeBegin(listener: DiagnosticListener, runId: Long, connectionId: Long, peer: InetAddress?): DiagnosticTrace =
    runCatching { begin(listener, runId, connectionId, peer).safe() }.getOrDefault(DiagnosticTrace.NONE)
