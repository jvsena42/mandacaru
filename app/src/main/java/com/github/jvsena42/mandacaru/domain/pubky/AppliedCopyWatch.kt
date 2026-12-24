package com.github.jvsena42.mandacaru.domain.pubky

import android.util.Log
import com.github.jvsena42.mandacaru.data.FlorestaRpc
import com.github.jvsena42.mandacaru.data.PreferenceKeys
import com.github.jvsena42.mandacaru.data.PreferencesDataSource
import com.github.jvsena42.mandacaru.domain.floresta.FlorestaDaemon
import com.github.jvsena42.mandacaru.domain.floresta.getInt
import com.github.jvsena42.mandacaru.domain.logs.ProofFailures
import com.github.jvsena42.mandacaru.domain.model.florestaRPC.response.Result as BlockchainInfo
import kotlinx.coroutines.flow.firstOrNull
import kotlin.time.Duration.Companion.minutes
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/**
 * Notices when the accumulator the node continued from was wrong, and starts over from the one
 * built into the app.
 *
 * The node checks that the accumulator's block is in the chain, but can't check the accumulator
 * itself. With a wrong one it finds the proof of every next block invalid, whoever sends it, bans
 * the honest peers one by one and never moves again. Not thread safe.
 */
class AppliedCopyWatch(
    private val backup: AccumulatorBackup,
    private val sharing: AccumulatorSharing,
    private val friends: FriendsAccumulators,
    private val preferences: PreferencesDataSource,
    private val florestaRpc: FlorestaRpc,
    private val daemon: FlorestaDaemon,
    private val nodeRestarter: NodeRestarter,
    private val timeSource: TimeSource = TimeSource.Monotonic,
) {
    private var firstValidated: Int? = null
    private var stuckAt = 0
    private var stuckSince: TimeMark? = null

    /** True when the node is about to start over, so nothing else should be done with it. */
    suspend fun onPoll(info: BlockchainInfo): Boolean {
        val first = firstValidated ?: info.validated.also { firstValidated = it }
        val applied = preferences.getInt(PreferenceKeys.PUBKY_RESTORED_HEIGHT)
        if (applied == 0 || info.validated >= applied + BLOCKS_TO_PROVE) return false
        if (info.validated < applied) {
            // It takes the copy before validating any block, or not at all.
            checkNotTaken(info, applied, isTurnedDown = !info.ibd || info.validated > first)
            return false
        }
        if (!isStuck(info) || !areProofsFailing(info.validated + 1, hasProvedNothing = info.validated == applied)) return false
        startOver(applied)
        return true
    }

    private suspend fun checkNotTaken(info: BlockchainInfo, applied: Int, isTurnedDown: Boolean) {
        // Or no newer copy would look worth a restart.
        if (isTurnedDown) setStartedFrom(info.validated)
        val isReal = when {
            info.height >= applied -> {
                val block = blockHash(applied) ?: return
                block == preferences.getString(PreferenceKeys.PUBKY_RESTORED_BLOCK, "")
            }
            // Peers can lag a little, but not claim a chain that is complete and this much shorter.
            isTurnedDown && info.validated == info.height && applied > info.height + PEER_LAG -> false
            else -> return
        }
        if (isReal && !isTurnedDown) return
        if (!isReal) {
            Log.w(TAG, "Ignoring a copy whose block $applied is not in the chain")
            friend()?.let { friends.ignore(it) } ?: backup.distrust()
            preferences.setString(PreferenceKeys.PUBKY_COPY_TO_APPLY, "")
            setStartedFrom(info.validated)
        }
        preferences.setString(PreferenceKeys.PUBKY_RESTORED_HEIGHT, "")
    }

    private suspend fun setStartedFrom(height: Int) =
        preferences.setString(PreferenceKeys.NODE_STARTED_FROM_HEIGHT, height.toString())

    private fun isStuck(info: BlockchainInfo): Boolean {
        if (info.validated != stuckAt || info.height <= info.validated) {
            stuckAt = info.validated
            stuckSince = timeSource.markNow()
        }
        return stuckSince?.let { it.elapsedNow() >= STUCK_TIME } == true
    }

    private suspend fun areProofsFailing(height: Int, hasProvedNothing: Boolean): Boolean {
        val block = blockHash(height) ?: return false
        val peers = ProofFailures.peers(daemon.logFiles(), block)
        if (peers.size >= MIN_FAILURES && peers.distinct().size >= MIN_PEERS) return true
        // There may be only one peer to ask. It can be the one at fault, but so can the copy.
        val isLongStuck = stuckSince?.let { it.elapsedNow() >= LONG_STUCK_TIME } == true
        return hasProvedNothing && isLongStuck && peers.size >= MANY_FAILURES
    }

    /** Every step before the last can be repeated, so dying halfway only delays this. */
    private suspend fun startOver(applied: Int) {
        val friend = friend()
        Log.w(TAG, "The accumulator of block $applied is wrong. Starting over from the built-in one")
        // What this device uploaded since then was built on it.
        val isOwnCopyWrong = friend == null ||
            preferences.getInt(PreferenceKeys.PUBKY_UPLOADED_HEIGHT) >= applied
        if (isOwnCopyWrong) {
            backup.distrust()
            sharing.retract()
        }
        friend?.let { friends.ignore(it) }
        preferences.setString(PreferenceKeys.PUBKY_COPY_TO_APPLY, "")
        preferences.setString(PreferenceKeys.PUBKY_RESTARTED_FOR, "")
        preferences.setBoolean(PreferenceKeys.NODE_START_OVER, true)
        preferences.setString(PreferenceKeys.PUBKY_RESTORED_HEIGHT, "")
        nodeRestarter.restart()
    }

    private suspend fun friend(): String? =
        preferences.getString(PreferenceKeys.PUBKY_RESTORED_FROM, "").ifEmpty { null }

    private suspend fun blockHash(height: Int): String? =
        florestaRpc.getBlockHash(height).firstOrNull()?.getOrNull()?.result

    private companion object {
        const val TAG = "AppliedCopyWatch"

        /** About a day. By then the blocks have used every part of the accumulator that matters. */
        const val BLOCKS_TO_PROVE = 144
        val STUCK_TIME = 10.minutes

        /**
         * One peer can send bad proofs over and over, since the ones added by hand are never
         * banned. With a right accumulator the next peer fixes it.
         */
        const val MIN_PEERS = 2
        const val MIN_FAILURES = 5

        /** Enough to blame a copy that has proved no block, even if one peer sent every proof. */
        const val MANY_FAILURES = 20
        val LONG_STUCK_TIME = 30.minutes

        /** About two hours of blocks. */
        const val PEER_LAG = 12
    }
}
