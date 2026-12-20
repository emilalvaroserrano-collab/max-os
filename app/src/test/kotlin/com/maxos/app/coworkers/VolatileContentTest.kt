package com.maxos.app.coworkers

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VolatileContentTest {
    @Test fun clocksCountdownsAndProgressAreVolatile() {
        listOf("10:30", "9:05", "23:59:59", "9:05 PM", "12:30am", "0:42", "42%", "5s left", "2 min remaining", "1h ago", "just now", "3m ago")
            .forEach { assertTrue("\"$it\" should be volatile", VolatileContent.isVolatile(it)) }
    }

    @Test fun realContentIsNotVolatile() {
        listOf("Inbox", "Meeting at 10:30", "10:30 AM meeting", "50% off", "Send", "12", "2026-12-21", "Mon")
            .forEach { assertFalse("\"$it\" should be compared", VolatileContent.isVolatile(it)) }
    }

    @Test fun onlyPlainNonInteractiveLabelsAreIgnored() {
        val clock = UiNode(text = "10:30")
        assertTrue(VolatileContent.ignore(clock))
        assertFalse(VolatileContent.ignore(clock.copy(clickable = true)))
        assertFalse(VolatileContent.ignore(clock.copy(editable = true)))
        assertFalse(VolatileContent.ignore(clock.copy(focused = true)))
        assertFalse(VolatileContent.ignore(clock.copy(text = "Meeting at 10:30")))
    }

    @Test fun formatterLinesAreNormalizedOnlyForPlainText() {
        assertTrue(VolatileContent.normalize("n4 txt \"10:30\"") == "n4 txt \"\"")
        assertTrue(VolatileContent.normalize("n4 txt \"42%\" scr") == "n4 txt \"\" scr")
        assertTrue(VolatileContent.normalize("n4 btn \"10:30\"") == "n4 btn \"10:30\"")
        assertTrue(VolatileContent.normalize("n4 txt \"Meeting at 10:30\"") == "n4 txt \"Meeting at 10:30\"")
    }
}
