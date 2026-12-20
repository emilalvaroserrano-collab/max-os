package com.maxos.app.coworkers

/**
 * Labels that change on their own: a clock, a countdown, a battery or progress percentage. Comparing
 * them as content makes an unchanged screen look new, which turns into stale-screen refusals and
 * "nothing changed" failures on a timer. Only a whole label on a node that cannot be acted on is
 * ignored; a time inside a longer label ("Meeting at 10:30") is still compared.
 */
object VolatileContent {
    private val CLOCK_24 = Regex("""^([01]?\d|2[0-3]):[0-5]\d(:[0-5]\d)?$""")
    private val CLOCK_12 = Regex("""^(1[0-2]|0?[1-9]):[0-5]\d(:[0-5]\d)?\s?[ap]\.?m\.?$""", RegexOption.IGNORE_CASE)
    private val DURATION = Regex("""^\d{1,3}:\d{2}(:[0-5]\d)?$""")
    private val PERCENT = Regex("""^\d{1,3}\s?%$""")
    private val COUNTDOWN = Regex("""^\d{1,3}\s?(s|sec|secs|seconds|m|min|mins|minutes|h|hr|hrs|hours)(\s?(left|remaining|ago))?$""", RegexOption.IGNORE_CASE)
    private val RELATIVE = Regex("""^(just now|\d{1,3}\s?(s|m|h|d)\s?ago)$""", RegexOption.IGNORE_CASE)

    /** A label that is only a time, a countdown or a percentage. */
    fun isVolatile(label: String): Boolean {
        val t = label.trim()
        if (t.isEmpty()) return false
        return CLOCK_24.matches(t) || CLOCK_12.matches(t) || DURATION.matches(t) ||
            PERCENT.matches(t) || COUNTDOWN.matches(t) || RELATIVE.matches(t)
    }

    /** True when the node is a plain label that no action can target, and the label itself is volatile. */
    fun ignore(node: UiNode): Boolean = !node.interactive && !node.focused && !node.editable && isVolatile(node.label)

    /**
     * The formatter's lines look like `n12 txt "10:30"` or `n12 txt "10:30" scr`. Only `txt` lines
     * are non-interactive; a volatile label there is blanked before comparison.
     */
    private val TXT_LINE = Regex("""^(n\d+ txt) "([^"]*)"(.*)$""")

    fun normalize(text: String): String = text.lineSequence().joinToString("\n") { line ->
        val m = TXT_LINE.matchEntire(line) ?: return@joinToString line
        if (isVolatile(m.groupValues[2])) "${m.groupValues[1]} \"\"${m.groupValues[3]}" else line
    }
}
