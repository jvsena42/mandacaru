package com.github.jvsena42.mandacaru.domain.pubky

import android.util.Log
import com.github.jvsena42.mandacaru.data.FlorestaRpc
import com.github.jvsena42.mandacaru.data.PreferenceKeys
import com.github.jvsena42.mandacaru.data.PreferencesDataSource
import com.github.jvsena42.mandacaru.domain.floresta.getInt
import com.github.jvsena42.mandacaru.domain.model.florestaRPC.response.Result as BlockchainInfo
import kotlinx.coroutines.flow.firstOrNull
import kotlin.time.Clock
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/** Restarts a node that is behind so it continues from a newer accumulator. Not thread safe. */
class CatchUp(
    private val backup: AccumulatorBackup,
    private val friends: FriendsAccumulators,
    private val preferences: PreferencesDataSource,
    private val florestaRpc: FlorestaRpc,
    private val nodeRestarter: NodeRestarter,
    private val timeSource: TimeSource = TimeSource.Monotonic,
    private val now: () -> Long = { Clock.System.now().toEpochMilliseconds() },
) {
    private var nextLookup: TimeMark? = null
    private var nextDiscovery: TimeMark? = null
    private var asked: Pair<String, Boolean>? = null

    /**
     * The block of a newer copy that the node had no header for yet. Only the height is kept: by
     * the time the header is there, the copy may have been deleted or turned out to be wrong.
     */
    private var waitingFor: Int? = null

    fun reset() {
        asked = null
    }

    suspend fun onBehind(info: BlockchainInfo, account: String) {
        askAgainIfChanged(account)
        if (!mayRestart(info)) return
        val isHeaderThere = waitingFor?.let { info.height >= it } == true
        if (!isHeaderThere && nextLookup?.hasPassedNow() == false) return
        val own = backup.read()
        val shared = friends.lookUp(account)
        val isComplete = own.isSuccess && shared.isSuccess
        nextLookup = timeSource.markNow() + if (isComplete) LOOKUP_INTERVAL else RETRY_INTERVAL
        // Counting from where the node started also stops it from restarting over and over for a
        // copy it was already given, whether it is still loading headers or turned the copy down.
        val reached = maxOf(
            info.validated,
            preferences.getInt(PreferenceKeys.NODE_STARTED_FROM_HEIGHT),
            preferences.getInt(PreferenceKeys.PUBKY_RESTARTED_FOR),
        )
        val newer = rankCopies(own.getOrNull(), shared.getOrDefault(emptyList()))
            .filter { it.copy.height - reached >= MIN_LEAD_TO_RESTART }
        val (known, unknown) = newer.partition { it.copy.height <= info.height }
        waitingFor = unknown.minOfOrNull { it.copy.height }
        val best = known.firstOrNull { isInBestChain(it.copy) } ?: return
        Log.i(TAG, "Restarting to continue from block ${best.copy.height} instead of ${info.validated}")
        backup.applyAtNextStart(best)
        preferences.setString(PreferenceKeys.PUBKY_RESTARTED_FOR, best.copy.height.toString())
        preferences.setString(PreferenceKeys.PUBKY_RESTARTED_AT, now().toString())
        nodeRestarter.restart()
    }

    /** Learns which friends share while there is time, for a quick look at the next start. */
    suspend fun onSynced(account: String) {
        askAgainIfChanged(account)
        if (nextDiscovery?.hasPassedNow() == false || !friends.isOn()) return
        val isDone = friends.lookUp(account).isSuccess
        nextDiscovery = timeSource.markNow() + if (isDone) DISCOVERY_INTERVAL else LOOKUP_INTERVAL
    }

    private suspend fun askAgainIfChanged(account: String) {
        val question = account to friends.isOn()
        if (question == asked) return
        asked = question
        nextLookup = null
        waitingFor = null
        nextDiscovery = null
    }

    /**
     * Restarting again and again would keep the node from getting anywhere, and one bad friend
     * could cause it by raising their height bit by bit.
     */
    private suspend fun mayRestart(info: BlockchainInfo): Boolean {
        // A manual import has priority at every start until the node is past it.
        if (preferences.getString(PreferenceKeys.PENDING_UTREEXO_SNAPSHOT, "").isNotEmpty()) return false
        // The last copy has to prove itself with a block before another one replaces it. Below its
        // height the node didn't take it, or not yet, which NODE_STARTED_FROM_HEIGHT tells.
        val applied = preferences.getInt(PreferenceKeys.PUBKY_RESTORED_HEIGHT)
        if (applied > 0 && info.validated == applied) return false
        val restartedAt = preferences.getString(PreferenceKeys.PUBKY_RESTARTED_AT, "").toLongOrNull()
        return restartedAt == null || now() - restartedAt !in 0..<MIN_TIME_BETWEEN_RESTARTS.inWholeMilliseconds
    }

    private suspend fun isInBestChain(copy: AccumulatorCopy): Boolean {
        val block = florestaRpc.getBlockHash(copy.height).firstOrNull()?.getOrNull()?.result
        // The node didn't answer, which says nothing about the copy.
        if (block == null) nextLookup = timeSource.markNow() + RETRY_INTERVAL
        return block == copy.blockHash
    }

    private companion object {
        const val TAG = "CatchUp"
        const val MIN_LEAD_TO_RESTART = 6
        val MIN_TIME_BETWEEN_RESTARTS = 15.minutes
        val LOOKUP_INTERVAL = 10.minutes
        val RETRY_INTERVAL = 1.minutes
        val DISCOVERY_INTERVAL = 24.hours
    }
}
