package org.akbo.albedo.novels.ui.account

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.akbo.albedo.novels.data.account.AccountApi
import org.akbo.albedo.novels.data.account.AccountDto
import org.akbo.albedo.novels.data.account.PasswordChangeRequest
import org.akbo.albedo.novels.data.api.ApiFailure
import org.akbo.albedo.novels.data.api.ApiResult
import org.akbo.albedo.novels.data.api.apiCall
import org.akbo.albedo.novels.data.api.successOrThrow
import org.akbo.albedo.novels.data.auth.SessionManager
import org.akbo.albedo.novels.data.auth.SignOutReason
import org.akbo.albedo.novels.domain.FormErrors
import org.akbo.albedo.novels.domain.FormMessage
import org.akbo.albedo.novels.domain.Message
import org.akbo.albedo.novels.domain.PasswordChangeValidation
import org.akbo.albedo.novels.domain.PasswordField
import org.akbo.albedo.novels.domain.PasswordForm
import org.akbo.albedo.novels.domain.ProfileField
import org.akbo.albedo.novels.domain.ProfileForm
import org.akbo.albedo.novels.domain.ProfileValidation
import org.akbo.albedo.novels.domain.asForm

enum class ProfileNotice { SAVED, UNCHANGED }

data class AccountState(
    val loading: Boolean = true,
    val loadError: FormMessage? = null,
    val account: AccountDto? = null,
    val profile: ProfileForm = ProfileForm(),
    val profileErrors: FormErrors<ProfileField> = FormErrors(),
    val profileNotice: ProfileNotice? = null,
    val savingProfile: Boolean = false,
    val password: PasswordForm = PasswordForm(),
    val passwordErrors: FormErrors<PasswordField> = FormErrors(),
    val changingPassword: Boolean = false,
    val signingOut: Boolean = false,
)

class AccountViewModel(
    private val api: AccountApi,
    private val session: SessionManager,
) : ViewModel() {
    private val mutableState = MutableStateFlow(AccountState())
    val state: StateFlow<AccountState> = mutableState.asStateFlow()

    init {
        load()
    }

    fun load() {
        mutableState.update { it.copy(loading = true, loadError = null) }
        viewModelScope.launch {
            when (val result = apiCall { api.me() }) {
                is ApiResult.Success ->
                    mutableState.update {
                        it.copy(loading = false, account = result.value, profile = ProfileForm.from(result.value))
                    }
                is ApiResult.Failure ->
                    mutableState.update {
                        it.copy(
                            loading = false,
                            loadError = loadError(result.failure),
                        )
                    }
            }
        }
    }

    fun updateProfile(form: ProfileForm) = mutableState.update { it.copy(profile = form, profileNotice = null) }

    fun saveProfile() {
        val current = mutableState.value
        val account = current.account ?: return
        if (current.savingProfile) return
        val errors = ProfileValidation.validate(current.profile)
        if (!errors.isEmpty) {
            mutableState.update { it.copy(profileErrors = errors, profileNotice = null) }
            return
        }
        val changes = ProfileValidation.changes(account, current.profile)
        if (changes.isEmpty()) {
            mutableState.update { it.copy(profileErrors = FormErrors(), profileNotice = ProfileNotice.UNCHANGED) }
            return
        }
        mutableState.update { it.copy(profileErrors = FormErrors(), profileNotice = null, savingProfile = true) }
        viewModelScope.launch {
            when (val result = apiCall { api.updateMe(changes) }) {
                is ApiResult.Success -> {
                    if (ProfileValidation.changesPenName(changes)) {
                        // The pen name travels in the token's `name` claim; a new token shows it at once.
                        withContext(Dispatchers.IO) { session.refreshNow() }
                    }
                    mutableState.update {
                        it.copy(
                            savingProfile = false,
                            account = result.value,
                            profile = ProfileForm.from(result.value),
                            profileNotice = ProfileNotice.SAVED,
                        )
                    }
                }
                is ApiResult.Failure ->
                    mutableState.update {
                        it.copy(savingProfile = false, profileErrors = ProfileValidation.fromFailure(result.failure))
                    }
            }
        }
    }

    fun updatePassword(form: PasswordForm) = mutableState.update { it.copy(password = form) }

    fun changePassword() {
        val current = mutableState.value
        if (current.changingPassword) return
        val errors = PasswordChangeValidation.validate(current.password)
        if (!errors.isEmpty) {
            mutableState.update { it.copy(passwordErrors = errors) }
            return
        }
        mutableState.update { it.copy(passwordErrors = FormErrors(), changingPassword = true) }
        viewModelScope.launch {
            val request = PasswordChangeRequest(current.password.currentPassword, current.password.newPassword)
            when (val result = apiCall { api.changePassword(request).successOrThrow() }) {
                // Every refresh token is revoked now: end the session here too.
                is ApiResult.Success -> withContext(Dispatchers.IO) { session.signOut(SignOutReason.PASSWORD_CHANGED) }
                is ApiResult.Failure ->
                    mutableState.update {
                        it.copy(
                            changingPassword = false,
                            passwordErrors = PasswordChangeValidation.fromFailure(result.failure),
                        )
                    }
            }
        }
    }

    fun signOut() {
        if (mutableState.value.signingOut) return
        mutableState.update { it.copy(signingOut = true) }
        viewModelScope.launch { withContext(Dispatchers.IO) { session.signOut() } }
    }

    private fun loadError(failure: ApiFailure): FormMessage =
        when (failure) {
            ApiFailure.Network -> Message.ACCOUNT_UNREACHABLE.asForm()
            ApiFailure.Malformed -> Message.UNEXPECTED_RESPONSE.asForm()
            is ApiFailure.Http ->
                if (failure.message.isNotEmpty()) {
                    FormMessage.Server(
                        failure.message,
                    )
                } else {
                    Message.UNEXPECTED_RESPONSE.asForm()
                }
        }
}
