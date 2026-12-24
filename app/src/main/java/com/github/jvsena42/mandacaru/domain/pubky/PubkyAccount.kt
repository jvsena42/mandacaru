package com.github.jvsena42.mandacaru.domain.pubky

import android.util.Log
import com.github.jvsena42.mandacaru.data.PreferenceKeys
import com.github.jvsena42.mandacaru.data.PreferencesDataSource
import com.github.jvsena42.mandacaru.data.pubky.PubkyClient
import com.github.jvsena42.mandacaru.data.pubky.PubkyException
import com.github.jvsena42.mandacaru.data.pubky.PubkySignIn
import com.github.jvsena42.mandacaru.data.pubky.PubkySignInStatus
import com.github.jvsena42.mandacaru.data.pubky.PubkySessionStore
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

/** The folders the app keeps its files in, on the user's homeserver. */
object PubkyPaths {
    const val PRIVATE_FOLDER = "/priv/mandacaru/"
    const val PUBLIC_FOLDER = "/pub/mandacaru/"

    /** Asked for once at sign-in, so turning sharing on later needs no new approval. */
    const val CAPABILITIES = "$PRIVATE_FOLDER:rw,$PUBLIC_FOLDER:rw"
}

/** Signs the user in and out of Pubky. */
class PubkyAccount(
    private val client: PubkyClient,
    private val sessionStore: PubkySessionStore,
    private val preferences: PreferencesDataSource,
    private val sharing: AccumulatorSharing,
    private val backup: AccumulatorBackup,
) {
    val session: Flow<PubkySession?> = sessionStore.session

    /**
     * Signs in with Pubky Ring and returns once it is approved. [onLink] gets the link for Ring,
     * and gets a new one when the previous expires, a few times. Cancelling withdraws the request.
     */
    suspend fun signIn(onLink: (String) -> Unit): Result<PubkySession> {
        repeat(MAX_LINKS) {
            val started = client.startSignIn(PubkyPaths.CAPABILITIES)
            if (!currentCoroutineContext().isActive) {
                started.onSuccess { withContext(NonCancellable) { client.cancelSignIn(it.id) } }
            }
            currentCoroutineContext().ensureActive()
            val request = started.getOrElse { return Result.failure(it) }
            onLink(request.url)
            val session = awaitApproval(request).getOrElse { return Result.failure(it) } ?: return@repeat
            return withContext(NonCancellable) { keep(session) }
        }
        return Result.failure(SignInExpiredException())
    }

    /** The approved session, or null when the request expired. */
    private suspend fun awaitApproval(request: PubkySignIn): Result<PubkySession?> {
        try {
            while (true) {
                // An approval is handed out only once: cancelling halfway must not lose it, or the
                // access it grants would stay open with nobody able to use or end it.
                val status = withContext(NonCancellable) { client.awaitSignIn(request.id) }
                val approved = (status.getOrNull() as? PubkySignInStatus.Approved)?.session
                if (approved != null && !currentCoroutineContext().isActive) {
                    withContext(NonCancellable) { giveUp(approved) }
                }
                currentCoroutineContext().ensureActive()
                when (val answer = status.getOrElse { return Result.failure(it) }) {
                    is PubkySignInStatus.Approved -> return Result.success(answer.session)
                    PubkySignInStatus.Expired -> return Result.success(null)
                    PubkySignInStatus.Pending -> Unit
                }
            }
        } finally {
            withContext(NonCancellable) { client.cancelSignIn(request.id) }
        }
    }

    private suspend fun keep(session: PubkySession): Result<PubkySession> {
        if (!session.coversAppFolders()) {
            return Result.failure(MissingAccessException(isRevoked = revoke(session)))
        }
        if (store(session).isSuccess) return Result.success(session)
        return Result.failure(NotSavedException(isRevoked = revoke(session)))
    }

    /**
     * Ends a session approved just as the user closed the sign-in. One that can't be ended is kept:
     * the user can still see it and sign out, unlike one that nobody holds.
     */
    private suspend fun giveUp(session: PubkySession) {
        if (!revoke(session) && session.coversAppFolders()) store(session)
    }

    private suspend fun store(session: PubkySession): Result<Unit> {
        forgetSyncState()
        sharing.expectLeftovers(session)
        return sessionStore.save(session)
    }

    private suspend fun revoke(session: PubkySession): Boolean {
        repeat(REVOKE_ATTEMPTS) {
            val failure = client.revokeSession(session).exceptionOrNull()
            if (failure == null || failure is PubkyException.SessionRejected) return true
            Log.w(TAG, "Could not revoke the session: ${failure.javaClass.simpleName}")
        }
        return false
    }

    /**
     * Signs out on this device in every case. Returns false when the homeserver could not be told,
     * so Mandacaru stays listed in Pubky Ring until the user removes it there.
     *
     * The local session goes last: cut short, the user is still signed in and can do it again,
     * rather than left with a public copy or an open session that nobody can end.
     */
    suspend fun signOut(): Boolean = withContext(NonCancellable) {
        val session = sessionStore.current() ?: return@withContext true
        sharing.setOn(false)
        sharing.withdrawIfUnwanted()
        val isRevoked = revoke(session)
        sessionStore.clear()
        forgetSyncState()
        isRevoked
    }

    /**
     * Deletes everything the app saved on the homeserver and signs out, because the next block
     * would save it again. When something could not be deleted it fails, still signed in to retry
     * unless the session was rejected. Otherwise returns what [signOut] does.
     */
    suspend fun deleteData(): Result<Boolean> = withContext(NonCancellable) {
        val session = sessionStore.current()
            ?: return@withContext Result.failure(PubkyException.SessionRejected())
        val result = sharing.delete(session).fold(
            onSuccess = { backup.deleteAnd(session) { signOut() } },
            onFailure = { Result.failure(it) },
        )
        result.onFailure { backup.onFailure(it, session) }
    }

    /** What was synced belongs to the account it was synced with. */
    private suspend fun forgetSyncState() {
        listOf(
            PreferenceKeys.PUBKY_COPY_TO_APPLY,
            PreferenceKeys.PUBKY_RESTARTED_FOR,
            PreferenceKeys.PUBKY_UPLOADED_HEIGHT,
            PreferenceKeys.PUBKY_UPLOADED_AT,
            PreferenceKeys.PUBKY_ACCESS_LOST,
            PreferenceKeys.PUBKY_SHARING,
            PreferenceKeys.PUBKY_SHARED_HEIGHT,
            PreferenceKeys.PUBKY_USE_FRIENDS,
            PreferenceKeys.PUBKY_SHARING_FRIENDS,
            PreferenceKeys.PUBKY_IGNORED_FRIENDS,
        ).forEach { preferences.setString(it, "") }
    }

    /** The user approved the sign-in without the access the app asked for. */
    class MissingAccessException(val isRevoked: Boolean) :
        Exception("The approved session lacks access to the app folders")

    class NotSavedException(val isRevoked: Boolean) : Exception("Could not store the session")

    class SignInExpiredException : Exception("Nobody approved the sign-in")

    private companion object {
        const val TAG = "PubkyAccount"

        /** Each lasts about 5 minutes. A forgotten sheet must not ask for new ones forever. */
        const val MAX_LINKS = 3
        const val REVOKE_ATTEMPTS = 2
    }
}

private fun PubkySession.coversAppFolders(): Boolean =
    listOf(PubkyPaths.PRIVATE_FOLDER, PubkyPaths.PUBLIC_FOLDER).all { folder ->
        // Reading and writing may be granted separately.
        val access = capabilities
            .filter { it.substringBeforeLast(':').let { path -> path.endsWith('/') && folder.startsWith(path) } }
            .joinToString("") { it.substringAfterLast(':') }
        'r' in access && 'w' in access
    }
