package com.github.jvsena42.mandacaru.domain.pubky

import com.github.jvsena42.mandacaru.data.PreferenceKeys
import com.github.jvsena42.mandacaru.data.pubky.PubkyException
import com.github.jvsena42.mandacaru.domain.floresta.getInt
import com.github.jvsena42.mandacaru.domain.logs.ProofFailures
import java.io.File
import kotlin.time.Duration.Companion.minutes
import kotlin.time.TestTimeSource
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AppliedCopyWatchTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val private = "/priv/mandacaru/mainnet-accumulator"
    private val public = "/pub/mandacaru/mainnet-accumulator"
    private val client = FakePubkyClient()
    private val store = FakePubkySessionStore(PubkySession("me", "secret", emptyList()))
    private val preferences = InMemoryPreferences()
    private val time = TestTimeSource()
    private val rpc = FakeNodeRpc()
    private val daemon = FakeNodeDaemon()
    private var restarts = 0
    private val sharing = AccumulatorSharing(client, store, preferences)
    private val friends = FriendsAccumulators(client, FollowedAccounts(client), preferences)
    private val watch = AppliedCopyWatch(
        AccumulatorBackup(client, store, preferences), sharing, friends, preferences, rpc, daemon,
        NodeRestarter().apply { restartInBackground = { restarts++ } }, time,
    )

    @Before
    fun setUp() {
        client.files[private] = accumulatorText(900).encodeToByteArray()
    }

    private suspend fun applied(height: Int, friend: String = "") {
        friends.setOn(true)
        preferences.setString(PreferenceKeys.PUBKY_SHARING_FRIENDS, "alice")
        preferences.setString(PreferenceKeys.PUBKY_RESTORED_HEIGHT, "$height")
        preferences.setString(PreferenceKeys.PUBKY_RESTORED_BLOCK, blockHash(height))
        preferences.setString(PreferenceKeys.PUBKY_RESTORED_FROM, friend)
    }

    private fun failProofsOf(height: Int, times: Int = 5, peers: Int = times) {
        val log = File(folder.root, "debug.log")
        log.writeText((1..times).joinToString("") { "WARN Proof for block ${blockHash(height)} is invalid, banning peer ${it % peers}\n" })
        daemon.logs = listOf(log)
    }

    private suspend fun stuckAt(validated: Int): Boolean {
        watch.onPoll(nodeInfo(validated, 2_000))
        time += 10.minutes
        return watch.onPoll(nodeInfo(validated, 2_000))
    }

    @Test
    fun `a wrong copy from a friend starts the node over and is never used again`() = runTest {
        applied(1_000, friend = "alice")
        failProofsOf(1_001)
        assertTrue(stuckAt(1_000))
        assertEquals(1, restarts)
        assertTrue(preferences.getBoolean(PreferenceKeys.NODE_START_OVER, false))
        assertTrue(friends.remembered().isEmpty())
        assertTrue("the user's own older copy is fine", private in client.files)
        assertFalse(watch.onPoll(nodeInfo(1_000, 2_000)))
    }

    @Test
    fun `what was uploaded on top of a wrong copy is deleted`() = runTest {
        applied(1_000, friend = "alice")
        preferences.setString(PreferenceKeys.PUBKY_UPLOADED_HEIGHT, "1003")
        sharing.setOn(true)
        sharing.publish(accumulator(1_003))
        failProofsOf(1_006)
        assertTrue(stuckAt(1_005))
        assertFalse(private in client.files)
        assertFalse(public in client.files)
        assertTrue(sharing.isOn())
    }

    @Test
    fun `a wrong copy of the user's own is deleted`() = runTest {
        applied(1_000)
        failProofsOf(1_001)
        assertTrue(stuckAt(1_000))
        assertFalse(private in client.files)
    }

    @Test
    fun `a node that is only slow or offline is left alone`() = runTest {
        applied(1_000, friend = "alice")
        assertFalse("no failed proof", stuckAt(1_000))
        failProofsOf(1_001, times = 4)
        assertFalse("too few", stuckAt(1_000))
        failProofsOf(1_001, times = 19, peers = 1)
        assertFalse("one bad peer", stuckAt(1_000))
        failProofsOf(1_001)
        assertFalse("other block", stuckAt(1_001))
        assertEquals(0, restarts)
    }

    @Test
    fun `progress restarts the clock`() = runTest {
        applied(1_000, friend = "alice")
        failProofsOf(1_002)
        watch.onPoll(nodeInfo(1_000, 2_000))
        time += 9.minutes
        watch.onPoll(nodeInfo(1_001, 2_000))
        time += 9.minutes
        assertFalse(watch.onPoll(nodeInfo(1_001, 2_000)))
        time += 1.minutes
        assertTrue(watch.onPoll(nodeInfo(1_001, 2_000)))
    }

    @Test
    fun `a copy is trusted after a day of blocks`() = runTest {
        applied(1_000, friend = "alice")
        failProofsOf(1_145)
        assertFalse(stuckAt(1_144))
    }

    @Test
    fun `a friend whose block is not in the chain is ignored without starting over`() = runTest {
        applied(1_000, friend = "alice")
        watch.onPoll(nodeInfo(500, 999))
        assertEquals("its header may still come", listOf("alice"), friends.remembered())
        rpc.reorged += 1_000
        watch.onPoll(nodeInfo(500, 1_000))
        assertTrue(friends.remembered().isEmpty())
        assertEquals(0, preferences.getInt(PreferenceKeys.PUBKY_RESTORED_HEIGHT))
        assertEquals(0, restarts)
    }

    @Test
    fun `the node's own log lines are recognized`() = runTest {
        // Copied from a node that was given a wrong accumulator.
        val block = "000000000000000000009e02bae71c078ee9283bf2e6ccd588542a619eee5f09"
        val log = File(folder.root, "debug.log")
        log.writeText(
            """
            2026-12-24 08:42:02  WARN floresta_wire::p2p_wire::node::blocks: Proof for block $block is invalid, banning peer 0
            2026-12-24 08:42:02 ERROR floresta_wire::p2p_wire::node::blocks: Validation failed for block $block, received by peer 0. Reason: Invalid proof
            2026-12-24 08:42:32  WARN floresta_wire::p2p_wire::node::blocks: Proof for block $block is invalid, banning peer 388
            """.trimIndent(),
        )
        assertEquals(listOf("0", "388"), ProofFailures.peers(listOf(log), block))
    }

    @Test
    fun `a block beyond the whole chain gets the friend ignored`() = runTest {
        applied(1_000, friend = "alice")
        preferences.setString(PreferenceKeys.NODE_STARTED_FROM_HEIGHT, "1000")
        watch.onPoll(nodeInfo(900, 980).copy(ibd = true))
        assertEquals("still loading", listOf("alice"), friends.remembered())
        watch.onPoll(nodeInfo(980, 980))
        assertTrue(friends.remembered().isEmpty())
        assertEquals("so a newer copy is applied", 980, preferences.getInt(PreferenceKeys.NODE_STARTED_FROM_HEIGHT))
    }

    @Test
    fun `a real copy the node did not take is forgotten, not blamed`() = runTest {
        applied(1_000, friend = "alice")
        watch.onPoll(nodeInfo(900, 2_000).copy(ibd = true))
        assertEquals("may still take it", 1_000, preferences.getInt(PreferenceKeys.PUBKY_RESTORED_HEIGHT))
        watch.onPoll(nodeInfo(901, 2_000).copy(ibd = true))
        assertEquals(0, preferences.getInt(PreferenceKeys.PUBKY_RESTORED_HEIGHT))
        assertEquals(listOf("alice"), friends.remembered())
    }

    @Test
    fun `a wrong public copy that could not be deleted goes later`() = runTest {
        applied(1_000)
        sharing.setOn(true)
        sharing.publish(accumulator(1_000))
        client.deleteFailure = PubkyException.Failed("offline")
        failProofsOf(1_001)
        assertTrue(stuckAt(1_000))
        client.deleteFailure = null
        sharing.withdrawIfUnwanted()
        assertFalse(public in client.files)
    }

    @Test
    fun `with a single peer it takes longer, and only for a copy that proved nothing`() = runTest {
        applied(1_000, friend = "alice")
        failProofsOf(1_001, times = 20, peers = 1)
        assertFalse(stuckAt(1_000))
        time += 20.minutes
        assertTrue(watch.onPoll(nodeInfo(1_000, 2_000)))
    }

    @Test
    fun `a single peer is not believed over a copy that proved a block`() = runTest {
        applied(1_000, friend = "alice")
        failProofsOf(1_002, times = 50, peers = 1)
        stuckAt(1_001)
        time += 60.minutes
        assertFalse(watch.onPoll(nodeInfo(1_001, 2_000)))
    }
}
