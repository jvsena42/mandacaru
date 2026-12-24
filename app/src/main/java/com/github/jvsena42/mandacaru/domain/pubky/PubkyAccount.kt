package com.github.jvsena42.mandacaru.domain.pubky

import android.util.Log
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
) {
    val session: Flow<PubkySession?> = sessionStore.session

    /**
     * Signs in with Pubky Ring and returns once it is approved. [onLink] gets the link for Ring,
     * and gets a new one whenever the previous expires. Cancelling withdraws the request.
     */
    suspend fun signIn(onLink: (String) -> Unit): Result<PubkySession> {
        while (true) {
            val request = client.startSignIn(PubkyPaths.CAPABILITIES)
                .getOrElse { return Result.failure(it) }
            onLink(request.url)
            val session = awaitApproval(request).getOrElse { return Result.failure(it) } ?: continue
            return withContext(NonCancellable) { keep(session) }
        }
    }

    /** The approved session, or null when the request expired. */
    private suspend fun awaitApproval(request: PubkySignIn): Result<PubkySession?> {
        try {
            while (true) {
                // An approval is handed out only once: cancelling halfway must not lose it, or the
                // access it grants would stay open with nobody able to use or end it.
                val status = withContext(NonCancellable) { client.awaitSignIn(request.id) }
                    .getOrElse { return Result.failure(it) }
                if (status is PubkySignInStatus.Approved && !currentCoroutineContext().isActive) {
                    withContext(NonCancellable) { client.revokeSession(status.session) }
                }
                currentCoroutineContext().ensureActive()
                when (status) {
                    is PubkySignInStatus.Approved -> return Result.success(status.session)
                    PubkySignInStatus.Expired -> return Result.success(null)
                    PubkySignInStatus.Pending -> Unit
                }
            }
        } finally {
            withContext(NonCancellable) { client.cancelSignIn(request.id) }
        }
    }

    private suspend fun keep(session: PubkySession): Result<PubkySession> {
        val failure = if (session.coversAppFolders()) {
            sessionStore.save(session).exceptionOrNull() ?: return Result.success(session)
        } else {
            MissingAccessException()
        }
        client.revokeSession(session)
        return Result.failure(failure)
    }

    /**
     * Signs out on this device in every case. Returns false when the homeserver could not be told,
     * so Mandacaru stays listed in Pubky Ring until the user removes it there.
     */
    suspend fun signOut(): Boolean = withContext(NonCancellable) {
        val session = sessionStore.current() ?: return@withContext true
        sessionStore.clear()
        val failure = client.revokeSession(session).exceptionOrNull()
        failure?.let { Log.w(TAG, "signOut: could not revoke the session: ${it.javaClass.simpleName}") }
        failure == null || failure is PubkyException.SessionRejected
    }

    /** The user approved the sign-in without the access the app asked for. */
    class MissingAccessException : Exception("The approved session lacks access to the app folders")

    private companion object {
        const val TAG = "PubkyAccount"
    }
}

private fun PubkySession.coversAppFolders(): Boolean =
    listOf(PubkyPaths.PRIVATE_FOLDER, PubkyPaths.PUBLIC_FOLDER).all { folder ->
        capabilities.any { capability ->
            val path = capability.substringBeforeLast(':')
            val access = capability.substringAfterLast(':', missingDelimiterValue = "")
            path.endsWith('/') && folder.startsWith(path) && 'r' in access && 'w' in access
        }
    }
