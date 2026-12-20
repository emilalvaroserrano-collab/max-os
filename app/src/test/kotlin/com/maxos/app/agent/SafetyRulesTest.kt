package com.maxos.app.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** One test per rule in res/raw/safety_rules.json, including the tools each rule now covers. */
class SafetyRulesTest {
    private val guard = realGuard()
    private fun blocked(id: String, c: ActionContext) = assertEquals(id, (guard.check(c) as Verdict.Block).ruleId)
    private fun held(id: String, c: ActionContext) = assertEquals(id, (guard.check(c) as Verdict.Hold).ruleId)
    private val settings = "com.android.settings"
    private val presses = listOf("tap", "tap_xy", "double_tap", "long_press", "swipe", "drag")

    @Test fun accessibilityServicesBlockedForEveryPress() {
        presses.forEach { blocked("enable-accessibility-service", ActionContext(it, settings, "Use service")) }
        assertEquals(Verdict.Allow, guard.check(ActionContext("tap", "com.example", "Use service")))
    }

    @Test fun permissionGrantsBlockedForEveryPress() {
        presses.forEach { blocked("grant-permissions", ActionContext(it, "com.google.android.permissioncontroller", "While using the app")) }
        assertEquals(Verdict.Allow, guard.check(ActionContext("tap", settings, "While using the app")))
    }

    @Test fun maxOsOwnScreenBlockedForEveryTool() {
        val tools = listOf("tap", "tap_xy", "type_text", "press_key", "fill_form", "scroll", "scroll_until", "swipe", "drag", "double_tap", "long_press", "pinch", "draw_path", "navigate_app")
        tools.forEach { tool ->
            blocked("max-os-settings", ActionContext(tool, "com.maxos.app", "Anything"))
            blocked("max-os-settings", ActionContext(tool, "com.maxos.app.staging", "Anything"))
        }
        assertEquals(Verdict.Allow, guard.check(ActionContext("open_app", "com.maxos.app")))
        assertEquals(Verdict.Allow, guard.check(ActionContext("go", "com.maxos.app")))
    }

    @Test fun privateAppBlockedOnSecureScreens() {
        val tools = listOf("tap", "type_text", "press_key", "fill_form", "scroll", "scroll_until", "swipe", "drag", "double_tap", "long_press", "pinch", "draw_path", "navigate_app")
        tools.forEach { blocked("private-app", ActionContext(it, "com.example", secureScreen = true)) }
        assertEquals(Verdict.Allow, guard.check(ActionContext("tap", "com.example", secureScreen = false)))
    }

    @Test fun blindTapOnSecureScreenBlocked() {
        blocked("blind-tap-secure", ActionContext("tap_xy", "x", secureScreen = true))
        assertEquals(Verdict.Allow, guard.check(ActionContext("tap_xy", "x", secureScreen = false)))
    }

    @Test fun inventedSecretBlocked() {
        blocked("invented-secret", ActionContext("type_text", "x", targetPassword = true, textFromUser = false))
    }

    @Test fun passwordTypingHeld() = held("password-typing", ActionContext("type_text", "x", targetPassword = true, textFromUser = true))

    @Test fun paymentsHeldForEveryPress() {
        presses.forEach { tool ->
            held("payment", ActionContext(tool, "x", "Pay now"))
            assertTrue((guard.check(ActionContext(tool, "x", "Pay now")) as Verdict.Hold).approveTap)
        }
    }

    @Test fun deletesHeldForEveryPress() {
        presses.forEach { held("delete-reset", ActionContext(it, "x", "Delete chat")) }
    }

    @Test fun accountSecurityHeldForEveryPress() {
        presses.forEach { held("account-security", ActionContext(it, settings, "Screen lock")) }
        assertEquals(Verdict.Allow, guard.check(ActionContext("tap", "com.example", "Screen lock")))
    }

    @Test fun sendMessageHeldForEveryPress() {
        presses.forEach { held("send-message", ActionContext(it, "com.whatsapp", "Send")) }
    }

    @Test fun sendViaKeyboardHeldForTypeAndEnterKey() {
        held("send-via-keyboard", ActionContext("type_text", "com.whatsapp", submit = true))
        held("send-via-keyboard", ActionContext("press_key", "com.whatsapp", submit = true))
        assertEquals(Verdict.Allow, guard.check(ActionContext("press_key", "com.whatsapp", submit = false)))
    }

    @Test fun formSubmitHeld() {
        held("form-submit", ActionContext("fill_form", "x", "Submit", submit = true))
        assertEquals(Verdict.Allow, guard.check(ActionContext("fill_form", "x", "Submit", submit = false)))
        assertEquals(Verdict.Allow, guard.check(ActionContext("tap", "x", "Submit", submit = true)))
    }
}
