package org.akbo.albedo.novels.domain

/**
 * Client-side checks mirroring the auth service (`UsernamePolicy`, `PasswordPolicy`,
 * `AccountFieldPolicy`) and the web sign-up and account forms, so most mistakes are reported before
 * a request is sent. The service remains the authority.
 */
object AccountRules {
    const val USERNAME_MIN_LENGTH = 3
    const val USERNAME_MAX_LENGTH = 32
    const val DISPLAY_NAME_MAX_LENGTH = 50
    const val PERSON_NAME_MAX_LENGTH = 100
    const val EMAIL_MAX_LENGTH = 254
    const val PASSWORD_MIN_LENGTH = 12

    /** Names that would be ambiguous in URLs (`UsernamePolicy.RESERVED`), compared ignoring case. */
    val RESERVED_USERNAMES =
        setOf("me", "api", "user", "users", "public", "oauth2", "login", "logout", "null", "undefined")

    /** `UsernamePolicy.PATTERN`: length, allowed characters, first character and dots. */
    private val usernamePattern = Regex("^(?=.{3,32}$)(?!.*\\.\\.)[A-Za-z0-9][A-Za-z0-9_.-]*[A-Za-z0-9_-]$")
    private val email = Regex("^[^@\\s]+@[^@\\s]+$")
    private val uppercase = Regex("\\p{Lu}")
    private val lowercase = Regex("\\p{Ll}")
    private val digit = Regex("\\p{Nd}")
    private val onlyLettersAndDigits = Regex("^[\\p{L}\\p{Nd}]*$")

    private const val ZERO_WIDTH_JOINER = 0x200D

    /** Reserved names first, then the format, in the service's order. */
    fun validateUsername(username: String): Message? =
        when {
            username.isEmpty() -> Message.USERNAME_REQUIRED
            username.lowercase() in RESERVED_USERNAMES -> Message.USERNAME_NOT_AVAILABLE
            !usernamePattern.matches(username) -> Message.USERNAME_RULE
            else -> null
        }

    /** At least 12 characters without spaces, with upper and lower case letters, a digit and a symbol. */
    fun validatePassword(password: String): Message? {
        val weak =
            password.length < PASSWORD_MIN_LENGTH ||
                // Unicode whitespace; Android's regex engine has no `(?U)` flag.
                password.any { it.isWhitespace() } ||
                !uppercase.containsMatchIn(password) ||
                !lowercase.containsMatchIn(password) ||
                !digit.containsMatchIn(password) ||
                onlyLettersAndDigits.matches(password)
        return if (weak) Message.PASSWORD_RULE else null
    }

    fun isEmail(value: String): Boolean = value.length <= EMAIL_MAX_LENGTH && email.matches(value)

    /** Length in Unicode code points, as the service counts it. */
    fun codePointLength(value: String): Int = value.codePointCount(0, value.length)

    /** Control characters and line or paragraph separators: the text is not a single line. */
    fun hasLineBreakOrControl(value: String): Boolean =
        value.codePoints().anyMatch { point ->
            when (Character.getType(point).toByte()) {
                Character.CONTROL, Character.LINE_SEPARATOR, Character.PARAGRAPH_SEPARATOR -> true
                else -> false
            }
        }

    /**
     * True when the text has a character the service refuses in a one-line name: control
     * characters, line or paragraph separators, lone surrogates, or format characters (bidi
     * controls, zero-width spaces, BOM). A zero-width joiner is allowed only between two visible
     * characters, so emoji sequences still work.
     */
    fun hasDisallowedCharacter(value: String): Boolean {
        val points = value.codePoints().toArray()
        return points.indices.any { index ->
            val point = points[index]
            when (Character.getType(point).toByte()) {
                Character.CONTROL, Character.LINE_SEPARATOR, Character.PARAGRAPH_SEPARATOR, Character.SURROGATE -> true
                Character.FORMAT ->
                    !(
                        point == ZERO_WIDTH_JOINER &&
                            index > 0 &&
                            index < points.lastIndex &&
                            !isFormat(points[index - 1]) &&
                            !isFormat(points[index + 1])
                    )
                else -> false
            }
        }
    }

    private fun isFormat(point: Int): Boolean = Character.getType(point).toByte() == Character.FORMAT
}
