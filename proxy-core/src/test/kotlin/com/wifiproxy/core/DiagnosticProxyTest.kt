package com.wifiproxy.core

import com.wifiproxy.core.clients.ClientRegistry
import com.wifiproxy.core.diagnostics.*
import com.wifiproxy.core.egress.DirectEgress
import com.wifiproxy.core.net.*
import java.net.*
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.*

class DiagnosticProxyTest {
    private val loop = InetAddress.getByName("127.0.0.1")
    private val registry = ClientRegistry().apply { addPinnedSlot("fixture", loop) }
    private val servers = mutableListOf<ProxyServer>()
    private data class Seen(val id: String, val phase: DiagnosticPhase, val fields: DiagnosticFields)
    private val events = CopyOnWriteArrayList<Seen>()
    private val sink = DiagnosticSink { listener, run, connection, _ ->
        object : DiagnosticTrace {
            private val id = "$listener-$run-$connection"
            override fun event(phase: DiagnosticPhase, fields: DiagnosticFields) { events += Seen(id, phase, fields) }
            override fun destination(host: String) {}
            override fun addresses(addresses: List<InetAddress>) {}
            override fun attempt(id: Int): DiagnosticTrace = this
        }
    }
    private fun start(listener: DiagnosticListener = DiagnosticListener.WIFI, diagnosticSink: DiagnosticSink = sink): ProxyServer =
        ProxyServer(
            ProxyConfig(loop, 0, Cidr.parse("127.0.0.0/8"), headTimeoutMs = 50),
            registry, DirectEgress(), DestinationFilter.default(Cidr.parse("192.168.49.0/24")),
            diagnostics = diagnosticSink, diagnosticListener = listener,
        ).also { it.start(); servers += it }
    @AfterTest fun close() { servers.forEach { it.stop() } }
    private fun request(server: ProxyServer, text: String): String = Socket(loop, server.localPort).use {
        it.soTimeout = 2000
        it.getOutputStream().write(text.toByteArray())
        it.getInputStream().readBytes().toString(Charsets.ISO_8859_1)
    }
    private fun awaitFinished(count: Int) {
        repeat(100) {
            if (events.count { it.phase == DiagnosticPhase.FINISHED } >= count) return
            Thread.sleep(10)
        }
        fail("missing finished events: $events")
    }
    @Test fun `blocked literal records filter refusal and finishes the same received connection`() {
        val response = request(start(), "CONNECT 10.0.0.1:443 HTTP/1.1\r\nHost: fixture\r\n\r\n")
        assertTrue(response.startsWith("HTTP/1.1 403"))
        awaitFinished(1)
        assertEquals(1, events.map { it.id }.distinct().size)
        assertEquals(DiagnosticPhase.RECEIVED, events.first().phase)
        assertTrue(events.any { it.phase == DiagnosticPhase.FILTER && it.fields.category == FilterCategory.PRIVATE })
        assertTrue(events.any { it.fields.status == 403 })
    }
    @Test fun `malformed local and timed out requests finish without leaking request paths`() {
        val server = start()
        assertTrue(request(server, "GET /secret-token.pac HTTP/1.1\r\n\r\n").startsWith("HTTP/1.1 404"))
        assertTrue(request(server, "broken secret-path\r\n\r\n").startsWith("HTTP/1.1 400"))
        Socket(loop, server.localPort).use { it.soTimeout=2000; assertEquals(-1,it.getInputStream().read()) }
        awaitFinished(3)
        assertFalse("secret" in events.toString())
        assertTrue(events.any { it.fields.refusal == ProxyEvent.RefusalReason.HEAD_TIMEOUT })
    }
    @Test fun `listeners and restarted servers cannot collide in connection identifiers`() {
        val wifi = start(); val usb = start(DiagnosticListener.USB)
        request(wifi, "GET / HTTP/1.1\r\n\r\n"); request(usb, "GET / HTTP/1.1\r\n\r\n")
        wifi.stop(); wifi.start()
        request(wifi,"GET / HTTP/1.1\r\n\r\n")
        awaitFinished(3)
        assertEquals(3,events.filter { it.phase == DiagnosticPhase.RECEIVED }.map { it.id }.distinct().size)
    }
    @Test fun `throwing diagnostic sink cannot alter proxy response`() {
        val response = request(start(diagnosticSink = DiagnosticSink { _,_,_,_ -> error("observer") }),
            "CONNECT 127.0.0.1:123 HTTP/1.1\r\n\r\n")
        assertTrue(response.startsWith("HTTP/1.1 403"))
    }
}
