package org.akbo.albedo.novels.ui.components

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import org.akbo.albedo.novels.R
import org.akbo.albedo.novels.domain.FormMessage
import org.akbo.albedo.novels.domain.Message
import org.akbo.albedo.novels.ui.theme.Amber1
import org.akbo.albedo.novels.ui.theme.Blue3
import org.akbo.albedo.novels.ui.theme.Green1
import org.akbo.albedo.novels.ui.theme.Red1

@StringRes
fun Message.stringRes(): Int =
    when (this) {
        Message.USERNAME_REQUIRED -> R.string.error_username_required
        Message.USERNAME_RULE -> R.string.error_username_rule
        Message.USERNAME_NOT_AVAILABLE -> R.string.error_username_not_available
        Message.TOO_LONG -> R.string.error_too_long
        Message.SINGLE_LINE -> R.string.error_single_line
        Message.INVISIBLE_CHARACTERS -> R.string.error_invisible_characters
        Message.EMAIL_REQUIRED -> R.string.error_email_required
        Message.EMAIL_REQUIRED_PROFILE -> R.string.error_email_required_profile
        Message.EMAIL_INVALID -> R.string.error_email_invalid
        Message.EMAIL_IN_USE -> R.string.error_email_in_use
        Message.PASSWORD_RULE -> R.string.error_password_rule
        Message.CONFIRM_PASSWORD_REQUIRED -> R.string.error_confirm_password_required
        Message.CONFIRM_NEW_PASSWORD_REQUIRED -> R.string.error_confirm_new_password_required
        Message.PASSWORDS_DO_NOT_MATCH -> R.string.error_passwords_do_not_match
        Message.CURRENT_PASSWORD_REQUIRED -> R.string.error_current_password_required
        Message.WRONG_CURRENT_PASSWORD -> R.string.error_wrong_current_password
        Message.PASSWORD_CHANGE_BLOCKED -> R.string.error_password_change_blocked
        Message.ACCOUNT_CONFLICT -> R.string.error_account_conflict
        Message.RATE_LIMITED -> R.string.error_rate_limited
        Message.SIGN_UP_UNREACHABLE -> R.string.error_sign_up_unreachable
        Message.SIGN_UP_FAILED -> R.string.error_sign_up_failed
        Message.ACCOUNT_UNREACHABLE -> R.string.error_account_unreachable
        Message.PROFILE_SAVE_FAILED -> R.string.error_profile_save_failed
        Message.PASSWORD_CHANGE_FAILED -> R.string.error_password_change_failed
        Message.UNEXPECTED_RESPONSE -> R.string.error_unexpected_response
        Message.RESET_FAILED -> R.string.error_reset_failed
        Message.RESET_USERNAME_REQUIRED -> R.string.error_reset_username_required
        Message.NOVEL_TITLE_REQUIRED -> R.string.error_novel_title_required
        Message.COVER_URL_INVALID -> R.string.error_cover_url_invalid
        Message.GENRES_LIMIT -> R.string.error_genres_limit
        Message.TAGS_LIMIT -> R.string.error_tags_limit
        Message.TAG_TOO_LONG -> R.string.error_tag_too_long
        Message.ISBN_IN_USE -> R.string.error_isbn_in_use
    }

/** The text of a message: translated when the app wrote it, as sent when the service did. */
@Composable
fun FormMessage.text(): String =
    when (this) {
        is FormMessage.Server -> text
        is FormMessage.Known ->
            if (limit != null) stringResource(message.stringRes(), limit) else stringResource(message.stringRes())
    }

/** A labelled single-line field with a hint, or its error in place of the hint. */
@Composable
fun FormTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    error: FormMessage? = null,
    hint: String? = null,
    keyboardType: KeyboardType = KeyboardType.Text,
    isPassword: Boolean = false,
    enabled: Boolean = true,
    singleLine: Boolean = true,
    imeAction: ImeAction = ImeAction.Next,
    testTag: String? = null,
) {
    var revealed by rememberSaveable { mutableStateOf(false) }
    val errorText = error?.text()
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        modifier =
            modifier
                .fillMaxWidth()
                .then(if (testTag != null) Modifier.testTag(testTag) else Modifier)
                .then(if (errorText != null) Modifier.semantics { error(errorText) } else Modifier),
        enabled = enabled,
        singleLine = singleLine,
        isError = errorText != null,
        supportingText = (errorText ?: hint)?.let { { Text(it) } },
        keyboardOptions =
            KeyboardOptions(
                keyboardType = if (isPassword) KeyboardType.Password else keyboardType,
                imeAction = imeAction,
                autoCorrectEnabled = !isPassword && keyboardType == KeyboardType.Text,
            ),
        visualTransformation =
            if (isPassword &&
                !revealed
            ) {
                PasswordVisualTransformation()
            } else {
                VisualTransformation.None
            },
        trailingIcon =
            if (isPassword) {
                {
                    TextButton(onClick = { revealed = !revealed }) {
                        Text(stringResource(if (revealed) R.string.hide_password else R.string.show_password))
                    }
                }
            } else {
                null
            },
    )
}

enum class NoticeTone { INFO, SUCCESS, WARNING, ERROR }

/** A coloured notice card, like the web `AppAlert`. */
@Composable
fun Notice(
    text: String,
    modifier: Modifier = Modifier,
    tone: NoticeTone = NoticeTone.INFO,
    title: String? = null,
    action: (@Composable () -> Unit)? = null,
) {
    val accent: Color =
        when (tone) {
            NoticeTone.INFO -> Blue3
            NoticeTone.SUCCESS -> Green1
            NoticeTone.WARNING -> Amber1
            NoticeTone.ERROR -> Red1
        }
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = accent.copy(alpha = 0.12f)),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            title?.let { Text(it, style = MaterialTheme.typography.titleSmall, color = accent) }
            Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
            action?.invoke()
        }
    }
}

/** A full-width button that shows [busyLabel] and a spinner while [busy]. */
@Composable
fun BusyButton(
    label: String,
    busyLabel: String,
    busy: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    Button(onClick = onClick, enabled = enabled && !busy, modifier = modifier.fillMaxWidth()) {
        if (busy) {
            CircularProgressIndicator(modifier = Modifier.padding(end = 8.dp).size(16.dp), strokeWidth = 2.dp)
        }
        Text(if (busy) busyLabel else label)
    }
}
