package com.github.jvsena42.mandacaru.domain.pubky

import com.github.jvsena42.mandacaru.data.pubky.PubkyException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AccumulatorBackupTest {
    private val path = "/priv/mandacaru/mainnet-accumulator"
    private val client = FakePubkyClient()
    private val store = FakePubkySessionStore(PubkySession("me", "secret", emptyList()))
    private val preferences = InMemoryPreferences()

    @Test
    fun `a damaged file counts as no copy`() = runTest {
        val backup = AccumulatorBackup(client, store, preferences)
        client.files[path] = "UTREEXO1QQQQ".encodeToByteArray()
        assertNull(backup.read().getOrThrow())
    }

    @Test
    fun `the kept copy is dropped once the node is past it`() = runTest {
        val backup = AccumulatorBackup(client, store, preferences)
        backup.applyAtNextStart(SourcedCopy(accumulator(1_000), "friend"))
        backup.onValidated(999)
        assertEquals(SourcedCopy(accumulator(1_000), "friend"), backup.toApplyAtStart())
        backup.onValidated(1_000)
        assertNull(backup.toApplyAtStart())
    }

    @Test
    fun `an old session's rejection does not end a newer one`() = runTest {
        val backup = AccumulatorBackup(client, store, preferences)
        val newer = PubkySession("me", "newer", emptyList())
        client.readFailure = PubkyException.SessionRejected()
        client.onRead = { store.session.value = newer }
        backup.read()
        assertEquals(newer, store.current())
    }

    @Test
    fun `a distrusted copy is deleted, or else ignored until replaced`() = runTest {
        val backup = AccumulatorBackup(client, store, preferences)
        client.files[path] = accumulatorText(1_000).encodeToByteArray()
        client.deleteFailure = PubkyException.Failed("offline")
        backup.distrust()
        assertNull(backup.read().getOrThrow())
        backup.write(accumulator(1_100))
        assertEquals(1_100, backup.read().getOrThrow()?.height)

        client.deleteFailure = null
        backup.distrust()
        assertNull(client.files[path])
    }

    @Test
    fun `another account's upload does not make a wrong copy trusted`() = runTest {
        val backup = AccumulatorBackup(client, store, preferences)
        client.deleteFailure = PubkyException.Failed("offline")
        backup.distrust()
        val wrong = store.current()!!
        store.save(wrong.copy(pubky = "other"))
        backup.write(accumulator(1_000))
        store.save(wrong)
        assertNull(backup.read().getOrThrow())
        backup.write(accumulator(1_001))
        assertEquals(1_001, backup.read().getOrThrow()?.height)
    }
}
