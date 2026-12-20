package com.maxos.app.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.maxos.app.access.MaxOsAccessibilityService
import com.maxos.app.core.AgentStateHolder
import com.maxos.app.service.MaxOsForegroundService
import com.maxos.app.storage.AgentSettings
import com.maxos.app.storage.ControlMode
import com.maxos.app.storage.MemoryStore
import com.maxos.app.storage.SecureApiKeyStore
import com.maxos.app.storage.UsageStore

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        volumeControlStream = AudioManager.STREAM_VOICE_CALL
        val keys = SecureApiKeyStore(this)
        setContent {
            MaterialTheme(colorScheme = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()) {
                Surface(Modifier.fillMaxSize()) { Box(Modifier.systemBarsPadding()) { Root(keys) } }
            }
        }
    }

    @Composable
    private fun Root(keys: SecureApiKeyStore) {
        var hasKey by remember { mutableStateOf(keys.get() != null) }
        var hasMic by remember { mutableStateOf(granted(Manifest.permission.RECORD_AUDIO)) }
        var hasNotif by remember { mutableStateOf(notificationsGranted()) }
        val state by AgentStateHolder.state.collectAsStateWithLifecycle()

        val phone by MaxOsAccessibilityService.instance.collectAsStateWithLifecycle()
        var showUsage by remember { mutableStateOf(false) }
        val usage = remember { UsageStore(this) }

        val settings = remember { AgentSettings(this) }
        var showSettings by remember { mutableStateOf(false) }
        var controlMode by remember { mutableStateOf(settings.controlMode) }
        val memory = remember { MemoryStore.open(this) }
        var wakeWordOn by remember { mutableStateOf(settings.wakeWord) }
        val setWakeWord = { on: Boolean ->
            settings.wakeWord = on
            wakeWordOn = on
            MaxOsForegroundService.applyWakeSetting(this)
        }
        var voiceGain by remember { mutableStateOf(settings.voiceGain) }

        // The user comes back here from system settings, so look again each time.
        LifecycleResumeEffect(Unit) {
            hasMic = granted(Manifest.permission.RECORD_AUDIO)
            hasNotif = notificationsGranted()
            wakeWordOn = settings.wakeWord // the notification can turn it off
            if (wakeWordOn && hasMic && hasKey) MaxOsForegroundService.applyWakeSetting(this@MainActivity)
            onPauseOrDispose { }
        }

        val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
            hasMic = granted(Manifest.permission.RECORD_AUDIO)
            hasNotif = notificationsGranted()
            // After two refusals Android stops asking; App info is then the only way.
            if (result.any { (name, ok) -> !ok && !shouldShowRequestPermissionRationale(name) }) openAppInfo()
        }
        val requestPermissions = {
            val wanted = buildList {
                add(Manifest.permission.RECORD_AUDIO)
                if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
            }
            launcher.launch(wanted.toTypedArray())
        }

        val settingsPage = @Composable {
            BackHandler { showSettings = false }
            SettingsScreen(
                controlMode = controlMode,
                onControlModeChange = {
                    settings.controlMode = it
                    controlMode = it
                    if (state.active) MaxOsForegroundService.controlModeChanged(this, it == ControlMode.AUTONOMOUS)
                },
                wakeWordOn = wakeWordOn,
                onWakeWordChange = setWakeWord,
                memory = memory,
                voiceGain = voiceGain,
                onVoiceGainChange = {
                    settings.voiceGain = it
                    voiceGain = it
                },
                hasMic = hasMic,
                hasNotifications = hasNotif,
                phoneControlOn = phone != null,
                onRequestPermissions = requestPermissions,
                onOpenAppSettings = ::openAppInfo,
                onOpenAccessibilitySettings = { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) },
                onOpenUsage = { showUsage = true },
                onBack = { showSettings = false }
            )
        }

        if (state.camera) {
            val close = { AgentStateHolder.update { it.copy(camera = false) } }
            BackHandler { close() }
            CameraScreen(state.captions.joinToString(" "), close)
        } else if (showUsage) {
            BackHandler { showUsage = false }
            UsageScreen(
                today = usage.today(),
                month = usage.month(),
                onRemoveKey = {
                    MaxOsForegroundService.stop(this)
                    keys.clear()
                    hasKey = false
                    showUsage = false
                    showSettings = false
                },
                onBack = { showUsage = false }
            )
        } else if (showSettings) {
            settingsPage()
        } else if (!(hasKey && hasMic && hasNotif)) {
            SetupScreen(
                hasKey = hasKey,
                hasMic = hasMic,
                hasNotifications = hasNotif,
                onSaveKey = {
                    keys.set(it)
                    hasKey = true
                },
                onRequestPermissions = requestPermissions,
                onOpenSettings = { showSettings = true }
            )
        } else {
            OrbScreen(
                state = state,
                onOrbTap = {
                    if (state.active) {
                        MaxOsForegroundService.stop(this)
                    } else {
                        AgentStateHolder.reset()
                        MaxOsForegroundService.start(this)
                    }
                },
                onToggleMute = { MaxOsForegroundService.toggleMute(this) },
                onCamera = { AgentStateHolder.update { it.copy(camera = true) } },
                onAnswer = { id, approved -> MaxOsForegroundService.answer(this, id, approved) },
                phoneControlOn = phone != null,
                wakeWordOn = wakeWordOn,
                onWakeWordOn = { setWakeWord(true) },
                onOpenSettings = { showSettings = true },
                onChangeKey = {
                    AgentStateHolder.reset()
                    keys.clear()
                    hasKey = false
                }
            )
        }
    }

    private fun openAppInfo() = startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))

    private fun granted(p: String) = ContextCompat.checkSelfPermission(this, p) == PackageManager.PERMISSION_GRANTED
    private fun notificationsGranted() = Build.VERSION.SDK_INT < 33 || granted(Manifest.permission.POST_NOTIFICATIONS)
}
