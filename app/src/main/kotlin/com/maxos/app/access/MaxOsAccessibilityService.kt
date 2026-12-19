package com.maxos.app.access

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import com.maxos.app.coworkers.SettleWatcher
import com.maxos.app.overlay.OrbOverlay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Eyes and hands. Idle unless a session's tools use it. */
class MaxOsAccessibilityService : AccessibilityService() {
    private val settle = SettleWatcher { SystemClock.elapsedRealtime() }
    lateinit var controller: AccessibilityPhoneController
        private set
    lateinit var snapshot: ScreenSnapshot
        private set
    private var overlay: OrbOverlay? = null

    override fun onServiceConnected() {
        controller = AccessibilityPhoneController(this, settle)
        snapshot = ScreenSnapshot(this, controller)
        overlay = OrbOverlay(this).also { it.show() }
        _instance.value = this
    }

    fun flashOrb() {
        overlay?.flash()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Our own orb animates constantly; it must not look like screen activity.
        if (event != null && event.packageName != packageName) settle.onEvent()
    }

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: Intent?): Boolean {
        disconnect()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        disconnect()
        super.onDestroy()
    }

    private fun disconnect() {
        _instance.value = null
        overlay?.hide()
        overlay = null
    }

    companion object {
        private val _instance = MutableStateFlow<MaxOsAccessibilityService?>(null)

        /** Non-null while the user has the service switched on. */
        val instance: StateFlow<MaxOsAccessibilityService?> = _instance
    }
}
