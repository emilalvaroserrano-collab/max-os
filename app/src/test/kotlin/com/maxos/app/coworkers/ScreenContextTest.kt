package com.maxos.app.coworkers

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenContextTest {
    private fun screen(
        pkg: String = "com.example.mail",
        clock: String = "10:30",
        body: String = "Inbox",
        window: WindowContext = WindowContext(1, 0, 0, 1080, 2400),
        secure: Boolean = false
    ): ScreenRead {
        val index = linkedMapOf(
            "n1" to UiNode(packageName = pkg, text = "Mail", clickable = true, left = 0, top = 0, right = 100, bottom = 50),
            "n2" to UiNode(packageName = pkg, text = body, left = 0, top = 50, right = 100, bottom = 100),
            "n3" to UiNode(packageName = pkg, text = clock, left = 0, top = 100, right = 100, bottom = 150)
        )
        val lines = index.map { (id, n) ->
            val kind = when {
                n.editable -> "input"
                n.clickable -> "btn"
                else -> "txt"
            }
            val label = if (n.password) "" else n.label
            "$id $kind \"$label\""
        }
        val text = (listOf("APP $pkg") + lines).joinToString("\n")
        return ScreenRead(text, index, text.hashCode(), secure, pkg, window = window)
    }

    @Test fun clockChangesDoNotMakeTheScreenStale() {
        assertTrue(ScreenContext(screen(clock = "10:30")).matches(screen(clock = "10:31")))
        assertTrue(ScreenContext(screen(clock = "9:05 PM")).matches(screen(clock = "9:06 PM")))
    }

    @Test fun countdownAndProgressChangesAreIgnored() {
        assertTrue(ScreenContext(screen(body = "5s left")).matches(screen(body = "4s left")))
        assertTrue(ScreenContext(screen(body = "42%")).matches(screen(body = "43%")))
    }

    @Test fun meaningfulTextChangeIsDetected() {
        assertFalse(ScreenContext(screen(body = "Inbox")).matches(screen(body = "Sent")))
    }

    @Test fun timeInsideALongerLabelIsStillCompared() {
        assertFalse(ScreenContext(screen(body = "Meeting at 10:30")).matches(screen(body = "Meeting at 10:31")))
    }

    @Test fun interactiveTimeIsStillCompared() {
        fun withTime(t: String): ScreenRead {
            val pkg = "com.example.clock"
            val index = linkedMapOf("n1" to UiNode(packageName = pkg, text = t, clickable = true, left = 0, top = 0, right = 100, bottom = 100))
            val text = "APP $pkg\nn1 btn \"$t\""
            return ScreenRead(text, index, text.hashCode(), false, pkg)
        }
        assertFalse(ScreenContext(withTime("10:30")).matches(withTime("10:31")))
    }

    @Test fun editableValueChangeIsDetected() {
        fun withValue(v: String): ScreenRead {
            val pkg = "com.example.notes"
            val index = linkedMapOf("n1" to UiNode(packageName = pkg, text = v, editable = true, focused = true, left = 0, top = 0, right = 100, bottom = 100))
            val text = "APP $pkg\nn1 input \"$v\" edit foc"
            return ScreenRead(text, index, text.hashCode(), false, pkg)
        }
        assertFalse(ScreenContext(withValue("hello")).matches(withValue("hello!")))
    }

    @Test fun passwordTextIsNeverCompared() {
        fun withPassword(p: String): ScreenRead {
            val pkg = "com.example.bank"
            val index = linkedMapOf("n1" to UiNode(packageName = pkg, text = p, password = true, editable = true, left = 0, top = 0, right = 100, bottom = 100))
            val text = "APP $pkg\nn1 input \"\" edit pwd"
            return ScreenRead(text, index, text.hashCode(), false, pkg)
        }
        assertTrue(ScreenContext(withPassword("1234")).matches(withPassword("9999")))
    }

    @Test fun windowChangeIsDetected() {
        assertFalse(
            ScreenContext(screen(window = WindowContext(1, 0, 0, 1080, 2400)))
                .matches(screen(window = WindowContext(2, 0, 0, 1080, 2400)))
        )
    }

    @Test fun differentAppOrSecureScreenNeverMatches() {
        assertFalse(ScreenContext(screen(pkg = "com.example.mail")).matches(screen(pkg = "com.example.chat")))
        assertFalse(ScreenContext(screen()).matches(screen(secure = true)))
        assertFalse(ScreenContext(screen(secure = true)).matches(screen()))
    }
}
