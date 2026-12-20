package com.maxos.app.planner

import com.maxos.app.agent.ToolStatus
import com.maxos.app.coworkers.ScreenRead
import com.maxos.app.coworkers.UiNode
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TaskPlanTest {
    private fun screen(pkg: String = "com.example.app", secure: Boolean = false, vararg nodes: UiNode): ScreenRead {
        val index = nodes.mapIndexed { i, n -> "n${i + 1}" to n }.toMap()
        val lines = index.map { (id, n) ->
            val kind = when {
                n.editable -> "input"
                n.clickable -> "btn"
                else -> "txt"
            }
            "$id $kind \"${if (n.password) "" else n.label}\""
        }
        val text = (listOf("APP $pkg") + lines).joinToString("\n")
        return ScreenRead(text, index, text.hashCode(), secure, pkg)
    }

    private fun node(text: String, checked: Boolean? = null) = UiNode(
        packageName = "com.example.app",
        text = text,
        checkable = checked != null,
        checked = checked ?: false
    )

    private fun plan(vararg raw: String): TaskPlan? = TaskPlan.parse(
        Json.parseToJsonElement(raw.joinToString(",", "[", "]"))
    )

    @Test fun legacyChecksDefaultToControl() {
        val p = plan("""{"label":"Wi-Fi"}""")!!
        assertEquals(GoalKind.CONTROL, p.next?.kind)
        assertTrue(p.next!!.met(screen(nodes = arrayOf(node("Wi-Fi", checked = true)))))
    }

    @Test fun textChecksMatchTheBodyNotTheAppHeader() {
        val header = GoalCheck("com.example.app", null, null, GoalKind.TEXT)
        assertFalse(header.met(screen(pkg = "com.example.app", nodes = arrayOf(node("Inbox")))))
        val saved = GoalCheck("Draft saved", null, null, GoalKind.TEXT)
        assertTrue(saved.met(screen(pkg = "com.example.app", nodes = arrayOf(node("Draft saved")))))
    }

    @Test fun textChecksVerifyTypedTextOrAFileName() {
        val typed = GoalCheck("pauwi na ako", null, null, GoalKind.TEXT)
        assertTrue(typed.met(screen(nodes = arrayOf(node("To: Kim"), node("pauwi na ako")))))
    }

    @Test fun absentChecksVerifySomethingIsGone() {
        val gone = GoalCheck("Update available", null, null, GoalKind.ABSENT)
        assertTrue(gone.met(screen(nodes = arrayOf(node("Home")))))
        assertFalse(gone.met(screen(nodes = arrayOf(node("Update available")))))
    }

    @Test fun checkedOnlyAppliesToControlChecks() {
        assertNull(plan("""{"label":"Wi-Fi","kind":"text","checked":true}"""))
        assertNull(plan("""{"label":"Wi-Fi","kind":"absent","checked":false}"""))
        assertNotNull(plan("""{"label":"Wi-Fi","kind":"control","checked":true}"""))
    }

    @Test fun unknownKindOrExtraKeysAreRejected() {
        assertNull(plan("""{"label":"Wi-Fi","kind":"guessed"}"""))
        assertNull(plan("""{"label":"Wi-Fi","action":"tap"}"""))
        assertNull(plan("""{"label":"password"}"""))
        assertNull(plan("""{"label":""}"""))
        assertNull(plan("""{"label":"Wi-Fi","package":"not a package"}"""))
    }

    @Test fun verifyAdvancesThroughChecksAndReportsVisibleEvidence() {
        val p = plan(
            """{"label":"Send","kind":"control"}""",
            """{"label":"Message sent","kind":"text"}"""
        )!!
        assertNull(p.verify(screen(nodes = arrayOf(node("Send"))), buildJsonObject {}))
        assertEquals(1, p.completed)
        val done = p.verify(screen(nodes = arrayOf(node("Message sent"))), buildJsonObject {})
        assertNotNull(done)
        assertEquals(ToolStatus.DONE, done!!.status)
        assertEquals("visible_text", done.data?.get("evidence_type")?.jsonPrimitive?.content)
        assertTrue(done.summary.contains("not that it was delivered"))
    }

    @Test fun verifyFailsWhenTheScreenDoesNotMatch() {
        val p = plan("""{"label":"Done"}""")!!
        val failed = p.verify(screen(nodes = arrayOf(node("Sending…"))), buildJsonObject {})
        assertNotNull(failed)
        assertEquals(ToolStatus.FAILED, failed!!.status)
        assertEquals(0, p.completed)
    }

    @Test fun verifyFailsOnAProtectedScreen() {
        val p = plan("""{"label":"Done"}""")!!
        val failed = p.verify(screen(secure = true, nodes = arrayOf(node("Done"))), buildJsonObject {})
        assertEquals(ToolStatus.FAILED, failed?.status)
    }

    @Test fun verifyFallsBackToProposalEvidenceWhenNoPlanWasGiven() {
        val p = TaskPlan.parse(null)!!
        assertEquals(0, p.total)
        val evidence = Json.parseToJsonElement("""{"kind":"text","label":"Downloaded"}""").jsonObject
        val done = p.verify(screen(nodes = arrayOf(node("Downloaded"))), buildJsonObject { put("evidence", evidence) })
        assertEquals(ToolStatus.DONE, done?.status)
        assertEquals(1, p.completed)
    }

    @Test fun verifyRejectsASummaryWithoutAMatchingObservation() {
        val p = TaskPlan.parse(null)!!
        val evidence: JsonObject = buildJsonObject { put("label", "Sent") }
        val failed = p.verify(screen(nodes = arrayOf(node("Inbox"))), evidence)
        assertEquals(ToolStatus.FAILED, failed?.status)
    }

    @Test fun planRejectsMoreThanEightChecksOrAnEmptyArray() {
        assertNull(plan())
        assertNull(TaskPlan.parse(Json.parseToJsonElement((1..9).joinToString(",", "[", "]") { """{"label":"x$it"}""" })))
    }
}
