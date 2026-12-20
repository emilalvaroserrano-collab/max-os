package com.maxos.app.ui

import android.os.Build
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.maxos.app.BuildConfig
import com.maxos.app.R
import com.maxos.app.audio.AudioEngine
import com.maxos.app.storage.ControlMode
import com.maxos.app.storage.ThinkingStyle
import com.maxos.app.voice.Voice
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(
    scroll: ScrollState,
    voice: Voice,
    sessionActive: Boolean,
    onVoiceChange: (Voice) -> Unit,
    thinkingStyle: ThinkingStyle,
    onThinkingStyleChange: (ThinkingStyle) -> Unit,
    hasKey: Boolean,
    onOpenNotes: () -> Unit,
    onOpenAbout: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    controlMode: ControlMode,
    onControlModeChange: (ControlMode) -> Unit,
    wakeWordOn: Boolean,
    onWakeWordChange: (Boolean) -> Unit,
    noteCount: Int,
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
    powerInputOn: Boolean,
    onPowerInputChange: (Boolean) -> Unit,
    diagLowThinkingOn: Boolean,
    onDiagLowThinkingChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    var confirmAutonomous by remember { mutableStateOf(false) }

    if (confirmAutonomous) {
        AlertDialog(
            onDismissRequest = { confirmAutonomous = false },
            title = { Text("Give ${voice.displayName} full control?") },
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
        modifier.fillMaxSize().verticalScroll(scroll).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        ScreenHeader("Settings", onBack)

        Section("Voice & language") {
            VoicePicker(voice, sessionActive, onVoiceChange)
            Text("Loudness", style = MaterialTheme.typography.bodyLarge)
            Slider(
                value = voiceGain,
                onValueChange = onVoiceGainChange,
                valueRange = 1f..AudioEngine.MAX_GAIN,
                modifier = Modifier.semantics { contentDescription = "Voice loudness" }
            )
            Note("${(voiceGain * 100).roundToInt()}% of normal, through the loudspeaker or your headset. Very high settings can sound rough.")
            SwitchRow("\"Hey Max\"", wakeWordOn, onWakeWordChange)
            Note(
                "Say \"Hey Max\" or \"Hey Maxie\" to start talking, even from another app. Just \"Max\" works too, at the start of a sentence. " +
                    "The name is recognized on this phone; nothing is sent anywhere until then. It keeps the microphone on and uses some battery. " +
                    "After restarting the phone, open Max once to turn it back on."
            )
        }

        Section("Thinking") { ThinkingPicker(thinkingStyle, onThinkingStyleChange) }

        Section("Max remembers") {
            LinkRow("Notes", if (noteCount == 0) "None yet" else "$noteCount", onOpenNotes)
        }

        Section("Safety") {
            ControlOption(
                title = "Ask me first (recommended)",
                description = "Max asks before calling, sending messages, making payments, deleting things, changing account settings or typing passwords. Payments also need an on-screen Approve tap.",
                selected = controlMode == ControlMode.APPROVAL,
                onClick = { onControlModeChange(ControlMode.APPROVAL) }
            )
            ControlOption(
                title = "Full control",
                description = "Max acts without asking. Use this when you trust the current task and want it to run end to end.",
                selected = controlMode == ControlMode.AUTONOMOUS,
                onClick = { if (controlMode != ControlMode.AUTONOMOUS) confirmAutonomous = true }
            )
            Note(
                "Some things stay blocked even in full control: accessibility and permission changes, Max's own settings, " +
                    "blind taps on protected screens, and made-up passwords."
            )
        }

        Section("Phone control") {
            Text(if (phoneControlOn) "On" else "Off", style = MaterialTheme.typography.titleMedium, color = if (phoneControlOn) MaxColors.ember else MaxColors.text)
            SwitchRow("Power input", powerInputOn, onPowerInputChange)
            Note(
                "For apps that ignore accessibility actions, Max can tap, swipe and type through a helper " +
                    "the user installs and starts (Shizuku). Off by default."
            )
            if (phoneControlOn) {
                Note("Max can read the screen and tap, type and scroll while you talk.")
                OutlinedButton(onClick = onOpenAccessibilitySettings) { Text("Open Accessibility settings") }
            } else {
                Note("Follow these steps once. This page updates by itself when it's on.")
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
        }

        Section("Permissions") {
            PermissionRow("Microphone", hasMic, "Used during a conversation, and for \"Hey Max\" if that's on.", onRequestPermissions)
            PermissionRow("Notifications", hasNotifications, "Shows when a conversation is running, with a Stop button.", onRequestPermissions)
            if (!hasMic || !hasNotifications) {
                Note("If Android stops asking, open App info and allow them there.")
                OutlinedButton(onClick = onOpenAppSettings) { Text("Open App info") }
            }
        }

        ConnectionsSection(onOpenAppSettings)

        Section("Account") {
            LinkRow("Service key", if (hasKey) "Saved on this phone" else "Not set", onOpenUsage)
            LinkRow("Usage", "", onOpenUsage)
        }

        if (BuildConfig.DIAG) {
            Section("Diagnostics") {
                LinkRow("What Max did last", "", onOpenDiagnostics)
                SwitchRow("LOW thinking", diagLowThinkingOn, onDiagLowThinkingChange)
                Note("Debug builds only: try the live model with LOW thinking instead of minimal.")
            }
        }

        Section("About") { LinkRow("About Max OS", "", onOpenAbout) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ThinkingPicker(style: ThinkingStyle, onChange: (ThinkingStyle) -> Unit) {
    var open by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(open, { open = it }) {
        DropdownAnchor("Thinking style", style.label, Modifier.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable))
        ExposedDropdownMenu(open, { open = false }, shape = CardShape, containerColor = MaxColors.menu, border = Hairline) {
            ThinkingStyle.entries.forEach { t ->
                DropdownMenuItem(
                    text = {
                        Column {
                            Text(t.label, style = MaterialTheme.typography.titleMedium)
                            Note(t.detail)
                        }
                    },
                    onClick = {
                        onChange(t)
                        open = false
                    },
                    modifier = Modifier.heightIn(min = 64.dp).semantics { selected = t == style },
                    trailingIcon = { if (t == style) Icon(painterResource(R.drawable.ic_check), null, tint = MaxColors.ember) }
                )
            }
        }
    }
    Note("How carefully Max plans longer phone tasks. Talking always stays quick.")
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
            Text(if (granted) "$name: on" else name, style = MaterialTheme.typography.titleSmall)
            Note(detail)
        }
        if (!granted) {
            Button(onClick = onGrant) { Text("Allow") }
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

@Preview(heightDp = 1800)
@Composable
private fun SettingsPreview() = MaxTheme {
    SettingsScreen(
        scroll = ScrollState(0),
        voice = Voice.SAPPHIRE,
        sessionActive = false,
        onVoiceChange = {},
        thinkingStyle = ThinkingStyle.QUICK,
        onThinkingStyleChange = {},
        hasKey = true,
        onOpenNotes = {},
        onOpenAbout = {},
        onOpenDiagnostics = {},
        controlMode = ControlMode.APPROVAL,
        onControlModeChange = {},
        wakeWordOn = true,
        onWakeWordChange = {},
        noteCount = 3,
        voiceGain = 1.5f,
        onVoiceGainChange = {},
        hasMic = true,
        hasNotifications = true,
        phoneControlOn = true,
        onRequestPermissions = {},
        onOpenAppSettings = {},
        onOpenAccessibilitySettings = {},
        onOpenUsage = {},
        onBack = {},
        powerInputOn = false,
        onPowerInputChange = {},
        diagLowThinkingOn = false,
        onDiagLowThinkingChange = {}
    )
}
