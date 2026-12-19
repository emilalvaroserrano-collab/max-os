package com.maxos.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp

@Composable
fun SetupScreen(
    hasKey: Boolean,
    hasMic: Boolean,
    hasNotifications: Boolean,
    onSaveKey: (String) -> Unit,
    onRequestPermissions: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    var key by remember { mutableStateOf("") }
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text("Set up Max OS", style = MaterialTheme.typography.headlineMedium)
        Text(
            "Max OS streams your voice to Google's Gemini Live API while a session is running. " +
                "Sessions start only when you tap the orb and end on goodbye or after 2 minutes of silence. " +
                "If you turn on phone control, text from the screens it works on is sent too, and single screenshots when it needs to look. " +
                "Banking, wallet and health apps are never read. " +
                "Use a paid-tier key: free-tier data may be used to improve Google products.",
            style = MaterialTheme.typography.bodyMedium
        )

        Text(if (hasKey) "✓ API key saved" else "1. Gemini API key", style = MaterialTheme.typography.titleMedium)
        if (!hasKey) {
            OutlinedTextField(
                value = key,
                onValueChange = { key = it },
                label = { Text("API key") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth()
            )
            Text("Stored encrypted on this device and sent only as a request header.", style = MaterialTheme.typography.bodySmall)
            Button(onClick = { onSaveKey(key) }, enabled = key.isNotBlank()) { Text("Save key") }
        }

        val permsDone = hasMic && hasNotifications
        Text(if (permsDone) "✓ Permissions granted" else "2. Permissions", style = MaterialTheme.typography.titleMedium)
        if (!permsDone) {
            Row { Text("Microphone ${if (hasMic) "✓" else "needed"}  ·  Notifications ${if (hasNotifications) "✓" else "needed"}") }
            Text("The microphone is used only during a session, with a visible notification.", style = MaterialTheme.typography.bodySmall)
            Button(onClick = onRequestPermissions) { Text("Grant permissions") }
        }
        TextButton(onClick = onOpenSettings) { Text("Settings and phone control") }
    }
}
