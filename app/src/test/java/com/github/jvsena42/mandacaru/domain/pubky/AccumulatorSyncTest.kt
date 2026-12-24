package com.github.jvsena42.mandacaru.domain.pubky

import com.github.jvsena42.mandacaru.data.PreferenceKeys
import com.github.jvsena42.mandacaru.data.pubky.PubkyException
import com.github.jvsena42.mandacaru.domain.floresta.UtreexoSnapshotService
import com.github.jvsena42.mandacaru.domain.floresta.getInt
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration.Companion.minutes
import kotlin.time.TestTimeSource

class AccumulatorSyncTest {
    private val path = "/priv/mandacaru/mainnet-accumulator"
    private val session = PubkySession("me", "secret", emptyList())
    private val client = FakePubkyClient()
    private val store = FakePubkySessionStore(session)
    private val preferences = InMemoryPreferences()
    private val time = TestTimeSource()
    private val rpc = FakeNodeRpc()
    private val daemon = FakeNodeDaemon()
    private var restarts = 0
    private var wallClock = 0L
    private val restarter = NodeRestarter().apply { restartInBackground = { restarts++ } }
    private val backup = AccumulatorBackup(client, store, preferences)
    private val sharing = AccumulatorSharing(client, store, preferences)
    private val friends = FriendsAccumulators(client, FollowedAccounts(client), preferences)
    private val catchUp = CatchUp(backup, friends, preferences, rpc, restarter, time) { wallClock }
    private val sync = AccumulatorSync(
        backup, sharing, store, preferences,
        AccumulatorUpload(
            backup, sharing, ConfirmedExports(rpc, UtreexoSnapshotService(daemon)), store, preferences, time,
        ) { 42 },
        catchUp,
        AppliedCopyWatch(backup, sharing, friends, preferences, rpc, daemon, restarter, time),
    )

    /** A poll of a node synced to [height]. */
    private suspend fun syncedPoll(height: Int) {
        rpc.info = nodeInfo(height, height)
        daemon.dump = accumulatorText(height)
        sync.onPoll(rpc.info, isSynced = true)
    }

    private suspend fun behindPoll(validated: Int, height: Int = 2_000) {
        rpc.info = nodeInfo(validated, height)
        sync.onPoll(rpc.info, isSynced = false)
    }

    private fun stored() = client.files[path]?.decodeToString()?.let(AccumulatorCopy::parse)?.height

    @Test
    fun `uploads the accumulator from two blocks earlier, on every block`() = runTest {
        syncedPoll(1_000)
        syncedPoll(1_001)
        assertNull(stored())
        syncedPoll(1_002)
        assertEquals(1_000, stored())
        syncedPoll(1_003)
        assertEquals(1_001, stored())
        assertEquals(1_001, preferences.getInt(PreferenceKeys.PUBKY_UPLOADED_HEIGHT))
        assertEquals("42", preferences.getString(PreferenceKeys.PUBKY_UPLOADED_AT, ""))
    }

    @Test
    fun `a block that left the chain is not uploaded`() = runTest {
        syncedPoll(1_000)
        syncedPoll(1_001)
        rpc.reorged += 1_000
        syncedPoll(1_002)
        assertNull(stored())
    }

    @Test
    fun `an export that may not match its block is dropped`() = runTest {
        // A header arrives between the poll and the export: the node labels the old
        // accumulator with the new block.
        val polled = nodeInfo(1_000, 1_000)
        rpc.info = nodeInfo(1_000, 1_001)
        daemon.dump = accumulatorText(1_001, roots = rootsAt(1_000))
        sync.onPoll(polled, isSynced = true)

        // The export has the polled block but other roots than the node reports.
        rpc.info = nodeInfo(1_001, 1_001)
        daemon.dump = accumulatorText(1_001, roots = rootsAt(1_000))
        sync.onPoll(rpc.info, isSynced = true)

        syncedPoll(1_002)
        syncedPoll(1_003)
        assertNull(stored())
        syncedPoll(1_004)
        assertEquals(1_002, stored())
    }

    @Test
    fun `an export of a block validated right after the poll is dropped`() = runTest {
        // The node labelled it with the polled block, but it already had the next one's accumulator.
        val polled = nodeInfo(1_000, 1_000)
        rpc.info = nodeInfo(1_001, 1_001)
        daemon.dump = accumulatorText(1_000, roots = rootsAt(1_001))
        sync.onPoll(polled, isSynced = true)
        syncedPoll(1_002)
        assertNull(stored())
    }

    @Test
    fun `waits a minute after a failed upload`() = runTest {
        client.writeFailure = PubkyException.Failed("offline")
        listOf(1_000, 1_002, 1_002, 1_002).forEach { syncedPoll(it) }
        assertEquals(1, client.writes)
        time += 1.minutes
        syncedPoll(1_002)
        assertEquals(2, client.writes)
    }

