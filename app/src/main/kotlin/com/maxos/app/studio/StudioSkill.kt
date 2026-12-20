package com.maxos.app.studio

import com.maxos.app.agent.ToolResult
import com.maxos.app.agent.toStringMap
import com.maxos.app.skills.Skill
import com.maxos.app.skills.Step
import com.maxos.app.skills.failed
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/** The Studio screen registers these; the renderer is offline and JSON-only. */
object StudioHolder {
    @Volatile var render: ((String, String) -> Unit)? = null

    @Volatile var operation: ((String, JsonObject) -> Boolean)? = null

    @Volatile var snapshot: (suspend () -> ByteArray?)? = null

    @Volatile var open: (() -> Unit)? = null
    var kind: String = "drawing"
        private set

    @Volatile private var pending: Pair<String, String>? = null

    fun show(kind: String, spec: JsonObject) {
        this.kind = kind
        open?.invoke()
        val encoded = spec.toString()
        if (render == null) pending = kind to encoded else render?.invoke(kind, encoded)
    }

    fun flush() {
        pending?.let { (k, v) -> render?.invoke(k, v) }
        pending = null
    }

    fun clear() {
        render = null
        operation = null
        snapshot = null
        open = null
        pending = null
    }
}

class StudioSkill : Skill {
    override val tools = setOf(
        "studio_draw", "studio_edit", "studio_look", "studio_clear", "studio_undo",
        "studio_scene3d", "studio_image", "doc_create", "doc_edit", "doc_export", "doc_open"
    )

    override suspend fun prepare(tool: String, args: JsonObject, userSaid: (String) -> Boolean): Step {
        val a = args.toStringMap()
        fun op(name: String, payload: JsonObject = args): Step {
            val done = StudioHolder.operation?.invoke(name, payload) == true
            return Step.Result(if (done) ToolResult.done("$name applied in Studio.") else ToolResult.failed("Studio isn't open."))
        }
        return when (tool) {
            "studio_draw" -> {
                val elements = args["elements"] as? JsonArray ?: return failed("Missing elements.")
                StudioValidator.draw(elements)?.let { return Step.Result(ToolResult.failed(it)) }
                StudioHolder.show("drawing", args)
                Step.Result(ToolResult.done("Drawing in Studio. Watch it appear, then call studio_look."))
            }

            "studio_scene3d" -> {
                val objects = args["objects"] as? JsonArray ?: return failed("Missing objects.")
                StudioValidator.scene(objects)?.let { return Step.Result(ToolResult.failed(it)) }
                StudioHolder.show("3d", args)
                Step.Result(ToolResult.done("Building the 3D scene in Studio."))
            }

            "studio_image" -> {
                val prompt = a["prompt"]?.take(1_000) ?: return failed("Missing prompt.")
                if (prompt.isBlank()) return failed("Describe the image.")
                StudioHolder.show(
                    "image",
                    buildJsonObject {
                        put("prompt", prompt)
                        args["aspect"]?.let { put("aspect", it.jsonPrimitive.content) }
                        args["style"]?.let { put("style", it.jsonPrimitive.content) }
                    }
                )
                Step.Result(ToolResult.done("Making the image in Studio. Generated images are labelled AI-made."))
            }

            "doc_create" -> {
                val kind = a["kind"] ?: return failed("Missing kind.")
                if (kind !in setOf("doc", "sheet", "slides")) return failed("Use doc, sheet or slides.")
                val title = a["title"]?.take(120) ?: return failed("Missing title.")
                StudioHolder.show(kind, args)
                Step.Result(ToolResult.done("Writing \"$title\" in Studio."))
            }

            "studio_edit", "doc_edit" -> op(if (tool == "doc_edit") "doc_edit" else "edit")

            "studio_clear" -> op("clear")

            "studio_undo" -> op("undo")

            "doc_export" -> {
                val format = a["format"].orEmpty()
                if (format !in setOf("docx", "pdf", "xlsx", "pptx", "csv")) return failed("Unknown export format.")
                op("export")
            }

            "doc_open" -> {
                val name = a["name"] ?: return failed("Missing name.")
                op("open", buildJsonObject { put("name", name) })
            }

            "studio_look" -> Step.Run {
                val shot = StudioHolder.snapshot?.invoke()
                if (shot == null) {
                    ToolResult.failed("Studio isn't open.")
                } else {
                    ToolResult.done("Studio snapshot sent.", buildJsonObject { put("bytes", shot.size) })
                }
            }

            else -> failed("Unknown Studio tool.")
        }
    }
}
