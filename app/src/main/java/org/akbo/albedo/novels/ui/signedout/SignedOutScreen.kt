package org.akbo.albedo.novels.ui.signedout

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import org.akbo.albedo.novels.R
import org.akbo.albedo.novels.data.auth.SignInError
import org.akbo.albedo.novels.data.auth.SignInState
import org.akbo.albedo.novels.data.auth.SignOutReason
import org.akbo.albedo.novels.ui.components.BusyButton
import org.akbo.albedo.novels.ui.components.Notice
import org.akbo.albedo.novels.ui.components.NoticeTone
import org.akbo.albedo.novels.ui.theme.AlbedoTheme

/** What the signed-out screen tells the user above the actions. */
sealed interface SignedOutNotice {
    data class Ended(
        val reason: SignOutReason,
    ) : SignedOutNotice

    data object AccountCreated : SignedOutNotice
}

/** The start screen while nobody is signed in. */
@Composable
fun SignedOutScreen(
    signInState: SignInState,
    onSignIn: () -> Unit,
    onCreateAccount: () -> Unit,
    onForgotPassword: () -> Unit,
    modifier: Modifier = Modifier,
    notice: SignedOutNotice? = null,
) {
    val busy = signInState == SignInState.InBrowser || signInState == SignInState.Completing
    Scaffold(modifier = modifier.fillMaxSize()) { padding ->
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 32.dp, vertical = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = stringResource(R.string.app_name),
                style = MaterialTheme.typography.headlineLarge,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Text(
                text = stringResource(R.string.signed_out_body),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            noticeText(notice)?.let { (text, tone) -> Notice(text = text, tone = tone) }
            if (signInState is SignInState.Failed) {
                Notice(text = stringResource(signInState.error.stringRes()), tone = NoticeTone.ERROR)
            }
            BusyButton(
                label = stringResource(R.string.sign_in),
                busyLabel = stringResource(R.string.signing_in),
                // The browser may be closed without a redirect; the button stays usable to start over.
                busy = signInState == SignInState.Completing,
                onClick = onSignIn,
            )
            OutlinedButton(onClick = onCreateAccount, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.create_account))
            }
            TextButton(onClick = onForgotPassword, enabled = !busy) {
                Text(stringResource(R.string.forgot_password))
            }
        }
    }
}

private fun SignInError.stringRes(): Int =
    when (this) {
        SignInError.NO_BROWSER -> R.string.sign_in_error_no_browser
        SignInError.DENIED -> R.string.sign_in_error_denied
        SignInError.FAILED -> R.string.sign_in_error_failed
        SignInError.NETWORK -> R.string.sign_in_error_network
    }

@Composable
private fun noticeText(notice: SignedOutNotice?): Pair<String, NoticeTone>? =
    when (notice) {
        null -> null
        SignedOutNotice.AccountCreated -> stringResource(R.string.notice_account_created) to NoticeTone.SUCCESS
        is SignedOutNotice.Ended ->
            when (notice.reason) {
                SignOutReason.SIGNED_OUT -> stringResource(R.string.notice_signed_out) to NoticeTone.INFO
                SignOutReason.SESSION_EXPIRED -> stringResource(R.string.notice_session_expired) to NoticeTone.WARNING
                SignOutReason.PASSWORD_CHANGED -> stringResource(R.string.notice_password_changed) to NoticeTone.SUCCESS
            }
    }

@Preview
@Composable
private fun SignedOutScreenPreview() {
    AlbedoTheme {
        SignedOutScreen(SignInState.Idle, onSignIn = {}, onCreateAccount = {}, onForgotPassword = {})
    }
}
