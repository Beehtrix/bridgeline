package com.wifiproxy.app.diagnostics

import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

data class DiagnosticExportHeader(
    val version: String, val revision: String, val variant: String,
    val device: String = "",
)

/** Formatting is deliberately separate from Android URI sharing and from identity capture. */
object DiagnosticExport {
    fun render(snapshot: DiagnosticSnapshot, header: DiagnosticExportHeader): String = buildString {
        appendLine("Bridgeline Debug ${header.version}")
        appendLine("source=${header.revision} variant=${header.variant}")
        appendLine("host=${header.device.replace('\n',' ').replace('\r',' ')}")
        appendLine("capture=${snapshot.generation} identities=${if (snapshot.sensitive) "included by explicit choice" else "redacted"}")
        appendLine("retained=${snapshot.rows.size} dropped=${snapshot.dropped} suppressed=${snapshot.suppressed} truncated=${snapshot.truncated} accountedBytes=${snapshot.accountedBytes}")
        appendLine("Missing events alone do not prove proxy bypass. No payloads, paths, queries or credentials are captured.")
        val format=SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS",Locale.US)
        snapshot.rows.forEach { row ->
            append(format.format(Date(row.wallMs))).append(" elapsed=").append(row.elapsedMs)
                .append(" #").append(row.id).append(" peer=").append(row.peer ?: "off-link peer")
                .append(' ').append(row.phase).append(' ').appendLine(row.fields)
            snapshot.destinationFor(row.id)?.let { details ->
                append("  destination=").append(details.host ?: "[not captured]")
                append(" addresses=").appendLine(details.addresses.joinToString(","))
            }
        }
    }
}

/** Private cache files only; URI grants are added by DiagnosticShare after a final policy check. */
class DiagnosticFileExporter(
    private val capture: AdvancedCapture,
    private val directory: File,
    private val write: (File, String) -> Unit = { file, text -> file.writeText(text, Charsets.UTF_8) },
) {
    private val processId=UUID.randomUUID().toString().replace("-","")

    fun create(snapshot: DiagnosticSnapshot, header: DiagnosticExportHeader): File {
        check(capture.authorizes(snapshot)) { "Capture changed" }
        check(directory.isDirectory || directory.mkdirs()) { "Export directory unavailable" }
        val prefix=if (snapshot.sensitive) "s" else "r"
        val file=File(directory,"$prefix-$processId-e${snapshot.detailGeneration}-g${snapshot.generation}-${UUID.randomUUID()}.txt")
        try {
            write(file,DiagnosticExport.render(snapshot,header))
            check(capture.authorizes(snapshot)) { "Capture changed" }
            return file
        } catch (error: Throwable) {
            file.delete()
            throw error
        }
    }

    /** A delayed cleanup only removes older detail generations, never a newer capture's files. */
    fun clearSensitiveBefore(detailGeneration: Long) {
        directory.listFiles().orEmpty().forEach { file ->
            if (file.name.startsWith("s-$processId-e")) {
                val generation=file.name.substringAfter("s-$processId-e").substringBefore("-g").toLongOrNull()
                if (generation != null && generation < detailGeneration) file.delete()
            }
        }
    }

    fun cleanupOtherProcesses() {
        directory.listFiles().orEmpty().forEach { file ->
            if ((file.name.startsWith("s-") || file.name.startsWith("r-")) &&
                !file.name.startsWith("s-$processId-") && !file.name.startsWith("r-$processId-")) file.delete()
        }
    }
}
