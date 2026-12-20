package com.maxos.app.ui

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.maxos.app.R
import com.maxos.app.core.AgentPhase
import com.maxos.app.core.AgentState
import com.maxos.app.core.PendingConfirmation
import java.time.LocalTime

/** The status pill. */
fun statusLabel(name: String, s: AgentState): String = when {
    s.phase == AgentPhase.Connecting -> "Connecting…"
    s.phase == AgentPhase.Reconnecting -> "Reconnecting…"
    s.phase == AgentPhase.Ending -> "Ending…"
    !s.active -> "$name · Ready"
    s.phase == AgentPhase.Speaking -> "Speaking"
    s.workingIn != null -> "Working in ${s.workingIn}"
    s.muted -> "Muted"
    s.phase == AgentPhase.Thinking -> "Thinking…"
    else -> "Listening…"
}

private fun greeting(hour: Int) = when (hour) {
    in 5..10 -> "Magandang umaga."
    in 11..12 -> "Magandang tanghali."
    in 13..17 -> "Magandang hapon."
    else -> "Magandang gabi."
}

/** Where the orb is on screen, so the splash can shrink into it. */
object HomeOrb {
    var center: Offset? = null
}

@Composable
fun OrbScreen(
    name: String,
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
    var captions by rememberSaveable { mutableStateOf(true) }
    Column(modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 8.dp)) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Wordmark()
            Box(Modifier.weight(1f), Alignment.CenterEnd) { StatusPill(statusLabel(name, state)) }
            IconButton(onClick = onOpenSettings) { Icon(painterResource(R.drawable.ic_settings), "Settings", tint = MaxColors.textSecondary) }
        }
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
            Arrangement.spacedBy(20.dp, Alignment.CenterVertically),
            Alignment.CenterHorizontally
        ) {
            if (!state.active) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(remember { greeting(LocalTime.now().hour) }, style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
                    Text(
                        if (wakeWordOn) "Say \"Hey Max\", or tap the orb." else "Tap the orb and just talk.",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaxColors.textSecondary,
                        textAlign = TextAlign.Center
                    )
                }
            }
            Orb(name, state, onOrbTap)
            state.error?.let { Text(it, style = MaterialTheme.typography.bodyLarge, color = MaxColors.error, textAlign = TextAlign.Center) }
            if (state.active) {
                if (captions) Captions(name, state)
                // With phone control on, the floating card asks instead.
                state.confirmation?.takeIf { !phoneControlOn }?.let { ConfirmCard(name, it, onAnswer) }
            } else {
                Text(if (state.error == null) "Tap to talk" else "Tap to try again", style = MaterialTheme.typography.bodyMedium, color = MaxColors.textSecondary)
                if (state.error?.contains("key", ignoreCase = true) == true) OutlinedButton(onClick = onChangeKey) { Text("Change service key") }
                if (!phoneControlOn) SetupHint(onOpenSettings)
                if (!wakeWordOn) TextButton(onClick = onWakeWordOn) { Text("Turn on \"Hey Max\"") }
                if (phoneControlOn && state.error == null) TrySaying()
            }
        }
        if (state.active) {
            Row(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                BarButton(R.drawable.ic_captions, "Captions", captions, Modifier.weight(1f)) { captions = !captions }
                BarButton(if (state.muted) R.drawable.ic_mic_off else R.drawable.ic_mic, if (state.muted) "Unmute" else "Mute", state.muted, Modifier.weight(1f), onToggleMute)
                BarButton(R.drawable.ic_camera, "Camera", false, Modifier.weight(1f), onCamera)
            }
        }
    }
}

