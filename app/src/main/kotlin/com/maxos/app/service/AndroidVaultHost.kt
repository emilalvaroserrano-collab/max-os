package com.maxos.app.service

import android.content.Context
import com.maxos.app.access.MaxOsAccessibilityService
import com.maxos.app.skills.PasswordField
import com.maxos.app.skills.VaultHost
import com.maxos.app.skills.passwordFieldIn
import com.maxos.app.ui.VaultPromptActivity

/** The vault's reach into the phone: the password box in front, and the reveal window. */
class AndroidVaultHost(private val context: Context) : VaultHost {
    private val controller get() = MaxOsAccessibilityService.instance.value?.controller

    override suspend fun passwordField(target: String): PasswordField? = controller?.let { passwordFieldIn(it.readScreen(false), target, ::appName) }

    override suspend fun type(field: PasswordField, value: String): Boolean = controller?.fillField(field.id, value, secretOk = true)?.ok == true

    override suspend fun reveal(label: String, value: String): Boolean = VaultPromptActivity.reveal(context, label, value)

    private fun appName(pkg: String): String = runCatching {
        context.packageManager.getApplicationLabel(context.packageManager.getApplicationInfo(pkg, 0)).toString()
    }.getOrDefault(pkg)
}
