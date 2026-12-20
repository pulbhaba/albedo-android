package org.akbo.albedo.novels

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SignedOutScreenTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun launchesOnTheSignedOutScreen() {
        val activity = composeRule.activity

        composeRule.onNodeWithText(activity.getString(R.string.app_name)).assertIsDisplayed()
        composeRule.onNodeWithText(activity.getString(R.string.signed_out_body)).assertIsDisplayed()
        // Sign-in stays disabled until the PKCE flow is wired up.
        composeRule
            .onNodeWithText(activity.getString(R.string.sign_in))
            .assertIsDisplayed()
            .assertIsNotEnabled()
    }
}
