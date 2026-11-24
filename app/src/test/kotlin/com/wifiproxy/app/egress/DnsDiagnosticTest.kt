package com.wifiproxy.app.egress

import com.wifiproxy.core.diagnostics.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.runTest
import java.net.InetAddress
import kotlin.test.*

class DnsDiagnosticTest {
    private class Trace : DiagnosticTrace {
        val fields = mutableListOf<Pair<DiagnosticPhase, DiagnosticFields>>()
        override fun event(phase: DiagnosticPhase, fields: DiagnosticFields) { this.fields += phase to fields }
        override fun destination(host: String) {}
        override fun addresses(addresses: List<InetAddress>) {}
        override fun attempt(id: Int): DiagnosticTrace = this
    }
    @Test fun `literal hit miss and separate concurrent lookups retain their own trace`() = runTest {
        val engine = DnsResolutionEngine<String>(query = DnsQuery { _, _, callback ->
            callback(DnsOutcome.Answer(listOf(InetAddress.getByName("8.8.8.8"), InetAddress.getByName("2001:4860:4860::8888"))))
            return@DnsQuery {}
        })
        val a = Trace(); val b = Trace(); val hit = Trace(); val literal = Trace()
        awaitAll(async { engine.resolve("net", "first.example", a) }, async { engine.resolve("net", "second.example", b) })
        engine.resolve("net", "first.example", hit)
        engine.resolve(null, "1.1.1.1", literal)
        assertEquals(DiagnosticCache.MISS, a.fields.last().second.cache)
        assertEquals(DiagnosticCache.MISS, b.fields.last().second.cache)
        assertEquals(DiagnosticCache.HIT, hit.fields.last().second.cache)
        assertEquals(DiagnosticCache.LITERAL, literal.fields.last().second.cache)
        assertEquals(1, a.fields.last().second.ipv4Count)
        assertEquals(1, a.fields.last().second.ipv6Count)
        assertFalse("example" in a.fields.toString())
    }
    @Test fun `DNS timeouts record a class and never an exception message`() = runTest {
        val trace = Trace()
        val engine = DnsResolutionEngine<String>(query = DnsQuery { _, _, _ -> {} }, timeoutMillis = 100)
        assertFailsWith<java.net.SocketTimeoutException> { engine.resolve("net", "secret.example", trace) }
        assertTrue(trace.fields.any { it.second.outcome == DiagnosticOutcome.TIMEOUT })
        assertFalse("secret" in trace.fields.toString())
    }
}
