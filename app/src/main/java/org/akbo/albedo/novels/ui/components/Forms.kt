package org.akbo.albedo.novels.ui.components

import androidx.annotation.PluralsRes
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
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import org.akbo.albedo.novels.R
import org.akbo.albedo.novels.domain.FieldName
import org.akbo.albedo.novels.domain.FormMessage
import org.akbo.albedo.novels.domain.Message
import org.akbo.albedo.novels.ui.theme.Amber1
import org.akbo.albedo.novels.ui.theme.Blue3
import org.akbo.albedo.novels.ui.theme.Green1
import org.akbo.albedo.novels.ui.theme.Red1

/** Where a message's text lives: a string, or plurals for a message about a count. */
sealed interface MessageResource {
    data class Single(
        @param:StringRes val id: Int,
    ) : MessageResource

    data class Plural(
        @param:PluralsRes val id: Int,
    ) : MessageResource
}

fun Message.resource(): MessageResource =
    when (this) {
        Message.USERNAME_REQUIRED -> MessageResource.Single(R.string.error_username_required)
        Message.USERNAME_RULE -> MessageResource.Single(R.string.error_username_rule)
        Message.USERNAME_NOT_AVAILABLE -> MessageResource.Single(R.string.error_username_not_available)
        Message.TOO_LONG -> MessageResource.Plural(R.plurals.error_too_long)
        Message.SINGLE_LINE -> MessageResource.Single(R.string.error_single_line)
        Message.INVISIBLE_CHARACTERS -> MessageResource.Single(R.string.error_invisible_characters)
        Message.EMAIL_REQUIRED -> MessageResource.Single(R.string.error_email_required)
        Message.EMAIL_REQUIRED_PROFILE -> MessageResource.Single(R.string.error_email_required_profile)
        Message.EMAIL_INVALID -> MessageResource.Single(R.string.error_email_invalid)
        Message.EMAIL_IN_USE -> MessageResource.Single(R.string.error_email_in_use)
        Message.PASSWORD_RULE -> MessageResource.Single(R.string.error_password_rule)
        Message.CONFIRM_PASSWORD_REQUIRED -> MessageResource.Single(R.string.error_confirm_password_required)
        Message.CONFIRM_NEW_PASSWORD_REQUIRED -> MessageResource.Single(R.string.error_confirm_new_password_required)
        Message.PASSWORDS_DO_NOT_MATCH -> MessageResource.Single(R.string.error_passwords_do_not_match)
        Message.CURRENT_PASSWORD_REQUIRED -> MessageResource.Single(R.string.error_current_password_required)
        Message.WRONG_CURRENT_PASSWORD -> MessageResource.Single(R.string.error_wrong_current_password)
        Message.PASSWORD_CHANGE_BLOCKED -> MessageResource.Single(R.string.error_password_change_blocked)
        Message.ACCOUNT_CONFLICT -> MessageResource.Single(R.string.error_account_conflict)
        Message.RATE_LIMITED -> MessageResource.Single(R.string.error_rate_limited)
        Message.SIGN_UP_UNREACHABLE -> MessageResource.Single(R.string.error_sign_up_unreachable)
        Message.SIGN_UP_FAILED -> MessageResource.Single(R.string.error_sign_up_failed)
        Message.ACCOUNT_UNREACHABLE -> MessageResource.Single(R.string.error_account_unreachable)
        Message.PROFILE_SAVE_FAILED -> MessageResource.Single(R.string.error_profile_save_failed)
        Message.PASSWORD_CHANGE_FAILED -> MessageResource.Single(R.string.error_password_change_failed)
        Message.UNEXPECTED_RESPONSE -> MessageResource.Single(R.string.error_unexpected_response)
        Message.RESET_FAILED -> MessageResource.Single(R.string.error_reset_failed)
        Message.RESET_USERNAME_REQUIRED -> MessageResource.Single(R.string.error_reset_username_required)
        Message.NOVEL_TITLE_REQUIRED -> MessageResource.Single(R.string.error_novel_title_required)
        Message.COVER_URL_INVALID -> MessageResource.Single(R.string.error_cover_url_invalid)
        Message.GENRES_LIMIT -> MessageResource.Plural(R.plurals.error_genres_limit)
        Message.TAGS_LIMIT -> MessageResource.Plural(R.plurals.error_tags_limit)
        Message.TAG_TOO_LONG -> MessageResource.Plural(R.plurals.error_tag_too_long)
        Message.ISBN_IN_USE -> MessageResource.Single(R.string.error_isbn_in_use)
    }

/** The text of a message: translated when the app wrote it, as sent when the service did. */
@Composable
fun FormMessage.text(): String =
    when (this) {
        is FormMessage.Server -> text
        is FormMessage.Known ->
            when (val resource = message.resource()) {
                is MessageResource.Single ->
                    if (limit == null) stringResource(resource.id) else stringResource(resource.id, limit)
                is MessageResource.Plural -> {
                    val count = requireNotNull(limit) { "$message needs a limit" }
                    pluralStringResource(resource.id, count, count)
                }
            }
        is FormMessage.ServerField -> stringResource(R.string.field_server_error, field.label(), text)
    }

/** The translated label of a field named in a service message. */
@Composable
fun FieldName.label(): String =
    stringResource(
        when (this) {
            FieldName.DISPLAY_NAME -> R.string.label_display_name
            FieldName.PEN_NAME -> R.string.label_pen_name
            FieldName.FIRST_NAME -> R.string.label_first_name
            FieldName.LAST_NAME -> R.string.label_last_name
            FieldName.EMAIL -> R.string.label_email
        },
    )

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
