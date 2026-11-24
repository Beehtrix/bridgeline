package com.wifiproxy.app.diagnostics

import com.wifiproxy.core.diagnostics.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.net.InetAddress
import java.util.ArrayDeque

data class AdvancedCaptureState(
    val active: Boolean = false,
    val includeDestinations: Boolean = false,
    val expiresAtElapsedMs: Long = 0,
    val events: Int = 0,
    val dropped: Int = 0,
    val suppressed: Int = 0,
    val truncated: Int = 0,
)
data class DiagnosticRecord(
    val id: String, val peer: String?, val wallMs: Long, val elapsedMs: Long,
    val phase: DiagnosticPhase, val fields: DiagnosticFields,
)
class DestinationDetails(val host: String?, val addresses: List<String>) {
    override fun toString(): String = "DestinationDetails([redacted])"
}
class DiagnosticSnapshot internal constructor(
    val generation: Long, internal val detailGeneration: Long,
    val sensitive: Boolean, val rows: List<DiagnosticRecord>,
    val accountedBytes: Int, val dropped: Int, val suppressed: Int, val truncated: Int,
    private val destinations: Map<String, DestinationDetails>,
) {
    fun destinationFor(id: String): DestinationDetails? = destinations[id]
    override fun toString(): String = "DiagnosticSnapshot(events=${rows.size}, destinations=[redacted])"
}