@Composable
private fun StatusPill(label: String, modifier: Modifier = Modifier) {
    Row(
        modifier.background(MaxColors.surface, CircleShape).border(Hairline, CircleShape).padding(horizontal = 12.dp, vertical = 7.dp),
        Arrangement.spacedBy(8.dp),
        Alignment.CenterVertically
    ) {
        Box(Modifier.size(6.dp).background(MaxColors.ember, CircleShape))
        Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun Orb(name: String, state: AgentState, onTap: () -> Unit) {
    val level by animateFloatAsState(state.level, label = "level")
    val breath by rememberInfiniteTransition(label = "breath").animateFloat(0f, 1f, infiniteRepeatable(tween(2_800), RepeatMode.Reverse), label = "breath")
    val glow by animateFloatAsState(
        if (state.error != null) {
            0.1f
        } else if (state.active) {
            0.45f
        } else {
            0.25f
        },
        label = "glow"
    )
    Canvas(
        Modifier
            .size(260.dp)
            .onGloballyPositioned { HomeOrb.center = it.boundsInWindow().center }
            .semantics { contentDescription = if (state.active) "Stop talking to $name" else "Talk to $name" }
            .clickable(interactionSource = null, indication = null, role = Role.Button, onClick = onTap)
    ) {
        val r = size.minDimension * 0.29f * (1f + level * 0.10f + breath * 0.015f)
        val outer = size.minDimension / 2
        drawCircle(Brush.radialGradient(listOf(MaxColors.ember.copy(alpha = glow), MaxColors.rose.copy(alpha = glow * 0.3f), MaxColors.ember.copy(alpha = 0f)), center, outer), outer)
        emberOrb(center, r)
        val ring = ringBrush(center)
        drawCircle(ring, r * 1.17f + level * 14.dp.toPx(), alpha = 0.8f, style = Stroke(1.5.dp.toPx()))
        drawCircle(ring, r * 1.36f + level * 24.dp.toPx(), alpha = if (state.active) 0.4f else 0.2f, style = Stroke(1.dp.toPx()))
    }
}

@Composable
private fun Captions(name: String, state: AgentState) {
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
        if (state.userLine.isNotBlank()) {
            Text(
                state.userLine.trim(),
                Modifier.background(MaxColors.surface, CardShape).border(Hairline, CardShape).padding(horizontal = 14.dp, vertical = 10.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = MaxColors.textSecondary
            )
        }
        if (state.captions.isNotEmpty()) {
            Text(
                buildAnnotatedString {
                    withStyle(SpanStyle(color = MaxColors.ember)) { append("$name  ") }
                    append(state.captions.joinToString(" "))
                },
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun ConfirmCard(name: String, c: PendingConfirmation, onAnswer: (String, Boolean) -> Unit) {
    Column(
        Modifier.fillMaxWidth().background(MaxColors.menu, CardShape).border(1.dp, MaxColors.ember, CardShape).padding(16.dp),
        Arrangement.spacedBy(12.dp)
    ) {
        Text("$name needs your OK", style = MaterialTheme.typography.labelMedium, color = MaxColors.ember)
        Text(c.question, style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(onClick = { onAnswer(c.id, false) }, Modifier.weight(1f)) { Text("Cancel") }
            Button(onClick = { onAnswer(c.id, true) }, Modifier.weight(1f)) { Text("Approve") }
        }
    }
}

@Composable
private fun SetupHint(onOpenSettings: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            "Phone control is off, so Max can talk but can't use your apps.",
            Modifier.widthIn(max = 300.dp),
            style = MaterialTheme.typography.bodySmall,
            color = MaxColors.textSecondary,
            textAlign = TextAlign.Center
        )
        Button(onClick = onOpenSettings) { Text("Set up phone control") }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TrySaying() {
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) {
        Text("TRY SAYING", style = MaterialTheme.typography.labelSmall, color = MaxColors.textTertiary)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("I-on ang Wi-Fi", "Search YouTube for lofi", "Text Kim: pauwi na ako").forEach {
                Text(it, Modifier.background(MaxColors.surface, CircleShape).border(Hairline, CircleShape).padding(horizontal = 12.dp, vertical = 8.dp), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Preview
@Composable
private fun ReadyPreview() = MaxTheme {
    OrbScreen("Kiara", AgentState(), {}, {}, {}, { _, _ -> }, true, false, {}, {}, {})
}

@Preview
@Composable
private fun WorkingPreview() = MaxTheme {
    val s = AgentState(AgentPhase.Listening, workingIn = "WhatsApp", userLine = "Text Kim: pauwi na ako", captions = listOf("Sige, opening WhatsApp."), confirmation = PendingConfirmation("c1", "Send \"pauwi na ako\" to Kim?"))
    OrbScreen("Kiara", s, {}, {}, {}, { _, _ -> }, false, false, {}, {}, {})
}
