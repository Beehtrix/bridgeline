package com.wifiproxy.app.diagnostics

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
fun AdvancedLoggingControls() {
    val context=LocalContext.current
    val capture=remember { AdvancedDiagnostics.get(context) }
    val state by capture.state.collectAsStateWithLifecycle()
    Column(verticalArrangement=Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
            Text("Advanced logging",Modifier.weight(1f),style=MaterialTheme.typography.titleMedium)
            Switch(state.active,{ if (it) capture.start() else capture.stop() })
        }
        Text("Debug package only. Traces new connections, DNS, filter decisions and tunnel failures. Stops after 30 minutes; nothing is uploaded.",
            style=MaterialTheme.typography.bodySmall)
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
            Text("Include destination details",Modifier.weight(1f))
            Switch(state.includeDestinations,capture::setIncludeDestinations,enabled=state.active)
        }
        Text("Optional: collect requested hostnames and resolved IP addresses locally. Turning this off or ending capture clears those details. Exports are redacted unless you explicitly include them.",
            style=MaterialTheme.typography.bodySmall)
    }
}

@Composable
fun AdvancedDiagnosticsPanel() {
    val context=LocalContext.current
    val capture=remember { AdvancedDiagnostics.get(context) }
    val state by capture.state.collectAsStateWithLifecycle()
    val scope=rememberCoroutineScope()
    var confirmSensitive by remember { mutableStateOf(false) }
    var exporting by remember { mutableStateOf(false) }
    var exportError by remember { mutableStateOf<String?>(null) }
    fun export(include: Boolean) {
        exporting=true; exportError=null
        scope.launch {
            try { DiagnosticShare.share(context,include) }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { exportError="Export failed (${e.javaClass.simpleName})." }
            finally { exporting=false }
        }
    }
    Column(verticalArrangement=Arrangement.spacedBy(4.dp),modifier=Modifier.fillMaxWidth().padding(bottom=8.dp)) {
        Text(if (state.active) "Advanced capture running (30-minute limit)" else "Advanced capture stopped",
            style=MaterialTheme.typography.titleSmall)
        Text("Events ${state.events} · dropped ${state.dropped} · suppressed ${state.suppressed} · truncated ${state.truncated}",
            style=MaterialTheme.typography.bodySmall)
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            Button({ export(false) },enabled=!exporting && state.events>0) { Text("Export advanced log") }
            TextButton({ capture.clear() },enabled=!exporting && state.events>0) { Text("Clear") }
        }
        if (state.active && state.includeDestinations) {
            TextButton({ confirmSensitive=true },enabled=!exporting && state.events>0) { Text("Export with destination details…") }
        }
        if (!state.active && state.events==0) Text("Enable Advanced logging in Settings before reproducing the problem.",style=MaterialTheme.typography.bodySmall)
        exportError?.let { Text(it,color=MaterialTheme.colorScheme.error) }
    }
    if (confirmSensitive) AlertDialog(
        onDismissRequest={ confirmSensitive=false },
        title={ Text("Include destination details?") },
        text={ Text("This export includes captured hostnames and destination IP addresses. Shared or saved copies cannot be recalled.") },
        confirmButton={ TextButton({ confirmSensitive=false; export(true) }) { Text("Share with destinations") } },
        dismissButton={ TextButton({ confirmSensitive=false }) { Text("Cancel") } },
    )
}
