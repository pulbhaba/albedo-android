package org.akbo.albedo.novels.domain

import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.akbo.albedo.novels.data.account.AccountDto
import org.akbo.albedo.novels.data.account.RegistrationRequest
import org.akbo.albedo.novels.data.api.ApiFailure
import org.akbo.albedo.novels.domain.AccountRules.DISPLAY_NAME_MAX_LENGTH
import org.akbo.albedo.novels.domain.AccountRules.PERSON_NAME_MAX_LENGTH
import org.akbo.albedo.novels.domain.AccountRules.codePointLength
import org.akbo.albedo.novels.domain.AccountRules.hasDisallowedCharacter
import org.akbo.albedo.novels.domain.AccountRules.hasLineBreakOrControl

private const val TOO_MANY_REQUESTS = 429
private const val BAD_REQUEST = 400
private const val FORBIDDEN = 403
private const val CONFLICT = 409
private const val SERVER_ERROR = 500

// Sign-up --------------------------------------------------------------------------------------

enum class RegistrationField { USERNAME, DISPLAY_NAME, EMAIL, PASSWORD, CONFIRM_PASSWORD }

data class RegistrationForm(
    val username: String = "",
    val displayName: String = "",
    val emailAddress: String = "",
    val password: String = "",
    val confirmPassword: String = "",
) {
    override fun toString(): String =
        "RegistrationForm(username=$username, emailAddress=$emailAddress, password=<redacted>)"

    fun toRequest(): RegistrationRequest =
        RegistrationRequest(
            username = username.trim(),
            password = password,
            emailAddress = emailAddress.trim(),
            displayName = displayName.trim().ifEmpty { null },
        )
}

object RegistrationValidation {
    fun validate(form: RegistrationForm): FormErrors<RegistrationField> {
        val errors = mutableMapOf<RegistrationField, FormMessage>()
        val displayName = form.displayName.trim()
        val emailAddress = form.emailAddress.trim()

        AccountRules.validateUsername(form.username.trim())?.let { errors[RegistrationField.USERNAME] = it.asForm() }

        when {
            codePointLength(displayName) > DISPLAY_NAME_MAX_LENGTH ->
                errors[RegistrationField.DISPLAY_NAME] = Message.TOO_LONG.asForm(DISPLAY_NAME_MAX_LENGTH)
            hasLineBreakOrControl(displayName) -> errors[RegistrationField.DISPLAY_NAME] = Message.SINGLE_LINE.asForm()
            hasDisallowedCharacter(displayName) ->
                errors[RegistrationField.DISPLAY_NAME] =
                    Message.INVISIBLE_CHARACTERS.asForm()
        }

        when {
            emailAddress.isEmpty() -> errors[RegistrationField.EMAIL] = Message.EMAIL_REQUIRED.asForm()
            AccountRules.hasHiddenCharacter(emailAddress) || !AccountRules.isEmail(emailAddress) ->
                errors[RegistrationField.EMAIL] = Message.EMAIL_INVALID.asForm()
        }

        AccountRules.validatePassword(form.password)?.let { errors[RegistrationField.PASSWORD] = it.asForm() }

        when {
            form.confirmPassword.isEmpty() ->
                errors[RegistrationField.CONFIRM_PASSWORD] =
                    Message.CONFIRM_PASSWORD_REQUIRED.asForm()
            form.confirmPassword != form.password ->
                errors[RegistrationField.CONFIRM_PASSWORD] =
                    Message.PASSWORDS_DO_NOT_MATCH.asForm()
        }

        return FormErrors(errors)
    }

