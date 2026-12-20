package com.maxos.app.studio

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive

/** JSON-only Studio specs. The model never sends JavaScript or HTML. */
object StudioValidator {
    private val COLORS = Regex("^#(?:[0-9a-fA-F]{3}|[0-9a-fA-F]{6})$")
    private val PATH = Regex("^[MLCQZmlcqz0-9.,\\s-]+$")
    private val TYPES = setOf("line", "polyline", "path", "circle", "ellipse", "rect", "polygon", "text")
    private val SCHEMA = setOf("id", "type", "points", "d", "x", "y", "w", "h", "r", "text", "size", "stroke", "strokeWidth", "fill", "layer")

    fun draw(elements: JsonArray): String? = when {
        elements.size > 400 -> "At most 400 elements."

        else -> elements.forEachIndexed { i, e ->
            val o = e as? JsonObject ?: return "Element $i must be an object."
            val unknown = o.keys - SCHEMA
            if (unknown.isNotEmpty()) return "Unknown field ${unknown.first()} on element $i."
            val type = o["type"]?.jsonPrimitive?.content ?: return "Element $i has no type."
            if (type !in TYPES) return "Unknown element type $type."
            o["d"]?.jsonPrimitive?.content?.let { if (!PATH.matches(it)) return "Unsafe path on element $i." }
            listOf("stroke", "fill").forEach { k ->
                o[k]?.jsonPrimitive?.content?.let { c -> if (!COLORS.matches(c)) return "Bad color on element $i." }
            }
            o["strokeWidth"]?.jsonPrimitive?.content?.toDoubleOrNull()?.let { w ->
                if (w !in 0.5..60.0) return "Bad stroke width on element $i."
            }
            o["text"]?.jsonPrimitive?.content?.let { if (it.length > 500) return "Text too long on element $i." }
        }.let { null }
    }

    fun scene(objects: JsonArray): String? = when {
        objects.size > 200 -> "At most 200 objects."

        else -> objects.forEachIndexed { i, e ->
            val o = e as? JsonObject ?: return "Object $i must be an object."
            val shape = o["shape"]?.jsonPrimitive?.content.orEmpty()
            if (shape !in setOf("box", "sphere", "cylinder", "cone", "torus", "plane", "capsule", "text")) return "Unknown shape on object $i."
        }.let { null }
    }
}

/** 50-step undo/redo for Studio documents. */
class StudioHistory<T>(initial: T) {
    private var current = initial
    private val past = ArrayDeque<T>()
    private val future = ArrayDeque<T>()

    val value get() = current
    fun set(next: T) {
        past.addLast(current)
        if (past.size > 50) past.removeFirst()
        current = next
        future.clear()
    }
    fun undo(): Boolean {
        if (past.isEmpty()) return false
        future.addFirst(current)
        current = past.removeLast()
        return true
    }
    fun redo(): Boolean {
        if (future.isEmpty()) return false
        past.addLast(current)
        current = future.removeFirst()
        return true
    }
}

/** The JSON a renderer receives. Text is rendered as text, never as markup. */
data class StudioDoc(val kind: String, val title: String, val content: JsonObject, val spec: JsonObject = JsonObject(emptyMap()))
