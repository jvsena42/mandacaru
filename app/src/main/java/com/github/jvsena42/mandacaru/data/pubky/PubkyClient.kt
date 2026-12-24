package com.github.jvsena42.mandacaru.data.pubky

import com.github.jvsena42.mandacaru.domain.pubky.PubkyAccess
import com.github.jvsena42.mandacaru.domain.pubky.PubkySession

/**
 * The Pubky operations the app needs. Every failure is a [PubkyException].
 *
 * Calls block a native thread until they finish or time out: cancelling the coroutine stops the
 * caller from waiting only once the native call returns.
 */
interface PubkyClient {
    /** Starts a sign-in for Pubky Ring to approve. */
    suspend fun startSignIn(capabilities: String): Result<PubkySignIn>

    /**
     * Waits a few seconds for the approval. An approval is handed out once, so a cancelled
     * caller loses it: wait in `NonCancellable`. A failure ends the sign-in, don't wait again.
     */
    suspend fun awaitSignIn(id: String): Result<PubkySignInStatus>

    /** Stops waiting. Works with Tor on too, because it only ends local work. */
    suspend fun cancelSignIn(id: String)

    /** Ends the session on the homeserver, so its secret stops working. */
    suspend fun revokeSession(session: PubkySession): Result<Unit>

    /** Reads one of the account's own files, private ones included. [path] starts with `/`. */
    suspend fun readOwn(path: String, session: PubkySession): Result<ByteArray>
    suspend fun writeOwn(path: String, content: ByteArray, session: PubkySession): Result<Unit>
    suspend fun deleteOwn(path: String, session: PubkySession): Result<Unit>

    /** Reads a file under `/pub/` of any account. */
    suspend fun readPublic(pubky: String, path: String): Result<ByteArray>

    /** Lists the addresses under a public folder, from [cursor] on. */
    suspend fun listPublic(pubky: String, path: String, cursor: String? = null): Result<PubkyPage>
}

/** @property url the `pubkyauth://` link for Pubky Ring. It holds a secret: never log it. */
class PubkySignIn(val id: String, val url: String)

sealed interface PubkySignInStatus {
    data object Pending : PubkySignInStatus
    data object Expired : PubkySignInStatus
    data class Approved(val session: PubkySession) : PubkySignInStatus
}

/** @property nextCursor null on the last page. */
data class PubkyPage(val entries: List<String>, val nextCursor: String?)

sealed class PubkyException(message: String) : Exception(message) {
    class NotFound : PubkyException("Not found")

    /** The homeserver refused the session, so only a new sign-in helps. */
    class SessionRejected : PubkyException("Session rejected")

    /** Nothing was sent. */
    class NotAllowed(val access: PubkyAccess) : PubkyException("Pubky is off: $access")

    /** Anything else, mostly the network. Worth trying again later. */
    class Failed(message: String) : PubkyException(message)
}