    /**
     * Places a sign-up error next to the field it concerns. The service reports one problem at a
     * time: `400` for invalid input, `409` when the username or email address is taken, `429` when
     * this device sent too many requests.
     */
    fun fromFailure(failure: ApiFailure): FormErrors<RegistrationField> {
        val http =
            when (failure) {
                ApiFailure.Network -> return FormErrors.form(Message.SIGN_UP_UNREACHABLE.asForm())
                ApiFailure.Malformed -> return FormErrors.form(Message.SIGN_UP_FAILED.asForm())
                is ApiFailure.Http -> failure
            }
        val message = http.message
        return when {
            http.status == TOO_MANY_REQUESTS -> FormErrors.form(Message.RATE_LIMITED.asForm())
            http.status == CONFLICT && message.isEmpty() -> FormErrors.form(Message.ACCOUNT_CONFLICT.asForm())
            message.isEmpty() || http.status >= SERVER_ERROR -> FormErrors.form(Message.SIGN_UP_FAILED.asForm())
            message.startsWith("password", ignoreCase = true) ->
                FormErrors.field(RegistrationField.PASSWORD, FormMessage.Server(message))
            "displayName" in message ->
                FormErrors.field(
                    RegistrationField.DISPLAY_NAME,
                    fieldMessage(message, "displayName", FieldName.DISPLAY_NAME),
                )
            message.startsWith("emailAddress must be a valid email address") ->
                FormErrors.field(RegistrationField.EMAIL, Message.EMAIL_INVALID.asForm())
            message.contains("email", ignoreCase = true) ->
                FormErrors.field(RegistrationField.EMAIL, fieldMessage(message, "emailAddress", FieldName.EMAIL))
            message.startsWith("username must be ", ignoreCase = true) ->
                FormErrors.field(RegistrationField.USERNAME, Message.USERNAME_RULE.asForm())
            message.contains("username", ignoreCase = true) ->
                FormErrors.field(RegistrationField.USERNAME, FormMessage.Server(message))
            else -> FormErrors.form(FormMessage.Server(message))
        }
    }
}

// Password reset -------------------------------------------------------------------------------

enum class ResetOutcome { SENT, RATE_LIMITED, UNREACHABLE, FAILED }

object PasswordReset {
    private const val MAX_USERNAME_LENGTH = 254

    /**
     * Whether [username] can be sent as one URL path segment. Accounts created before the username
     * rule keep their names, so this is looser than [AccountRules.validateUsername]: it refuses only
     * what can never be a username or would change the path (`.`, `..`, slashes, control
     * characters). For refused input the app sends nothing and shows the same confirmation.
     */
    fun isSendable(username: String): Boolean =
        username.isNotEmpty() &&
            username.length <= MAX_USERNAME_LENGTH &&
            username != "." &&
            username != ".." &&
            username.none { it == '/' || it == '\\' || it.isISOControl() || it.isWhitespace() }

    /**
     * The service answers the same way whether or not the account exists, and the app shows the
     * same confirmation for every answer that is not a rate limit or a server failure.
     */
    fun outcomeOf(failure: ApiFailure?): ResetOutcome =
        when (failure) {
            null, ApiFailure.Malformed -> ResetOutcome.SENT
            ApiFailure.Network -> ResetOutcome.UNREACHABLE
            is ApiFailure.Http ->
                when {
                    failure.status == TOO_MANY_REQUESTS -> ResetOutcome.RATE_LIMITED
                    failure.status >= SERVER_ERROR -> ResetOutcome.FAILED
                    else -> ResetOutcome.SENT
                }
        }
}

// Profile --------------------------------------------------------------------------------------

enum class ProfileField { DISPLAY_NAME, FIRST_NAME, LAST_NAME, EMAIL }

data class ProfileForm(
    val displayName: String = "",
    val firstName: String = "",
    val lastName: String = "",
    val emailAddress: String = "",
) {
    companion object {
        fun from(account: AccountDto): ProfileForm =
            ProfileForm(
                displayName = account.displayName.orEmpty(),
                firstName = account.firstName.orEmpty(),
                lastName = account.lastName.orEmpty(),
                emailAddress = account.emailAddress.orEmpty(),
            )
    }
}

object ProfileValidation {
    private const val FIELD_DISPLAY_NAME = "displayName"
    private const val FIELD_EMAIL = "emailAddress"

    private val fieldNames =
        linkedMapOf(
            FIELD_DISPLAY_NAME to (ProfileField.DISPLAY_NAME to FieldName.PEN_NAME),
            "firstName" to (ProfileField.FIRST_NAME to FieldName.FIRST_NAME),
            "lastName" to (ProfileField.LAST_NAME to FieldName.LAST_NAME),
            FIELD_EMAIL to (ProfileField.EMAIL to FieldName.EMAIL),
        )

