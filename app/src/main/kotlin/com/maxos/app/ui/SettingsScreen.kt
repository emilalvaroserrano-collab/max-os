package com.maxos.app.ui

import android.os.Build
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.maxos.app.audio.AudioEngine
import com.maxos.app.storage.ControlMode
import com.maxos.app.storage.MemoryStore
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(
    controlMode: ControlMode,
    onControlModeChange: (ControlMode) -> Unit,
    wakeWordOn: Boolean,
    onWakeWordChange: (Boolean) -> Unit,
    memory: MemoryStore,
    voiceGain: Float,
    onVoiceGainChange: (Float) -> Unit,
    hasMic: Boolean,
    hasNotifications: Boolean,
    phoneControlOn: Boolean,
    onRequestPermissions: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onOpenUsage: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    var confirmAutonomous by remember { mutableStateOf(false) }

    if (confirmAutonomous) {
        AlertDialog(
            onDismissRequest = { confirmAutonomous = false },
            title = { Text("Give Max full control?") },
            text = {
                Text(
                    "Max will call people, send messages, make payments, delete things and type passwords without asking first. A misread screen or a trick message could cause a mistake. " +
                        "Max still asks before messaging or calling a number you don't know, or sending a code. " +
                        "Hard blocks still apply: enabling accessibility or granting permissions, changing Max OS settings, " +
                        "blind taps on secure screens, and passwords the model invented."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmAutonomous = false
                        onControlModeChange(ControlMode.AUTONOMOUS)
                    }
                ) { Text("Give full control") }
            },
            dismissButton = {
                TextButton(onClick = { confirmAutonomous = false }) { Text("Keep asking") }
            }
        )
    }

    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Text("Settings", style = MaterialTheme.typography.headlineMedium)
            TextButton(onClick = onBack) { Text("Done") }
        }

        Text("Agent control", style = MaterialTheme.typography.titleMedium)
        ControlOption(
            title = "Approval layer (recommended)",
            description = "Max asks before calling, sending messages, making payments, deleting things, changing account settings or typing passwords. Payments also need an on-screen Approve tap.",
            selected = controlMode == ControlMode.APPROVAL,
            onClick = { onControlModeChange(ControlMode.APPROVAL) }
        )
        ControlOption(
            title = "Full control / autonomous",
            description = "Max acts without asking. Use this when you trust the current task and want it to run end to end.",
            selected = controlMode == ControlMode.AUTONOMOUS,
            onClick = { if (controlMode != ControlMode.AUTONOMOUS) confirmAutonomous = true }
        )
        Text(
            "Hard blocks always stay on, even in full control: accessibility and permission changes, Max OS settings, " +
                "blind taps on protected screens, and secrets the model invented.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        HorizontalDivider()
        SwitchRow("Wake word", wakeWordOn, onWakeWordChange)
        Text(
            "Say \"Hey Max\" or \"Hey Maxie\" to start talking, even from another app. Just \"Max\" works too, at the start of a sentence. " +
                "This happens on your phone; nothing is sent to Google until it hears the name. " +
                "This keeps the microphone on and uses some battery. After restarting the phone, open Max OS once to turn it back on.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        HorizontalDivider()
        MemorySection(memory)

        HorizontalDivider()
        Text("Voice loudness", style = MaterialTheme.typography.titleMedium)
        Slider(
            value = voiceGain,
            onValueChange = onVoiceGainChange,
            valueRange = 1f..AudioEngine.MAX_GAIN,
            modifier = Modifier.semantics { contentDescription = "Voice loudness" }
        )
        Text(
            "${(voiceGain * 100).roundToInt()}% of normal. Max uses the loudspeaker, or your headset when one is connected. " +
                "The phone's volume buttons also work during a session. Very high settings can sound rough.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        HorizontalDivider()
        Text("Permissions", style = MaterialTheme.typography.titleMedium)
        PermissionRow(
            name = "Microphone",
            granted = hasMic,
            detail = "Used during a session, and for the wake word if that's on.",
            onGrant = onRequestPermissions
        )
        PermissionRow(
            name = "Notifications",
            granted = hasNotifications,
            detail = "Shows the ongoing session notification and Stop action.",
            onGrant = onRequestPermissions
        )
        Text(
            "If the system stops showing the permission prompt, open App info and allow Microphone and Notifications there.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        OutlinedButton(onClick = onOpenAppSettings) { Text("Open App info") }

        HorizontalDivider()
        ConnectionsSection(onOpenAppSettings)

        HorizontalDivider()
        Text("Phone control: ${if (phoneControlOn) "on ✓" else "off"}", style = MaterialTheme.typography.titleMedium)
        if (phoneControlOn) {
            Text("Max can read the screen and tap, type and scroll while you talk.", style = MaterialTheme.typography.bodyMedium)
            OutlinedButton(onClick = onOpenAccessibilitySettings) { Text("Open Accessibility settings") }
        } else {
            Text("Follow these steps once. This page updates by itself when it's on.", style = MaterialTheme.typography.bodyMedium)
            GuideStep(
                number = 1,
                text = "Open Accessibility. Find Max OS, usually under \"Downloaded apps\" or \"Installed apps\", and tap it.",
                button = "Open Accessibility settings",
                onClick = onOpenAccessibilitySettings
            )
            GuideStep(number = 2, text = "Turn the Max OS switch on, then tap Allow. If it worked, you're done.")
            if (Build.VERSION.SDK_INT >= 33) {
                GuideStep(
                    number = 3,
                    text = "Only if Android says \"Restricted setting\": close that message, open App info, tap ⋮ in the top corner, " +
                        "choose \"Allow restricted settings\", then repeat steps 1 and 2. The ⋮ option appears only after you've tried step 2.",
                    button = "Open App info",
                    onClick = onOpenAppSettings
                )
            }
        }

        HorizontalDivider()
        Text("Usage and API key", style = MaterialTheme.typography.titleMedium)
        Text(
            "See today's and this month's estimated cost, or remove the API key from this device.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        OutlinedButton(onClick = onOpenUsage) { Text("Open usage and API key") }
    }
}

@Composable
private fun ControlOption(
    title: String,
    description: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected = selected, onClick = null)
        Column(Modifier.padding(start = 8.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(
                description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun PermissionRow(
    name: String,
    granted: Boolean,
    detail: String,
    onGrant: () -> Unit
) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text("$name: ${if (granted) "granted ✓" else "needed"}", style = MaterialTheme.typography.titleSmall)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (!granted) {
            Button(onClick = onGrant) { Text("Grant") }
        }
    }
}

@Composable
private fun GuideStep(number: Int, text: String, button: String? = null, onClick: () -> Unit = {}) {
    Row(Modifier.fillMaxWidth()) {
        Text("$number", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
        Column(Modifier.padding(start = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(text, style = MaterialTheme.typography.bodyMedium)
            if (button != null) Button(onClick = onClick) { Text(button) }
        }
    }
}

@Composable
private fun SwitchRow(title: String, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        Switch(checked = on, onCheckedChange = onChange, modifier = Modifier.semantics { contentDescription = title })
    }
}

@Composable
private fun MemorySection(memory: MemoryStore) {
    var on by remember { mutableStateOf(memory.enabled) }
    var facts by remember { mutableStateOf(memory.facts) }
    var confirmClear by remember { mutableStateOf(false) }

    SwitchRow("Memory", on) {
        memory.enabled = it
        on = it
    }
    Text(
        "Max remembers facts you share and your last conversation. It's stored encrypted on this phone and sent to Gemini when you talk, " +
            "so Max can use it. Passwords, codes and card numbers are left out. While the phone is locked, Max doesn't use it.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    if (facts.isEmpty()) {
        Text("Nothing saved yet. Try \"Max, remember that I like window seats.\"", style = MaterialTheme.typography.bodyMedium)
    }
    facts.forEach { fact ->
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Text(fact.text, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            TextButton(
                onClick = {
                    memory.forget(fact.id)
                    facts = memory.facts
                }
            ) { Text("Forget") }
        }
    }
    OutlinedButton(onClick = { confirmClear = true }) { Text("Clear all memory") }
    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Clear all memory?") },
            text = { Text("This deletes every saved fact and your recent conversations from this phone.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        memory.forgetEverything()
                        facts = memory.facts
                        confirmClear = false
                    }
                ) { Text("Clear") }
            },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Cancel") } }
        )
    }
}
