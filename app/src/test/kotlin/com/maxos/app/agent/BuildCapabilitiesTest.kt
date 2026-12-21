package com.maxos.app.agent

import com.maxos.app.BuildConfig
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BuildCapabilitiesTest {
    @Test fun restrictedSetupMatchesDispatchAndExcludesIndirectAutomation() {
        val names = BuildCapabilities.declarations(false).map { it.jsonObject.str("name") }.toSet()
        assertEquals(ToolRouter.ALL.filter { BuildCapabilities.allows(it, false) }.toSet(), names)
        assertTrue("email_search" in names && "confirm_action" in names)
        for (tool in ToolRouter.PHONE + listOf("watch", "run_task", "routine", "reminder", "play_game", "code_task", "unknown")) {
            assertFalse(tool, BuildCapabilities.allows(tool, false))
        }
        assertEquals(ToolDeclarations.array, BuildCapabilities.declarations(true))
    }

    @Test fun defaultsFollowTheVariantBuildConfig() {
        if (BuildConfig.PHONE_CONTROL) {
            assertTrue(BuildCapabilities.allows("tap"))
            assertTrue(BuildCapabilities.allows("run_task"))
        } else {
            assertFalse("restricted build must not allow phone actions", BuildCapabilities.allows("tap"))
            assertFalse("restricted build must not allow tasks", BuildCapabilities.allows("run_task"))
            assertTrue("restricted build keeps connectors", BuildCapabilities.allows("calendar"))
            assertFalse("restricted declarations omit phone tools", BuildCapabilities.declarations().any { it.jsonObject.str("name") == "tap" })
        }
    }
}
