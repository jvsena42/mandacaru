package com.github.jvsena42.mandacaru.domain.pubky

import android.util.Log
import com.github.jvsena42.mandacaru.data.PreferenceKeys
import com.github.jvsena42.mandacaru.data.PreferencesDataSource
import com.github.jvsena42.mandacaru.data.pubky.PubkyClient
import com.github.jvsena42.mandacaru.data.pubky.PubkyException
import com.github.jvsena42.mandacaru.data.pubky.PubkySessionStore
import com.github.jvsena42.mandacaru.domain.floresta.getInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Clock
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/** An accumulator to start the node from, newer than the one built into the app. */
fun interface StartingAccumulator {
    suspend fun find(): AccumulatorCopy?
}

/** The user's private copy of the accumulator on their homeserver. */
class AccumulatorBackup(
    private val client: PubkyClient,
    private val sessionStore: PubkySessionStore,
    private val preferences: PreferencesDataSource,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    private val now: () -> Long = { Clock.System.now().toEpochMilliseconds() },
) : StartingAccumulator {

    /** The stored copy, or null when there is none or nobody is signed in. */
    suspend fun read(): Result<AccumulatorCopy?> {
        val session = sessionStore.current() ?: return Result.success(null)
        return client.readOwn(PATH, session).fold(
            onSuccess = { Result.success(AccumulatorCopy.parse(it.decodeToString())) },
            onFailure = { error ->
                if (error is PubkyException.NotFound) return Result.success(null)
                onFailure(error, session)
                Result.failure(error)
            },
        )
    }

    suspend fun write(copy: AccumulatorCopy): Result<Unit> {
        val session = sessionStore.current() ?: return Result.failure(PubkyException.SessionRejected())
        return client.writeOwn(PATH, copy.text.encodeToByteArray(), session)
            .onFailure { onFailure(it, session) }
    }

    /**
     * The newest copy known when the node starts. The wait is short, because the node can't start
     * meanwhile: a homeserver that is slow to answer is tried again while the node runs.
     */
    override suspend fun find(): AccumulatorCopy? {
        if (preferences.pubkyAccess() != PubkyAccess.ALLOWED || sessionStore.current() == null) return null
        // In its own scope: the library blocks its thread, which a timeout can't interrupt.
        val request = scope.async { read().getOrNull() }
        val remote = withTimeoutOrNull(START_WAIT) { request.await() }
        val saved = AccumulatorCopy.parse(preferences.getString(PreferenceKeys.PUBKY_COPY_TO_APPLY, ""))
        return listOfNotNull(remote?.takeIf { isPlausible(it) }, saved).maxByOrNull { it.height }
    }

    /**
     * The node isn't running yet to tell whether the block exists, and one that doesn't would hold
     * up its start. A new node has nothing to fall back on, so it only takes a copy checked before.
     */
    private suspend fun isPlausible(copy: AccumulatorCopy): Boolean {
        val validated = preferences.getInt(PreferenceKeys.NODE_VALIDATED_HEIGHT)
        val at = preferences.getString(PreferenceKeys.NODE_VALIDATED_AT, "").toLongOrNull() ?: return false
        if (validated <= 0) return false
        val elapsed = (now() - at).coerceAtLeast(0).milliseconds
        return copy.height <= validated + (elapsed / FASTEST_BLOCK).toLong() + SPARE_BLOCKS
    }

    /** Keeps a copy on the device, so that the restart that applies it needs no network. */
    suspend fun applyAtNextStart(copy: AccumulatorCopy) {
        preferences.setString(PreferenceKeys.PUBKY_COPY_TO_APPLY, copy.text)
    }

    /** Drops the copy kept by [applyAtNextStart] once the node is past it. */
    suspend fun onValidated(height: Int) {
        val text = preferences.getString(PreferenceKeys.PUBKY_COPY_TO_APPLY, "")
        if (text.isEmpty()) return
        val copy = AccumulatorCopy.parse(text)
        if (copy == null || copy.height <= height) {
            preferences.setString(PreferenceKeys.PUBKY_COPY_TO_APPLY, "")
        }
    }

    private suspend fun onFailure(error: Throwable, session: PubkySession) {
        Log.w(TAG, "The homeserver refused or did not answer: ${error.javaClass.simpleName}")
        if (error !is PubkyException.SessionRejected || sessionStore.current() != session) return
        // First, because the settings screen reads it as soon as the session is gone.
        preferences.setBoolean(PreferenceKeys.PUBKY_ACCESS_LOST, true)
        sessionStore.clear()
    }

    private companion object {
        const val TAG = "AccumulatorBackup"
        const val PATH = "${PubkyPaths.PRIVATE_FOLDER}mainnet-accumulator"
        val START_WAIT = 5.seconds

        /** Half the average, so a lucky streak of blocks still fits. */
        val FASTEST_BLOCK = 5.minutes

        /** The node may have been behind already when it stopped: about two weeks of blocks. */
        const val SPARE_BLOCKS = 2_016
    }
}
