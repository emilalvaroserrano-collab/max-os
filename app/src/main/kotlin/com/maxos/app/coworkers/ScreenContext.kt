package com.maxos.app.coworkers

/** Window identity and geometry, separate from the text exposed to the model. */
data class WindowContext(
    val windowId: Int,
    val displayId: Int,
    val rotation: Int,
    val width: Int,
    val height: Int,
    val keyboardVisible: Boolean = false
)

/** Short-lived, in-memory comparison only. Never retain Android handles, log, or serialize it. */
class ScreenContext(read: ScreenRead) {
    private val window = read.window
    private val pkg = read.packageName
    private val text = VolatileContent.normalize(read.text)
    private val protected = read.secure
    private val nodes = read.index.mapValues { it.value.forComparison() }

    fun matches(read: ScreenRead): Boolean = !protected && !read.secure && pkg == read.packageName &&
        window == read.window && text == VolatileContent.normalize(read.text) && nodes.size == read.index.size &&
        read.index.all { (id, node) -> nodes[id] == node.forComparison() }

    private fun UiNode.forComparison(): UiNode {
        val volatile = VolatileContent.ignore(this)
        return copy(
            text = text.takeUnless { password || volatile },
            desc = desc.takeUnless { password || volatile },
            children = emptyList(),
            handle = null
        )
    }
}
