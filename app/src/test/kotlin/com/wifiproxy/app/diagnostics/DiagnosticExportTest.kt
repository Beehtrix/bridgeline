package com.wifiproxy.app.diagnostics

import com.wifiproxy.core.diagnostics.*
import java.io.File
import java.net.InetAddress
import java.nio.file.Files
import kotlin.test.*

class DiagnosticExportTest {
    private var elapsed=0L
    private val capture=AdvancedCapture({elapsed},{1234L})
    private val header=DiagnosticExportHeader("1.0.0-test","abc123","diagnostics")
    private fun seed(): DiagnosticTrace {
        capture.start(); capture.setIncludeDestinations(true)
        return capture.begin(DiagnosticListener.WIFI,1,1,InetAddress.getByName("192.168.49.2")).also {
            it.event(DiagnosticPhase.RECEIVED)
            it.destination("secret.example"); it.addresses(listOf(InetAddress.getByName("8.8.8.8")))
        }
    }
    @Test fun `default export redacts identities while explicit sensitive snapshot includes them`() {
        seed()
        val redacted=DiagnosticExport.render(capture.snapshot(),header)
        assertFalse("secret.example" in redacted); assertFalse("8.8.8.8" in redacted)
        assertTrue("g1:WIFI-r1-c1" in redacted)
        val sensitive=DiagnosticExport.render(capture.snapshot(true),header)
        assertTrue("secret.example" in sensitive); assertTrue("8.8.8.8" in sensitive)
    }
    @Test fun `expired sensitive exports are refused and partial files removed`() {
        val directory=Files.createTempDirectory("diagnostic-export").toFile()
        try {
            seed()
            val exporter=DiagnosticFileExporter(capture,directory,write = { file,text ->
                file.writeText(text); capture.stop()
            })
            assertFailsWith<IllegalStateException> { exporter.create(capture.snapshot(true),header) }
            assertTrue(directory.listFiles().orEmpty().isEmpty())
        } finally { directory.deleteRecursively() }
    }
    @Test fun `destination opt out invalidates export and stale cleanup does not erase a newer capture`() {
        val directory=Files.createTempDirectory("diagnostic-export").toFile()
        try {
            seed(); val exporter=DiagnosticFileExporter(capture,directory)
            val old=capture.snapshot(true); val oldFile=exporter.create(old,header)
            capture.setIncludeDestinations(false)
            assertFalse(capture.authorizes(old))
            exporter.clearSensitiveBefore(old.detailGeneration+1)
            assertFalse(oldFile.exists())
            capture.setIncludeDestinations(true)
            val trace=capture.begin(DiagnosticListener.WIFI,1,2,null)
            trace.event(DiagnosticPhase.RECEIVED); trace.destination("fresh.example")
            val newer=exporter.create(capture.snapshot(true),header)
            exporter.clearSensitiveBefore(old.detailGeneration+1)
            assertTrue(newer.exists())
        } finally { directory.deleteRecursively() }
    }
    @Test fun `large capture exports use complete private files instead of Binder text`() {
        val directory=Files.createTempDirectory("diagnostic-export").toFile()
        try {
            capture.start()
            repeat(4900) { n ->
                elapsed=n*50L
                val t=capture.begin(DiagnosticListener.USB,1,n.toLong(),null)
                t.event(DiagnosticPhase.DNS_END,DiagnosticFields(
                    exceptionClass="A".repeat(128), durationMs=123456789, addressCount=64, allowedCount=64, ipv4Count=32, ipv6Count=32,
                ))
            }
            val snapshot=capture.snapshot()
            val file=DiagnosticFileExporter(capture,directory).create(snapshot,header)
            assertTrue(file.length()>1_000_000)
            assertEquals(DiagnosticExport.render(snapshot,header),file.readText())
            assertTrue(file.canonicalPath.startsWith(directory.canonicalPath+File.separator))
        } finally { directory.deleteRecursively() }
    }
    @Test fun `startup cleanup leaves current process exports alone`() {
        val directory=Files.createTempDirectory("diagnostic-export").toFile()
        try {
            seed()
            val previous=DiagnosticFileExporter(capture,directory)
            val old=previous.create(capture.snapshot(),header)
            val current=DiagnosticFileExporter(capture,directory)
            val fresh=current.create(capture.snapshot(),header)
            current.cleanupOtherProcesses()
            assertFalse(old.exists()); assertTrue(fresh.exists())
        } finally { directory.deleteRecursively() }
    }
}