/** Process-local metadata and identity stores share one short lock for policy transitions. */
class AdvancedCapture(
    private val elapsed: () -> Long,
    private val wall: () -> Long,
    /** Must only schedule cleanup, never perform blocking IO on a producer's thread. */
    private val onSensitiveCleared: (detailGeneration: Long) -> Unit = {},
) : DiagnosticSink {
    private val _state = MutableStateFlow(AdvancedCaptureState())
    val state: StateFlow<AdvancedCaptureState> = _state.asStateFlow()
    private var generation = 0L
    private var detailGeneration = 0L
    private var until = 0L
    private var include = false
    private var bytes = 0
    private var dropped = 0
    private var suppressed = 0
    private var truncated = 0
    private val rows = ArrayDeque<DiagnosticRecord>()
    private val counts = HashMap<String, Int>()
    private val identities = HashMap<String, DestinationDetails>()
    private var window = Long.MIN_VALUE
    private var globalRate = 0
    private val rates = HashMap<Pair<String?, DiagnosticPhase>, Int>()

    @Synchronized fun start() {
        generation++
        revokeDetails()
        until = elapsed() + DURATION_MS
        resetRows()
        publish()
    }
    @Synchronized fun stop() {
        until = 0
        revokeDetails()
        publish()
    }
    @Synchronized fun clear() {
        generation++
        revokeDetails()
        resetRows()
        expire()
        publish()
    }
    @Synchronized fun setIncludeDestinations(enabled: Boolean) {
        expire()
        if (!enabled || !include) revokeDetails()
        include = enabled && until > 0
        publish()
    }
    @Synchronized fun isActive(): Boolean {
        expire()
        return until > 0
    }
    @Synchronized fun snapshot(includeDestinations: Boolean = false): DiagnosticSnapshot {
        expire()
        val sensitive = includeDestinations && include && until > 0
        return DiagnosticSnapshot(generation, detailGeneration, sensitive, rows.toList(), bytes,
            dropped, suppressed, truncated, if (sensitive) identities.toMap() else emptyMap())
    }
    @Synchronized fun authorizes(snapshot: DiagnosticSnapshot): Boolean {
        expire()
        return snapshot.generation == generation && (!snapshot.sensitive ||
            (until > 0 && include && snapshot.detailGeneration == detailGeneration))
    }
    /**
     * Linearizes final URI publication with stop, opt-out, clear and expiry.
     * Prepare the intent before entering; the callback must be synchronous and must not do file IO.
     */
    @Synchronized fun publish(snapshot: DiagnosticSnapshot, publication: () -> Unit): Boolean {
        if (!authorizes(snapshot)) return false
        publication()
        return true
    }

    @Synchronized override fun begin(
        listener: DiagnosticListener, runId: Long, connectionId: Long, peer: InetAddress?,
    ): DiagnosticTrace {
        expire()
        if (until == 0L) return DiagnosticTrace.NONE
        return trace(generation, detailGeneration, "g$generation:${listener.name}-r$runId-c$connectionId", peer?.hostAddress)
    }

    private fun trace(gen: Long, detailGen: Long, id: String, peer: String?): DiagnosticTrace = object : DiagnosticTrace {
        override fun elapsedMs(): Long = elapsed()
        override fun event(phase: DiagnosticPhase, fields: DiagnosticFields) { record(gen, id, peer, phase, fields) }
        override fun destination(host: String) { updateIdentity(gen, detailGen, id, host = host) }
        override fun addresses(addresses: List<InetAddress>) { updateIdentity(gen, detailGen, id, addresses = addresses) }
        override fun attempt(id: Int): DiagnosticTrace = trace(gen, detailGen, childKey(id), peer)
        private fun childKey(attempt: Int): String = "$id-a$attempt"
    }

    @Synchronized private fun record(gen: Long, id: String, peer: String?, phase: DiagnosticPhase, fields: DiagnosticFields) {
        expire()
        if (until == 0L || gen != generation) return
        val currentWindow = elapsed() / 1000
        if (currentWindow != window) {
            window = currentWindow; globalRate = 0; rates.clear()
        }
        val key = if (rates.size < 512 || rates.containsKey(peer to phase)) peer to phase else null to phase
        val rate = (rates[key] ?: 0) + 1
        rates[key] = rate
        globalRate++
        if (rate > 20 || globalRate > 100) {
            suppressed++; publish(); return
        }
        // All strings are either static metadata or bounded exception class identifiers.
        val safeFields = fields.copy(
            exceptionClass = fields.exceptionClass?.takeIf { it.matches(CLASS_NAME) }?.take(128),
            rule = fields.rule?.takeIf { it in STATIC_RULES },
        )
        if (safeFields.exceptionClass != fields.exceptionClass || safeFields.rule != fields.rule) truncated++
        val row = DiagnosticRecord(id, peer, wall(), elapsed(), phase, safeFields)
        rows.addLast(row); counts[id] = (counts[id] ?: 0) + 1
        bytes += eventBytes(row)
        trim(); publish()
    }
    @Synchronized private fun updateIdentity(
        gen: Long, detailGen: Long, id: String, host: String? = null, addresses: List<InetAddress>? = null,
    ) {
        expire()
        if (until == 0L || !include || gen != generation || detailGen != detailGeneration || !counts.containsKey(id)) return
        if (host != null && !host.matches(HOST_NAME) && !(':' in host && host.matches(IPV6_LITERAL))) {
            truncated++; publish(); return
        }
        val previous = identities[id]
        val safeHost = host?.take(253) ?: previous?.host
        val safeAddresses = addresses?.take(64)?.map { it.hostAddress.orEmpty().take(128) } ?: previous?.addresses.orEmpty()
        if ((host?.length ?: 0) > 253 || (addresses?.size ?: 0) > 64) truncated++
        val details = DestinationDetails(safeHost, safeAddresses)
        bytes -= previous?.let(::detailBytes) ?: 0
        identities[id] = details
        bytes += detailBytes(details)
        trim(); publish()
    }
    private fun trim() {
        while (rows.size > 5000 || bytes > MAX_BYTES) {
            val old = rows.pollFirst() ?: break
            bytes -= eventBytes(old); dropped++
            val remaining = counts.getValue(old.id) - 1
            if (remaining == 0) {
                counts.remove(old.id)
                identities.remove(old.id)?.let { bytes -= detailBytes(it) }
            } else counts[old.id] = remaining
        }
    }
    private fun resetRows() {
        rows.clear(); counts.clear(); identities.clear()
        bytes = 0; dropped = 0; suppressed = 0; truncated = 0
        window = Long.MIN_VALUE; globalRate = 0; rates.clear()
    }
    private fun revokeDetails() {
        detailGeneration++
        include = false
        identities.values.forEach { bytes -= detailBytes(it) }
        identities.clear()
        runCatching { onSensitiveCleared(detailGeneration) }
    }
    private fun expire() {
        if (until != 0L && elapsed() >= until) {
            until = 0; revokeDetails(); publish()
        }
    }
    private fun publish() {
        _state.value = AdvancedCaptureState(until > 0, include, until, rows.size, dropped, suppressed, truncated)
    }
    private fun eventBytes(row: DiagnosticRecord): Int =
        512 + row.id.length * 2 + (row.peer?.length ?: 0) * 2 + (row.fields.exceptionClass?.length ?: 0) * 2
    private fun detailBytes(value: DestinationDetails): Int =
        64 + (value.host?.length ?: 0) * 2 + value.addresses.sumOf { 32 + it.length * 2 }

    companion object {
        const val DURATION_MS = 1_800_000L
        const val MAX_BYTES = 4 * 1024 * 1024
        private val CLASS_NAME = Regex("[A-Za-z0-9_$]{1,128}")
        private val HOST_NAME = Regex("[A-Za-z0-9_.-]+")
        private val IPV6_LITERAL = Regex("[A-Fa-f0-9:.]+")
        private val STATIC_RULES = setOf(
            "0.0.0.0/8", "10.0.0.0/8", "100.64.0.0/10", "127.0.0.0/8", "169.254.0.0/16",
            "172.16.0.0/12", "192.168.0.0/16", "192.0.0.0/24", "224.0.0.0/4", "255.255.255.255/32",
            "::/96", "fc00::/7", "fe80::/10", "ff00::/8",
        )
    }
}
