package com.wifiproxy.core.io

import com.wifiproxy.core.*
import com.wifiproxy.core.diagnostics.*
import kotlinx.coroutines.*
import java.nio.channels.SocketChannel
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.*

class TunnelDiagnosticTest {
    private val events = CopyOnWriteArrayList<Pair<DiagnosticPhase, DiagnosticFields>>()
    private val trace = object : DiagnosticTrace {
        override fun event(phase: DiagnosticPhase, fields: DiagnosticFields) { events += phase to fields }
        override fun destination(host: String) {}
        override fun addresses(addresses: List<java.net.InetAddress>) {}
        override fun attempt(id: Int): DiagnosticTrace = this
    }
    private suspend fun fault(side: DiagnosticSide, operation: DiagnosticOperation) = coroutineScope {
        val loop = NioLoop()
        val (app, client) = socketPair(); val (upstream, server) = socketPair()
        try {
            if (operation == DiagnosticOperation.WRITE) {
                (if (side == DiagnosticSide.CLIENT) client else upstream).shutdownOutput()
            }
            val task = async(Dispatchers.Default) { Tunnel(loop,client,upstream,1000,trace=trace).run(false) }
            when {
                operation == DiagnosticOperation.READ -> {
                    val peer = if (side == DiagnosticSide.CLIENT) app else server
                    peer.socket().setSoLinger(true,0); peer.close()
                }
                side == DiagnosticSide.CLIENT -> {
                    server.writeBlocking("x"); app.writeBlocking("hello"); app.shutdownOutput()
                    assertEquals("hello",server.readAllBlocking().toString(Charsets.ISO_8859_1))
                    server.shutdownOutput()
                }
                else -> {
                    app.writeBlocking("x"); server.writeBlocking("reply"); server.shutdownOutput()
                    assertEquals("reply",app.readAllBlocking().toString(Charsets.ISO_8859_1))
                }
            }
            val result=withTimeout(4000) { task.await() }
            val failure=events.single { it.first == DiagnosticPhase.TUNNEL_FAILURE }.second
            assertEquals(side,failure.side); assertEquals(operation,failure.operation)
            assertNotNull(failure.exceptionClass)
            assertTrue(events.any { it.first == DiagnosticPhase.TUNNEL_RESULT && it.second.tunnelEnd == result.end })
            if (side == DiagnosticSide.UPSTREAM && operation == DiagnosticOperation.WRITE) assertTrue(result.responseComplete)
        } finally { listOf(app,client,upstream,server).forEach { runCatching { it.close() } }; loop.close() }
    }
    @Test fun `client read failure records operation and peer side`() = runBlocking { fault(DiagnosticSide.CLIENT,DiagnosticOperation.READ) }
    @Test fun `upstream read failure records operation and peer side`() = runBlocking { fault(DiagnosticSide.UPSTREAM,DiagnosticOperation.READ) }
    @Test fun `client write failure preserves the surviving upload`() = runBlocking { fault(DiagnosticSide.CLIENT,DiagnosticOperation.WRITE) }
    @Test fun `upstream write failure preserves complete download and first failure metadata`() = runBlocking { fault(DiagnosticSide.UPSTREAM,DiagnosticOperation.WRITE) }

    @Test fun `idle termination reports inactivity separately from tunnel duration`() = runBlocking {
        val loop = NioLoop(); val (app,client)=socketPair(); val (upstream,server)=socketPair()
        try {
            val result=withTimeout(3000) { Tunnel(loop,client,upstream,150,trace=trace).run(false) }
            assertEquals(TunnelEnd.IDLE,result.end)
            val final=events.single { it.first == DiagnosticPhase.TUNNEL_RESULT }.second
            assertTrue(final.idleMs!! >= 150)
            assertTrue(final.durationMs!! >= final.idleMs!!)
        } finally { listOf(app,client,upstream,server).forEach { runCatching { it.close() } }; loop.close() }
    }
    @Test fun `cancellation produces a result event distinct from peer failure`() = runBlocking {
        val loop = NioLoop(); val (app,client)=socketPair(); val (upstream,server)=socketPair()
        try {
            val task=launch(Dispatchers.Default) { Tunnel(loop,client,upstream,60000,trace=trace).run(false) }
            app.writeBlocking("p"); assertEquals("p",server.readExactlyBlocking(1))
            task.cancel(); withTimeout(2000) { task.join() }
            assertTrue(events.any { it.first == DiagnosticPhase.TUNNEL_RESULT && it.second.outcome == DiagnosticOutcome.CANCELLED })
            assertFalse(events.any { it.first == DiagnosticPhase.TUNNEL_FAILURE })
        } finally { listOf(app,client,upstream,server).forEach { runCatching { it.close() } }; loop.close() }
    }
}
