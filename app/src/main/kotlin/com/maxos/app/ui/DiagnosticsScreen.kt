package com.maxos.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.maxos.app.core.DiagLog

/** Debug and staging builds: what the model and the phone did last. */
@Composable
fun DiagnosticsScreen(onBack: () -> Unit) {
    val lines by DiagLog.recent.collectAsStateWithLifecycle()
    val context = LocalContext.current
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), Arrangement.spacedBy(12.dp)) {
        ScreenHeader("Diagnostics", onBack)
        Note("Names, lengths and outcomes only: no speech, screen text or typed text.")
        Button(
            onClick = { context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Max diagnostics", lines.joinToString("\n"))) },
            enabled = lines.isNotEmpty()
        ) { Text("Copy") }
        if (lines.isEmpty()) Note("Nothing yet.")
        lines.asReversed().forEach { Text(it, style = TextStyle(fontFamily = JetBrainsMono, fontSize = 12.sp, color = MaxColors.textSecondary)) }
    }
}
