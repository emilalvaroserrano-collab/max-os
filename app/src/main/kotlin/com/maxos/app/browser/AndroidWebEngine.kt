package com.maxos.app.browser

import android.webkit.WebView
import com.maxos.app.agent.ToolResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** Fast engine: the app's own WebView with the fixed, versioned agent.js. */
class AndroidWebEngine(private val web: WebView) : BrowserEngine {
    override val engine = "webview"
    override val url get() = web.url.orEmpty()

    override suspend fun open(target: String) = withContext(Dispatchers.Main) {
        web.loadUrl(target)
        ToolResult.done("Loaded ${target.take(200)}.")
    }

    override suspend fun digest(): PageDigest? = withContext(Dispatchers.Main) {
        eval("JSON.stringify(window.__maxos.digest())")?.let(DigestParser::parse)
    }

    override suspend fun click(id: String) = withContext(Dispatchers.Main) { call("click", id) }
    override suspend fun type(id: String, text: String, submit: Boolean) = withContext(Dispatchers.Main) {
        call("type", id, JSONObject().put("text", text).put("submit", submit).toString())
    }
    override suspend fun fill(fields: List<Pair<String, String>>, submit: Boolean) = withContext(Dispatchers.Main) {
        val arr = JSONArray()
        fields.forEach { (field, value) -> arr.put(JSONObject().put("field", field).put("value", value)) }
        call("fill", arr.toString(), JSONObject().put("submit", submit).toString())
    }
    override suspend fun scroll(direction: String) = withContext(Dispatchers.Main) { call("scroll", direction) }
    override suspend fun back(): Boolean = withContext(Dispatchers.Main) {
        if (web.canGoBack()) {
            web.goBack()
            true
        } else {
            false
        }
    }
    override suspend fun tabs(action: String, index: Int?): String = "WebView has one tab."
    override suspend fun tap(x: Int, y: Int) = withContext(Dispatchers.Main) { call("tap", x.toString(), y.toString()) }
    override suspend fun drag(fromX: Int, fromY: Int, toX: Int, toY: Int) = withContext(Dispatchers.Main) {
        call("drag", "$fromX,$fromY,$toX,$toY")
    }
    override suspend fun keys(keys: List<String>, holdMs: Long) = withContext(Dispatchers.Main) {
        val arr = JSONArray()
        keys.forEach(arr::put)
        call("keys", arr.toString(), holdMs.toString())
    }
    override suspend fun screenshot(): ByteArray? = null
    override suspend fun closeTab(index: Int?) = false

    private fun call(name: String, vararg args: String): Boolean {
        val joined = args.joinToString(",") { JSONObject.quote(it) }
        return eval("window.__maxos.$name($joined)") == "true"
    }

    private fun eval(script: String): String? = runCatching {
        var result: String? = null
        web.evaluateJavascript(script) { result = it?.trim('"') }
        result
    }.getOrNull()
}
