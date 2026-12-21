package com.maxos.app.observer

import android.content.Context
import android.content.SharedPreferences

/**
 * How long resolved and dismissed records are kept. Open gaps are never removed by retention;
 * only the explicit delete clears them. [KEEP_ALL] turns automatic cleanup off.
 */
class ObserverRetention(private val prefs: SharedPreferences) {
    fun days(): Int = prefs.getInt(KEY, DEFAULT_DAYS).takeIf { it in OPTIONS } ?: DEFAULT_DAYS

    fun setDays(days: Int) {
        require(days in OPTIONS) { "Unsupported retention period" }
        prefs.edit().putInt(KEY, days).apply()
    }

    companion object {
        const val KEEP_ALL = 0
        const val DEFAULT_DAYS = 30
        val OPTIONS = listOf(7, 30, 90, KEEP_ALL)
        private const val KEY = "retention_days"
        private const val FILE = "maxos_observer"

        fun open(context: Context): ObserverRetention =
            ObserverRetention(context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE))
    }
}
