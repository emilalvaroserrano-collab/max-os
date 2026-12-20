package com.maxos.app.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.maxos.app.R
import com.maxos.app.core.AgentPhase
import com.maxos.app.core.AgentState
import com.maxos.app.overlay.phaseArgb

fun phaseLabel(s: AgentState): String = when {
    s.error != null -> s.error
    s.phase == AgentPhase.Idle -> "Tap the orb to talk"
    s.phase == AgentPhase.Connecting -> "Connecting…"
    s.phase == AgentPhase.Reconnecting -> "Reconnecting…"
    s.phase == AgentPhase.Ending -> "Ending…"
    s.muted -> "Muted"
    s.phase == AgentPhase.Listening -> "Listening"
    s.phase == AgentPhase.Thinking -> "Thinking"
    s.phase == AgentPhase.Speaking -> "Speaking"
    else -> ""
}

@Composable
fun OrbScreen(
    state: AgentState,
    onOrbTap: () -> Unit,
    onToggleMute: () -> Unit,
    onCamera: () -> Unit,
    onAnswer: (id: String, approved: Boolean) -> Unit,
    phoneControlOn: Boolean,
    wakeWordOn: Boolean,
    onWakeWordOn: () -> Unit,
    onOpenSettings: () -> Unit,
    onChangeKey: () -> Unit,
    modifier: Modifier = Modifier
) {
    val color by animateColorAsState(Color(phaseArgb(state.phase)), label = "orbColor")
    val level by animateFloatAsState(state.level, label = "orbLevel")
    val label = phaseLabel(state)

    Column(
        modifier.fillMaxSize().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Box(Modifier.fillMaxWidth()) {
            Text(
                if (state.phase == AgentPhase.Idle && wakeWordOn && state.error == null) "Say \"Hey Max\" or tap the orb" else label,
                Modifier.align(Alignment.Center).padding(horizontal = 56.dp),
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center
            )
            SettingsIcon(onOpenSettings, Modifier.align(Alignment.CenterEnd))
        }

        Box(Modifier.size(260.dp), contentAlignment = Alignment.Center) {
            Canvas(
                Modifier
                    .fillMaxSize()
                    .semantics { contentDescription = if (state.active) "Stop session" else "Start session" }
                    .clickable(onClick = onOrbTap)
            ) {
                val base = size.minDimension * 0.30f
                drawCircle(color.copy(alpha = 0.18f), radius = base * (1.45f + level * 0.5f))
                drawCircle(color.copy(alpha = 0.35f), radius = base * (1.2f + level * 0.35f))
                drawCircle(color, radius = base * (1f + level * 0.2f))
            }
        }

        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (state.userLine.isNotBlank()) {
                Text(state.userLine, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
            }
            state.captions.forEach {
                Text(it, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
            }
            // With phone control on, the floating card asks instead.
            state.confirmation?.takeIf { !phoneControlOn }?.let { c ->
                Text(c.question, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedButton(onClick = { onAnswer(c.id, false) }) { Text("Cancel") }
                    Button(onClick = { onAnswer(c.id, true) }) { Text("Approve") }
                }
            }
            if (state.active) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedButton(onClick = onToggleMute) { Text(if (state.muted) "Unmute" else "Mute") }
                    OutlinedButton(onClick = onCamera) { Text("Camera") }
                }
            } else {
                if (!phoneControlOn) {
                    Text("Phone control is off, so Max can talk but not act.", style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
                    Button(onClick = onOpenSettings) { Text("Set up phone control") }
                }
                if (!wakeWordOn) {
                    TextButton(onClick = onWakeWordOn) { Text("Turn on \"Hey Max\"") }
                }
                if (state.error?.contains("key", ignoreCase = true) == true) {
                    Button(onClick = onChangeKey) { Text("Change API key") }
                }
            }
        }
    }
}

@Composable
fun SettingsIcon(onClick: () -> Unit, modifier: Modifier = Modifier) {
    IconButton(onClick = onClick, modifier = modifier) {
        Icon(painterResource(R.drawable.ic_settings), contentDescription = "Settings")
    }
}
