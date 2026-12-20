package com.creatix.chatapp.viewmodel

import com.creatix.chatapp.util.friendlyError

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.creatix.chatapp.repository.AuthRepository
import com.creatix.chatapp.repository.PresenceRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import com.creatix.chatapp.i18n.I18n
import com.creatix.chatapp.R

sealed class AuthState {
    object Idle : AuthState()
    object Loading : AuthState()
    object Success : AuthState()
    data class Error(val message: String) : AuthState()
}

class AuthViewModel(
    private val repository: AuthRepository = AuthRepository(),
    private val presenceRepository: PresenceRepository = PresenceRepository()
) : ViewModel() {

    private val _authState = MutableStateFlow<AuthState>(AuthState.Idle)
    val authState: StateFlow<AuthState> = _authState

    val isLoggedIn: Boolean get() = repository.isLoggedIn()
    val currentUid: String? get() = repository.currentUser?.uid
    val currentDisplayName: String? get() = repository.currentUser?.displayName

    fun login(email: String, password: String) {
        if (email.isBlank() || password.isBlank()) {
            _authState.value = AuthState.Error(I18n.s(R.string.please_enter_email_password))
            return
        }
        _authState.value = AuthState.Loading
        viewModelScope.launch {
            val result = repository.login(email.trim(), password)
            _authState.value = result.fold(
                onSuccess = {
                    presenceRepository.goOnline()
                    AuthState.Success
                },
                onFailure = { AuthState.Error(friendlyError(it, I18n.s(R.string.something_went_wrong_signing_in))) }
            )
        }
    }

    fun register(email: String, password: String, displayName: String, photoUrl: String = "", bio: String = "", username: String = "") {
        // التسجيل من Chatapp اتقفل: الحسابات الجديدة بتتعمل من رَسْل بريد بس
        if (true) { _authState.value = AuthState.Error(I18n.s(R.string.accounts_created_in_rasl_mail_app_only)); return }
        if (email.isBlank() || password.length < 6 || displayName.isBlank()) {
            _authState.value = AuthState.Error(I18n.s(R.string.make_sure_name_filled_password_least_6))
            return
        }
        _authState.value = AuthState.Loading
        viewModelScope.launch {
            val result = repository.register(email.trim(), password, displayName.trim(), photoUrl.trim(), bio.trim())
            _authState.value = result.fold(
                onSuccess = {
                    presenceRepository.goOnline()
                    // لو اليوزرنيم اتاخد، الحساب بيتعمل عادي وبيظهرله بانر يختار يوزرنيم تاني
                    val uid = currentUid
                    if (uid != null) { try { com.creatix.chatapp.util.LoginGuard.markPending(uid) } catch (_: Exception) { } }
                    if (uid != null && username.isNotBlank()) {
                        com.creatix.chatapp.repository.SocialRepository()
                            .claimUsername(uid, username, displayName.trim(), photoUrl.trim())
                    }
                    AuthState.Success
                },
                onFailure = { AuthState.Error(friendlyError(it, I18n.s(R.string.something_went_wrong_creating_account))) }
            )
        }
    }

    fun deleteAccount(password: String, onDone: (String?) -> Unit) {
        viewModelScope.launch {
            val r = repository.deleteAccount(password)
            if (r.isSuccess) {
                presenceRepository.goOffline()
                _authState.value = AuthState.Idle
                onDone(null)
            } else onDone(r.exceptionOrNull()?.message ?: I18n.s(R.string.something_went_wrong))
        }
    }

    fun logout() {
        presenceRepository.goOffline()
        repository.logout()
        _authState.value = AuthState.Idle
    }

    /** بتتنادى من MainActivity وقت ما التطبيق يفتح في المقدمة (true) أو يروح للخلفية (false) */
    fun setOnlinePresence(online: Boolean) {
        if (online) presenceRepository.goOnline() else presenceRepository.goOffline()
    }
}
