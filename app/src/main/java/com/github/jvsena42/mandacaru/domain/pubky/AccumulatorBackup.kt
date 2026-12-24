package com.github.jvsena42.mandacaru.domain.pubky

import android.util.Log
import com.github.jvsena42.mandacaru.data.PreferenceKeys
import com.github.jvsena42.mandacaru.data.PreferencesDataSource
import com.github.jvsena42.mandacaru.data.pubky.PubkyClient
import com.github.jvsena42.mandacaru.data.pubky.PubkyException
import com.github.jvsena42.mandacaru.data.pubky.PubkySessionStore
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** The user's private copy of the accumulator on their homeserver. */
class AccumulatorBackup(
    private val client: PubkyClient,
    private val sessionStore: PubkySessionStore,
    private val preferences: PreferencesDataSource,
) {
    // Keeps an upload from bringing back a copy the user just deleted.
    private val mutex = Mutex()

    /** The stored copy, or null when there is none or nobody is signed in. */
    suspend fun read(): Result<AccumulatorCopy?> {
        val session = sessionStore.current() ?: return Result.success(null)
        if (isDistrusted(session)) {
            return Result.success(null)
        }
        return client.readOwn(PATH, session).fold(
            onSuccess = { Result.success(AccumulatorCopy.parse(it.decodeToString())) },
            onFailure = { error ->
                if (error is PubkyException.NotFound) return Result.success(null)
                onFailure(error, session)
                Result.failure(error)
            },
        )
    }

    suspend fun write(copy: AccumulatorCopy): Result<Unit> = mutex.withLock {
        val session = sessionStore.current()
            ?: return@withLock Result.failure(PubkyException.SessionRejected())
        client.writeOwn(PATH, copy.text.encodeToByteArray(), session)
            .onSuccess { trustAgain(session) }
            .onFailure { onFailure(it, session) }
    }

    /** Deletes [session]'s stored copy and, once it is gone, has [signOut] end the uploads. */
    suspend fun deleteAnd(
        session: PubkySession,
        signOut: suspend () -> Boolean,
    ): Result<Boolean> = mutex.withLock {
        // It may have ended while waiting for an upload. The copy is still there then.
        if (sessionStore.current() != session) {
            return@withLock Result.failure(PubkyException.SessionRejected())
        }
        val failure = client.deleteOwn(PATH, session).exceptionOrNull()
        if (failure != null && failure !is PubkyException.NotFound) return@withLock Result.failure(failure)
        trustAgain(session)
        Result.success(signOut())
    }

    /** Keeps a copy on the device, so that the restart that applies it needs no network. */
    suspend fun applyAtNextStart(copy: SourcedCopy) {
        preferences.setString(PreferenceKeys.PUBKY_COPY_TO_APPLY, "")
        preferences.setString(PreferenceKeys.PUBKY_COPY_TO_APPLY_FROM, copy.friend.orEmpty())
        preferences.setString(PreferenceKeys.PUBKY_COPY_TO_APPLY, copy.copy.text)
    }

    /** The copy kept by [applyAtNextStart]. */
    suspend fun toApplyAtStart(): SourcedCopy? {
        val copy = AccumulatorCopy.parse(preferences.getString(PreferenceKeys.PUBKY_COPY_TO_APPLY, ""))
        val friend = preferences.getString(PreferenceKeys.PUBKY_COPY_TO_APPLY_FROM, "")
        return copy?.let { SourcedCopy(it, friend.ifEmpty { null }) }
    }

    /** Stops using the stored copy, which turned out wrong, until it is replaced or deleted. */
    suspend fun distrust() {
        val session = sessionStore.current()
        // Signed out, there is no telling whose it was.
        preferences.setString(PreferenceKeys.PUBKY_DISTRUSTED_COPY, session?.pubky ?: ANY)
        if (session == null) return
        // The user's other devices don't know about it.
        val failure = client.deleteOwn(PATH, session).exceptionOrNull()
        if (failure == null || failure is PubkyException.NotFound) trustAgain(session)
    }

    private suspend fun trustAgain(session: PubkySession) {
        if (isDistrusted(session)) preferences.setString(PreferenceKeys.PUBKY_DISTRUSTED_COPY, "")
    }

    private suspend fun isDistrusted(session: PubkySession): Boolean =
        preferences.getString(PreferenceKeys.PUBKY_DISTRUSTED_COPY, "") in setOf(session.pubky, ANY)

    /** Drops the copy kept by [applyAtNextStart] once the node is past it. */
    suspend fun onValidated(height: Int) {
        val text = preferences.getString(PreferenceKeys.PUBKY_COPY_TO_APPLY, "")
        if (text.isEmpty()) return
        val copy = AccumulatorCopy.parse(text)
        if (copy == null || copy.height <= height) {
            preferences.setString(PreferenceKeys.PUBKY_COPY_TO_APPLY, "")
        }
    }

    /** Signs out locally if [error] says that the homeserver no longer accepts [session]. */
    suspend fun onFailure(error: Throwable, session: PubkySession) {
        Log.w(TAG, "The homeserver refused or did not answer: ${error.javaClass.simpleName}")
        if (error !is PubkyException.SessionRejected || sessionStore.current() != session) return
        // First, because the settings screen reads it as soon as the session is gone.
        preferences.setBoolean(PreferenceKeys.PUBKY_ACCESS_LOST, true)
        sessionStore.clear()
    }

    private companion object {
        const val TAG = "AccumulatorBackup"
        const val ANY = "*"
        const val PATH = "${PubkyPaths.PRIVATE_FOLDER}mainnet-accumulator"
    }
}
