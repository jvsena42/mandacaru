package com.github.jvsena42.mandacaru.presentation.ui.screens.settings.pubky

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.jvsena42.mandacaru.R
import com.github.jvsena42.mandacaru.common.CoroutineDispatchers
import com.github.jvsena42.mandacaru.data.PreferenceKeys
import com.github.jvsena42.mandacaru.data.PreferencesDataSource
import com.github.jvsena42.mandacaru.data.pubky.PubkyException
import com.github.jvsena42.mandacaru.domain.floresta.getInt
import com.github.jvsena42.mandacaru.domain.pubky.AccumulatorSharing
import com.github.jvsena42.mandacaru.domain.pubky.FollowedAccounts
import com.github.jvsena42.mandacaru.domain.pubky.FriendsAccumulators
import com.github.jvsena42.mandacaru.domain.pubky.PubkyAccess
import com.github.jvsena42.mandacaru.domain.pubky.PubkyAccount
import com.github.jvsena42.mandacaru.domain.pubky.pubkyAccess
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration.Companion.seconds

data class PubkySettingsUiState(
    val isExpanded: Boolean = false,
    val access: PubkyAccess = PubkyAccess.ALLOWED,
    /** The signed-in public key, or null when signed out. */
    val pubky: String? = null,
    /** The last block whose accumulator was uploaded, or 0. */
    val uploadedHeight: Int = 0,
    val uploadedAt: Long = 0,
    /** The block the node continued from thanks to the user's copy, or 0. */
    val restoredHeight: Int = 0,
    /** The name of the friend whose copy that was, or null when it was the user's own. */
    val restoredFrom: String? = null,
    val isUsingFriends: Boolean = false,
    val ignoredFriends: Int = 0,
    val isSharing: Boolean = false,
    /** A public copy may still be up although sharing is off or nobody is signed in. */
    val isWithdrawalPending: Boolean = false,
    val isSigningOut: Boolean = false,
    val isConfirmingDelete: Boolean = false,
    val isDeleting: Boolean = false,
    val signIn: PubkySignInUiState? = null,
    @field:StringRes val notice: Int? = null,
) {
    val isLeaving get() = isSigningOut || isDeleting
}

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
    data object OnClickDelete : PubkySettingsAction
    data object OnDismissDelete : PubkySettingsAction
    data object OnConfirmDelete : PubkySettingsAction
    data class OnToggleFriends(val isOn: Boolean) : PubkySettingsAction
    data class OnToggleSharing(val isOn: Boolean) : PubkySettingsAction
}

