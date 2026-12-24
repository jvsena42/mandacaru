package com.github.jvsena42.mandacaru.presentation.ui.screens.settings.pubky

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.jvsena42.mandacaru.R
import com.github.jvsena42.mandacaru.common.CoroutineDispatchers
import com.github.jvsena42.mandacaru.data.PreferencesDataSource
import com.github.jvsena42.mandacaru.domain.pubky.PubkyAccess
import com.github.jvsena42.mandacaru.domain.pubky.PubkyAccount
import com.github.jvsena42.mandacaru.domain.pubky.pubkyAccess
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class PubkySettingsUiState(
    val isExpanded: Boolean = false,
    val access: PubkyAccess = PubkyAccess.ALLOWED,
    /** The signed-in public key, or null when signed out. */
    val pubky: String? = null,
    val isSigningOut: Boolean = false,
    val signIn: PubkySignInUiState? = null,
    @field:StringRes val notice: Int? = null,
)

/** The open sign-in sheet. */
data class PubkySignInUiState(
    /** Tells one opening of the sheet from the next, so a late answer can't reach the wrong one. */
    val attempt: Int = 0,
    /** The link for Pubky Ring, or null until there is one. */
    val link: String? = null,
    @field:StringRes val error: Int? = null,
) {
    /** The link holds a secret. */
    override fun toString() = "PubkySignInUiState(attempt=$attempt, error=$error)"
}

sealed interface PubkySettingsAction {
    data object ToggleExpanded : PubkySettingsAction
    data object OnClickSignIn : PubkySettingsAction
    data object OnDismissSignIn : PubkySettingsAction
    data object OnClickSignOut : PubkySettingsAction
}

class PubkySettingsViewModel(
    private val account: PubkyAccount,
    private val preferencesDataSource: PreferencesDataSource,
    private val dispatchers: CoroutineDispatchers = CoroutineDispatchers(),
) : ViewModel() {
    private val _uiState = MutableStateFlow(PubkySettingsUiState())
    val uiState = _uiState.asStateFlow()

    @Volatile private var signInJob: Job? = null
    private var attempts = 0

    init {
        viewModelScope.launch(dispatchers.io) {
            // Changing the network or Tor restarts the app, so reading this once is enough.
            val access = preferencesDataSource.pubkyAccess()
            _uiState.update { it.copy(access = access) }
        }
        viewModelScope.launch(dispatchers.io) {
            account.session.collect { session ->
                _uiState.update { it.copy(pubky = session?.pubky) }
                if (session != null) closeSheet()
            }
        }
    }

    fun onAction(action: PubkySettingsAction) {
        when (action) {
            PubkySettingsAction.ToggleExpanded -> _uiState.update { it.copy(isExpanded = !it.isExpanded) }
            PubkySettingsAction.OnClickSignIn -> signIn()
            PubkySettingsAction.OnDismissSignIn -> closeSheet()
            PubkySettingsAction.OnClickSignOut -> signOut()
        }
    }

    private fun signIn() {
        signInJob?.cancel()
        val attempt = ++attempts
        _uiState.update { it.copy(signIn = PubkySignInUiState(attempt), notice = null) }
        signInJob = viewModelScope.launch(dispatchers.io) {
            // On success the stored session is what closes the sheet.
            account.signIn { link -> updateSheet(PubkySignInUiState(attempt, link = link)) }
                .onFailure { updateSheet(PubkySignInUiState(attempt, error = it.toMessage())) }
        }
    }

    private fun closeSheet() {
        signInJob?.cancel()
        _uiState.update { it.copy(signIn = null) }
    }

    /** Does nothing once that sheet is closed. */
    private fun updateSheet(sheet: PubkySignInUiState) {
        _uiState.update { if (it.signIn?.attempt == sheet.attempt) it.copy(signIn = sheet) else it }
    }

    private fun signOut() {
        if (_uiState.value.isSigningOut) return
        _uiState.update { it.copy(isSigningOut = true, notice = null) }
        viewModelScope.launch(dispatchers.io) {
            val isRevoked = account.signOut()
            _uiState.update {
                it.copy(
                    isSigningOut = false,
                    notice = R.string.pubky_signed_out_locally.takeUnless { isRevoked },
                )
            }
        }
    }

    @StringRes
    private fun Throwable.toMessage(): Int = when (this) {
        is PubkyAccount.MissingAccessException ->
            if (isRevoked) R.string.pubky_error_access else R.string.pubky_error_access_left
        is PubkyAccount.NotSavedException ->
            if (isRevoked) R.string.pubky_error_storage else R.string.pubky_error_storage_left
        is PubkyAccount.SignInExpiredException -> R.string.pubky_error_expired
        else -> R.string.pubky_error_connection
    }
}
