package com.wifiproxy.app.diagnostics

import java.io.File
import java.nio.file.Files
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.test.*

class DiagnosticStartupTest {
    @Test fun `diagnostic process startup initializes cleanup before any Home navigation`() {
        val root = if (File("src/diagnostics/AndroidManifest.xml").exists()) File(".") else File("app")
        val document = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
            .newDocumentBuilder().parse(File(root, "src/diagnostics/AndroidManifest.xml"))
        val application = document.getElementsByTagName("application").item(0)
        val name = application.attributes.getNamedItemNS("http://schemas.android.com/apk/res/android", "name")
        assertEquals(".diagnostics.DiagnosticsApplication", name?.nodeValue,
            "Home-only launches must initialize diagnostics through Application.onCreate")
        val startup = File(root, "src/diagnostics/kotlin/com/wifiproxy/app/diagnostics/DiagnosticsApplication.kt").readText()
        assertTrue("override fun onCreate()" in startup)
        assertTrue("AdvancedDiagnostics.get(this)" in startup)
    }

    @Test fun `new process startup removes previous sensitive exports with capture disabled`() {
        val directory = Files.createTempDirectory("diagnostic-cold-start").toFile()
        try {
            val oldCapture = AdvancedCapture({ 0L }, { 0L })
            oldCapture.start()
            oldCapture.setIncludeDestinations(true)
            val oldFile = DiagnosticFileExporter(oldCapture, directory).create(
                oldCapture.snapshot(true), DiagnosticExportHeader("test", "test", "diagnostics"))
            val newCapture = AdvancedCapture({ 0L }, { 0L })
            DiagnosticFileExporter(newCapture, directory).cleanupOtherProcesses()
            assertFalse(oldFile.exists())
            assertFalse(newCapture.isActive())
            assertFalse(newCapture.state.value.includeDestinations)
        } finally {
            directory.deleteRecursively()
        }
    }
}