class PubkySettingsViewModel(
    private val account: PubkyAccount,
    private val sharing: AccumulatorSharing,
    private val friends: FriendsAccumulators,
    private val followedAccounts: FollowedAccounts,
    private val preferencesDataSource: PreferencesDataSource,
    private val dispatchers: CoroutineDispatchers = CoroutineDispatchers(),
) : ViewModel() {
    private val _uiState = MutableStateFlow(PubkySettingsUiState())
    val uiState = _uiState.asStateFlow()

    @Volatile private var signInJob: Job? = null
    private var attempts = 0
    private val toggles = Mutex()
    @Volatile private var wantsSharing = false
    @Volatile private var wantsFriends = false
    private val friendNames = ConcurrentHashMap<String, String>()

    init {
        viewModelScope.launch(dispatchers.io) {
            // Changing the network or Tor restarts the app, so reading this once is enough.
            val access = preferencesDataSource.pubkyAccess()
            _uiState.update { it.copy(access = access) }
        }
        viewModelScope.launch(dispatchers.io) {
            account.session.collectLatest { session ->
                _uiState.update { it.copy(pubky = session?.pubky) }
                if (session == null) {
                    _uiState.update { it.copy(isConfirmingDelete = false) }
                    loadSignedOutState()
                    return@collectLatest
                }
                closeSheet()
                while (true) {
                    loadSyncState()
                    delay(REFRESH_INTERVAL)
                }
            }
        }
    }

    private fun toggleExpanded() {
        val isExpanded = _uiState.updateAndGet { it.copy(isExpanded = !it.isExpanded) }.isExpanded
        if (!isExpanded || _uiState.value.notice != R.string.pubky_access_lost) return
        // Seen now, so the next launch need not repeat it.
        viewModelScope.launch(dispatchers.io) {
            preferencesDataSource.setBoolean(PreferenceKeys.PUBKY_ACCESS_LOST, false)
        }
    }

    private suspend fun loadSignedOutState() {
        val isWithdrawalPending = sharing.isWithdrawalPending()
        _uiState.update { it.copy(isWithdrawalPending = isWithdrawalPending) }
        if (!preferencesDataSource.getBoolean(PreferenceKeys.PUBKY_ACCESS_LOST, false)) return
        _uiState.update {
            // That one says the same and more. Any other is about a session that is over.
            val isKnown = it.notice == R.string.pubky_delete_access_lost
            if (isKnown) it else it.copy(notice = R.string.pubky_access_lost)
        }
    }

    /** The key's first characters stand in until the friend's name is known. */
    private fun friendName(friend: String): String {
        val short = friend.take(SHORT_KEY_LENGTH) + "…"
        // Asked once per launch, whatever the answer.
        val known = friendNames.putIfAbsent(friend, short)
        if (known != null) return known
        viewModelScope.launch(dispatchers.io) {
            followedAccounts.nameOf(friend)?.let { friendNames[friend] = it }
        }
        return short
    }

    /** Written by the service, which has no other tie to this screen. */
    private suspend fun loadSyncState() = toggles.withLock {
        val uploadedHeight = preferencesDataSource.getInt(PreferenceKeys.PUBKY_UPLOADED_HEIGHT)
        val uploadedAt = preferencesDataSource
            .getString(PreferenceKeys.PUBKY_UPLOADED_AT, "").toLongOrNull() ?: 0
        val restoredFrom = preferencesDataSource
            .getString(PreferenceKeys.PUBKY_RESTORED_FROM, "")
            .ifEmpty { null }
            ?.let { friendName(it) }
        val isUsingFriends = friends.isOn()
        val ignoredFriends = friends.ignored().size
        val isSharing = sharing.isOn()
        val isWithdrawalPending = sharing.isWithdrawalPending()
        // Recorded as the node starts, before it has checked and taken the copy.
        val restoredHeight = preferencesDataSource.getInt(PreferenceKeys.PUBKY_RESTORED_HEIGHT)
            .takeIf { preferencesDataSource.getInt(PreferenceKeys.NODE_VALIDATED_HEIGHT) >= it } ?: 0
        _uiState.update {
            it.copy(
                uploadedHeight = uploadedHeight,
                uploadedAt = uploadedAt,
                restoredHeight = restoredHeight,
                restoredFrom = restoredFrom,
                isUsingFriends = isUsingFriends,
                ignoredFriends = ignoredFriends,
                isSharing = isSharing,
                isWithdrawalPending = isWithdrawalPending,
            )
        }
    }

    fun onAction(action: PubkySettingsAction) {
        when (action) {
            PubkySettingsAction.ToggleExpanded -> toggleExpanded()
            PubkySettingsAction.OnClickSignIn -> signIn()
            PubkySettingsAction.OnDismissSignIn -> closeSheet()
            PubkySettingsAction.OnClickSignOut -> signOut()
            PubkySettingsAction.OnClickDelete -> _uiState.update { it.copy(isConfirmingDelete = true) }
            PubkySettingsAction.OnDismissDelete -> _uiState.update { it.copy(isConfirmingDelete = false) }
            PubkySettingsAction.OnConfirmDelete -> deleteData()
            is PubkySettingsAction.OnToggleFriends -> setUsingFriends(action.isOn)
            is PubkySettingsAction.OnToggleSharing -> setSharing(action.isOn)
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
        if (_uiState.value.isLeaving) return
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

    private fun deleteData() {
        if (_uiState.value.isLeaving) return
        _uiState.update { it.copy(isConfirmingDelete = false, isDeleting = true, notice = null) }
        viewModelScope.launch(dispatchers.io) {
            val notice = account.deleteData().fold(
                onSuccess = { isRevoked -> R.string.pubky_signed_out_locally.takeUnless { isRevoked } },
                onFailure = { error ->
                    val isSignedOut = account.session.first() == null
                    if (isSignedOut || error is PubkyException.SessionRejected) {
                        R.string.pubky_delete_access_lost
                    } else {
                        // Sharing is off now.
                        loadSyncState()
                        R.string.pubky_delete_failed
                    }
                },
            )
            _uiState.update { it.copy(isDeleting = false, notice = notice) }
        }
    }

    private fun setUsingFriends(isOn: Boolean) {
        wantsFriends = isOn
        _uiState.update { it.copy(isUsingFriends = isOn) }
        viewModelScope.launch(dispatchers.io) {
            toggles.withLock { withContext(NonCancellable) { friends.setOn(wantsFriends) } }
            loadSyncState()
        }
    }

    private fun setSharing(isOn: Boolean) {
        wantsSharing = isOn
        _uiState.update { it.copy(isSharing = isOn, isWithdrawalPending = false) }
        viewModelScope.launch(dispatchers.io) {
            // The latest choice, whatever order quick taps get here in.
            toggles.withLock { withContext(NonCancellable) { sharing.setOn(wantsSharing) } }
            sharing.withdrawIfUnwanted()
            loadSyncState()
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

    private companion object {
        val REFRESH_INTERVAL = 10.seconds
        const val SHORT_KEY_LENGTH = 8
    }
}
