package com.github.jvsena42.mandacaru.presentation.ui.screens.settings.pubky

import androidx.lifecycle.viewModelScope
import com.github.jvsena42.mandacaru.R
import com.github.jvsena42.mandacaru.common.CoroutineDispatchers
import com.github.jvsena42.mandacaru.data.PreferenceKeys
import com.github.jvsena42.mandacaru.data.pubky.PubkyException
import com.github.jvsena42.mandacaru.data.pubky.PubkySignInStatus
import com.github.jvsena42.mandacaru.domain.pubky.AccumulatorSharing
import com.github.jvsena42.mandacaru.domain.pubky.FakePubkyClient
import com.github.jvsena42.mandacaru.domain.pubky.FakePubkySessionStore
import com.github.jvsena42.mandacaru.domain.pubky.InMemoryPreferences
import com.github.jvsena42.mandacaru.domain.pubky.PubkyAccess
import com.github.jvsena42.mandacaru.domain.pubky.PubkyAccount
import com.github.jvsena42.mandacaru.domain.pubky.PubkySession
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PubkySettingsViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val client = FakePubkyClient()
    private val store = FakePubkySessionStore()
    private val preferences = InMemoryPreferences()
    private val sharing = AccumulatorSharing(client, store, preferences)
    private val session = PubkySession("abc", "secret", listOf("/priv/mandacaru/:rw", "/pub/mandacaru/:rw"))

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun viewModel() = PubkySettingsViewModel(
        account = PubkyAccount(client, store, preferences, sharing),
        sharing = sharing,
        preferencesDataSource = preferences,
        dispatchers = CoroutineDispatchers(io = dispatcher, default = dispatcher),
    )

    @Test
    fun `an approval closes the sheet and shows the account`() = runTest(dispatcher) {
        val answer = CompletableDeferred<Result<PubkySignInStatus>>()
        client.awaiting = answer
        val vm = viewModel()
        vm.onAction(PubkySettingsAction.OnClickSignIn)
        runCurrent()
        assertEquals("pubkyauth://1", vm.uiState.value.signIn?.link)

        answer.complete(Result.success(PubkySignInStatus.Approved(session)))
        runCurrent()
        assertNull(vm.uiState.value.signIn)
        assertEquals("abc", vm.uiState.value.pubky)
        vm.viewModelScope.cancel()
    }

    @Test
    fun `a slow start of a closed sheet does not reach the next one`() = runTest(dispatcher) {
        val slow = CompletableDeferred<Unit>()
        client.startGate = slow
        client.awaiting = CompletableDeferred()
        val vm = viewModel()
        vm.onAction(PubkySettingsAction.OnClickSignIn)
        runCurrent()
        vm.onAction(PubkySettingsAction.OnDismissSignIn)
        client.startGate = null
        vm.onAction(PubkySettingsAction.OnClickSignIn)
        runCurrent()

        slow.complete(Unit)
        runCurrent()
        assertEquals("pubkyauth://2", vm.uiState.value.signIn?.link)
    }

    @Test
    fun `a failure of a closed sheet does not reach the next one`() = runTest(dispatcher) {
        val first = CompletableDeferred<Result<PubkySignInStatus>>()
        client.awaiting = first
        val vm = viewModel()
        vm.onAction(PubkySettingsAction.OnClickSignIn)
        runCurrent()
        vm.onAction(PubkySettingsAction.OnDismissSignIn)
        client.awaiting = CompletableDeferred()
        vm.onAction(PubkySettingsAction.OnClickSignIn)
        first.complete(Result.failure(PubkyException.Failed("offline")))
        runCurrent()
        assertNull(vm.uiState.value.signIn?.error)
        assertEquals("pubkyauth://2", vm.uiState.value.signIn?.link)
    }

    @Test
    fun `a failure is shown in the sheet`() = runTest(dispatcher) {
        client.startFailure = PubkyException.Failed("offline")
        val vm = viewModel()
        vm.onAction(PubkySettingsAction.OnClickSignIn)
        runCurrent()
        assertEquals(R.string.pubky_error_connection, vm.uiState.value.signIn?.error)
    }

    @Test
    fun `an unreachable homeserver at sign-out is reported`() = runTest(dispatcher) {
        store.session.value = session
        client.revokeResult = Result.failure(PubkyException.Failed("offline"))
        val vm = viewModel()
        runCurrent()
        vm.onAction(PubkySettingsAction.OnClickSignOut)
        runCurrent()
        assertNull(vm.uiState.value.pubky)
        assertEquals(R.string.pubky_signed_out_locally, vm.uiState.value.notice)
    }

    @Test
    fun `losing the access is explained`() = runTest(dispatcher) {
        store.session.value = session
        val vm = viewModel()
        runCurrent()
        preferences.setBoolean(PreferenceKeys.PUBKY_ACCESS_LOST, true)
        store.clear()
        runCurrent()
        assertEquals(R.string.pubky_access_lost, vm.uiState.value.notice)
    }

    @Test
    fun `quick taps on sharing keep the last one`() = runTest(dispatcher) {
        store.session.value = session
        val vm = viewModel()
        runCurrent()
        listOf(true, false, true).forEach { vm.onAction(PubkySettingsAction.OnToggleSharing(it)) }
        runCurrent()
        assertTrue(sharing.isOn())
        assertTrue(vm.uiState.value.isSharing)
        vm.viewModelScope.cancel()
    }

    @Test
    fun `a copy left public is still mentioned signed out`() = runTest(dispatcher) {
        preferences.setString(PreferenceKeys.PUBKY_PUBLIC_COPIES, "abc")
        val vm = viewModel()
        runCurrent()
        assertTrue(vm.uiState.value.isWithdrawalPending)
    }

    @Test
    fun `Tor pauses the card`() = runTest(dispatcher) {
        preferences.setString(PreferenceKeys.TOR_ENABLED, "true")
        val vm = viewModel()
        runCurrent()
        assertEquals(PubkyAccess.PAUSED_FOR_TOR, vm.uiState.value.access)
    }

    @Test
    fun `the link stays out of the state's text`() {
        assertFalse(PubkySignInUiState(link = "pubkyauth://secret").toString().contains("secret"))
    }
}
