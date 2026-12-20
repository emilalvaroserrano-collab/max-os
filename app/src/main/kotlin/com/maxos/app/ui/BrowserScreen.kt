package com.maxos.app.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.view.ViewGroup
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.net.toUri
import com.maxos.app.browser.AndroidWebEngine
import com.maxos.app.browser.BrowserHolder
import com.maxos.app.core.ActivityBridge
import com.maxos.app.core.DiagLog

/** Full-screen Max Browser. The WebView is internet-facing and never runs model-written JavaScript. */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun BrowserScreen(startUrl: String, onExit: () -> Unit) {
    val context = LocalContext.current
    var address by remember { mutableStateOf(startUrl) }
    var progress by remember { mutableStateOf(0) }
    val web = remember {
        WebView(context.applicationContext).apply {
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            settings.javaScriptEnabled = true
            settings.safeBrowsingEnabled = true
            settings.setGeolocationEnabled(false)
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.javaScriptCanOpenWindowsAutomatically = false
            settings.blockNetworkLoads = false
            settings.cacheMode = WebSettings.LOAD_NO_CACHE
            settings.userAgentString = settings.userAgentString + " MaxOSBrowser"
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView?, url: String?) {
                    url?.let { address = it }
                    runCatching {
                        view?.evaluateJavascript(context.assets.open("browser/agent.js").bufferedReader().use { it.readText() }, null)
                    }.onFailure { DiagLog.log { "browser script failed" } }
                }
            }
            webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                    progress = newProgress
                }
            }
            loadUrl(startUrl)
        }
    }
    DisposableEffect(web) {
        val engine = AndroidWebEngine(web)
        BrowserHolder.register(engine) { url, google ->
            if (google) {
                CustomTabsIntent.Builder()
                    .setToolbarColor(Color.parseColor("#0B0C0E"))
                    .setShowTitle(true)
                    .build()
                    .launchUrl(context, url.toUri())
                ActivityBridge.tracker?.browser("Secure sign-in: $url")
            } else {
                web.post { web.loadUrl(url) }
            }
        }
        onDispose {
            BrowserHolder.clear()
            web.destroy()
        }
    }
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        if (progress in 1..99) LinearProgressIndicator(progress = { progress / 100f }, modifier = Modifier.fillMaxWidth().height(2.dp))
        Row(Modifier.fillMaxWidth().padding(8.dp)) {
            TextField(
                value = address,
                onValueChange = { address = it },
                singleLine = true,
                modifier = Modifier.weight(1f),
                label = { Text("Address") }
            )
            TextButton(onClick = { web.loadUrl(address) }) { Text("Go") }
            TextButton(onClick = { if (web.canGoBack()) web.goBack() }) { Text("Back") }
            TextButton(onClick = onExit) { Text("Close") }
        }
        AndroidView(factory = { web }, modifier = Modifier.fillMaxSize().weight(1f))
    }
}

internal fun browserScript(context: Context): String = context.assets.open("browser/agent.js").bufferedReader().use { it.readText() }
