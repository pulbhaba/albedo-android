package org.akbo.albedo.novels.domain

/** Messages the app writes itself; the UI maps each to a translated string. */
enum class Message {
    USERNAME_REQUIRED,
    USERNAME_RULE,
    USERNAME_NOT_AVAILABLE,

    /** "Use at most %d characters."; the limit travels in [FormMessage.Known.limit]. */
    TOO_LONG,
    SINGLE_LINE,
    INVISIBLE_CHARACTERS,
    EMAIL_REQUIRED,
    EMAIL_REQUIRED_PROFILE,
    EMAIL_INVALID,
    EMAIL_IN_USE,
    PASSWORD_RULE,
    CONFIRM_PASSWORD_REQUIRED,
    CONFIRM_NEW_PASSWORD_REQUIRED,
    PASSWORDS_DO_NOT_MATCH,
    CURRENT_PASSWORD_REQUIRED,
    WRONG_CURRENT_PASSWORD,
    PASSWORD_CHANGE_BLOCKED,
    ACCOUNT_CONFLICT,
    RATE_LIMITED,
    SIGN_UP_UNREACHABLE,
    SIGN_UP_FAILED,
    ACCOUNT_UNREACHABLE,
    PROFILE_SAVE_FAILED,
    PASSWORD_CHANGE_FAILED,
    UNEXPECTED_RESPONSE,
    RESET_FAILED,
    RESET_USERNAME_REQUIRED,
    NOVEL_TITLE_REQUIRED,
    COVER_URL_INVALID,

    /** "Choose up to %d genres." */
    GENRES_LIMIT,

    /** "Use up to %d tags." */
    TAGS_LIMIT,

    /** "Each tag must be %d characters or fewer." */
    TAG_TOO_LONG,
    ISBN_IN_USE,
}

/** A message for a field or a form: one the app wrote, or the service's own text. */
sealed interface FormMessage {
    data class Known(
        val message: Message,
        val limit: Int? = null,
    ) : FormMessage

    data class Server(
        val text: String,
    ) : FormMessage

    /**
     * The service's text about one field, with the field's name taken out: the UI puts the
     * translated [field] label in front ("Pen name must not be blank").
     */
    data class ServerField(
        val field: FieldName,
        val text: String,
    ) : FormMessage
}

/** Account fields named in service messages; the UI shows each with its translated label. */
enum class FieldName { DISPLAY_NAME, PEN_NAME, FIRST_NAME, LAST_NAME, EMAIL }

fun Message.asForm(limit: Int? = null): FormMessage = FormMessage.Known(this, limit)

/** Field errors of a form; [form] holds a message that belongs to no single field. */
data class FormErrors<F : Enum<F>>(
    val fields: Map<F, FormMessage> = emptyMap(),
    val form: FormMessage? = null,
) {
    val isEmpty: Boolean get() = fields.isEmpty() && form == null

    operator fun get(field: F): FormMessage? = fields[field]

    companion object {
        fun <F : Enum<F>> field(
            field: F,
            message: FormMessage,
        ): FormErrors<F> = FormErrors(fields = mapOf(field to message))

        fun <F : Enum<F>> form(message: FormMessage): FormErrors<F> = FormErrors(form = message)
    }
}
