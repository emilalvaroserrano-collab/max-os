package com.maxos.app

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.maxos.app.storage.AgentSettings
import com.maxos.app.storage.SecureApiKeyStore
import com.maxos.app.ui.MainActivity
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OnboardingInstrumentedTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Before fun resetOnboarding() {
        AgentSettings(context).onboarded = false
        SecureApiKeyStore(context).clear()
    }

    @After fun clearKey() {
        SecureApiKeyStore(context).clear()
    }

    @Test fun firstLaunchWalksThroughDisclosureAndVoiceChoiceToSetup() {
        ActivityScenario.launch(MainActivity::class.java).use {
            compose.onNodeWithText("Before we start").assertIsDisplayed()
            compose.onNodeWithText("I understand").performClick()
            compose.onNodeWithText("Pick your Max voice").assertIsDisplayed()
            compose.onNode(hasText("Continue with", substring = true)).performClick()
            compose.onNodeWithText("Almost there").assertIsDisplayed()
            compose.onNodeWithText("Service key").assertIsDisplayed()
        }
    }
}
