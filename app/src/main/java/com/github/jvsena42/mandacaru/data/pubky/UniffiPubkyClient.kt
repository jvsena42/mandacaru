package com.github.jvsena42.mandacaru.data.pubky

import android.content.Context
import com.github.jvsena42.mandacaru.common.CoroutineDispatchers
import com.github.jvsena42.mandacaru.common.runSuspendCatching
import com.github.jvsena42.mandacaru.data.PreferencesDataSource
import com.github.jvsena42.mandacaru.domain.pubky.PubkyAccess
import com.github.jvsena42.mandacaru.domain.pubky.PubkySession
import com.github.jvsena42.mandacaru.domain.pubky.pubkyAccess
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import org.json.JSONObject
import uniffi.pubkycore.PubkyClientConfig
import uniffi.pubkycore.PubkyCoreException
import uniffi.pubkycore.RustlsInit
import uniffi.pubkycore.StorageListOptions
import uniffi.pubkycore.awaitGrantAuthFlowHandle
import uniffi.pubkycore.cancelGrantAuthFlowHandle
import uniffi.pubkycore.configureClient
import uniffi.pubkycore.configureMaxBodyBytes
import uniffi.pubkycore.publicGetBytes
import uniffi.pubkycore.publicList
import uniffi.pubkycore.revokeOwnGrant
import uniffi.pubkycore.sessionDelete
import uniffi.pubkycore.sessionGetBytes
import uniffi.pubkycore.sessionPutBytes
import uniffi.pubkycore.startGrantAuthFlowHandle

/**
 * [PubkyClient] over `libpubkycore.so`.
 *
 * Every call checks [pubkyAccess] first, so no caller can send Pubky traffic while Tor is on. The
 * library is loaded on the first allowed call: users who never sign in don't pay for it, and
 * loading it is what starts its background lookups.
 */
class UniffiPubkyClient(
    private val context: Context,
    private val preferencesDataSource: PreferencesDataSource,
    private val dispatchers: CoroutineDispatchers = CoroutineDispatchers(),
) : PubkyClient {

    private var isLoaded = false

    @Synchronized
    private fun isLibraryLoaded() = isLoaded

    @Synchronized
    private fun loadLibrary() {
        if (isLoaded) return
        RustlsInit.init(context)
        configureClient(
            PubkyClientConfig(
                useTestnet = false,
                testnetHost = null,
                requestTimeoutMs = REQUEST_TIMEOUT_MS,
                readTimeoutMs = READ_TIMEOUT_MS,
                poolMaxIdlePerHost = null,
                maxErrorBodyBytes = null,
                userAgentExtra = null,
            ),
        )
        configureMaxBodyBytes(MAX_BODY_BYTES)
        isLoaded = true
    }

    override suspend fun startSignIn(capabilities: String): Result<PubkySignIn> = call {
        val flow = JSONObject(startGrantAuthFlowHandle(capabilities, CLIENT_ID, null).payload())
        PubkySignIn(id = flow.getString("flow_id"), url = flow.getString("authorization_url"))
    }

    override suspend fun awaitSignIn(id: String): Result<PubkySignInStatus> = call {
        parseSignInStatus(awaitGrantAuthFlowHandle(id, SIGN_IN_WAIT_SECONDS).payload())
    }

    override suspend fun cancelSignIn(id: String) {
        // Only stops the local listener, so it must work with Tor on and from a cancelled caller.
        withContext(NonCancellable + dispatchers.io) {
            if (isLibraryLoaded()) runSuspendCatching { cancelGrantAuthFlowHandle(id) }
        }
    }

    override suspend fun revokeSession(session: PubkySession): Result<Unit> = call {
        revokeOwnGrant(session.secret).payload()
        Unit
    }

    override suspend fun readOwn(path: String, session: PubkySession): Result<ByteArray> =
        call { sessionGetBytes(path, session.secret) }

    override suspend fun writeOwn(
        path: String,
        content: ByteArray,
        session: PubkySession,
    ): Result<Unit> = call { sessionPutBytes(path, content, session.secret) }

    override suspend fun deleteOwn(path: String, session: PubkySession): Result<Unit> =
        call { sessionDelete(path, session.secret) }

    override suspend fun readPublic(pubky: String, path: String): Result<ByteArray> =
        publicCall { publicGetBytes("pubky://$pubky$path") }

    override suspend fun listPublic(
        pubky: String,
        path: String,
        cursor: String?,
    ): Result<PubkyPage> = publicCall {
        val page = publicList(
            "pubky://$pubky$path",
            StorageListOptions(reverse = false, shallow = false, limit = PAGE_SIZE, cursor = cursor),
        )
        PubkyPage(
            entries = page.entries,
            // A homeserver may cap pages below what was asked, so only an empty one is the last.
            nextCursor = page.nextCursor.takeIf { page.entries.isNotEmpty() },
        )
    }

    private suspend fun <T> publicCall(block: () -> T): Result<T> =
        call(block).recoverCatching { throw it.withoutSession() }

    private suspend fun <T> call(block: () -> T): Result<T> = withContext(dispatchers.io) {
        runSuspendCatching {
            val access = preferencesDataSource.pubkyAccess()
            if (access != PubkyAccess.ALLOWED) throw PubkyException.NotAllowed(access)
            loadLibrary()
            block()
        }.recoverCatching { throw it.toPubkyException() }
    }

    private companion object {
        /** Shown by Pubky Ring as the app asking for access, and used to list and revoke it. */
        const val CLIENT_ID = "mandacaru.app"
        const val SIGN_IN_WAIT_SECONDS = 5u
        const val REQUEST_TIMEOUT_MS = 30_000uL
        const val READ_TIMEOUT_MS = 15_000uL
        const val PAGE_SIZE: UShort = 100u

        /** An accumulator is about 3 KB at most; the rest is room for a profile. */
        const val MAX_BODY_BYTES = 65_536uL
    }
}

