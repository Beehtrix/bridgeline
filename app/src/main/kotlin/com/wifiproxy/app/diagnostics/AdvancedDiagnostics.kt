package com.wifiproxy.app.diagnostics

import android.content.Context
import android.os.SystemClock
import kotlinx.coroutines.*
import java.io.File

/** No persistence: process death always disables destination capture. */
object AdvancedDiagnostics {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    @Volatile private var instance: AdvancedCapture? = null
    fun get(context: Context): AdvancedCapture = instance ?: synchronized(this) {
        instance ?: run {
            val exports = File(context.applicationContext.cacheDir, "diagnostics/exports")
            fun cleanup() { scope.launch(Dispatchers.IO) { exports.listFiles()?.forEach { it.delete() } } }
            cleanup()
            AdvancedCapture(SystemClock::elapsedRealtime, System::currentTimeMillis, ::cleanup).also { capture ->
                instance = capture
                scope.launch { while (isActive) { delay(1000); capture.isActive() } }
            }
        }
    }
}
