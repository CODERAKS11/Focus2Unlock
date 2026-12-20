package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w412dp-h915dp-xxhdpi")
class LaunchSmokeTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun mainActivity_rendersOnboarding_allTabs_andWebFilterSettings() {
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag("onboarding_flow_root").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("onboarding_flow_root").assertIsDisplayed()

        repeat(3) {
            composeRule.onNodeWithTag("onboarding_next_button").performClick()
            composeRule.waitForIdle()
        }
        composeRule.onNodeWithTag("setup_grant_web_filter_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("guide_got_it_button").performClick()
        composeRule.waitForIdle()

        assert(composeRule.onAllNodesWithTag("watch_ad_reward_button").fetchSemanticsNodes().isEmpty())
        composeRule.onNodeWithTag("start_focus_button").assertIsDisplayed()

        composeRule.onNodeWithTag("nav_tab_journal").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("nav_tab_settings").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("settings_list").performScrollToNode(hasTestTag("watch_ad_reward_button"))
        composeRule.onNodeWithTag("watch_ad_reward_button").assertIsDisplayed()
        composeRule.onNodeWithTag("settings_list").performScrollToNode(hasTestTag("open_adult_filter_button"))
        composeRule.onNodeWithTag("open_adult_filter_button").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("adult_filter_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("switch_safe_web_filter").assertIsDisplayed()
        composeRule.onNodeWithTag("enable_dns_vpn_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("confirm_dns_vpn_disclosure_button").assertIsDisplayed()
        composeRule.onNodeWithText("Cancel").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("enable_web_filter_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("confirm_web_filter_disclosure_button").assertIsDisplayed()
        composeRule.onNodeWithText("Cancel").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("adult_filter_back_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("open_adult_filter_button").assertIsDisplayed()

        composeRule.onNodeWithTag("settings_list").performScrollToNode(hasTestTag("switch_overtime_mode"))
        composeRule.onNodeWithTag("switch_overtime_mode").assertIsDisplayed()
        assert(composeRule.onAllNodesWithTag("clear_history_button").fetchSemanticsNodes().isEmpty())
    }
}
