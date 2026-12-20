package org.akbo.albedo.novels.ui.account

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import org.akbo.albedo.novels.R
import org.akbo.albedo.novels.domain.LocalFormats
import org.akbo.albedo.novels.domain.PasswordField
import org.akbo.albedo.novels.domain.PasswordForm
import org.akbo.albedo.novels.domain.ProfileField
import org.akbo.albedo.novels.domain.ProfileForm
import org.akbo.albedo.novels.domain.Roles
import org.akbo.albedo.novels.domain.memberSinceDate
import org.akbo.albedo.novels.ui.components.BusyButton
import org.akbo.albedo.novels.ui.components.FormTextField
import org.akbo.albedo.novels.ui.components.Notice
import org.akbo.albedo.novels.ui.components.NoticeTone
import org.akbo.albedo.novels.ui.components.appLocale
import org.akbo.albedo.novels.ui.components.text

/** The account of any signed-in user: profile, password and sign-out. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AccountScreen(
    state: AccountState,
    onRetry: () -> Unit,
    onProfileChange: (ProfileForm) -> Unit,
    onSaveProfile: () -> Unit,
    onPasswordChange: (PasswordForm) -> Unit,
    onChangePassword: () -> Unit,
    onSignOut: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier =
            modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(stringResource(R.string.account_title), style = MaterialTheme.typography.headlineSmall)
        val account = state.account
        when {
            state.loading && account == null ->
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator()
                    Text(stringResource(R.string.loading), modifier = Modifier.padding(top = 8.dp))
                }
            account == null ->
                Notice(
                    title = stringResource(R.string.account_load_failed),
                    text = state.loadError?.text().orEmpty(),
                    tone = NoticeTone.ERROR,
                ) {
                    TextButton(onClick = onRetry) { Text(stringResource(R.string.action_try_again)) }
                }
            else -> {
                SectionCard {
                    Text(stringResource(R.string.profile_title), style = MaterialTheme.typography.titleMedium)
                    LabeledValue(stringResource(R.string.label_username), account.username)
                    Text(
                        stringResource(R.string.account_username_fixed),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        stringResource(R.string.account_roles),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (account.roles.isEmpty()) {
                            AssistChip(onClick = {}, label = { Text(stringResource(R.string.account_no_roles)) })
                        }
                        account.roles.forEach { role ->
                            AssistChip(onClick = {}, label = { Text(roleLabel(role)) })
                        }
                    }
                    memberSinceDate(account.createdTime)?.let { date ->
                        LabeledValue(
                            stringResource(R.string.account_member_since),
                            LocalFormats.longDate(date, appLocale()),
                        )
                    }
                    HorizontalDivider()
                    ProfileFields(state, onProfileChange, onSaveProfile)
                }
                SectionCard {
                    PasswordFields(state, onPasswordChange, onChangePassword)
                }
                OutlinedButton(onClick = onSignOut, enabled = !state.signingOut, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(if (state.signingOut) R.string.signing_out else R.string.sign_out))
                }
            }
        }
    }
}

@Composable
private fun ProfileFields(
    state: AccountState,
    onChange: (ProfileForm) -> Unit,
    onSave: () -> Unit,
) {
    val form = state.profile
    val enabled = !state.savingProfile
    when (state.profileNotice) {
        ProfileNotice.SAVED -> Notice(text = stringResource(R.string.profile_saved), tone = NoticeTone.SUCCESS)
        ProfileNotice.UNCHANGED -> Notice(text = stringResource(R.string.profile_unchanged))
        null -> Unit
    }
    state.profileErrors.form?.let { Notice(text = it.text(), tone = NoticeTone.ERROR) }
    FormTextField(
        value = form.displayName,
        onValueChange = { onChange(form.copy(displayName = it)) },
        label = stringResource(R.string.field_optional, stringResource(R.string.label_pen_name)),
        hint = stringResource(R.string.hint_pen_name),
        error = state.profileErrors[ProfileField.DISPLAY_NAME],
        enabled = enabled,
    )
    FormTextField(
        value = form.firstName,
        onValueChange = { onChange(form.copy(firstName = it)) },
        label = stringResource(R.string.field_optional, stringResource(R.string.label_first_name)),
        error = state.profileErrors[ProfileField.FIRST_NAME],
        enabled = enabled,
    )
    FormTextField(
        value = form.lastName,
        onValueChange = { onChange(form.copy(lastName = it)) },
        label = stringResource(R.string.field_optional, stringResource(R.string.label_last_name)),
        error = state.profileErrors[ProfileField.LAST_NAME],
        enabled = enabled,
    )
    FormTextField(
        value = form.emailAddress,
        onValueChange = { onChange(form.copy(emailAddress = it)) },
        label = stringResource(R.string.label_email),
        error = state.profileErrors[ProfileField.EMAIL],
        keyboardType = KeyboardType.Email,
        enabled = enabled,
        imeAction = ImeAction.Done,
    )
    BusyButton(
        label = stringResource(R.string.save_profile),
        busyLabel = stringResource(R.string.saving),
        busy = state.savingProfile,
        onClick = onSave,
    )
}

@Composable
private fun PasswordFields(
    state: AccountState,
    onChange: (PasswordForm) -> Unit,
    onSubmit: () -> Unit,
) {
    val form = state.password
    val enabled = !state.changingPassword
    Text(stringResource(R.string.password_title), style = MaterialTheme.typography.titleMedium)
    Text(
        stringResource(R.string.password_body),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    state.passwordErrors.form?.let { Notice(text = it.text(), tone = NoticeTone.ERROR) }
    FormTextField(
        value = form.currentPassword,
        onValueChange = { onChange(form.copy(currentPassword = it)) },
        label = stringResource(R.string.label_current_password),
        error = state.passwordErrors[PasswordField.CURRENT],
        isPassword = true,
        enabled = enabled,
    )
    FormTextField(
        value = form.newPassword,
        onValueChange = { onChange(form.copy(newPassword = it)) },
        label = stringResource(R.string.label_new_password),
        hint = stringResource(R.string.error_password_rule),
        error = state.passwordErrors[PasswordField.NEW],
        isPassword = true,
        enabled = enabled,
    )
    FormTextField(
        value = form.confirmPassword,
        onValueChange = { onChange(form.copy(confirmPassword = it)) },
        label = stringResource(R.string.label_confirm_new_password),
        error = state.passwordErrors[PasswordField.CONFIRM],
        isPassword = true,
        enabled = enabled,
        imeAction = ImeAction.Done,
    )
    BusyButton(
        label = stringResource(R.string.change_password),
        busyLabel = stringResource(R.string.changing_password),
        busy = state.changingPassword,
        onClick = onSubmit,
    )
}

@Composable
private fun SectionCard(content: @Composable () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            content()
        }
    }
}

@Composable
private fun LabeledValue(
    label: String,
    value: String,
) {
    Column {
        Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun roleLabel(role: String): String =
    when (role) {
        Roles.USER -> stringResource(R.string.role_user)
        Roles.EDITOR -> stringResource(R.string.role_editor)
        Roles.ADMIN -> stringResource(R.string.role_admin)
        else -> role
    }
