package com.maxos.app.agent

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

enum class ToolStatus(val wire: String) {
    DONE("done"),
    NEEDS_CONFIRMATION("needs_confirmation"),
    IN_PROGRESS("in_progress"),
    FAILED("failed"),
    CANCELLED("cancelled"),
    BLOCKED("blocked")
}

/** Common result envelope (§4). [summary] is one short line the model can say. */
data class ToolResult(
    val status: ToolStatus,
    val summary: String,
    val data: JsonObject? = null,
    val screenAfter: String? = null
) {
    fun toJson(): JsonObject = buildJsonObject {
        put("status", status.wire)
        put("summary", summary)
        data?.let { put("data", it) }
        screenAfter?.let { put("screen_after", it) }
    }

    companion object {
        fun done(summary: String, data: JsonObject? = null, screenAfter: String? = null) = ToolResult(ToolStatus.DONE, summary, data, screenAfter)
        fun failed(summary: String, data: JsonObject? = null) = ToolResult(ToolStatus.FAILED, summary, data)
        fun blocked(summary: String) = ToolResult(ToolStatus.BLOCKED, summary)
        fun cancelled() = ToolResult(ToolStatus.CANCELLED, "Cancelled.")
    }
}

data class ToolCall(val id: String, val name: String, val args: JsonObject)
