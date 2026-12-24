package com.github.jvsena42.mandacaru.data.pubky

import android.util.Log
import com.github.jvsena42.mandacaru.common.CoroutineDispatchers
import com.github.jvsena42.mandacaru.common.runSuspendCatching
import com.github.jvsena42.mandacaru.domain.pubky.PubkySession
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException

interface PubkySessionStore {
    /** The signed-in account, or null when signed out. Emits the current one first. */
    val session: Flow<PubkySession?>

    suspend fun current(): PubkySession?
    suspend fun save(session: PubkySession): Result<Unit>
    suspend fun clear()
}

/** Keeps the session in [file], encrypted with [cipher]. */
class EncryptedPubkySessionStore(
    private val file: File,
    private val cipher: SessionCipher,
    private val dispatchers: CoroutineDispatchers = CoroutineDispatchers(),
) : PubkySessionStore {
    private val mutex = Mutex()
    private var isLoaded = false
    private val state = MutableStateFlow<PubkySession?>(null)

    override val session: Flow<PubkySession?> = flow {
        current()
        emitAll(state)
    }

    private val temporary = File(file.path + ".tmp")

    override suspend fun current(): PubkySession? = mutex.withLock {
        if (!isLoaded) {
            state.value = load()
            isLoaded = true
        }
        state.value
    }

    override suspend fun save(session: PubkySession): Result<Unit> = mutex.withLock {
        withContext(dispatchers.io) {
            runSuspendCatching {
                temporary.writeBytes(cipher.encrypt(session.toJson().encodeToByteArray()))
                if (!temporary.renameTo(file)) throw IOException("Could not replace the session file")
            }
        }.onSuccess {
            state.value = session
            isLoaded = true
        }
    }

    override suspend fun clear() = mutex.withLock {
        withContext(dispatchers.io) {
            temporary.delete()
            if (!file.delete() && file.exists()) Log.e(TAG, "Could not delete the session file")
        }
        state.value = null
        isLoaded = true
    }

    /**
     * An unreadable file counts as signed out but is left in place: the Keystore can fail for a
     * moment, and the next launch may read it.
     */
    private suspend fun load(): PubkySession? = withContext(dispatchers.io) {
        if (!file.exists()) return@withContext null
        runSuspendCatching { sessionFromJson(cipher.decrypt(file.readBytes()).decodeToString()) }
            .onFailure { Log.e(TAG, "Could not read the session: ${it.javaClass.simpleName}") }
            .getOrNull()
    }

    private fun PubkySession.toJson(): String = JSONObject()
        .put(KEY_PUBKY, pubky)
        .put(KEY_SECRET, secret)
        .put(KEY_CAPABILITIES, JSONArray(capabilities))
        .toString()

    private fun sessionFromJson(json: String): PubkySession {
        val fields = JSONObject(json)
        val capabilities = fields.getJSONArray(KEY_CAPABILITIES)
        return PubkySession(
            pubky = fields.getString(KEY_PUBKY),
            secret = fields.getString(KEY_SECRET),
            capabilities = List(capabilities.length()) { capabilities.getString(it) },
        )
    }

    private companion object {
        const val TAG = "PubkySessionStore"
        const val KEY_PUBKY = "pubky"
        const val KEY_SECRET = "secret"
        const val KEY_CAPABILITIES = "capabilities"
    }
}
