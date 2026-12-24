package com.github.jvsena42.mandacaru.domain.pubky

import com.github.jvsena42.mandacaru.data.PreferenceKeys
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class StartingCopyTest {
    private val path = "/priv/mandacaru/mainnet-accumulator"
    private val client = FakePubkyClient()
    private val store = FakePubkySessionStore(PubkySession("me", "secret", emptyList()))
    private val preferences = InMemoryPreferences()
    private val backup = AccumulatorBackup(client, store, preferences)
    private val friends = FriendsAccumulators(client, FollowedAccounts(client), preferences)

    private fun TestScope.starting() =
        StartingCopy(backup, friends, store, preferences, backgroundScope) { DAY_MILLIS }

    private suspend fun aliceShares(height: Int) {
        friends.setOn(true)
        preferences.setString(PreferenceKeys.PUBKY_SHARING_FRIENDS, "alice")
        client.files["alice/pub/mandacaru/mainnet-accumulator"] = accumulatorText(height).encodeToByteArray()
    }

    private suspend fun validated(height: Int) {
        preferences.setString(PreferenceKeys.NODE_VALIDATED_HEIGHT, "$height")
        preferences.setString(PreferenceKeys.NODE_HEADER_HEIGHT, "${height + 100}")
        preferences.setString(PreferenceKeys.NODE_VALIDATED_AT, "0")
    }

    @Test
    fun `uses the newest of the stored and the kept copy`() = runTest {
        backup.applyAtNextStart(SourcedCopy(accumulator(1_000)))
        assertEquals(1_000, starting().find()?.copy?.height)
        client.files[path] = accumulatorText(1_001).encodeToByteArray()
        validated(900)
        assertEquals(1_001, starting().find()?.copy?.height)
    }

    @Test
    fun `a homeserver that does not answer holds the start for a few seconds only`() = runTest {
        backup.applyAtNextStart(SourcedCopy(accumulator(1_000)))
        client.readGate = CompletableDeferred()
        assertEquals(1_000, starting().find()?.copy?.height)
        assertEquals(5_000, currentTime)
    }

    @Test
    fun `a remembered friend can be ahead`() = runTest {
        validated(1_000)
        client.files[path] = accumulatorText(1_050).encodeToByteArray()
        aliceShares(1_052)
        assertEquals(SourcedCopy(accumulator(1_052), "alice"), starting().find())
    }

    @Test
    fun `a copy checked before the restart is used however far ahead it is`() = runTest {
        validated(1_000)
        aliceShares(9_000)
        backup.applyAtNextStart(SourcedCopy(accumulator(9_000), "alice"))
        assertEquals(SourcedCopy(accumulator(9_000), "alice"), starting().find())
        backup.applyAtNextStart(SourcedCopy(accumulator(1_050)))
        aliceShares(1_060)
        assertEquals("over an unchecked one", 1_050, starting().find()?.copy?.height)
    }

    @Test
    fun `a new node does not start from a friend's copy`() = runTest {
        aliceShares(1_052)
        assertNull(starting().find())
    }

    @Test
    fun `a friend's block too far in the future is skipped for the user's own copy`() = runTest {
        validated(1_000)
        client.files[path] = accumulatorText(1_050).encodeToByteArray()
        // A day holds 288 blocks at the fastest, on top of the spare ones.
        aliceShares(1_100 + 6 + 289)
        assertEquals(1_050, starting().find()?.copy?.height)
        aliceShares(1_100 + 6 + 288)
        assertEquals("alice", starting().find()?.friend)
    }

    @Test
    fun `asks nothing signed out, with Tor on or off mainnet`() = runTest {
        backup.applyAtNextStart(SourcedCopy(accumulator(1_000)))
        preferences.setString(PreferenceKeys.TOR_ENABLED, "true")
        assertNull(starting().find())
        preferences.setString(PreferenceKeys.TOR_ENABLED, "false")
        preferences.setString(PreferenceKeys.CURRENT_NETWORK, "SIGNET")
        assertNull(starting().find())
        preferences.setString(PreferenceKeys.CURRENT_NETWORK, "BITCOIN")
        store.clear()
        assertNull(starting().find())
        assertEquals(0, client.reads)
    }

    private companion object {
        const val DAY_MILLIS = 86_400_000L
    }
}
