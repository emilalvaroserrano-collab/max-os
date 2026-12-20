package com.maxos.app.studio

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StudioTest {
    @Test fun rejectsUnknownFieldsScriptsAndOversizedSpecs() {
        assertNull(StudioValidator.draw(Json.parseToJsonElement("""[{"type":"rect","x":1}]""") as JsonArray))
        assertEquals("Unknown field onclick on element 0.", StudioValidator.draw(Json.parseToJsonElement("""[{"type":"rect","onclick":"alert(1)"}]""") as JsonArray))
        assertEquals("Unsafe path on element 0.", StudioValidator.draw(Json.parseToJsonElement("""[{"type":"path","d":"M0 0 L1 1 <script>"}]""") as JsonArray))
        assertEquals("Bad color on element 0.", StudioValidator.draw(Json.parseToJsonElement("""[{"type":"rect","fill":"red;drop"}]""") as JsonArray))
        val tooMany = (1..401).joinToString(",") { """{"type":"rect","x":$it}""" }
        assertTrue(StudioValidator.draw(Json.parseToJsonElement("[$tooMany]") as JsonArray)!!.contains("400"))
        assertNull(StudioValidator.scene(Json.parseToJsonElement("""[{"shape":"box"}]""") as JsonArray))
        assertTrue(StudioValidator.scene(Json.parseToJsonElement("""[{"shape":"dragon"}]""") as JsonArray)!!.contains("Unknown shape"))
    }

    @Test fun undoRedoKeepFiftySteps() {
        val h = StudioHistory(0)
        repeat(60) { h.set(it) }
        repeat(50) { assertTrue(h.undo()) }
        assertFalse(h.undo())
        assertEquals(9, h.value)
        assertTrue(h.redo())
        assertEquals(10, h.value)
    }
}
