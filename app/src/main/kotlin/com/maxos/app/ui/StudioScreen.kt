package com.maxos.app.ui

import android.annotation.SuppressLint
import android.view.ViewGroup
import android.webkit.WebSettings
import android.webkit.WebView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.maxos.app.studio.StudioHolder
import kotlinx.serialization.json.JsonObject

/** Offline Studio renderer: local assets only, no network, JSON in, no model JavaScript ever. */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun StudioScreen(onExit: () -> Unit) {
    val context = LocalContext.current
    val web = remember {
        WebView(context.applicationContext).apply {
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            settings.javaScriptEnabled = true
            settings.blockNetworkLoads = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.cacheMode = WebSettings.LOAD_NO_CACHE
            loadUrl("file:///android_asset/studio/index.html")
        }
    }
    DisposableEffect(web) {
        fun call(name: String, arg: String = "{}") = runCatching {
            web.evaluateJavascript("window.maxos.$name($arg)", null)
            true
        }.getOrDefault(false)
        StudioHolder.render = { kind, spec -> call("render", "'$kind',${kotlinx.serialization.json.Json.encodeToString(spec)}") }
        StudioHolder.operation = { name, args ->
            when (name) {
                "edit" -> call("edit", args.toString())
                "doc_edit" -> call("edit", args.toString())
                "clear" -> call("clear")
                "undo" -> call("undo")
                "export" -> call("export", args.toString())
                "open" -> call("open", args.toString())
                else -> false
            }
        }
        StudioHolder.snapshot = { null }
        StudioHolder.open = { com.maxos.app.ui.MainActivity.showStudio() }
        StudioHolder.flush()
        onDispose(StudioHolder::clear)
    }
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Row(Modifier.fillMaxWidth().padding(8.dp)) {
            Text("Max Studio", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f).padding(8.dp))
            TextButton(onClick = { web.evaluateJavascript("window.maxos.undo()", null) }) { Text("Undo") }
            TextButton(onClick = onExit) { Text("Close") }
        }
        AndroidView(factory = { web }, modifier = Modifier.fillMaxSize().weight(1f))
    }
}

internal fun studioSpec(args: JsonObject): String = args.toString()
