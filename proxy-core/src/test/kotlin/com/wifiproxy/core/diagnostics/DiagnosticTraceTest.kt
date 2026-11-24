package com.wifiproxy.core.diagnostics

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class DiagnosticTraceTest {
    @Test fun `diagnostic callback failures cannot escape into networking`() {
        val failing = object : DiagnosticTrace {
            override fun event(phase: DiagnosticPhase, fields: DiagnosticFields) { error("observer failed") }
            override fun destination(host: String) { error("observer failed") }
            override fun addresses(addresses: List<java.net.InetAddress>) { error("observer failed") }
            override fun attempt(id: Int): DiagnosticTrace { error("observer failed") }
        }.safe()
        failing.event(DiagnosticPhase.REQUEST)
        failing.destination("secret.example")
        failing.addresses(emptyList())
        assertEquals(DiagnosticTrace.NONE, failing.attempt(1))
    }
    @Test fun `listener run identifiers cannot collide after restart`() {
        assertNotEquals(DiagnosticIds.nextRun(), DiagnosticIds.nextRun())
    }
}
