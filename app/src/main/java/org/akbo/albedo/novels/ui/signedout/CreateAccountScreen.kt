package org.akbo.albedo.novels.ui.signedout

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import org.akbo.albedo.novels.R
import org.akbo.albedo.novels.domain.AccountRules
import org.akbo.albedo.novels.domain.Message
import org.akbo.albedo.novels.domain.RegistrationField
import org.akbo.albedo.novels.domain.RegistrationForm
import org.akbo.albedo.novels.domain.ResetOutcome
import org.akbo.albedo.novels.domain.asForm
import org.akbo.albedo.novels.ui.components.BusyButton
import org.akbo.albedo.novels.ui.components.FormTextField
import org.akbo.albedo.novels.ui.components.Notice
import org.akbo.albedo.novels.ui.components.NoticeTone
import org.akbo.albedo.novels.ui.components.text

object CreateAccountTags {
    const val USERNAME = "create-account-username"
    const val DISPLAY_NAME = "create-account-display-name"
    const val EMAIL = "create-account-email"
    const val PASSWORD = "create-account-password"
    const val CONFIRM_PASSWORD = "create-account-confirm-password"
    const val SUBMIT = "create-account-submit"
}

/** A signed-out screen with a back arrow and a scrolling column of content. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SignedOutFormScaffold(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = { Text(title) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            painterResource(R.drawable.ic_arrow_back),
                            contentDescription = stringResource(R.string.action_back),
                        )
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            content()
        }
    }
}

@Composable
fun CreateAccountScreen(
    state: CreateAccountState,
    onChange: (RegistrationForm) -> Unit,
    onSubmit: () -> Unit,
    onBack: () -> Unit,
    onSignIn: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val form = state.form
    val enabled = !state.submitting
    SignedOutFormScaffold(title = stringResource(R.string.create_account_title), onBack = onBack, modifier = modifier) {
        Text(
            stringResource(R.string.create_account_body),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        state.errors.form?.let { Notice(text = it.text(), tone = NoticeTone.ERROR) }
        FormTextField(
            value = form.username,
            onValueChange = { onChange(form.copy(username = it.take(AccountRules.USERNAME_MAX_LENGTH))) },
            label = stringResource(R.string.label_username),
            hint = stringResource(R.string.hint_username),
            error = state.errors[RegistrationField.USERNAME],
            keyboardType = KeyboardType.Ascii,
            enabled = enabled,
            testTag = CreateAccountTags.USERNAME,
        )
        FormTextField(
            value = form.displayName,
            onValueChange = { onChange(form.copy(displayName = it)) },
            label = stringResource(R.string.field_optional, stringResource(R.string.label_display_name)),
            hint = stringResource(R.string.hint_display_name),
            error = state.errors[RegistrationField.DISPLAY_NAME],
            enabled = enabled,
            testTag = CreateAccountTags.DISPLAY_NAME,
        )
        FormTextField(
            value = form.emailAddress,
            onValueChange = { onChange(form.copy(emailAddress = it)) },
            label = stringResource(R.string.label_email),
            error = state.errors[RegistrationField.EMAIL],
            keyboardType = KeyboardType.Email,
            enabled = enabled,
            testTag = CreateAccountTags.EMAIL,
        )
        FormTextField(
            value = form.password,
            onValueChange = { onChange(form.copy(password = it)) },
            label = stringResource(R.string.label_password),
            hint = stringResource(R.string.error_password_rule),
            error = state.errors[RegistrationField.PASSWORD],
            isPassword = true,
            enabled = enabled,
            testTag = CreateAccountTags.PASSWORD,
        )
        FormTextField(
            value = form.confirmPassword,
            onValueChange = { onChange(form.copy(confirmPassword = it)) },
            label = stringResource(R.string.label_confirm_password),
            error = state.errors[RegistrationField.CONFIRM_PASSWORD],
            isPassword = true,
            enabled = enabled,
            imeAction = ImeAction.Done,
            testTag = CreateAccountTags.CONFIRM_PASSWORD,
        )
        BusyButton(
            label = stringResource(R.string.create_account),
            busyLabel = stringResource(R.string.creating_account),
            busy = state.submitting,
            onClick = onSubmit,
            modifier = Modifier.padding(top = 8.dp).testTag(CreateAccountTags.SUBMIT),
        )
        TextButton(onClick = onSignIn, enabled = enabled) {
            Text(stringResource(R.string.have_account))
        }
    }
}

@Composable
fun ForgotPasswordScreen(
    state: ForgotPasswordState,
    onChange: (String) -> Unit,
    onSubmit: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    SignedOutFormScaffold(
        title = stringResource(R.string.forgot_password_title),
        onBack = onBack,
        modifier = modifier,
    ) {
        Text(
            stringResource(R.string.forgot_password_body),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        when (state.outcome) {
            ResetOutcome.SENT -> Notice(text = stringResource(R.string.reset_sent), tone = NoticeTone.SUCCESS)
            ResetOutcome.RATE_LIMITED ->
                Notice(
                    text = stringResource(R.string.error_rate_limited),
                    tone = NoticeTone.ERROR,
                )
            ResetOutcome.UNREACHABLE ->
                Notice(
                    text = stringResource(R.string.error_account_unreachable),
                    tone = NoticeTone.ERROR,
                )
            ResetOutcome.FAILED -> Notice(text = stringResource(R.string.error_reset_failed), tone = NoticeTone.ERROR)
            null -> Unit
        }
        FormTextField(
            value = state.username,
            onValueChange = onChange,
            label = stringResource(R.string.label_username),
            error = if (state.usernameMissing) Message.RESET_USERNAME_REQUIRED.asForm() else null,
            keyboardType = KeyboardType.Ascii,
            enabled = !state.sending,
            imeAction = ImeAction.Done,
        )
        BusyButton(
            label = stringResource(R.string.send_reset),
            busyLabel = stringResource(R.string.sending_reset),
            busy = state.sending,
            onClick = onSubmit,
        )
        TextButton(onClick = onBack) {
            Text(stringResource(R.string.back_to_sign_in))
        }
    }
}