    fun validate(form: ProfileForm): FormErrors<ProfileField> {
        val errors = mutableMapOf<ProfileField, FormMessage>()
        optionalTextError(form.displayName, DISPLAY_NAME_MAX_LENGTH)?.let { errors[ProfileField.DISPLAY_NAME] = it }
        optionalTextError(form.firstName, PERSON_NAME_MAX_LENGTH)?.let { errors[ProfileField.FIRST_NAME] = it }
        optionalTextError(form.lastName, PERSON_NAME_MAX_LENGTH)?.let { errors[ProfileField.LAST_NAME] = it }

        val emailAddress = form.emailAddress.trim()
        when {
            emailAddress.isEmpty() -> errors[ProfileField.EMAIL] = Message.EMAIL_REQUIRED_PROFILE.asForm()
            AccountRules.hasHiddenCharacter(emailAddress) || !AccountRules.isEmail(emailAddress) ->
                errors[ProfileField.EMAIL] = Message.EMAIL_INVALID.asForm()
        }
        return FormErrors(errors)
    }

    /**
     * The fields that differ from [account], trimmed, as a `PATCH /user/me` body. A cleared pen name
     * or first or last name is sent as `null`; the email address cannot be cleared. Empty when
     * nothing changed.
     */
    fun changes(
        account: AccountDto,
        form: ProfileForm,
    ): JsonObject {
        val update = linkedMapOf<String, kotlinx.serialization.json.JsonElement>()
        listOf(
            Triple(FIELD_DISPLAY_NAME, account.displayName, form.displayName),
            Triple("firstName", account.firstName, form.firstName),
            Triple("lastName", account.lastName, form.lastName),
        ).forEach { (name, stored, edited) ->
            val next = edited.trim().ifEmpty { null }
            if (next != stored) {
                update[name] = if (next == null) JsonNull else JsonPrimitive(next)
            }
        }
        val emailAddress = form.emailAddress.trim()
        if (emailAddress != account.emailAddress.orEmpty()) {
            update[FIELD_EMAIL] = JsonPrimitive(emailAddress)
        }
        return JsonObject(update)
    }

    /** True when [changes] includes the pen name, so the token's `name` claim must be refreshed. */
    fun changesPenName(changes: JsonObject): Boolean = FIELD_DISPLAY_NAME in changes

    /** Places a profile update error next to the field it concerns. */
    fun fromFailure(failure: ApiFailure): FormErrors<ProfileField> {
        val http =
            when (failure) {
                ApiFailure.Network -> return FormErrors.form(Message.ACCOUNT_UNREACHABLE.asForm())
                ApiFailure.Malformed -> return FormErrors.form(Message.PROFILE_SAVE_FAILED.asForm())
                is ApiFailure.Http -> failure
            }
        if (http.status == CONFLICT) {
            return FormErrors.field(ProfileField.EMAIL, Message.EMAIL_IN_USE.asForm())
        }
        val message = http.message
        if (http.status != BAD_REQUEST || message.isEmpty()) {
            return FormErrors.form(Message.PROFILE_SAVE_FAILED.asForm())
        }
        val (name, target) =
            fieldNames.entries.firstOrNull { message.startsWith(it.key) }?.toPair()
                ?: return FormErrors.form(FormMessage.Server(message))
        val (field, label) = target
        return when {
            name == FIELD_EMAIL -> FormErrors.field(field, Message.EMAIL_INVALID.asForm())
            "control or invisible formatting" in message ->
                FormErrors.field(
                    field,
                    Message.INVISIBLE_CHARACTERS.asForm(),
                )
            else -> FormErrors.field(field, fieldMessage(message, name, label))
        }
    }

    private fun optionalTextError(
        value: String,
        maximum: Int,
    ): FormMessage? {
        val trimmed = value.trim()
        return when {
            trimmed.isEmpty() -> null
            codePointLength(trimmed) > maximum -> Message.TOO_LONG.asForm(maximum)
            hasDisallowedCharacter(trimmed) -> Message.INVISIBLE_CHARACTERS.asForm()
            else -> null
        }
    }
}

