package com.maxos.app.service

import android.content.Context
import com.maxos.app.access.MaxOsAccessibilityService
import com.maxos.app.skills.AndroidPhoneApps
import com.maxos.app.skills.DirectSkill
import com.maxos.app.skills.MaxNotificationListener
import com.maxos.app.skills.NotificationSkill
import com.maxos.app.skills.ReminderSkill
import com.maxos.app.skills.RoutineSkill
import com.maxos.app.skills.Skill
import com.maxos.app.storage.reminderStore
import com.maxos.app.storage.routineStore

/** Everything Max can do without the screen, backed by the real phone. */
fun phoneSkills(context: Context): List<Skill> = listOf(
    DirectSkill(AndroidPhoneApps(context)),
    RoutineSkill(routineStore(context)) { MaxOsAccessibilityService.instance.value != null },
    NotificationSkill(MaxNotificationListener.inbox),
    ReminderSkill(reminderStore(context), AndroidReminderClock(context))
)
