package com.github.jvsena42.mandacaru.domain.pubky

import com.github.jvsena42.mandacaru.data.PreferenceKeys
import com.github.jvsena42.mandacaru.data.pubky.PubkyException
import com.github.jvsena42.mandacaru.domain.floresta.recordValidated
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AccumulatorBackupTest {
    private val path = "/priv/mandacaru/mainnet-accumulator"
    private val client = FakePubkyClient()
    private val store = FakePubkySessionStore(PubkySession("me", "secret", emptyList()))
    private val preferences = InMemoryPreferences()

    @Test
    fun `the start uses the newest of the stored and the kept copy`() = runTest {
        val backup = AccumulatorBackup(client, store, preferences, backgroundScope)
        backup.applyAtNextStart(accumulator(1_000))
        assertEquals(1_000, backup.find()?.height)
        client.files[path] = accumulatorText(1_001).encodeToByteArray()
        preferences.recordValidated(900, now = 0)
        assertEquals(1_001, backup.find()?.height)
    }

    @Test
    fun `a stored copy too far ahead to be true is not used`() = runTest {
        // A day holds 288 blocks at the fastest, on top of the spare ones.
        val backup = AccumulatorBackup(client, store, preferences, backgroundScope) { 86_400_000L }
        client.files[path] = accumulatorText(1_000 + 2_016 + 288).encodeToByteArray()
        assertNull("a new node", backup.find())
        preferences.recordValidated(1_000, now = 0)
        assertEquals(3_304, backup.find()?.height)
        client.files[path] = accumulatorText(1_000 + 2_016 + 289).encodeToByteArray()
        assertNull(backup.find())
    }

    @Test
    fun `a homeserver that does not answer holds the start for a few seconds only`() = runTest {
        val backup = AccumulatorBackup(client, store, preferences, backgroundScope)
        backup.applyAtNextStart(accumulator(1_000))
        client.readGate = CompletableDeferred()
        assertEquals(1_000, backup.find()?.height)
        assertEquals(5_000, currentTime)
    }

    @Test
    fun `nothing is asked signed out, with Tor on or off mainnet`() = runTest {
        val backup = AccumulatorBackup(client, store, preferences, backgroundScope)
        backup.applyAtNextStart(accumulator(1_000))
        preferences.setString(PreferenceKeys.TOR_ENABLED, "true")
        assertNull(backup.find())
        preferences.setString(PreferenceKeys.TOR_ENABLED, "false")
        preferences.setString(PreferenceKeys.CURRENT_NETWORK, "SIGNET")
        assertNull(backup.find())
        preferences.setString(PreferenceKeys.CURRENT_NETWORK, "BITCOIN")
        store.clear()
        assertNull(backup.find())
        assertEquals(0, client.reads)
    }

    @Test
    fun `a damaged file counts as no copy`() = runTest {
        val backup = AccumulatorBackup(client, store, preferences, backgroundScope)
        client.files[path] = "UTREEXO1QQQQ".encodeToByteArray()
        assertNull(backup.read().getOrThrow())
    }

    @Test
    fun `the kept copy is dropped once the node is past it`() = runTest {
        val backup = AccumulatorBackup(client, store, preferences, backgroundScope)
        backup.applyAtNextStart(accumulator(1_000))
        backup.onValidated(999)
        assertEquals(1_000, backup.find()?.height)
        backup.onValidated(1_000)
        assertNull(backup.find())
    }

    @Test
    fun `an old session's rejection does not end a newer one`() = runTest {
        val backup = AccumulatorBackup(client, store, preferences, backgroundScope)
        val newer = PubkySession("me", "newer", emptyList())
        client.readFailure = PubkyException.SessionRejected()
        client.onRead = { store.session.value = newer }
        backup.read()
        assertEquals(newer, store.current())
    }
}
