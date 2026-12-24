package com.github.jvsena42.mandacaru.domain.pubky

import com.github.jvsena42.mandacaru.data.PreferenceKeys
import com.github.jvsena42.mandacaru.data.PreferencesDataSource
import com.github.jvsena42.mandacaru.data.pubky.PubkyClient
import com.github.jvsena42.mandacaru.data.pubky.PubkyException
import com.github.jvsena42.mandacaru.data.pubky.PubkyPage
import com.github.jvsena42.mandacaru.data.pubky.PubkySessionStore
import com.github.jvsena42.mandacaru.data.pubky.PubkySignIn
import com.github.jvsena42.mandacaru.data.pubky.PubkySignInStatus
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.IOException

class InMemoryPreferences : PreferencesDataSource {
    private val values = mutableMapOf<PreferenceKeys, String>()
    override suspend fun setString(key: PreferenceKeys, value: String) { values[key] = value }
    override suspend fun getString(key: PreferenceKeys, defaultValue: String) = values[key] ?: defaultValue
    override suspend fun setBoolean(key: PreferenceKeys, value: Boolean) { values[key] = value.toString() }
    override suspend fun getBoolean(key: PreferenceKeys, defaultValue: Boolean) =
        values[key]?.toBoolean() ?: defaultValue
}

class FakePubkySessionStore(initial: PubkySession? = null) : PubkySessionStore {
    var isBroken = false
    override val session = MutableStateFlow(initial)
    override suspend fun current() = session.value
    override suspend fun save(session: PubkySession): Result<Unit> {
        if (isBroken) return Result.failure(IOException())
        this.session.value = session
        return Result.success(Unit)
    }
    override suspend fun clear() { session.value = null }
}

class FakePubkyClient : PubkyClient {
    val statuses = ArrayDeque<Result<PubkySignInStatus>>()
    var awaiting: CompletableDeferred<Result<PubkySignInStatus>>? = null
    var startGate: CompletableDeferred<Unit>? = null
    var startFailure: PubkyException? = null
    var revokeResult = Result.success(Unit)
    val revoked = mutableListOf<PubkySession>()
    val cancelled = mutableListOf<String>()

    /** Own files by path, and other accounts' as `pubky` + path. */
    val files = mutableMapOf<String, ByteArray>()
    private var signIns = 0
    var reads = 0
        private set
    var writes = 0
        private set
    var readFailure: PubkyException? = null
    var writeFailure: PubkyException? = null
    var writeGate: CompletableDeferred<Unit>? = null
    var deleteFailure: PubkyException? = null

    /** The paths [deleteFailure] is for, by how they start. */
    var deleteFailurePath = "/"
    var revokeGate: CompletableDeferred<Unit>? = null
    var readGate: CompletableDeferred<Unit>? = null
    var onRevoke: () -> Unit = {}
    var onRead: () -> Unit = {}

    override suspend fun startSignIn(capabilities: String): Result<PubkySignIn> {
        signIns++
        val link = "pubkyauth://$signIns"
        startGate?.await()
        startFailure?.let { return Result.failure(it) }
        return Result.success(PubkySignIn(link.substringAfterLast("/"), link))
    }
    override suspend fun awaitSignIn(id: String) = awaiting?.await() ?: statuses.removeFirst()
    override suspend fun cancelSignIn(id: String) { cancelled += id }
    override suspend fun revokeSession(session: PubkySession): Result<Unit> {
        onRevoke()
        revokeGate?.await()
        revoked += session
        return revokeResult
    }
    override suspend fun readOwn(path: String, session: PubkySession) = read(path)
    override suspend fun writeOwn(path: String, content: ByteArray, session: PubkySession): Result<Unit> {
        writes++
        writeFailure?.let { return Result.failure(it) }
        writeGate?.await()
        files[path] = content
        return Result.success(Unit)
    }
    override suspend fun deleteOwn(path: String, session: PubkySession): Result<Unit> =
        deleteFailure?.takeIf { path.startsWith(deleteFailurePath) }?.let { Result.failure(it) } ?: if (files.remove(path) != null) Result.success(Unit) else Result.failure(PubkyException.NotFound())
    override suspend fun readPublic(pubky: String, path: String) = read(pubky + path)
    override suspend fun listPublic(pubky: String, path: String, cursor: String?): Result<PubkyPage> {
        val prefix = pubky + path
        return Result.success(PubkyPage(files.keys.filter { it.startsWith(prefix) }.map { "pubky://$it" }, null))
    }
    private suspend fun read(key: String): Result<ByteArray> {
        reads++
        readGate?.await()
        onRead()
        readFailure?.let { return Result.failure(it) }
        return files[key]?.let { Result.success(it) } ?: Result.failure(PubkyException.NotFound())
    }
}
