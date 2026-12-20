package com.maxos.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** Provider settings live in OpenCode in Termux. Max only stores its server password. */
@Composable
fun BrainsScreen(onBack: () -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        Text("Brains", style = MaterialTheme.typography.headlineSmall)
        Text(
            "Operator, Vision, Studio and Coding models come from OpenCode running in Termux. " +
                "Provider keys stay in OpenCode. Only free models are approved by default; " +
                "a paid model is used only after you tick it here.",
            style = MaterialTheme.typography.bodyMedium
        )
        Text("Voice always uses the built-in live model and this app's own service key.", style = MaterialTheme.typography.bodyMedium)
        TextButton(onClick = onBack) { Text("Back") }
    }
}
