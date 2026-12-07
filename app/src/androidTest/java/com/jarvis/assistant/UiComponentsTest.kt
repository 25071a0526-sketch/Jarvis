package com.jarvis.assistant

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.jarvis.assistant.ui.MainActivity
import org.junit.Rule
import org.junit.Test

class UiComponentsTest {

    @get:Rule
    val composeRule = createEmptyComposeRule()

    @Test
    fun onboardingWizardAdvancesSteps() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        ctx.getSharedPreferences("jarvis_prefs", Context.MODE_PRIVATE).edit().clear().commit()

        ActivityScenario.launch(MainActivity::class.java).use {
            composeRule.onNodeWithText("Welcome to JARVIS").assertIsDisplayed()
            composeRule.onNodeWithText("Next").performClick()
            composeRule.onNodeWithText("Microphone & Notifications").assertIsDisplayed()
        }
    }

    @Test
    fun dashboardShowsStatusPillsAndTalkControl() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        ctx.getSharedPreferences("jarvis_prefs", Context.MODE_PRIVATE)
            .edit()
            .putBoolean("onboarding_completed", true)
            .commit()

        ActivityScenario.launch(MainActivity::class.java).use {
            composeRule.onNodeWithText("A11y").assertIsDisplayed()
            composeRule.onNodeWithText("Mic").assertIsDisplayed()
            composeRule.onNodeWithText("Models").performScrollTo().assertIsDisplayed()
        }
    }
}