    @Test
    fun `a pending manual import is never restarted over`() = runTest {
        client.files[path] = accumulatorText(1_500).encodeToByteArray()
        preferences.setString(PreferenceKeys.PENDING_UTREEXO_SNAPSHOT, "{}")
        behindPoll(validated = 1_000)
        assertEquals(0, restarts)
    }

    @Test
    fun `never restarts twice for the same block, whatever the start did with it`() = runTest {
        client.files[path] = accumulatorText(1_500).encodeToByteArray()
        repeat(3) {
            behindPoll(validated = 1_000)
            time += 10.minutes
        }
        assertEquals(1, restarts)
    }

    @Test
    fun `a copy of a block that is not in the chain is not applied`() = runTest {
        client.files[path] = accumulatorText(1_500).encodeToByteArray()
        behindPoll(validated = 1_000, height = 1_499)
        assertEquals("no header yet", 0, restarts)
        rpc.reorged += 1_500
        time += 1.minutes
        behindPoll(validated = 1_000)
        assertEquals("other block", 0, restarts)
    }

    @Test
    fun `a copy found while headers load is used as soon as its header is there`() = runTest {
        client.files[path] = accumulatorText(1_500).encodeToByteArray()
        behindPoll(validated = 1_000, height = 1_200)
        behindPoll(validated = 1_000, height = 1_499)
        assertEquals(0, restarts)
        behindPoll(validated = 1_000, height = 1_500)
        assertEquals(1, restarts)
    }

    @Test
    fun `a copy deleted while its header was awaited is not used`() = runTest {
        client.files[path] = accumulatorText(1_500).encodeToByteArray()
        behindPoll(validated = 1_000, height = 1_200)
        client.files.clear()
        behindPoll(validated = 1_000, height = 1_500)
        assertEquals(0, restarts)
    }

    @Test
    fun `waiting for a header does not look again before it is there`() = runTest {
        client.files[path] = accumulatorText(1_500).encodeToByteArray()
        behindPoll(validated = 1_000, height = 1_200)
        val reads = client.reads
        repeat(5) { behindPoll(validated = 1_000, height = 1_300 + it) }
        assertEquals(reads, client.reads)
    }

    @Test
    fun `a failed upload is made up for by the next block`() = runTest {
        client.writeFailure = PubkyException.Failed("offline")
        syncedPoll(1_000)
        syncedPoll(1_002)
        assertEquals(0, preferences.getInt(PreferenceKeys.PUBKY_UPLOADED_HEIGHT))
        client.writeFailure = null
        time += 1.minutes
        syncedPoll(1_004)
        assertEquals(1_002, stored())
    }

    @Test
    fun `the public copy exists only while sharing is on`() = runTest {
        val public = "/pub/mandacaru/mainnet-accumulator"
        syncedPoll(1_000)
        syncedPoll(1_002)
        assertNull(client.files[public])
        sharing.setOn(true)
        syncedPoll(1_004)
        assertEquals(accumulatorText(1_002), client.files[public]?.decodeToString())
        sharing.setOn(false)
        client.deleteFailure = PubkyException.Failed("offline")
        syncedPoll(1_006)
        assertEquals("still there", accumulatorText(1_002), client.files[public]?.decodeToString())
        client.deleteFailure = null
        syncedPoll(1_006)
        assertNull(client.files[public])
        assertEquals(1_004, stored())
    }

    @Test
    fun `turning sharing on publishes the copy that is already saved`() = runTest {
        syncedPoll(1_000)
        syncedPoll(1_002)
        assertEquals(1_000, stored())
        sharing.setOn(true)
        syncedPoll(1_002)
        assertEquals(accumulatorText(1_000), client.files["/pub/mandacaru/mainnet-accumulator"]?.decodeToString())
        assertEquals("one each", 2, client.writes)
        syncedPoll(1_002)
        assertEquals(2, client.writes)
    }

    @Test
    fun `leftovers are deleted by the first poll, also while the node is behind`() = runTest {
        client.files["/pub/mandacaru/mainnet-accumulator"] = byteArrayOf()
        sharing.expectLeftovers(session)
        behindPoll(validated = 1_000)
        assertTrue(client.files.isEmpty())
    }

    @Test
    fun `does nothing signed out or with Tor on`() = runTest {
        store.clear()
        listOf(1_000, 1_001, 1_002).forEach { syncedPoll(it) }
        store.save(session)
        preferences.setString(PreferenceKeys.TOR_ENABLED, "true")
        listOf(1_003, 1_004, 1_005).forEach { syncedPoll(it) }
        assertTrue(client.files.isEmpty())
    }

