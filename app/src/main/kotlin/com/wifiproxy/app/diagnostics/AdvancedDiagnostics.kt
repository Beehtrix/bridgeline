package com.wifiproxy.app.diagnostics

import android.content.Context
import android.os.SystemClock
import kotlinx.coroutines.*
import java.io.File

/** No persistence: process death always disables advanced logging and destination capture. */
object AdvancedDiagnostics {
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Default)
    @Volatile private var instance: AdvancedCapture? = null
    @Volatile private var exporter: DiagnosticFileExporter? = null

    fun get(context: Context): AdvancedCapture = instance ?: synchronized(this) {
        instance ?: run {
            val directory=File(context.applicationContext.cacheDir,"diagnostics/exports")
            lateinit var files: DiagnosticFileExporter
            val capture=AdvancedCapture(SystemClock::elapsedRealtime,System::currentTimeMillis) { epoch ->
                scope.launch(Dispatchers.IO) { files.clearSensitiveBefore(epoch) }
            }
            files=DiagnosticFileExporter(capture,directory)
            exporter=files
            instance=capture
            scope.launch(Dispatchers.IO) { files.cleanupOtherProcesses() }
            scope.launch { while (isActive) { delay(1000); capture.isActive() } }
            capture
        }
    }

    fun files(context: Context): DiagnosticFileExporter {
        get(context)
        return checkNotNull(exporter)
    }
}
