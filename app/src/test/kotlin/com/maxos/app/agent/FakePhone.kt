package com.maxos.app.agent

import com.maxos.app.coworkers.ScreenFormatter
import com.maxos.app.coworkers.ScreenRead
import com.maxos.app.coworkers.UiNode
import kotlinx.coroutines.delay

class FakePhone : PhoneController {
    val log = ArrayList<String>()
    var pkg = "com.example"
    var label: String? = null
    var password = false
    var slowMs = 0L
    var active = 0
    var maxActive = 0
    var screen: () -> ScreenRead = {
        ScreenFormatter.format(UiNode(packageName = pkg, right = 10, bottom = 10, children = List(4) { UiNode(text = "row $it", right = 5, bottom = 5) }))
    }

    private suspend fun act(s: String): ActionOutcome {
        active++
        maxActive = maxOf(maxActive, active)
        try {
            delay(slowMs)
        } finally {
            active--
        }
        log += s
        return ActionOutcome(true, s)
    }

    override suspend fun readScreen(interactiveOnly: Boolean) = screen()
    override suspend fun inspect(target: String?) = TargetInfo(label ?: target.orEmpty(), pkg, password, false)
    override suspend fun inspectAt(x: Int, y: Int) = TargetInfo(label.orEmpty(), pkg, password, false)
    override suspend fun tap(target: String, long: Boolean) = act("tap $target")
    override suspend fun tapXy(x: Int, y: Int) = act("tap_xy $x,$y")
    override suspend fun typeText(text: String, target: String?, clearFirst: Boolean, submit: Boolean) = act("type $text")
    override suspend fun scroll(direction: String, target: String?) = act("scroll $direction")
    override suspend fun go(action: String) = act("go $action")
    override suspend fun openApp(name: String) = act("open $name")
    override suspend fun waitFor(text: String?, timeoutMs: Long) = screen()
}