/** The `[isError, payload]` pair the library's untyped functions return. */
internal fun List<String>.payload(): String {
    if (size == 2 && first() == "false") return last()
    val message = getOrNull(1).orEmpty()
    throw if (message.startsWith(SESSION_REJECTED)) {
        PubkyException.SessionRejected()
    } else {
        PubkyException.Failed(message)
    }
}

internal fun parseSignInStatus(json: String): PubkySignInStatus {
    val status = JSONObject(json)
    return when (val name = status.getString("status")) {
        "pending" -> PubkySignInStatus.Pending
        "expired" -> PubkySignInStatus.Expired
        "approved" -> {
            val session = status.getJSONObject("session")
            val capabilities = session.getJSONArray("capabilities")
            PubkySignInStatus.Approved(
                PubkySession(
                    pubky = session.getString("pubky"),
                    secret = session.getString("grant_secret"),
                    capabilities = List(capabilities.length()) { capabilities.getString(it) },
                ),
            )
        }
        else -> throw PubkyException.Failed("Unknown sign-in status: $name")
    }
}

internal fun Throwable.toPubkyException(): PubkyException = when (this) {
    is PubkyException -> this
    is PubkyCoreException.Server -> when (status.toInt()) {
        HTTP_NOT_FOUND -> PubkyException.NotFound()
        HTTP_UNAUTHORIZED, HTTP_FORBIDDEN -> PubkyException.SessionRejected()
        else -> PubkyException.Failed("Homeserver answered $status")
    }
    is PubkyCoreException.CredentialRefresh -> when (status?.toInt()) {
        // Here 404 is a missing account or grant, not a missing file.
        HTTP_UNAUTHORIZED, HTTP_FORBIDDEN, HTTP_NOT_FOUND -> PubkyException.SessionRejected()
        else -> PubkyException.Failed("The session could not be refreshed ($status)")
    }
    is PubkyCoreException.Authentication -> PubkyException.SessionRejected()
    else -> PubkyException.Failed(message ?: javaClass.simpleName)
}

/** Someone else's homeserver refusing a public read says nothing about the user's own session. */
internal fun Throwable.withoutSession(): Throwable =
    if (this is PubkyException.SessionRejected) PubkyException.Failed("Refused") else this

private const val SESSION_REJECTED = "Session rejected"
private const val HTTP_UNAUTHORIZED = 401
private const val HTTP_FORBIDDEN = 403
private const val HTTP_NOT_FOUND = 404
