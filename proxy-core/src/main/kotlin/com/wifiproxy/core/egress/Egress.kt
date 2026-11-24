package com.wifiproxy.core.egress

import com.wifiproxy.core.diagnostics.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.InetAddress
import java.nio.channels.SocketChannel

/**
 * Where upstream traffic leaves the host. The Android implementation (Plan 2) binds every
 * channel and lookup to the cellular Network and never falls back to the default network.
 */
interface Egress {
    /** False while no egress network exists; the proxy answers 503. */
    val isAvailable: Boolean

    /** True when the egress network has validated internet; gates local probe answers. */
    val isValidated: Boolean

    /**
     * Resolves [host] on this egress's network. Implementations must be cancellable and
     * time-bounded: a blocking `InetAddress.getAllByName` wrapped in `withContext(Dispatchers.IO)`
     * cannot actually be cancelled (the underlying blocking call keeps running on the IO thread
     * after the coroutine gives up on it), so the Android implementation must resolve via
     * `DnsResolver` with an explicit timeout instead.
     */
    suspend fun resolve(host: String): List<InetAddress>

    suspend fun resolve(host: String, trace: DiagnosticTrace): List<InetAddress> {
        val diagnostic = trace.safe()
        val start = diagnostic.elapsedMs()
        diagnostic.event(DiagnosticPhase.DNS_START)
        try {
            return resolve(host).also {
                diagnostic.addresses(it)
                diagnostic.event(DiagnosticPhase.DNS_END, DiagnosticFields(
                    outcome = DiagnosticOutcome.OK, durationMs = diagnostic.elapsedMs() - start,
                    addressCount = it.size, ipv4Count = it.count { a -> a.address.size == 4 },
                    ipv6Count = it.count { a -> a.address.size == 16 },
                ))
            }
        } catch (e: Exception) {
            diagnostic.event(DiagnosticPhase.DNS_END, DiagnosticFields(
                outcome = when (e) {
                    is CancellationException -> DiagnosticOutcome.CANCELLED
                    is java.net.SocketTimeoutException -> DiagnosticOutcome.TIMEOUT
                    else -> DiagnosticOutcome.FAILED
                }, operation = DiagnosticOperation.RESOLVE, exceptionClass = e.javaClass.simpleName,
                durationMs = diagnostic.elapsedMs() - start,
            ))
            throw e
        }
    }

    /**
     * A new, unconnected channel bound to the egress network: an implementation must never
     * return a channel that isn't bound to it ("bound or refuse"). If binding fails, it must
     * close the channel it opened before throwing. Throws [EgressUnavailableException] when the
     * egress network no longer exists, and [IOException] for any other binding failure. May
     * block briefly while binding, so never call this from the NioLoop thread.
     */
    suspend fun newChannel(): SocketChannel

    suspend fun newChannel(trace: DiagnosticTrace): SocketChannel {
        val diagnostic = trace.safe()
        try {
            val channel = newChannel()
            diagnostic.event(DiagnosticPhase.SOCKET_BIND, DiagnosticFields(outcome = DiagnosticOutcome.OK, operation = DiagnosticOperation.BIND))
            return channel
        } catch (e: Exception) {
            diagnostic.event(DiagnosticPhase.SOCKET_BIND, DiagnosticFields(
                outcome = if (e is CancellationException) DiagnosticOutcome.CANCELLED else DiagnosticOutcome.FAILED,
                operation = DiagnosticOperation.BIND, exceptionClass = e.javaClass.simpleName,
            ))
            throw e
        }
    }
}

/** Thrown by [Egress.newChannel] (or a dial attempt) when the egress network no longer exists. */
class EgressUnavailableException(message: String) : IOException(message)

/** Uses the JVM's default network. For tests and desktop runs only. */
class DirectEgress(
    override val isAvailable: Boolean = true,
    override val isValidated: Boolean = true,
) : Egress {
    override suspend fun resolve(host: String): List<InetAddress> =
        withContext(Dispatchers.IO) { InetAddress.getAllByName(host).toList() }

    override suspend fun newChannel(): SocketChannel = SocketChannel.open()
}
