package com.wifiproxy.app.diagnostics

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.content.FileProvider
import com.wifiproxy.app.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object DiagnosticShare {
    suspend fun share(context: Context, includeDestinations: Boolean = false) {
        check(BuildConfig.ADVANCED_DIAGNOSTICS)
        val capture=AdvancedDiagnostics.get(context)
        val snapshot=capture.snapshot(includeDestinations)
        if (includeDestinations) check(snapshot.sensitive) { "Destination capture is no longer active" }
        val file=withContext(Dispatchers.IO) {
            AdvancedDiagnostics.files(context).create(snapshot, DiagnosticExportHeader(
                BuildConfig.VERSION_NAME,BuildConfig.SOURCE_REVISION,BuildConfig.BUILD_TYPE,
                "${Build.MANUFACTURER} ${Build.MODEL}; Android API ${Build.VERSION.SDK_INT}",
            ))
        }
        withContext(Dispatchers.Main.immediate) {
            val uri=FileProvider.getUriForFile(context,"${context.packageName}.diagnosticfiles",file)
            val send=Intent(Intent.ACTION_SEND).apply {
                type="text/plain"
                putExtra(Intent.EXTRA_STREAM,uri)
                clipData=ClipData.newUri(context.contentResolver,"Diagnostic capture",uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser=Intent.createChooser(send,"Export advanced diagnostic log")
            if (!capture.publish(snapshot) { context.startActivity(chooser) }) {
                withContext(Dispatchers.IO) { file.delete() }
                error("Capture changed")
            }
        }
    }
}
