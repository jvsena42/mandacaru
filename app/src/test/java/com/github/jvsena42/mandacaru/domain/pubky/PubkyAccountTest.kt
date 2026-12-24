package com.github.jvsena42.mandacaru.domain.pubky

import com.github.jvsena42.mandacaru.data.pubky.PubkyException
import com.github.jvsena42.mandacaru.data.pubky.PubkySignInStatus
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PubkyAccountTest {
    private val client = FakePubkyClient()
    private val store = FakePubkySessionStore()
    private val preferences = InMemoryPreferences()
    private val sharing = AccumulatorSharing(client, store, preferences)
    private val account = PubkyAccount(client, store, preferences, sharing)
    private val session = PubkySession("abc", "secret", listOf("/priv/mandacaru/:rw", "/pub/mandacaru/:rw"))

    @Test
    fun `an approved sign-in is saved`() = runTest {
        client.statuses += Result.success(PubkySignInStatus.Pending)
        client.statuses += Result.success(PubkySignInStatus.Approved(session))
        val links = mutableListOf<String>()

        assertEquals(session, account.signIn { links += it }.getOrThrow())

        assertEquals(session, store.current())
        assertEquals(listOf("pubkyauth://1"), links)
        assertTrue(client.revoked.isEmpty())
    }

    @Test
    fun `an expired request is replaced by a new link`() = runTest {
        client.statuses += Result.success(PubkySignInStatus.Expired)
        client.statuses += Result.success(PubkySignInStatus.Approved(session))
        val links = mutableListOf<String>()

        account.signIn { links += it }.getOrThrow()

        assertEquals(listOf("pubkyauth://1", "pubkyauth://2"), links)
    }

    @Test
    fun `an approval without the full access is refused and revoked`() = runTest {
        listOf(
            listOf("/priv/mandacaru/:rw"),
            listOf("/priv/mandacaru/:r", "/pub/mandacaru/:rw"),
            listOf("/priv/mandacaru:rw", "/pub/mandacaru:rw"),
        ).forEach { capabilities ->
            val partial = session.copy(capabilities = capabilities)
            client.statuses += Result.success(PubkySignInStatus.Approved(partial))

            assertTrue(account.signIn {}.exceptionOrNull() is PubkyAccount.MissingAccessException)
            assertNull(store.current())
            assertEquals(partial, client.revoked.last())
        }
    }

    @Test
    fun `wider access than asked for is accepted`() = runTest {
        val root = session.copy(capabilities = listOf("/:rw"))
        client.statuses += Result.success(PubkySignInStatus.Approved(root))
        assertEquals(root, account.signIn {}.getOrThrow())
    }

    @Test
    fun `an approval that arrives while cancelling is revoked, not kept`() = runTest {
        val answer = CompletableDeferred<Result<PubkySignInStatus>>()
        client.awaiting = answer
        val job = launch { account.signIn {} }
        runCurrent()

        job.cancel()
        answer.complete(Result.success(PubkySignInStatus.Approved(session)))
        job.join()

        assertNull(store.current())
        assertEquals(listOf(session), client.revoked)
        assertEquals(listOf("1"), client.cancelled)
    }

    @Test
    fun `a session that cannot be saved is revoked`() = runTest {
        store.isBroken = true
        client.statuses += Result.success(PubkySignInStatus.Approved(session))
        assertTrue(account.signIn {}.isFailure)
        assertEquals(listOf(session), client.revoked)
    }

    @Test
    fun `sign-out always ends the local session`() = runTest {
        store.save(session)
        assertTrue(account.signOut())
        assertNull(store.current())

        store.save(session)
        client.revokeResult = Result.failure(PubkyException.Failed("offline"))
        assertFalse(account.signOut())
        assertNull(store.current())
    }

    @Test
    fun `a session that is already gone counts as signed out`() = runTest {
        store.save(session)
        client.revokeResult = Result.failure(PubkyException.SessionRejected())
        assertTrue(async { account.signOut() }.await())
    }

    @Test
    fun `reading and writing granted separately is enough`() = runTest {
        val split = listOf("/priv/mandacaru/:r", "/priv/mandacaru/:w", "/pub/mandacaru/:rw")
        client.statuses += Result.success(PubkySignInStatus.Approved(session.copy(capabilities = split)))
        assertTrue(account.signIn {}.isSuccess)
    }

    @Test
    fun `a request nobody approves is not renewed forever`() = runTest {
        repeat(3) { client.statuses += Result.success(PubkySignInStatus.Expired) }
        val links = mutableListOf<String>()
        val failure = account.signIn { links += it }.exceptionOrNull()
        assertTrue(failure is PubkyAccount.SignInExpiredException)
        assertEquals(3, links.size)
    }

    @Test
    fun `a refused approval that cannot be revoked says so`() = runTest {
        client.revokeResult = Result.failure(PubkyException.Failed("offline"))
        client.statuses += Result.success(
            PubkySignInStatus.Approved(session.copy(capabilities = listOf("/pub/mandacaru/:rw"))),
        )
        val failure = account.signIn {}.exceptionOrNull() as PubkyAccount.MissingAccessException
        assertFalse(failure.isRevoked)
        assertEquals(2, client.revoked.size)
    }

    @Test
    fun `an approval while cancelling that cannot be revoked is kept, not orphaned`() = runTest {
        client.revokeResult = Result.failure(PubkyException.Failed("offline"))
        val answer = CompletableDeferred<Result<PubkySignInStatus>>()
        client.awaiting = answer
        val job = launch { account.signIn {} }
        runCurrent()
        job.cancel()
        answer.complete(Result.success(PubkySignInStatus.Approved(session)))
        job.join()
        assertEquals(session, store.current())
    }

    @Test
    fun `a sign-in that cannot start fails`() = runTest {
        client.startFailure = PubkyException.Failed("offline")
        assertTrue(account.signIn {}.exceptionOrNull() is PubkyException.Failed)
    }
}
