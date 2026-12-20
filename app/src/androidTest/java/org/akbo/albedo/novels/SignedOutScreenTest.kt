package org.akbo.albedo.novels

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.akbo.albedo.novels.ui.signedout.CreateAccountTags
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** A fresh install starts signed out; these tests never contact a server. */
@RunWith(AndroidJUnit4::class)
class SignedOutScreenTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    private fun string(id: Int): String = composeRule.activity.getString(id)

    @Test
    fun launchesOnTheSignedOutScreen() {
        composeRule.onNodeWithText(string(R.string.app_name)).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.signed_out_body)).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.sign_in)).assertIsDisplayed().assertIsEnabled()
        composeRule.onNodeWithText(string(R.string.create_account)).assertIsDisplayed().assertIsEnabled()
        composeRule.onNodeWithText(string(R.string.forgot_password)).assertIsDisplayed()
    }

    @Test
    fun createAccountShowsTheFormAndChecksItBeforeSending() {
        composeRule.onNodeWithText(string(R.string.create_account)).performClick()

        composeRule.onNodeWithText(string(R.string.create_account_title)).assertIsDisplayed()
        composeRule.onNodeWithTag(CreateAccountTags.USERNAME).assertIsDisplayed().performTextInput("me")
        composeRule.onNodeWithTag(CreateAccountTags.EMAIL).performTextInput("not-an-email")
        composeRule.onNodeWithTag(CreateAccountTags.SUBMIT).performScrollTo().performClick()

        // Nothing is sent: the reserved username and the email address are refused on the device.
        composeRule.onNodeWithTag(CreateAccountTags.USERNAME).performScrollTo()
        composeRule.onNodeWithText(string(R.string.error_username_not_available), useUnmergedTree = true).assertExists()
        composeRule.onNodeWithText(string(R.string.error_email_invalid), useUnmergedTree = true).assertExists()
        composeRule
            .onNodeWithText(
                string(R.string.error_confirm_password_required),
                useUnmergedTree = true,
            ).assertExists()
    }

    @Test
    fun forgotPasswordAsksForTheUsername() {
        composeRule.onNodeWithText(string(R.string.forgot_password)).performClick()

        composeRule.onNodeWithText(string(R.string.forgot_password_title)).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.send_reset)).performClick()
        composeRule.onNodeWithText(string(R.string.error_reset_username_required)).assertIsDisplayed()
    }
}
