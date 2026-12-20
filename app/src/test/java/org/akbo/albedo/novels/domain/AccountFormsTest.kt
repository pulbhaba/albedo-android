package org.akbo.albedo.novels.domain

import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import org.akbo.albedo.novels.data.account.AccountDto
import org.akbo.albedo.novels.data.api.ApiFailure
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AccountFormsTest {
    private val validRegistration =
        RegistrationForm(
            username = "reader_1",
            displayName = "",
            emailAddress = "reader@example.org",
            password = "Correct-Horse-9",
            confirmPassword = "Correct-Horse-9",
        )

    private val account =
        AccountDto(
            username = "reader_1",
            firstName = "Nimal",
            lastName = null,
            emailAddress = "reader@example.org",
            displayName = "Old Pen",
            roles = listOf("ROLE_USER"),
            createdTime = "2026-03-01T23:30:00",
        )

    @Test
    fun `a valid registration has no errors and omits an empty display name`() {
        assertTrue(RegistrationValidation.validate(validRegistration).isEmpty)
        assertEquals(null, validRegistration.toRequest().displayName)
        assertEquals("Pen", validRegistration.copy(displayName = "  Pen ").toRequest().displayName)
    }

    @Test
    fun `registration reports every field`() {
        val errors =
            RegistrationValidation.validate(
                RegistrationForm(
                    username = "x",
                    displayName = "a".repeat(51),
                    emailAddress = "",
                    password = "short",
                    confirmPassword = "",
                ),
            )

        assertEquals(Message.USERNAME_RULE.asForm(), errors[RegistrationField.USERNAME])
        assertEquals(Message.TOO_LONG.asForm(50), errors[RegistrationField.DISPLAY_NAME])
        assertEquals(Message.EMAIL_REQUIRED.asForm(), errors[RegistrationField.EMAIL])
        assertEquals(Message.PASSWORD_RULE.asForm(), errors[RegistrationField.PASSWORD])
        assertEquals(Message.CONFIRM_PASSWORD_REQUIRED.asForm(), errors[RegistrationField.CONFIRM_PASSWORD])
    }

    @Test
    fun `registration needs matching passwords and a single-line display name`() {
        val errors =
            RegistrationValidation.validate(
                validRegistration.copy(displayName = "a\nb", confirmPassword = "Other-Horse-9"),
            )

        assertEquals(Message.SINGLE_LINE.asForm(), errors[RegistrationField.DISPLAY_NAME])
        assertEquals(Message.PASSWORDS_DO_NOT_MATCH.asForm(), errors[RegistrationField.CONFIRM_PASSWORD])
    }

    @Test
    fun `registration refuses hidden characters in the email address, joiners included`() {
        for (email in listOf("rea\u200Dder@example.org", "reader\u200B@example.org", "\u202Ereader@example.org")) {
            assertEquals(
                email,
                Message.EMAIL_INVALID.asForm(),
                RegistrationValidation.validate(validRegistration.copy(emailAddress = email))[RegistrationField.EMAIL],
            )
        }
        // A pen name may use a Sinhala conjunct joiner.
        assertTrue(RegistrationValidation.validate(validRegistration.copy(displayName = "ශ්\u200Dරී")).isEmpty)
    }

    @Test
    fun `maps sign-up failures to fields`() {
        fun map(
            status: Int,
            message: String,
        ) = RegistrationValidation.fromFailure(ApiFailure.Http(status, message))

        assertEquals(Message.RATE_LIMITED.asForm(), map(429, "Too many requests").form)
        assertEquals(
            FormMessage.Server("This username is not available."),
            map(409, "This username is not available.")[RegistrationField.USERNAME],
        )
        assertEquals(Message.ACCOUNT_CONFLICT.asForm(), map(409, "").form)
        assertEquals(
            Message.USERNAME_RULE.asForm(),
            map(400, "username must be 3 to 32 characters")[RegistrationField.USERNAME],
        )
        assertEquals(
            FormMessage.Server("Password must be longer"),
            map(400, "Password must be longer")[RegistrationField.PASSWORD],
        )
        assertEquals(
            Message.EMAIL_INVALID.asForm(),
            map(400, "emailAddress must be a valid email address")[RegistrationField.EMAIL],
        )
        assertEquals(
            FormMessage.ServerField(FieldName.DISPLAY_NAME, "is too long"),
            map(400, "displayName is too long")[RegistrationField.DISPLAY_NAME],
        )
        assertEquals(Message.SIGN_UP_FAILED.asForm(), map(500, "boom").form)
        assertEquals(Message.SIGN_UP_UNREACHABLE.asForm(), RegistrationValidation.fromFailure(ApiFailure.Network).form)
    }

    @Test
    fun `password reset shows the same confirmation whether or not the account exists`() {
        assertEquals(ResetOutcome.SENT, PasswordReset.outcomeOf(null))
        assertEquals(ResetOutcome.SENT, PasswordReset.outcomeOf(ApiFailure.Http(404, "")))
        assertEquals(ResetOutcome.SENT, PasswordReset.outcomeOf(ApiFailure.Http(400, "No such user")))
        assertEquals(ResetOutcome.RATE_LIMITED, PasswordReset.outcomeOf(ApiFailure.Http(429, "Too many requests")))
        assertEquals(ResetOutcome.UNREACHABLE, PasswordReset.outcomeOf(ApiFailure.Network))
        assertEquals(ResetOutcome.FAILED, PasswordReset.outcomeOf(ApiFailure.Http(503, "")))
    }

    @Test
    fun `password reset sends only names that fit one path segment`() {
        listOf("nimali_reads", "Old.Name", "old@example.org").forEach { assertTrue(it, PasswordReset.isSendable(it)) }
        listOf("", ".", "..", "a/b", "a\\b", "a b", "a\nb", "x".repeat(255)).forEach {
            assertFalse(it, PasswordReset.isSendable(it))
        }
    }

    @Test
    fun `forms never print passwords`() {
        assertFalse("Correct-Horse-9" in validRegistration.toString())
        assertFalse("Correct-Horse-9" in validRegistration.toRequest().toString())
        assertFalse("secret-1" in PasswordForm("secret-1", "secret-1", "secret-1").toString())
    }

    @Test
    fun `profile changes send only changed fields, trimmed, with null to clear`() {
        val changes =
            ProfileValidation.changes(
                account,
                ProfileForm(
                    displayName = "  New Pen ",
                    firstName = "",
                    lastName = "",
                    emailAddress = " reader@example.org ",
                ),
            )

        assertEquals(mapOf("displayName" to JsonPrimitive("New Pen"), "firstName" to JsonNull), changes.toMap())
        assertTrue(ProfileValidation.changesPenName(changes))
    }

    @Test
    fun `an unchanged profile sends nothing`() {
        val changes = ProfileValidation.changes(account, ProfileForm.from(account))

        assertTrue(changes.isEmpty())
        assertFalse(ProfileValidation.changesPenName(changes))
    }

    @Test
    fun `clearing the pen name sends null`() {
        val changes = ProfileValidation.changes(account, ProfileForm.from(account).copy(displayName = "   "))

        assertEquals(mapOf("displayName" to JsonNull), changes.toMap())
    }

    @Test
    fun `validates the profile`() {
        val errors =
            ProfileValidation.validate(
                ProfileForm(displayName = "a".repeat(51), firstName = "Ni\u200Bmal", lastName = "", emailAddress = ""),
            )

        assertEquals(Message.TOO_LONG.asForm(50), errors[ProfileField.DISPLAY_NAME])
        assertEquals(Message.INVISIBLE_CHARACTERS.asForm(), errors[ProfileField.FIRST_NAME])
        assertEquals(Message.EMAIL_REQUIRED_PROFILE.asForm(), errors[ProfileField.EMAIL])
        assertTrue(ProfileValidation.validate(ProfileForm.from(account)).isEmpty)
        assertTrue(ProfileValidation.validate(ProfileForm.from(account).copy(displayName = "a".repeat(50))).isEmpty)
    }

    @Test
    fun `maps profile failures to fields`() {
        assertEquals(
            Message.EMAIL_IN_USE.asForm(),
            ProfileValidation.fromFailure(ApiFailure.Http(409, ""))[ProfileField.EMAIL],
        )
        assertEquals(
            Message.INVISIBLE_CHARACTERS.asForm(),
            ProfileValidation.fromFailure(
                ApiFailure.Http(400, "displayName must not contain control or invisible formatting characters"),
            )[ProfileField.DISPLAY_NAME],
        )
        // Field names are shown with the translated label; a length limit in the app's own words.
        assertEquals(
            Message.TOO_LONG.asForm(50),
            ProfileValidation.fromFailure(
                ApiFailure.Http(400, "displayName must be at most 50 characters"),
            )[ProfileField.DISPLAY_NAME],
        )
        assertEquals(
            FormMessage.ServerField(FieldName.FIRST_NAME, "must not be blank"),
            ProfileValidation.fromFailure(ApiFailure.Http(400, "firstName must not be blank"))[ProfileField.FIRST_NAME],
        )
        assertEquals(
            Message.EMAIL_INVALID.asForm(),
            ProfileValidation.fromFailure(ApiFailure.Http(400, "emailAddress is invalid"))[ProfileField.EMAIL],
        )
        assertEquals(
            FormMessage.Server("Unknown field"),
            ProfileValidation.fromFailure(ApiFailure.Http(400, "Unknown field")).form,
        )
        assertEquals(Message.PROFILE_SAVE_FAILED.asForm(), ProfileValidation.fromFailure(ApiFailure.Http(500, "")).form)
        assertEquals(Message.ACCOUNT_UNREACHABLE.asForm(), ProfileValidation.fromFailure(ApiFailure.Network).form)
    }

    @Test
    fun `validates a password change`() {
        val errors = PasswordChangeValidation.validate(PasswordForm("", "weak", "other"))

        assertEquals(Message.CURRENT_PASSWORD_REQUIRED.asForm(), errors[PasswordField.CURRENT])
        assertEquals(Message.PASSWORD_RULE.asForm(), errors[PasswordField.NEW])
        assertEquals(Message.PASSWORDS_DO_NOT_MATCH.asForm(), errors[PasswordField.CONFIRM])
        assertTrue(PasswordChangeValidation.validate(PasswordForm("old", "Correct-Horse-9", "Correct-Horse-9")).isEmpty)
    }

    @Test
    fun `maps password change failures`() {
        assertEquals(
            Message.WRONG_CURRENT_PASSWORD.asForm(),
            PasswordChangeValidation.fromFailure(
                ApiFailure.Http(403, "Current password is incorrect."),
            )[PasswordField.CURRENT],
        )
        assertEquals(
            Message.WRONG_CURRENT_PASSWORD.asForm(),
            PasswordChangeValidation.fromFailure(ApiFailure.Http(403, ""))[PasswordField.CURRENT],
        )
        assertEquals(
            Message.PASSWORD_CHANGE_BLOCKED.asForm(),
            PasswordChangeValidation.fromFailure(ApiFailure.Http(403, "Account is locked")).form,
        )
        assertEquals(
            FormMessage.Server("Password must contain a symbol"),
            PasswordChangeValidation.fromFailure(
                ApiFailure.Http(400, "Password must contain a symbol"),
            )[PasswordField.NEW],
        )
        assertEquals(
            Message.PASSWORD_CHANGE_FAILED.asForm(),
            PasswordChangeValidation.fromFailure(ApiFailure.Http(502, "")).form,
        )
    }

    @Test
    fun `member since reads the calendar date without shifting it`() {
        assertEquals(java.time.LocalDate.of(2026, 3, 1), memberSinceDate("2026-03-01T23:30:00"))
        assertEquals(null, memberSinceDate(null))
        assertEquals(null, memberSinceDate("yesterday"))
    }
}
