package org.akbo.albedo.novels.ui.signedout

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.akbo.albedo.novels.data.account.PublicAccountApi
import org.akbo.albedo.novels.data.api.ApiResult
import org.akbo.albedo.novels.data.api.apiCall
import org.akbo.albedo.novels.data.api.successOrThrow
import org.akbo.albedo.novels.domain.FormErrors
import org.akbo.albedo.novels.domain.PasswordReset
import org.akbo.albedo.novels.domain.RegistrationField
import org.akbo.albedo.novels.domain.RegistrationForm
import org.akbo.albedo.novels.domain.RegistrationValidation
import org.akbo.albedo.novels.domain.ResetOutcome

data class CreateAccountState(
    val form: RegistrationForm = RegistrationForm(),
    val errors: FormErrors<RegistrationField> = FormErrors(),
    val submitting: Boolean = false,
    /** Set once the account exists; the screen then starts sign-in. */
    val registered: Boolean = false,
)

class CreateAccountViewModel(
    private val api: PublicAccountApi,
) : ViewModel() {
    private val mutableState = MutableStateFlow(CreateAccountState())
    val state: StateFlow<CreateAccountState> = mutableState.asStateFlow()

    fun update(form: RegistrationForm) = mutableState.update { it.copy(form = form) }

    fun submit() {
        val current = mutableState.value
        if (current.submitting) return
        val errors = RegistrationValidation.validate(current.form)
        if (!errors.isEmpty) {
            mutableState.update { it.copy(errors = errors) }
            return
        }
        mutableState.update { it.copy(errors = FormErrors(), submitting = true) }
        viewModelScope.launch {
            when (val result = apiCall { api.register(current.form.toRequest()) }) {
                is ApiResult.Success -> mutableState.update { it.copy(submitting = false, registered = true) }
                is ApiResult.Failure ->
                    mutableState.update {
                        it.copy(
                            submitting = false,
                            errors = RegistrationValidation.fromFailure(result.failure),
                        )
                    }
            }
        }
    }

    /** The screen has started sign-in for the new account. */
    fun registrationHandled() = mutableState.update { CreateAccountState() }
}

data class ForgotPasswordState(
    val username: String = "",
    val usernameMissing: Boolean = false,
    val sending: Boolean = false,
    val outcome: ResetOutcome? = null,
)

class ForgotPasswordViewModel(
    private val api: PublicAccountApi,
) : ViewModel() {
    private val mutableState = MutableStateFlow(ForgotPasswordState())
    val state: StateFlow<ForgotPasswordState> = mutableState.asStateFlow()

    fun update(username: String) = mutableState.update { it.copy(username = username, usernameMissing = false) }

    fun submit() {
        val current = mutableState.value
        if (current.sending) return
        val username = current.username.trim()
        if (username.isEmpty()) {
            mutableState.update { it.copy(usernameMissing = true) }
            return
        }
        if (!PasswordReset.isSendable(username)) {
            // Never a valid username: nothing to send, and the answer must not differ.
            mutableState.update { it.copy(outcome = ResetOutcome.SENT) }
            return
        }
        mutableState.update { it.copy(sending = true, outcome = null) }
        viewModelScope.launch {
            val result = apiCall { api.requestPasswordReset(username).successOrThrow() }
            val failure = (result as? ApiResult.Failure)?.failure
            mutableState.update { it.copy(sending = false, outcome = PasswordReset.outcomeOf(failure)) }
        }
    }
}
