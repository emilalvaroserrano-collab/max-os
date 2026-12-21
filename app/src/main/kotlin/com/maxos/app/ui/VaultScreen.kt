package com.maxos.app.ui

import android.app.Activity
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.view.WindowManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.maxos.app.storage.Imported
import com.maxos.app.storage.Vault
import com.maxos.app.storage.importCsv
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Saved labels and CSV import. Screenshots are blocked while it is open. */
@Composable
fun VaultScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val vault = remember { Vault.open(context, VaultPromptActivity.gate(context)) }
    val scope = rememberCoroutineScope()
    var labels by remember { mutableStateOf(emptyList<String>()) }
    var message by remember { mutableStateOf<String?>(null) }
    var imported by remember { mutableStateOf<Uri?>(null) }
    var busy by remember { mutableStateOf(false) }
    LaunchedEffect(message) { labels = withContext(Dispatchers.IO) { vault.labels() } }
    DisposableEffect(context) {
        val window = (context as? Activity)?.window
        window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        imported = null
        scope.launch {
            val result = withContext(Dispatchers.IO) { vault.importFrom(context, uri) }
            message = result.message
            imported = uri.takeIf { result.added != null }
            busy = false
        }
    }
    Column(Modifier.fillMaxSize().readableWidth().verticalScroll(rememberScrollState()).padding(16.dp)) {
        Text("Max Vault", style = MaterialTheme.typography.headlineSmall)
        Text("Saved passwords stay encrypted on this phone. Max never says them or sends them to a model.", style = MaterialTheme.typography.bodyMedium)
        Text("Saved (${labels.size}): ${labels.take(20).joinToString(", ")}", style = MaterialTheme.typography.bodyMedium)
        Note("Import a password CSV exported from Chrome, Bitwarden, 1Password or LastPass. Delete the CSV after importing; anyone who opens it can read every password.")
        Button(onClick = { picker.launch(CSV_TYPES) }, enabled = !busy, modifier = Modifier.padding(top = 12.dp)) { Text("Import CSV") }
        message?.let { Text(it, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 12.dp)) }
        imported?.let { uri ->
            OutlinedButton(onClick = {
                scope.launch {
                    val gone = withContext(Dispatchers.IO) { runCatching { DocumentsContract.deleteDocument(context.contentResolver, uri) }.getOrDefault(false) }
                    message = if (gone) "The CSV file was deleted." else "This app can't delete that file. Delete it yourself in Files."
                    imported = null
                }
            }) { Text("Delete the CSV file") }
        }
        TextButton(onClick = onBack) { Text("Back") }
    }
}

private suspend fun Vault.importFrom(context: Context, uri: Uri): Imported = try {
    context.contentResolver.openInputStream(uri)?.use { importCsv(it) } ?: Imported("Couldn't open that file.")
} catch (e: java.io.IOException) {
    Imported("Couldn't read that file.")
} catch (e: SecurityException) {
    Imported("Couldn't read that file.")
}

private val CSV_TYPES = arrayOf("text/csv", "text/comma-separated-values", "application/csv", "text/plain", "application/vnd.ms-excel")

@Composable
private fun Note(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 12.dp))
}
