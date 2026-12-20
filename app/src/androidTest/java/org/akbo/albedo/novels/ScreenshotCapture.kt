package org.akbo.albedo.novels

import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.akbo.albedo.novels.data.auth.SignInState
import org.akbo.albedo.novels.data.auth.SignOutReason
import org.akbo.albedo.novels.domain.AppArea
import org.akbo.albedo.novels.domain.FormErrors
import org.akbo.albedo.novels.domain.Message
import org.akbo.albedo.novels.domain.RegistrationField
import org.akbo.albedo.novels.domain.RegistrationForm
import org.akbo.albedo.novels.domain.ResetOutcome
import org.akbo.albedo.novels.domain.asForm
import org.akbo.albedo.novels.ui.account.AccountScreen
import org.akbo.albedo.novels.ui.signedin.PlaceholderScreen
import org.akbo.albedo.novels.ui.signedin.SignedInShell
import org.akbo.albedo.novels.ui.signedin.openArea
import org.akbo.albedo.novels.ui.signedout.CreateAccountScreen
import org.akbo.albedo.novels.ui.signedout.CreateAccountState
import org.akbo.albedo.novels.ui.signedout.ForgotPasswordScreen
import org.akbo.albedo.novels.ui.signedout.ForgotPasswordState
import org.akbo.albedo.novels.ui.signedout.SignedOutNotice
import org.akbo.albedo.novels.ui.signedout.SignedOutScreen
import org.akbo.albedo.novels.ui.theme.AlbedoTheme
import org.akbo.albedo.novels.ui.writer.BecomeWriterScreen
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Renders screens with fixture states and saves PNGs to the app's `files/screenshots` for the pull
 * request. CI pulls them with `run-as`; the assertions live in the other tests.
 */
@RunWith(AndroidJUnit4::class)
class ScreenshotCapture {
    @get:Rule
    val composeRule = createComposeRule()

    private fun capture(
        name: String,
        content: @Composable () -> Unit,
    ) {
        composeRule.setContent { AlbedoTheme { content() } }
        save(name)
    }

    private fun save(name: String) {
        composeRule.waitForIdle()
        val bitmap = composeRule.onRoot().captureToImage().asAndroidBitmap()
        val directory =
            File(InstrumentationRegistry.getInstrumentation().targetContext.filesDir, "screenshots").apply {
                mkdirs()
            }
        File(directory, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun signedOut() =
        capture("signed-out") {
            SignedOutScreen(signInState = SignInState.Idle, onSignIn = {}, onCreateAccount = {}, onForgotPassword = {})
        }

    @Test
    fun signedOutAfterPasswordChange() =
        capture("signed-out-password-changed") {
            SignedOutScreen(
                signInState = SignInState.Idle,
                notice = SignedOutNotice.Ended(SignOutReason.PASSWORD_CHANGED),
                onSignIn = {},
                onCreateAccount = {},
                onForgotPassword = {},
            )
        }

    @Test
    fun createAccountWithErrors() =
        capture("create-account") {
            CreateAccountScreen(
                state =
                    CreateAccountState(
                        form = RegistrationForm(username = "me", emailAddress = "nimali@example.org"),
                        errors =
                            FormErrors(
                                fields =
                                    mapOf(
                                        RegistrationField.USERNAME to Message.USERNAME_NOT_AVAILABLE.asForm(),
                                        RegistrationField.PASSWORD to Message.PASSWORD_RULE.asForm(),
                                    ),
                                form = Message.RATE_LIMITED.asForm(),
                            ),
                    ),
                onChange = {},
                onSubmit = {},
                onBack = {},
                onSignIn = {},
            )
        }

    @Test
    fun forgotPasswordSent() =
        capture("forgot-password") {
            ForgotPasswordScreen(
                state = ForgotPasswordState(username = "nimali_reads", outcome = ResetOutcome.SENT),
                onChange = {},
                onSubmit = {},
                onBack = {},
            )
        }

    @Test
    fun readerAccount() =
        capture("account") {
            SignedInShell(roles = Fixtures.reader, startArea = AppArea.ACCOUNT) { _, _ ->
                AccountScreen(
                    state = Fixtures.accountState,
                    onRetry = {},
                    onProfileChange = {},
                    onSaveProfile = {},
                    onPasswordChange = {},
                    onChangePassword = {},
                    onSignOut = {},
                )
            }
        }

    @Test
    fun becomeWriterPending() =
        capture("become-writer-pending") {
            SignedInShell(roles = Fixtures.reader, startArea = AppArea.BECOME_WRITER) { _, _ ->
                BecomeWriterScreen(
                    state = Fixtures.pendingWriterRequest,
                    onRetry = {},
                    onRequest = {},
                    onRefreshAccess = {},
                )
            }
        }

    @Test
    fun editorHome() =
        capture("editor-home") {
            SignedInShell(roles = Fixtures.editor) { area, _ -> PlaceholderScreen(area) }
        }

    @Test
    fun readerOpensAdmin() {
        lateinit var navController: NavHostController
        composeRule.setContent {
            AlbedoTheme {
                navController = rememberNavController()
                SignedInShell(
                    roles = Fixtures.reader,
                    navController = navController,
                ) { area, _ -> PlaceholderScreen(area) }
            }
        }
        composeRule.runOnIdle { navController.openArea(AppArea.ADMIN) }
        save("forbidden")
    }
}
