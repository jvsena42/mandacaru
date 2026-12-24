package com.github.jvsena42.mandacaru.domain.pubky

import android.util.Log
import com.github.jvsena42.mandacaru.data.PreferenceKeys
import com.github.jvsena42.mandacaru.data.PreferencesDataSource
import com.github.jvsena42.mandacaru.data.pubky.PubkySessionStore
import com.github.jvsena42.mandacaru.domain.floresta.getInt
import com.github.jvsena42.mandacaru.domain.model.florestaRPC.response.Result as BlockchainInfo
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/** Stores the accumulator of a synced node, and shares it if the user wants. Not thread safe. */
class AccumulatorUpload(
    private val backup: AccumulatorBackup,
    private val sharing: AccumulatorSharing,
    private val exports: ConfirmedExports,
    private val sessionStore: PubkySessionStore,
    private val preferences: PreferencesDataSource,
    private val timeSource: TimeSource = TimeSource.Monotonic,
    private val now: () -> Long = { Clock.System.now().toEpochMilliseconds() },
) {
    private var nextUpload: TimeMark? = null

    fun reset() {
        exports.clear()
        nextUpload = null
    }

    suspend fun onSynced(info: BlockchainInfo) {
        exports.capture(info)
        val copy = exports.newestConfirmed(info.validated) ?: return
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

    private companion object {
        const val TAG = "AccumulatorUpload"
        val RETRY_INTERVAL = 1.minutes
    }
}
