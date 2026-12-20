package com.maxos.app.service

import android.content.Context
import com.maxos.app.access.InstalledApps
import com.maxos.app.access.MaxOsAccessibilityService
import com.maxos.app.browser.BrowserHolder
import com.maxos.app.browser.BrowserSkill
import com.maxos.app.browser.browserStores
import com.maxos.app.browser.openSecureTab
import com.maxos.app.connectors.GmailClient
import com.maxos.app.core.ActivityBridge
import com.maxos.app.skills.AndroidPhoneApps
import com.maxos.app.skills.DirectSkill
import com.maxos.app.skills.GameSkill
import com.maxos.app.skills.GmailSkill
import com.maxos.app.skills.ListAppsSkill
import com.maxos.app.skills.MaxNotificationListener
import com.maxos.app.skills.NotificationSkill
import com.maxos.app.skills.ReminderSkill
import com.maxos.app.skills.RoutineSkill
import com.maxos.app.skills.Skill
import com.maxos.app.skills.VaultSkill
import com.maxos.app.storage.SheetAuthGate
import com.maxos.app.storage.TokenStore
import com.maxos.app.storage.Vault
import com.maxos.app.storage.reminderStore
import com.maxos.app.storage.routineStore
import com.maxos.app.studio.StudioSkill
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient

/** Everything Max can do without the screen, backed by the real phone. */
fun phoneSkills(context: Context): List<Skill> {
    val tokens = TokenStore(context)
    val http = OkHttpClient()
    val vault = Vault.open(context, SheetAuthGate())
    val browser = browserStores(context)
    return listOf(
        DirectSkill(AndroidPhoneApps(context)),
        BrowserSkill(
            current = BrowserHolder::current,
            open = { url, google ->
                if (google) {
                    if (!openSecureTab(context, url)) com.maxos.app.ui.MainActivity.openBrowser(context, url)
                } else {
                    com.maxos.app.ui.MainActivity.openBrowser(context, url)
                }
            },
            domains = context.resources.openRawResource(com.maxos.app.R.raw.sensitive_domains).bufferedReader().use { Json.decodeFromString(it.readText()) },
            activity = ActivityBridge.tracker,
            sitePrefs = browser.sitePrefs,
            history = browser.history
        ),
        ListAppsSkill(InstalledApps.get(context)::live),
        RoutineSkill(routineStore(context), InstalledApps.get(context)::live) { MaxOsAccessibilityService.instance.value != null },
        NotificationSkill(MaxNotificationListener.inbox),
        GmailSkill(GmailClient(http, { tokens.google() })),
        VaultSkill(vault),
        StudioSkill(),
        GameSkill(),
        ReminderSkill(reminderStore(context), AndroidReminderClock(context))
    )
}
