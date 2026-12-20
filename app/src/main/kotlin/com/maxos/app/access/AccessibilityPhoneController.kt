package com.maxos.app.access

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction
import android.view.accessibility.AccessibilityWindowInfo
import com.maxos.app.agent.ActionOutcome
import com.maxos.app.agent.PhoneController
import com.maxos.app.agent.TargetInfo
import com.maxos.app.core.DiagLog
import com.maxos.app.coworkers.Resolution
import com.maxos.app.coworkers.ScreenFormatter
import com.maxos.app.coworkers.ScreenRead
import com.maxos.app.coworkers.SettleWatcher
import com.maxos.app.coworkers.UiNode
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** ScreenReader + Actuator on the real accessibility tree (§5.1, §5.2). */
class AccessibilityPhoneController(
    private val service: AccessibilityService,
    private val settle: SettleWatcher
) : PhoneController {
    @Volatile private var last: ScreenRead? = null

    /** Screen pixels per pixel of the last screenshot the model saw. */
    @Volatile var shotScale = 1f

    private fun tree(): UiNode? {
        val windows = service.windows.orEmpty().filter {
            it.type != AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY && it.type != AccessibilityWindowInfo.TYPE_INPUT_METHOD
        }
        val main = windows.firstOrNull { it.isActive } ?: windows.firstOrNull { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
        val root = main?.root ?: service.rootInActiveWindow ?: return null
        return NodeAdapter.convert(root)
    }

    private fun bounds(): Rect = if (Build.VERSION.SDK_INT >= 30) {
        service.getSystemService(android.view.WindowManager::class.java).maximumWindowMetrics.bounds
    } else {
        service.resources.displayMetrics.let { Rect(0, 0, it.widthPixels, it.heightPixels) }
    }

    override suspend fun readScreen(interactiveOnly: Boolean): ScreenRead = withContext(Dispatchers.Default) {
        val root = tree()
        val read = when {
            root == null -> ScreenRead.SECURE
            SensitiveApps.isSensitive(root.packageName) -> ScreenRead.SECURE.copy(packageName = root.packageName)
            else -> ScreenFormatter.format(root, interactiveOnly = interactiveOnly)
        }
        read.also { last = it }
    }

    /** Ids come from the last read; visible text is looked up on the current screen. */
    private suspend fun find(target: String): Resolution {
        val read = last
        if (read != null && ID.matches(target.trim())) {
            val r = ScreenFormatter.resolve(target, read.index)
            if (r is Resolution.Found && (r.node.handle as? AccessibilityNodeInfo)?.refresh() == true) return r
            return Resolution.NotFound
        }
        return ScreenFormatter.resolve(target, readScreen(false).index)
    }

    private suspend fun focused(): UiNode? = withContext(Dispatchers.Default) {
        fun search(n: UiNode): UiNode? = if (n.focused && n.editable) n else n.children.firstNotNullOfOrNull(::search)
        tree()?.let(::search)
    }

    private fun info(n: UiNode) = TargetInfo(n.label, n.packageName, n.password, SensitiveApps.isSensitive(n.packageName))

    override suspend fun inspect(target: String?): TargetInfo? {
        if (target != null) {
            val r = find(target)
            if (r is Resolution.Found) return info(r.node)
        } else {
            focused()?.let { return info(it) }
        }
        val pkg = withContext(Dispatchers.Default) { tree()?.packageName } ?: return TargetInfo("", null, false, true)
        return TargetInfo("", pkg, false, SensitiveApps.isSensitive(pkg))
    }

    override suspend fun inspectAt(x: Int, y: Int): TargetInfo? = withContext(Dispatchers.Default) {
        val root = tree() ?: return@withContext TargetInfo("", null, false, true)
        val px = (x * shotScale).toInt()
        val py = (y * shotScale).toInt()
        var label = ""
        var password = false
        var pkg = root.packageName

        // Deepest labelled node under the point wins.
        fun walk(n: UiNode) {
            if (!n.visible) return
            if (px in n.left until n.right && py in n.top until n.bottom) {
                if (n.label.isNotEmpty()) label = n.label
                if (n.password) password = true
                if (n.packageName.isNotEmpty()) pkg = n.packageName
            }
            n.children.forEach(::walk)
        }
        walk(root)
        TargetInfo(label, pkg, password, SensitiveApps.isSensitive(pkg))
    }

    private suspend fun after(summary: String): ActionOutcome {
        delay(100) // let the first event arrive
        settle.awaitSettled()
        return ActionOutcome(true, summary, screenAfter = readScreen(false).text)
    }

    private fun notFound(target: String, r: Resolution) = when (r) {
        is Resolution.Ambiguous -> ActionOutcome(false, "Several things match \"$target\". Pick one by id.", r.candidates)
        else -> ActionOutcome(false, "\"$target\" isn't on the screen now. Call read_screen again.")
    }

    override suspend fun tap(target: String, long: Boolean): ActionOutcome {
        val r = find(target)
        if (r !is Resolution.Found) return notFound(target, r)
        val node = r.node.handle as? AccessibilityNodeInfo ?: return notFound(target, Resolution.NotFound)
        val action = if (long) AccessibilityNodeInfo.ACTION_LONG_CLICK else AccessibilityNodeInfo.ACTION_CLICK
        var n: AccessibilityNodeInfo? = node
        while (n != null) {
            if ((if (long) n.isLongClickable else n.isClickable) && n.performAction(action)) {
                DiagLog.log { "tap: CLICK=true" }
                return after("Tapped \"${r.node.label.ifEmpty { r.id }}\".")
            }
            n = n.parent
        }
        val b = Rect().also(node::getBoundsInScreen)
        val ok = press(b.centerX(), b.centerY(), if (long) LONG_MS else TAP_MS)
        DiagLog.log { "tap: CLICK=false GESTURE=$ok" }
        return if (ok) after("Tapped \"${r.node.label.ifEmpty { r.id }}\".") else ActionOutcome(false, "The tap didn't go through.")
    }

    override suspend fun tapXy(x: Int, y: Int): ActionOutcome = if (press((x * shotScale).toInt(), (y * shotScale).toInt(), TAP_MS)) {
        after("Tapped the spot.")
    } else {
        ActionOutcome(false, "The tap didn't go through.")
    }

    private suspend fun press(x: Int, y: Int, ms: Long) = gesture(x, y, x, y, ms)

    private suspend fun gesture(x1: Int, y1: Int, x2: Int, y2: Int, ms: Long): Boolean {
        val b = bounds()
        fun cx(v: Int) = v.coerceIn(0, b.width() - 1).toFloat()
        fun cy(v: Int) = v.coerceIn(0, b.height() - 1).toFloat()
        val path = Path().apply {
            moveTo(cx(x1), cy(y1))
            if (x1 != x2 || y1 != y2) lineTo(cx(x2), cy(y2))
        }
        val g = GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path, 0, ms)).build()
        return withTimeoutOrNull(3_000) {
            suspendCancellableCoroutine { cont ->
                val sent = service.dispatchGesture(
                    g,
                    object : AccessibilityService.GestureResultCallback() {
                        override fun onCompleted(d: GestureDescription?) = cont.resumeOnce(true)
                        override fun onCancelled(d: GestureDescription?) = cont.resumeOnce(false)
                        private fun kotlinx.coroutines.CancellableContinuation<Boolean>.resumeOnce(v: Boolean) {
                            if (isActive) resume(v)
                        }
                    },
                    null
                )
                if (!sent && cont.isActive) cont.resume(false)
            }
        } ?: false
    }

    override suspend fun typeText(text: String, target: String?, clearFirst: Boolean, submit: Boolean): ActionOutcome {
        val node = if (target != null) {
            val r = find(target)
            if (r !is Resolution.Found) return notFound(target, r)
            r.node.handle as? AccessibilityNodeInfo
        } else {
            focused()?.handle as? AccessibilityNodeInfo
        } ?: return ActionOutcome(false, "No text field is focused. Give a target field.")
        if (!node.isEditable) return ActionOutcome(false, "That isn't a text field.")

        node.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        val existing = if (clearFirst || node.isShowingHintText || node.isPassword) "" else node.text?.toString().orEmpty()
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, existing + text)
        }
        val set = node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        val pasted = !set && paste(node, text)
        DiagLog.log { "type_text: SET_TEXT=$set PASTE=$pasted" }
        if (!set && !pasted) {
            return ActionOutcome(false, "Couldn't type into that field.")
        }
        if (submit) {
            node.refresh()
            val ok = Build.VERSION.SDK_INT >= 30 && node.performAction(AccessibilityAction.ACTION_IME_ENTER.id)
            if (!ok) return ActionOutcome(false, "Typed it, but couldn't press enter. Tap the send or search button instead.", screenAfter = readScreen(false).text)
        }
        return after(if (submit) "Typed and submitted." else "Typed.")
    }

    private fun paste(node: AccessibilityNodeInfo, text: String): Boolean {
        val cm = service.getSystemService(ClipboardManager::class.java)
        val previous = runCatching { cm.primaryClip }.getOrNull()
        cm.setPrimaryClip(ClipData.newPlainText("", text))
        val ok = node.performAction(AccessibilityNodeInfo.ACTION_PASTE)
        if (previous != null) {
            cm.setPrimaryClip(previous)
        } else if (Build.VERSION.SDK_INT >= 28) {
            cm.clearPrimaryClip()
        }
        return ok
    }

    override suspend fun scroll(direction: String, target: String?): ActionOutcome {
        val before = readScreen(false)
        val node: UiNode? = if (target != null) {
            val r = ScreenFormatter.resolve(target, before.index)
            if (r !is Resolution.Found) return notFound(target, r)
            r.node
        } else {
            before.index.values.filter { it.scrollable }.maxByOrNull { it.area }
        }
        val action = when (direction) {
            "down" -> AccessibilityAction.ACTION_SCROLL_DOWN
            "up" -> AccessibilityAction.ACTION_SCROLL_UP
            "left" -> AccessibilityAction.ACTION_SCROLL_LEFT
            "right" -> AccessibilityAction.ACTION_SCROLL_RIGHT
            else -> return ActionOutcome(false, "Unknown direction $direction.")
        }
        var ok = (node?.handle as? AccessibilityNodeInfo)?.performAction(action.id) ?: false
        DiagLog.log { "scroll $direction: container=${node != null} ACTION=$ok" }
        if (!ok) {
            val s = bounds()
            val b = node?.let { Rect(it.left, it.top, it.right, it.bottom) } ?: s
            val dx = b.width() / 3
            val dy = b.height() / 3
            val (x, y) = b.centerX() to b.centerY()
            // Content moves opposite to the finger.
            ok = when (direction) {
                "down" -> gesture(x, y + dy, x, y - dy, SWIPE_MS)
                "up" -> gesture(x, y - dy, x, y + dy, SWIPE_MS)
                "right" -> gesture(x + dx, y, x - dx, y, SWIPE_MS)
                else -> gesture(x - dx, y, x + dx, y, SWIPE_MS)
            }
        }
        DiagLog.log { "scroll $direction: done=$ok" }
        if (!ok) return ActionOutcome(false, "Couldn't scroll.")
        val o = after("Scrolled $direction.")
        return if (last?.hash == before.hash) o.copy(summary = "Nothing moved; that's the end.") else o
    }

    override suspend fun go(action: String): ActionOutcome {
        val id = when (action) {
            "back" -> AccessibilityService.GLOBAL_ACTION_BACK
            "home" -> AccessibilityService.GLOBAL_ACTION_HOME
            "recents" -> AccessibilityService.GLOBAL_ACTION_RECENTS
            "notifications" -> AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS
            "quick_settings" -> AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS
            else -> return ActionOutcome(false, "Unknown action $action.")
        }
        return if (service.performGlobalAction(id)) after("Done: $action.") else ActionOutcome(false, "The phone refused $action.")
    }

    override suspend fun openApp(name: String): ActionOutcome {
        val pm = service.packageManager
        val apps = withContext(Dispatchers.IO) {
            pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
                .map { LaunchableApp(it.loadLabel(pm).toString(), it.activityInfo.packageName) }
        }
        val hits = AppMatcher.match(name, apps)
        if (hits.isEmpty()) return ActionOutcome(false, "No app called $name is installed.")
        if (hits.size > 1) return ActionOutcome(false, "Several apps match $name. Ask which one.", hits.take(5).map { it.label })
        val intent = pm.getLaunchIntentForPackage(hits[0].packageName) ?: return ActionOutcome(false, "Couldn't open ${hits[0].label}.")
        service.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        withTimeoutOrNull(4_000) {
            while (withContext(Dispatchers.Default) { tree()?.packageName } != hits[0].packageName) delay(100)
        } ?: return ActionOutcome(false, "${hits[0].label} didn't come to the front.")
        return after("Opened ${hits[0].label}.")
    }

    override suspend fun waitFor(text: String?, timeoutMs: Long): ScreenRead {
        if (text == null) {
            settle.awaitSettled(maxMs = timeoutMs)
            return readScreen(false)
        }
        withTimeoutOrNull(timeoutMs) {
            while (!readScreen(false).text.contains(text, ignoreCase = true)) delay(250)
        }
        return readScreen(false)
    }

    private companion object {
        val ID = Regex("n\\d+", RegexOption.IGNORE_CASE)
        const val TAP_MS = 60L
        const val LONG_MS = 600L
        const val SWIPE_MS = 300L
    }
}
