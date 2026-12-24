package com.github.jvsena42.mandacaru.domain.pubky

import com.github.jvsena42.mandacaru.data.pubky.PubkyException
import com.github.jvsena42.mandacaru.data.pubky.PubkySignInStatus
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AccumulatorSharingTest {
    private val public = "/pub/mandacaru/mainnet-accumulator"
    private val session = PubkySession("me", "secret", listOf("/priv/mandacaru/:rw", "/pub/mandacaru/:rw"))
    private val client = FakePubkyClient()
    private val store = FakePubkySessionStore(session)
    private val preferences = InMemoryPreferences()
    private val sharing = AccumulatorSharing(client, store, preferences)
    private val account = PubkyAccount(client, store, preferences, sharing, AccumulatorBackup(client, store, preferences))

    @Test
    fun `is off by default`() = runTest {
        sharing.publish(accumulator(1_000))
        assertTrue(client.files.isEmpty())
    }

    @Test
    fun `turning it off during an upload still deletes the copy`() = runTest {
        sharing.setOn(true)
        val gate = CompletableDeferred<Unit>()
        client.writeGate = gate
        launch { sharing.publish(accumulator(1_000)) }
        runCurrent()
        launch { off() }
        runCurrent()
        gate.complete(Unit)
        runCurrent()
        assertTrue(client.files.isEmpty())
        assertFalse(sharing.isWithdrawalPending())
    }

    @Test
    fun `a deletion that fails is tried again`() = runTest {
        sharing.setOn(true)
        sharing.publish(accumulator(1_000))
        client.deleteFailure = PubkyException.Failed("offline")
        off()
        assertTrue(sharing.isWithdrawalPending())
        client.deleteFailure = null
        sharing.withdrawIfUnwanted()
        assertTrue(client.files.isEmpty())
        assertFalse(sharing.isWithdrawalPending())
    }

    @Test
    fun `sign-out deletes the copy before giving up the session`() = runTest {
        sharing.setOn(true)
        sharing.publish(accumulator(1_000))
        client.onRevoke = { assertTrue("still public when revoked", client.files.isEmpty()) }
        assertTrue(account.signOut())
        assertEquals(1, client.revoked.size)
        assertFalse(sharing.isOn())
    }

    @Test
    fun `a copy left at sign-out is reported, and deleted after signing in again`() = runTest {
        sharing.setOn(true)
        sharing.publish(accumulator(1_000))
        client.deleteFailure = PubkyException.Failed("offline")
        account.signOut()
        assertTrue("known although signed out", sharing.isWithdrawalPending())
        client.deleteFailure = null
        client.statuses += Result.success(PubkySignInStatus.Approved(session))
        account.signIn {}.getOrThrow()
        sharing.withdrawIfUnwanted()
        assertTrue(client.files.isEmpty())
    }

    @Test
    fun `a copy left by an earlier installation is deleted after signing in`() = runTest {
        store.clear()
        client.files[public] = accumulatorText(1_000).encodeToByteArray()
        client.statuses += Result.success(PubkySignInStatus.Approved(session))
        account.signIn {}.getOrThrow()
        sharing.withdrawIfUnwanted()
        assertTrue(client.files.isEmpty())
    }

    @Test
    fun `losing the access keeps the public copy known`() = runTest {
        sharing.setOn(true)
        sharing.publish(accumulator(1_000))
        store.clear()
        assertTrue(sharing.isWithdrawalPending())
    }

    @Test
    fun `a new sign-in is not told about a copy that was never shared`() = runTest {
        sharing.expectLeftovers(session)
        assertFalse(sharing.isWithdrawalPending())
    }

    @Test
    fun `signing out waits for an upload, and the session goes last`() = runTest {
        sharing.setOn(true)
        val gate = CompletableDeferred<Unit>()
        client.writeGate = gate
        launch { sharing.publish(accumulator(1_000)) }
        runCurrent()
        launch { account.signOut() }
        runCurrent()
        assertEquals("still signed in, so it can be done again", session, store.current())
        gate.complete(Unit)
        runCurrent()
        assertTrue(client.files.isEmpty())
        assertEquals(null, store.current())
    }

    @Test
    fun `another account's copy stays known`() = runTest {
        sharing.setOn(true)
        sharing.publish(accumulator(1_000))
        client.deleteFailure = PubkyException.Failed("offline")
        account.signOut()
        store.save(session.copy(pubky = "other"))
        client.deleteFailure = null
        off()
        assertFalse("not about this account", sharing.isWithdrawalPending())
        assertTrue(public in client.files)
        store.clear()
        assertTrue(sharing.isWithdrawalPending())
    }

    @Test
    fun `sharing again after a deletion that seemed to fail publishes again`() = runTest {
        sharing.setOn(true)
        sharing.publish(accumulator(1_000))
        client.deleteFailure = PubkyException.Failed("timeout")
        off()
        client.files.clear()
        sharing.setOn(true)
        sharing.publish(accumulator(1_000))
        assertTrue(public in client.files)
    }

    @Test
    fun `a copy whose upload seemed to fail is known`() = runTest {
        sharing.setOn(true)
        client.writeFailure = PubkyException.Failed("timeout")
        sharing.publish(accumulator(1_000))
        client.deleteFailure = PubkyException.Failed("offline")
        off()
        assertTrue(sharing.isWithdrawalPending())
    }

    private suspend fun off() {
        sharing.setOn(false)
        sharing.withdrawIfUnwanted()
    }
}
