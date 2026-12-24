package com.github.jvsena42.mandacaru.domain.pubky

import android.util.Log
import com.github.jvsena42.mandacaru.data.PreferenceKeys
import com.github.jvsena42.mandacaru.data.PreferencesDataSource
import com.github.jvsena42.mandacaru.data.pubky.PubkySessionStore
import com.github.jvsena42.mandacaru.domain.floresta.getInt
import com.github.jvsena42.mandacaru.domain.model.florestaRPC.response.Result as BlockchainInfo
import kotlinx.coroutines.sync.Mutex
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/**
 * Keeps the user's accumulator on Pubky up to date while the node is synced, and catches up from
 * it while the node is behind. Driven by the service's poll of the node.
 */
class AccumulatorSync(
    private val backup: AccumulatorBackup,
    private val sharing: AccumulatorSharing,
    private val sessionStore: PubkySessionStore,
    private val preferences: PreferencesDataSource,
    private val exports: ConfirmedExports,
    private val nodeRestarter: NodeRestarter,
    private val timeSource: TimeSource = TimeSource.Monotonic,
    private val now: () -> Long = { Clock.System.now().toEpochMilliseconds() },
) {
    private val running = Mutex()

    private var nextLookup: TimeMark? = null
    private var nextUpload: TimeMark? = null
    private var lookupAccount: String? = null

    /** [isSynced] is false while the node is behind or its sync looks stuck. */
    suspend fun onPoll(info: BlockchainInfo, isSynced: Boolean) {
        // An upload can outlast the poll interval. The next poll picks up whatever this one skips.
        if (!running.tryLock()) return
        try {
            backup.onValidated(info.validated)
            val session = sessionStore.current()
            if (session == null || preferences.pubkyAccess() != PubkyAccess.ALLOWED) {
                exports.clear()
                lookupAccount = null
                return
            }
            if (session.pubky != lookupAccount) {
                lookupAccount = session.pubky
                nextLookup = null
            }
            sharing.withdrawIfOff()
            when {
                isSynced && info.validated == info.height -> {
                    exports.capture(info)
                    upload(info.validated)
                }
                info.ibd || info.height - info.validated >= MIN_LEAD_TO_RESTART -> catchUp(info)
            }
        } finally {
            running.unlock()
        }
    }

    private suspend fun upload(tip: Int) {
        val copy = exports.newestConfirmed(tip) ?: return
        if (nextUpload?.hasPassedNow() == false) return
        val isDone = save(copy) && sharing.publish(copy).isSuccess
        nextUpload = if (isDone) null else timeSource.markNow() + RETRY_INTERVAL
    }

    private suspend fun save(copy: AccumulatorCopy): Boolean {
        if (copy.height == preferences.getInt(PreferenceKeys.PUBKY_UPLOADED_HEIGHT)) return true
        val session = sessionStore.current()
        if (backup.write(copy).isFailure) return false
        // Signed out meanwhile, so it says nothing about the next account.
        if (sessionStore.current() != session) return false
        preferences.setString(PreferenceKeys.PUBKY_UPLOADED_AT, now().toString())
        preferences.setString(PreferenceKeys.PUBKY_UPLOADED_HEIGHT, copy.height.toString())
        Log.i(TAG, "Uploaded the accumulator of block ${copy.height}")
        return true
    }

    private suspend fun catchUp(info: BlockchainInfo) {
        // A manual import has priority at every start until the node is past it.
        if (preferences.getString(PreferenceKeys.PENDING_UTREEXO_SNAPSHOT, "").isNotEmpty()) return
        if (nextLookup?.hasPassedNow() == false) return
        val found = backup.read()
        nextLookup = timeSource.markNow() + if (found.isSuccess) LOOKUP_INTERVAL else RETRY_INTERVAL
        val copy = found.getOrNull() ?: return
        // Counting from where the node started also stops it from restarting over and over for a
        // copy it was already given, whether it is still loading headers or turned the copy down.
        val reached = maxOf(
            info.validated,
            preferences.getInt(PreferenceKeys.NODE_STARTED_FROM_HEIGHT),
            preferences.getInt(PreferenceKeys.PUBKY_RESTARTED_FOR),
        )
        // A block the node has no header for yet has to wait: it may not exist.
        if (copy.height > info.height) {
            nextLookup = timeSource.markNow() + RETRY_INTERVAL
            return
        }
        if (copy.height - reached < MIN_LEAD_TO_RESTART || !exports.isInBestChain(copy)) return
        Log.i(TAG, "Restarting to continue from block ${copy.height} instead of ${info.validated}")
        backup.applyAtNextStart(copy)
        preferences.setString(PreferenceKeys.PUBKY_RESTARTED_FOR, copy.height.toString())
        nodeRestarter.restart()
    }

    private companion object {
        const val TAG = "AccumulatorSync"
        const val MIN_LEAD_TO_RESTART = 6
        val LOOKUP_INTERVAL = 10.minutes
        val RETRY_INTERVAL = 1.minutes
    }
}
