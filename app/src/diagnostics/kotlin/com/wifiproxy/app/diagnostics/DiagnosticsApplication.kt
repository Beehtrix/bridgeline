package com.wifiproxy.app.diagnostics

import android.app.Application

/** Diagnostics-only startup hook, including launches that never leave Home. */
class DiagnosticsApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        // Schedules private export cleanup on IO; capture and destination opt-in remain off.
        AdvancedDiagnostics.get(this)
    }
}
