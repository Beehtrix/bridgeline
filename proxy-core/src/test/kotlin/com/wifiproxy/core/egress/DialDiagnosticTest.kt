package com.wifiproxy.core.egress

import com.wifiproxy.core.diagnostics.*
import com.wifiproxy.core.io.NioLoop
import kotlinx.coroutines.runBlocking
import java.net.*
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.*

class DialDiagnosticTest {
    private data class Seen(val attempt: Int, val phase: DiagnosticPhase, val fields: DiagnosticFields)
    @Test fun `dial attempts retain IDs binding outcome and winning connection`() = runBlocking {
        val events = CopyOnWriteArrayList<Seen>()
        fun trace(attempt: Int): DiagnosticTrace = object : DiagnosticTrace {
            override fun event(phase: DiagnosticPhase, fields: DiagnosticFields) { events += Seen(attempt,phase,fields) }
            override fun destination(host: String) {}
            override fun addresses(addresses: List<InetAddress>) {}
            override fun attempt(id: Int): DiagnosticTrace = trace(id)
        }
        val loop = NioLoop()
        val host = InetAddress.getByName("127.0.0.1")
        try {
            ServerSocket(0,1,host).use { upstream ->
                val dialer = Dialer.forEgress(loop,DirectEgress(),staggerMs = 1,timeoutMs = 2000,trace = trace(0))
                val channel = dialer.dial(listOf(InetAddress.getByName("::1"),host),upstream.localPort)
                upstream.accept().use { assertTrue(channel.isConnected) }
                loop.closeChannel(channel)
                assertEquals(2,events.filter { it.phase == DiagnosticPhase.CONNECT_START }.map { it.attempt }.distinct().size)
                assertTrue(events.any { it.phase == DiagnosticPhase.SOCKET_BIND && it.fields.outcome == DiagnosticOutcome.OK })
                assertTrue(events.any { it.fields.winner == true })
                assertTrue(events.any { it.fields.outcome == DiagnosticOutcome.FAILED })
                for (id in events.map { it.attempt }.distinct()) {
                    val group = events.filter { it.attempt == id }
                    val bind = group.indexOfFirst { it.phase == DiagnosticPhase.SOCKET_BIND }
                    val connected = group.indexOfFirst { it.phase == DiagnosticPhase.CONNECT_END }
                    assertTrue(bind >= 0 && connected > bind)
                }
            }
        } finally { loop.close() }
    }
}