// Password change ------------------------------------------------------------------------------

enum class PasswordField { CURRENT, NEW, CONFIRM }

data class PasswordForm(
    val currentPassword: String = "",
    val newPassword: String = "",
    val confirmPassword: String = "",
) {
    override fun toString(): String = "PasswordForm(<redacted>)"
}

object PasswordChangeValidation {
    fun validate(form: PasswordForm): FormErrors<PasswordField> {
        val errors = mutableMapOf<PasswordField, FormMessage>()
        if (form.currentPassword.isEmpty()) {
            errors[PasswordField.CURRENT] = Message.CURRENT_PASSWORD_REQUIRED.asForm()
        }
        AccountRules.validatePassword(form.newPassword)?.let { errors[PasswordField.NEW] = it.asForm() }
        when {
            form.confirmPassword.isEmpty() ->
                errors[PasswordField.CONFIRM] =
                    Message.CONFIRM_NEW_PASSWORD_REQUIRED.asForm()
            form.confirmPassword != form.newPassword ->
                errors[PasswordField.CONFIRM] =
                    Message.PASSWORDS_DO_NOT_MATCH.asForm()
        }
        return FormErrors(errors)
    }

    /** `403` is a wrong current password or a locked account; `400` a policy or input problem. */
    fun fromFailure(failure: ApiFailure): FormErrors<PasswordField> {
        val http =
            when (failure) {
                ApiFailure.Network -> return FormErrors.form(Message.ACCOUNT_UNREACHABLE.asForm())
                ApiFailure.Malformed -> return FormErrors.form(Message.PASSWORD_CHANGE_FAILED.asForm())
                is ApiFailure.Http -> failure
            }
        val message = http.message
        return when {
            http.status == FORBIDDEN &&
                (message.isEmpty() || message.contains("current password is incorrect", ignoreCase = true)) ->
                FormErrors.field(PasswordField.CURRENT, Message.WRONG_CURRENT_PASSWORD.asForm())
            http.status == FORBIDDEN -> FormErrors.form(Message.PASSWORD_CHANGE_BLOCKED.asForm())
            http.status == BAD_REQUEST && message.startsWith("currentPassword") ->
                FormErrors.field(PasswordField.CURRENT, Message.CURRENT_PASSWORD_REQUIRED.asForm())
            http.status == BAD_REQUEST && message.startsWith("password", ignoreCase = true) ->
                FormErrors.field(PasswordField.NEW, FormMessage.Server(message))
            http.status == BAD_REQUEST && message.isNotEmpty() -> FormErrors.form(FormMessage.Server(message))
            else -> FormErrors.form(Message.PASSWORD_CHANGE_FAILED.asForm())
        }
    }
}

/** The calendar date of the service's zone-less `createdTime`, so the day never shifts with the time zone. */
fun memberSinceDate(createdTime: String?): java.time.LocalDate? {
    val match = Regex("^(\\d{4})-(\\d{2})-(\\d{2})").find(createdTime.orEmpty()) ?: return null
    val (year, month, day) = match.destructured
    return runCatching { java.time.LocalDate.of(year.toInt(), month.toInt(), day.toInt()) }.getOrNull()
}

private val AT_MOST_CHARACTERS = Regex("must be at most (\\d+) characters", RegexOption.IGNORE_CASE)

/**
 * A service message about one field: "at most N characters" in the app's words, anything else as
 * the service's text after the field's name, shown behind its translated label.
 */
internal fun fieldMessage(
    message: String,
    name: String,
    field: FieldName,
): FormMessage {
    val limit =
        AT_MOST_CHARACTERS
            .find(message)
            ?.groupValues
            ?.get(1)
            ?.toIntOrNull()
    if (limit != null) return Message.TOO_LONG.asForm(limit)
    val rest = message.removePrefix(name).trim()
    return if (rest.isEmpty() || rest == message) FormMessage.Server(message) else FormMessage.ServerField(field, rest)
}
