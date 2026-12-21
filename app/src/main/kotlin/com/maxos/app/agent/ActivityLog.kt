package com.maxos.app.agent

/**
 * The newest actions across sessions, for the locked diagnostics page. Holds only [Ledger] entries,
 * which are already redacted, and lives in memory only.
 */
class ActivityLog(private val capacity: Int = 200) {
    private val entries = ArrayDeque<LedgerEntry>()

    @Synchronized
    fun add(entry: LedgerEntry) {
        entries.addLast(entry)
        while (entries.size > capacity) entries.removeFirst()
    }

    /** Newest first. */
    @Synchronized
    fun recent(): List<LedgerEntry> = entries.reversed()

    fun failed(): List<LedgerEntry> = recent().filter { it.status in FAILED }

    companion object {
        /** The app process's log. */
        val shared = ActivityLog()
        private val FAILED = setOf("failed", "blocked")
    }
}
