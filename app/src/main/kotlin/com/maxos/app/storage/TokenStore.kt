package com.maxos.app.storage

import android.content.Context

/** Connector tokens are Keystore-encrypted. Only counts and lengths are logged. */
class TokenStore(context: Context) {
    private val prefs = securePrefs(context.applicationContext, "maxos_connectors")
    fun google(): String? = prefs.getString("google_token", null)?.takeIf { it.isNotBlank() }
    fun setGoogle(token: String) = prefs.edit().putString("google_token", token.trim()).apply()
    fun clearGoogle() = prefs.edit().remove("google_token").apply()
    fun openCode(): String? = prefs.getString("opencode_password", null)?.takeIf { it.isNotBlank() }
    fun setOpenCode(password: String) = prefs.edit().putString("opencode_password", password.trim()).apply()
}