    @Test
    fun `a node that is behind restarts to continue from the copy`() = runTest {
        client.files[path] = accumulatorText(1_006).encodeToByteArray()
        behindPoll(validated = 1_000)
        assertEquals(1, restarts)
        assertEquals(SourcedCopy(accumulator(1_006)), backup.toApplyAtStart())
    }

    @Test
    fun `a small lead is not worth a restart`() = runTest {
        client.files[path] = accumulatorText(1_005).encodeToByteArray()
        behindPoll(validated = 1_000)
        assertEquals(0, restarts)
    }

    @Test
    fun `a copy the node was started from does not restart it again`() = runTest {
        client.files[path] = accumulatorText(1_500).encodeToByteArray()
        preferences.setString(PreferenceKeys.NODE_STARTED_FROM_HEIGHT, "1500")
        behindPoll(validated = 1_000)
        assertEquals(0, restarts)
    }

    @Test
    fun `restarts again only for a newer copy, after a while`() = runTest {
        client.files[path] = accumulatorText(1_500).encodeToByteArray()
        behindPoll(validated = 1_000)
        client.files[path] = accumulatorText(1_600).encodeToByteArray()
        wallClock = 14 * 60_000
        time += 14.minutes
        behindPoll(validated = 1_501)
        assertEquals(1, restarts)
        wallClock = 15 * 60_000
        time += 1.minutes
        behindPoll(validated = 1_501)
        assertEquals(2, restarts)
    }

    @Test
    fun `an applied copy has to prove a block before another one is applied`() = runTest {
        client.files[path] = accumulatorText(1_600).encodeToByteArray()
        preferences.setString(PreferenceKeys.PUBKY_RESTORED_HEIGHT, "1500")
        preferences.setString(PreferenceKeys.PUBKY_RESTORED_BLOCK, blockHash(1_500))
        behindPoll(validated = 1_500)
        assertEquals(0, restarts)
        behindPoll(validated = 1_501)
        assertEquals(1, restarts)
    }

    @Test
    fun `a copy the node turned down does not hold up a better one`() = runTest {
        client.files[path] = accumulatorText(1_600).encodeToByteArray()
        preferences.setString(PreferenceKeys.PUBKY_RESTORED_HEIGHT, "2500")
        preferences.setString(PreferenceKeys.NODE_STARTED_FROM_HEIGHT, "2500")
        rpc.info = nodeInfo(1_000, 2_000).copy(ibd = true)
        sync.onPoll(rpc.info, isSynced = false)
        assertEquals("may still take it", 0, restarts)
        time += 10.minutes
        behindPoll(validated = 1_001)
        assertEquals(1, restarts)
    }

    @Test
    fun `a synced node is never restarted`() = runTest {
        client.files[path] = accumulatorText(1_500).encodeToByteArray()
        syncedPoll(1_000)
        assertEquals(0, restarts)
    }

    @Test
    fun `looks again sooner after a failure than after an answer`() = runTest {
        client.readFailure = PubkyException.Failed("offline")
        behindPoll(validated = 1_000)
        behindPoll(validated = 1_000)
        assertEquals(1, client.reads)
        client.readFailure = null
        time += 1.minutes
        behindPoll(validated = 1_000)
        time += 9.minutes
        behindPoll(validated = 1_000)
        assertEquals(2, client.reads)
        time += 1.minutes
        behindPoll(validated = 1_000)
        assertEquals(3, client.reads)
    }

    @Test
    fun `a rejected session signs out and says so`() = runTest {
        client.readFailure = PubkyException.SessionRejected()
        behindPoll(validated = 1_000)
        assertNull(store.current())
        assertTrue(preferences.getBoolean(PreferenceKeys.PUBKY_ACCESS_LOST, false))
    }

    @Test
    fun `a friend's copy is used only for a block in the chain`() = runTest {
        val alice = "a".repeat(51) + "o"
        friends.setOn(true)
        client.files["me/pub/pubky.app/follows/$alice"] = byteArrayOf()
        client.files["$alice/pub/mandacaru/mainnet-accumulator"] = accumulatorText(1_500).encodeToByteArray()
        rpc.reorged += 1_500
        behindPoll(validated = 1_000)
        assertEquals(0, restarts)

        time += 10.minutes
        rpc.reorged.clear()
        behindPoll(validated = 1_000, height = 1_499)
        assertEquals("no header yet", 0, restarts)

        time += 10.minutes
        behindPoll(validated = 1_000)
        assertEquals(1, restarts)
        assertEquals(alice, backup.toApplyAtStart()?.friend)
    }

    @Test
    fun `turning friends on looks at once`() = runTest {
        behindPoll(validated = 1_000)
        val before = client.reads
        behindPoll(validated = 1_000)
        assertEquals(before, client.reads)
        friends.setOn(true)
        behindPoll(validated = 1_000)
        assertTrue(client.reads > before)
    }
}
