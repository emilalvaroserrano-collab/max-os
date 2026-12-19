package com.maxos.app.agent

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray

/** Function declarations sent to Live 1 in `setup.tools` (§4.1). Keep in sync with [ToolRouter]. */
object ToolDeclarations {
    val JSON_TEXT = """
[
 {"name":"read_screen","description":"Get the current screen as a compact list of UI elements with ids. Call before acting.","parameters":{"type":"OBJECT","properties":{"interactive_only":{"type":"BOOLEAN"}}}},
 {"name":"tap","description":"Tap a UI element by id (e.g. n12) or by its visible text.","parameters":{"type":"OBJECT","properties":{"target":{"type":"STRING"},"long":{"type":"BOOLEAN"}},"required":["target"]}},
 {"name":"tap_xy","description":"Tap a point, in pixels of the last look_at_screen image. Only for icons with no id or text.","parameters":{"type":"OBJECT","properties":{"x":{"type":"INTEGER"},"y":{"type":"INTEGER"}},"required":["x","y"]}},
 {"name":"type_text","description":"Type into the focused or given text field.","parameters":{"type":"OBJECT","properties":{"text":{"type":"STRING"},"target":{"type":"STRING"},"clear_first":{"type":"BOOLEAN"},"submit":{"type":"BOOLEAN"}},"required":["text"]}},
 {"name":"scroll","description":"Scroll the screen or a given list.","parameters":{"type":"OBJECT","properties":{"direction":{"type":"STRING","enum":["up","down","left","right"]},"target":{"type":"STRING"}},"required":["direction"]}},
 {"name":"go","description":"System navigation.","parameters":{"type":"OBJECT","properties":{"action":{"type":"STRING","enum":["back","home","recents","notifications","quick_settings"]}},"required":["action"]}},
 {"name":"open_app","description":"Open an installed app by name.","parameters":{"type":"OBJECT","properties":{"name":{"type":"STRING"}},"required":["name"]}},
 {"name":"wait_for","description":"Wait for the screen to settle or for text to appear, then return the screen.","parameters":{"type":"OBJECT","properties":{"text":{"type":"STRING"},"timeout_ms":{"type":"INTEGER"}}}},
 {"name":"run_task","description":"Do a multi-step phone task in the background. You will get a Max OS update when it finishes.","parameters":{"type":"OBJECT","properties":{"goal":{"type":"STRING"}},"required":["goal"]}},
 {"name":"task_status","description":"Check a background task.","parameters":{"type":"OBJECT","properties":{"task_id":{"type":"STRING"}},"required":["task_id"]}},
 {"name":"stop_task","description":"Stop background task(s) now.","parameters":{"type":"OBJECT","properties":{"task_id":{"type":"STRING"}}}},
 {"name":"confirm_action","description":"Run a held sensitive action after the user clearly said yes.","parameters":{"type":"OBJECT","properties":{"confirmation_id":{"type":"STRING"},"user_words":{"type":"STRING"}},"required":["confirmation_id","user_words"]}},
 {"name":"look_at_screen","description":"Take one screenshot when read_screen is empty or an icon has no label. You will see the image next.","parameters":{"type":"OBJECT","properties":{"reason":{"type":"STRING"}}}},
 {"name":"remember","description":"Save one lasting fact the user told you, for future conversations.","parameters":{"type":"OBJECT","properties":{"fact":{"type":"STRING","description":"One short sentence, e.g. The user's sister is called Ana."}},"required":["fact"]}},
 {"name":"forget","description":"Delete a remembered fact by its number, or everything if the user asks for that.","parameters":{"type":"OBJECT","properties":{"id":{"type":"INTEGER"},"everything":{"type":"BOOLEAN"}}}},
 {"name":"end_session","description":"End the conversation after saying goodbye.","parameters":{"type":"OBJECT","properties":{}}}
]
    """.trimIndent()

    val array: JsonArray by lazy { Json.parseToJsonElement(JSON_TEXT) as JsonArray }
}
