package com.maxos.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.maxos.app.providers.Model
import com.maxos.app.providers.ModelRef
import com.maxos.app.providers.ModelRouter
import com.maxos.app.providers.OkHttpTransport
import com.maxos.app.providers.Provider
import com.maxos.app.providers.ProviderSettings
import com.maxos.app.providers.Providers
import com.maxos.app.providers.Role
import java.util.Locale
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient

/** Settings › AI Providers: keys, addresses, model lists, a model per role, and the privacy limits. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun ProvidersScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val settings = remember { ProviderSettings.open(context) }
    val router = remember { ModelRouter(settings, OkHttpTransport(OkHttpClient())) }
    val scope = rememberCoroutineScope()
    var version by remember { mutableIntStateOf(0) }
    var open by remember { mutableStateOf<Provider?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var picking by remember { mutableStateOf<String?>(null) }
    val refresh = { version++ }

    Column(Modifier.fillMaxSize().readableWidth().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text("AI Providers", style = MaterialTheme.typography.headlineSmall)
        version.let { }
        Section("Limits") {
            SwitchRow("Free models only", settings.freeOnly) {
                settings.freeOnly = it
                refresh()
            }
            SwitchRow("Private models only", settings.privateOnly) {
                settings.privateOnly = it
                refresh()
            }
            Note("Free only uses models whose provider lists them as free, or your own servers. Private only uses servers on your own network, and turns off the built-in model and image making.")
        }
        Section("Live voice") {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Providers.all.filter { it.realtime }.forEach { p ->
                    FilterChip(selected = settings.voiceProvider == p.id, onClick = {
                        settings.voiceProvider = p.id
                        settings.voiceModel = null
                        refresh()
                    }, label = { Text(p.name) })
                }
            }
            LinkRow("Voice model", settings.voiceModel ?: "Default") { picking = "voice" }
            Note(if (settings.voiceReady()) "Ready." else "Add a key or address for this provider below.")
        }
        Section("Model for each job") {
            Role.entries.forEach { role ->
                LinkRow(role.label, settings.choice(role)?.let { "${Providers.find(it.provider)?.name}: ${it.model}" } ?: "Built-in") { picking = role.key }
            }
            Note("A job with no model uses the Fallback, then the built-in model when the limits allow it.")
        }
        Section("Providers") {
            Providers.all.forEach { p ->
                val state = when {
                    settings.usable(p) -> "Ready · ${settings.models(p.id).size} models"
                    p.needsKey && settings.key(p.id) == null -> "No key"
                    else -> "No address"
                }
                LinkRow(p.name, state) { open = p }
            }
        }
        Section("Usage on this phone") {
            val used = settings.usage()
            if (used.isEmpty()) Note("Nothing used yet.")
            used.forEach { (ref, s) -> Note("$ref · ${s.requests} requests · ${s.inputTokens + s.outputTokens} tokens · about ${String.format(Locale.US, "$%.4f", s.usd)}") }
            if (used.isNotEmpty()) {
                TextButton(onClick = {
                    settings.clearUsage()
                    refresh()
                }) { Text("Clear usage") }
            }
        }
        message?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
        TextButton(onClick = onBack) { Text("Back") }
    }

    open?.let { p ->
        ProviderDialog(p, settings, onDismiss = {
            open = null
            refresh()
        }) {
            scope.launch {
                message = try {
                    "${p.name}: connected, ${router.discover(p).size} models."
                } catch (e: Exception) {
                    "${p.name}: ${e.message}"
                }
                refresh()
            }
        }
    }
    picking?.let { what ->
        ModelPicker(
            models = Providers.all.flatMap { p -> settings.models(p.id).map { p to it } }
                .filter { (p, m) -> if (what == "voice") p.id == settings.voiceProvider && (m.live || p.private) else !m.live },
            onDismiss = { picking = null },
            onClear = {
                if (what == "voice") settings.voiceModel = null else settings.choose(Role.entries.first { it.key == what }, null)
                picking = null
                refresh()
            }
        ) { p, m ->
            if (what == "voice") settings.voiceModel = m.id else settings.choose(Role.entries.first { it.key == what }, ModelRef(p.id, m.id))
            picking = null
            refresh()
        }
    }
}

@Composable
private fun ProviderDialog(p: Provider, settings: ProviderSettings, onDismiss: () -> Unit, onTest: () -> Unit) {
    var key by remember { mutableStateOf("") }
    var url by remember { mutableStateOf(settings.baseUrl(p)) }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(p.name) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(url, { url = it }, label = { Text("Address") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                if (p.hint.isNotEmpty()) Note(p.hint)
                OutlinedTextField(
                    key,
                    { key = it },
                    label = { Text(if (settings.key(p.id) == null) "Service key" else "Service key (saved; type to replace)") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth()
                )
                Note("Stored encrypted on this phone and sent only to this address.")
                if (settings.key(p.id) != null) {
                    TextButton(onClick = {
                        settings.setKey(p.id, null)
                        onDismiss()
                    }) { Text("Remove key") }
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                settings.setBaseUrl(p.id, url.takeIf { it.trim() != p.baseUrl })
                if (key.isNotBlank()) settings.setKey(p.id, key)
                onTest()
                onDismiss()
            }) { Text("Save and test") }
        },
        dismissButton = { OutlinedButton(onClick = onDismiss) { Text("Close") } }
    )
}

@Composable
private fun ModelPicker(models: List<Pair<Provider, Model>>, onDismiss: () -> Unit, onClear: () -> Unit, onPick: (Provider, Model) -> Unit) {
    var query by remember { mutableStateOf("") }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Choose a model") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                OutlinedTextField(query, { query = it }, label = { Text("Search") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                val shown = models.filter { (p, m) -> query.isBlank() || listOf(p.name, m.id, m.name).any { it.contains(query.trim(), ignoreCase = true) } }.take(MAX_SHOWN)
                if (shown.isEmpty()) Note("No models. Open a provider and tap Save and test to load its list.")
                shown.forEach { (p, m) ->
                    val tags = listOfNotNull("free".takeIf { m.free }, "vision".takeIf { m.vision == true }, "tools".takeIf { m.tools == true }, m.context?.let { "${it / 1000}k" })
                    Text("${p.name} · ${m.name}" + tags.joinToString(", ", " (", ")").takeIf { tags.isNotEmpty() }.orEmpty(), Modifier.fillMaxWidth().clickable { onPick(p, m) }.padding(vertical = 10.dp))
                }
            }
        },
        confirmButton = { TextButton(onClick = onClear) { Text("Use default") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )
}

private const val MAX_SHOWN = 80
