package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DeviceAnalysisFlowRobolectricTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun `hardware compatibility check completes without crashing across onboarding, refresh, home, and settings`() {
        composeRule.mainClock.autoAdvance = false
        composeRule.mainClock.advanceTimeBy(1_200L)
        composeRule.waitForIdle()
        composeRule.mainClock.autoAdvance = true

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag("onboarding_screen").fetchSemanticsNodes().isNotEmpty() ||
                composeRule.onAllNodesWithTag("home_screen").fetchSemanticsNodes().isNotEmpty()
        }

        if (composeRule.onAllNodesWithTag("onboarding_primary_button").fetchSemanticsNodes().isNotEmpty()) {
            // Advance through all 3 onboarding pages and tap "Analyze my device"
            repeat(3) {
                composeRule.onNodeWithTag("onboarding_primary_button").performClick()
                composeRule.waitForIdle()
            }

            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.onAllNodesWithTag("device_analysis_screen").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithTag("device_analysis_screen").assertIsDisplayed()

            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.onAllNodesWithTag("device_analysis_continue").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithTag("device_analysis_list")
                .performScrollToNode(hasTestTag("device_processor_card"))
            composeRule.onNodeWithTag("device_processor_card").assertIsDisplayed()
            composeRule.onNodeWithTag("device_analysis_list")
                .performScrollToNode(hasTestTag("device_backends_card"))
            composeRule.onNodeWithTag("device_backends_card").assertIsDisplayed()

            composeRule.onNodeWithTag("device_analysis_refresh").performClick()
            composeRule.waitForIdle()

            composeRule.onNodeWithTag("device_analysis_continue").performClick()
        }

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag("home_screen").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("home_screen").assertIsDisplayed()

        composeRule.onNodeWithTag("home_settings_button").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag("settings_screen").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("settings_hf_token_card").assertIsDisplayed()
        composeRule.onNodeWithTag("settings_list")
            .performScrollToNode(hasTestTag("settings_open_device_analysis"))
        composeRule.onNodeWithTag("settings_open_device_analysis").performClick()

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag("device_analysis_list").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("device_analysis_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("device_analysis_list")
            .performScrollToNode(hasTestTag("device_processor_card"))
        composeRule.onNodeWithTag("device_processor_card").assertIsDisplayed()
        composeRule.onNodeWithTag("device_analysis_list")
            .performScrollToNode(hasTestTag("device_backends_card"))
        composeRule.onNodeWithTag("device_backends_card").assertIsDisplayed()
    }
}
