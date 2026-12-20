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
 {"name":"type_text","description":"Type into a text field, given by id or name (like To or Search), or the focused one. submit presses enter or search after.","parameters":{"type":"OBJECT","properties":{"text":{"type":"STRING"},"target":{"type":"STRING"},"clear_first":{"type":"BOOLEAN"},"submit":{"type":"BOOLEAN"}},"required":["text"]}},
 {"name":"press_key","description":"Press one keyboard key in the field that has the cursor.","parameters":{"type":"OBJECT","properties":{"key":{"type":"STRING","enum":["enter","backspace","tab","delete_word","select_all"]}},"required":["key"]}},
 {"name":"fill_form","description":"Fill several fields at once, by id or name. Use true/false for switches and checkboxes, the option's text for dropdowns. Doesn't send the form unless submit is true.","parameters":{"type":"OBJECT","properties":{"fields":{"type":"ARRAY","items":{"type":"OBJECT","properties":{"field":{"type":"STRING"},"value":{"type":"STRING"}},"required":["field","value"]}},"submit":{"type":"BOOLEAN"}},"required":["fields"]}},
 {"name":"scroll","description":"Scroll the screen or a given list.","parameters":{"type":"OBJECT","properties":{"direction":{"type":"STRING","enum":["up","down","left","right"]},"target":{"type":"STRING"},"amount":{"type":"STRING","enum":["small","page","to_end"]}},"required":["direction"]}},
 {"name":"scroll_until","description":"Scroll until some text appears, then return the screen.","parameters":{"type":"OBJECT","properties":{"text":{"type":"STRING"},"direction":{"type":"STRING","enum":["up","down","left","right"]},"max":{"type":"INTEGER"}},"required":["text"]}},
 {"name":"swipe","description":"Swipe a finger from one place to another. Places are an id, visible text, or \"x,y\" in pixels of the last look_at_screen image.","parameters":{"type":"OBJECT","properties":{"from":{"type":"STRING"},"to":{"type":"STRING"},"duration_ms":{"type":"INTEGER"}},"required":["from","to"]}},
 {"name":"drag","description":"Press and hold something, then move it, e.g. to reorder a list. Places as in swipe.","parameters":{"type":"OBJECT","properties":{"from":{"type":"STRING"},"to":{"type":"STRING"},"hold_ms":{"type":"INTEGER"}},"required":["from","to"]}},
 {"name":"double_tap","description":"Double-tap an element or \"x,y\".","parameters":{"type":"OBJECT","properties":{"target":{"type":"STRING"}},"required":["target"]}},
 {"name":"long_press","description":"Press and hold an element or \"x,y\".","parameters":{"type":"OBJECT","properties":{"target":{"type":"STRING"},"ms":{"type":"INTEGER"}},"required":["target"]}},
 {"name":"pinch","description":"Zoom with two fingers, e.g. a map or photo.","parameters":{"type":"OBJECT","properties":{"direction":{"type":"STRING","enum":["in","out"],"description":"in makes things bigger"},"target":{"type":"STRING"}},"required":["direction"]}},
 {"name":"draw_path","description":"Draw one continuous stroke through points like x,y;x,y;x,y in pixels of the last look_at_screen image, for drawing/canvas apps. Brush size comes from the app.","parameters":{"type":"OBJECT","properties":{"points":{"type":"STRING"},"duration_ms":{"type":"INTEGER"}},"required":["points"]}},
 {"name":"go","description":"System navigation.","parameters":{"type":"OBJECT","properties":{"action":{"type":"STRING","enum":["back","home","recents","notifications","quick_settings"]}},"required":["action"]}},
 {"name":"open_app","description":"Open an installed app by name.","parameters":{"type":"OBJECT","properties":{"name":{"type":"STRING"}},"required":["name"]}},
 {"name":"wait_for","description":"Wait for the screen to settle or for text to appear, then return the screen.","parameters":{"type":"OBJECT","properties":{"text":{"type":"STRING"},"timeout_ms":{"type":"INTEGER"}}}},
 {"name":"run_task","description":"Do a multi-step phone task in the background. You will get a Max OS update when it finishes.","parameters":{"type":"OBJECT","properties":{"goal":{"type":"STRING"}},"required":["goal"]}},
 {"name":"task_status","description":"Check a background task.","parameters":{"type":"OBJECT","properties":{"task_id":{"type":"STRING"}},"required":["task_id"]}},
 {"name":"stop_task","description":"Stop background task(s) now.","parameters":{"type":"OBJECT","properties":{"task_id":{"type":"STRING"}}}},
 {"name":"confirm_action","description":"Run a held sensitive action after the user clearly said yes.","parameters":{"type":"OBJECT","properties":{"confirmation_id":{"type":"STRING"},"user_words":{"type":"STRING"}},"required":["confirmation_id","user_words"]}},
 {"name":"look_at_screen","description":"Take one screenshot when read_screen is empty or an icon has no label. You will see the image next.","parameters":{"type":"OBJECT","properties":{"reason":{"type":"STRING"}}}},
 {"name":"remember_note","description":"Save one short note, only when the user asks you to remember something.","parameters":{"type":"OBJECT","properties":{"text":{"type":"STRING","description":"One short sentence, e.g. Kim is the user's wife."}},"required":["text"]}},
 {"name":"forget","description":"Delete a note by its number, or everything if the user asks for that.","parameters":{"type":"OBJECT","properties":{"id":{"type":"INTEGER"},"everything":{"type":"BOOLEAN"}}}},
 {"name":"calendar","description":"Read the user's calendar, or add an event. Times are local, like 2026-12-24T18:30.","parameters":{"type":"OBJECT","properties":{"action":{"type":"STRING","enum":["list","add"]},"start":{"type":"STRING"},"end":{"type":"STRING"},"title":{"type":"STRING"},"place":{"type":"STRING"}},"required":["action"]}},
 {"name":"find_contact","description":"Look up a person's phone numbers.","parameters":{"type":"OBJECT","properties":{"name":{"type":"STRING"}},"required":["name"]}},
 {"name":"phone_call","description":"Call a contact or number.","parameters":{"type":"OBJECT","properties":{"to":{"type":"STRING","description":"Contact name or phone number"}},"required":["to"]}},
 {"name":"send_sms","description":"Send a text message (SMS). For WhatsApp, Messenger and others, use the app on screen.","parameters":{"type":"OBJECT","properties":{"to":{"type":"STRING","description":"Contact name or phone number"},"text":{"type":"STRING"}},"required":["to","text"]}},
 {"name":"set_alarm","description":"Set an alarm (time, optional days) or a timer (timer_seconds) in the clock app.","parameters":{"type":"OBJECT","properties":{"time":{"type":"STRING","description":"24-hour, like 06:30"},"days":{"type":"ARRAY","items":{"type":"STRING","enum":["mon","tue","wed","thu","fri","sat","sun"]}},"timer_seconds":{"type":"INTEGER"},"label":{"type":"STRING"}}}},
 {"name":"navigate","description":"Open directions to a place in the maps app.","parameters":{"type":"OBJECT","properties":{"place":{"type":"STRING"},"mode":{"type":"STRING","enum":["drive","walk","bike"]}},"required":["place"]}},
 {"name":"routine","description":"Named lists of steps. save: the user described the steps. teach_start, then teach_stop with a name: the user shows you on the phone. run: get the steps, then do them.","parameters":{"type":"OBJECT","properties":{"action":{"type":"STRING","enum":["list","run","save","teach_start","teach_stop","delete"]},"name":{"type":"STRING"},"steps":{"type":"ARRAY","items":{"type":"STRING"}}},"required":["action"]}},
 {"name":"notifications","description":"Read current notifications (optionally from one app), or reply to one by id.","parameters":{"type":"OBJECT","properties":{"action":{"type":"STRING","enum":["list","reply"]},"app":{"type":"STRING"},"id":{"type":"STRING"},"text":{"type":"STRING"}},"required":["action"]}},
 {"name":"reminder","description":"Remind the user at a local time (at) or a saved place. do_it=true means you carry out the text yourself when it is due, e.g. a morning briefing. save_place stores where the phone is now.","parameters":{"type":"OBJECT","properties":{"action":{"type":"STRING","enum":["add","list","cancel","save_place"]},"text":{"type":"STRING"},"at":{"type":"STRING","description":"Like 2026-12-24T18:30"},"repeat":{"type":"STRING","enum":["none","daily","weekdays","weekly"]},"place":{"type":"STRING"},"leaving":{"type":"BOOLEAN"},"do_it":{"type":"BOOLEAN"},"id":{"type":"INTEGER"}},"required":["action"]}},
 {"name":"watch","description":"See live through the camera, or watch the screen while guiding the user. Only when the user asks. Use off when finished.","parameters":{"type":"OBJECT","properties":{"source":{"type":"STRING","enum":["camera","screen","off"]}},"required":["source"]}},
 {"name":"end_session","description":"End the conversation after saying goodbye.","parameters":{"type":"OBJECT","properties":{}}}
]
    """.trimIndent()

    val array: JsonArray by lazy { Json.parseToJsonElement(JSON_TEXT) as JsonArray }
}
