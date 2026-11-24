package com.wifiproxy.core.diagnostics

import java.util.concurrent.atomic.AtomicLong

/** Run identity is shared by all server instances in this process. */
object DiagnosticIds {
    private val runs = AtomicLong()
    fun nextRun(): Long = runs.incrementAndGet()
}
