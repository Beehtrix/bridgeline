package com.wifiproxy.app.diagnostics

import com.wifiproxy.core.diagnostics.*
import java.net.InetAddress
import kotlin.test.*

class AdvancedCaptureTest {
    private var elapsed = 0L
    private var wall = 1000L
    private fun capture() = AdvancedCapture(elapsed = { elapsed }, wall = { wall })
    private fun trace(c: AdvancedCapture, n: Long = 1): DiagnosticTrace =
        c.begin(DiagnosticListener.WIFI, 1, n, InetAddress.getByName("192.168.49.2"))

    @Test fun `fresh capture and process never restore sensitive logging`() {
        val c = capture()
        assertFalse(c.isActive())
        c.start()
        assertTrue(c.isActive())
        assertFalse(c.state.value.includeDestinations)
        assertFalse(capture().isActive())
    }
    @Test fun `capture expires after thirty minutes including sleep and wall clock changes`() {
        val c = capture(); c.start(); c.setIncludeDestinations(true)
        val t = trace(c); t.event(DiagnosticPhase.RECEIVED); t.destination("secret.example")
        wall = -99999999
        elapsed = 1_800_000
        assertFalse(c.isActive())
        assertNull(c.snapshot(true).destinationFor("g1:WIFI-r1-c1"))
        assertEquals(1, c.snapshot().rows.size)
    }
    @Test fun `late callbacks cannot restore destinations after opt out or new generation`() {
        val c = capture(); c.start(); c.setIncludeDestinations(true)
        val t = trace(c); t.event(DiagnosticPhase.RECEIVED); t.destination("first.example")
        c.setIncludeDestinations(false); c.setIncludeDestinations(true)
        t.destination("late.example"); t.addresses(listOf(InetAddress.getByName("8.8.8.8")))
        assertNull(c.snapshot(true).destinationFor("g1:WIFI-r1-c1"))
        c.start(); t.event(DiagnosticPhase.FINISHED)
        assertTrue(c.snapshot().rows.isEmpty())
        assertFalse(c.state.value.includeDestinations)
    }
    @Test fun `destination identity never enters default snapshots or printable records`() {
        val c = capture(); c.start(); c.setIncludeDestinations(true)
        val t = trace(c); t.event(DiagnosticPhase.RECEIVED); t.destination("secret.example")
        t.addresses(listOf(InetAddress.getByName("8.8.8.8")))
        assertNull(c.snapshot().destinationFor("g1:WIFI-r1-c1"))
        val sensitive = c.snapshot(true)
        assertEquals("secret.example", sensitive.destinationFor("g1:WIFI-r1-c1")?.host)
        assertFalse("secret.example" in sensitive.toString())
        assertFalse("8.8.8.8" in sensitive.toString())
        assertFalse("secret.example" in sensitive.rows.toString())
        c.stop()
        assertFalse(c.authorizes(sensitive))
        assertNull(c.snapshot(true).destinationFor("g1:WIFI-r1-c1"))
    }
    @Test fun `capture retains bounded events and identity cardinality under a flood`() {
        val c = capture(); c.start(); c.setIncludeDestinations(true)
        repeat(6000) { n ->
            elapsed = n * 50L
            val t = trace(c, n.toLong())
            t.event(DiagnosticPhase.RECEIVED)
            t.destination("x".repeat(400))
            t.addresses((1..100).map { InetAddress.getByName("8.8.8.$it") })
        }
        val snapshot = c.snapshot(true)
        assertTrue(snapshot.rows.size <= 5000)
        assertTrue(snapshot.accountedBytes <= 4 * 1024 * 1024)
        assertTrue(snapshot.dropped > 0)
        assertTrue(snapshot.truncated > 0)
        assertTrue(snapshot.destinationFor(snapshot.rows.last().id)!!.addresses.size <= 64)
    }
    @Test fun `rate limiting records per device and global event losses`() {
        val c = capture(); c.start()
        val t = trace(c)
        repeat(30) { t.event(DiagnosticPhase.RECEIVED) }
        assertEquals(20, c.snapshot().rows.size)
        assertEquals(10, c.snapshot().suppressed)
        c.start()
        repeat(150) { n -> trace(c,n.toLong()).event(DiagnosticPhase.entries[n % DiagnosticPhase.entries.size]) }
        assertEquals(100, c.snapshot().rows.size)
        assertEquals(50, c.snapshot().suppressed)
    }
    @Test fun `malformed authorities cannot smuggle paths queries or credentials into identities`() {
        val c = capture(); c.start(); c.setIncludeDestinations(true)
        val t = trace(c); t.event(DiagnosticPhase.RECEIVED)
        for (host in listOf("host.example/path?token=secret", "user:password@host.example", "host.example\\r\\nAuthorization: secret")) {
            t.destination(host)
            assertNull(c.snapshot(true).destinationFor("g1:WIFI-r1-c1")?.host)
        }
    }
    @Test fun `clear invalidates live traces without stopping the capture`() {
        val c = capture(); c.start()
        val t = trace(c); t.event(DiagnosticPhase.RECEIVED)
        c.clear(); t.event(DiagnosticPhase.FINISHED)
        assertTrue(c.isActive())
        assertTrue(c.snapshot().rows.isEmpty())
    }
}
