package com.maxos.app.browser

import com.maxos.app.agent.ToolResult
import com.maxos.app.agent.ToolStatus
import com.maxos.app.coworkers.ScreenRead

/** The browser screen registers its engine here so the same web_* tools work on both engines. */
object BrowserHolder {
    @Volatile private var engine: BrowserEngine? = null

    @Volatile private var opener: ((String, Boolean) -> Unit)? = null

    fun register(engine: BrowserEngine?, opener: (String, Boolean) -> Unit) {
        this.engine = engine
        this.opener = opener
    }

    fun current(): BrowserEngine? = engine
    fun open(url: String, google: Boolean) = opener?.invoke(url, google)
    fun clear() {
        engine = null
        opener = null
    }
}
