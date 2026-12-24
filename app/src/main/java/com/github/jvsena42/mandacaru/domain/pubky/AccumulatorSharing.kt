package com.github.jvsena42.mandacaru.domain.pubky

import com.github.jvsena42.mandacaru.data.PreferenceKeys
import com.github.jvsena42.mandacaru.data.PreferencesDataSource
import com.github.jvsena42.mandacaru.data.pubky.PubkyClient
import com.github.jvsena42.mandacaru.data.pubky.PubkyException
import com.github.jvsena42.mandacaru.data.pubky.PubkySessionStore
import com.github.jvsena42.mandacaru.domain.floresta.getInt
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * The public copy of the accumulator, which exists only while the user shares it.
 *
 * [PreferenceKeys.PUBKY_PUBLIC_COPIES] lists the accounts that may have one. An account is added
 * before its copy is written and removed after it is deleted, so a deletion that fails, is cut
 * short or loses its session stays known.
 */
class AccumulatorSharing(
    private val client: PubkyClient,
    private val sessionStore: PubkySessionStore,
    private val preferences: PreferencesDataSource,
) {
    // Keeps an upload in progress from bringing back a copy the user just turned off.
    private val mutex = Mutex()

    suspend fun isOn(): Boolean = preferences.getBoolean(PreferenceKeys.PUBKY_SHARING, false)

    /** Turning it off has to be followed by [withdrawIfUnwanted]. */
    suspend fun setOn(isOn: Boolean) = preferences.setBoolean(PreferenceKeys.PUBKY_SHARING, isOn)

    /** Whether a public copy may still be up that the user doesn't want, or can't change, any more. */
    suspend fun isWithdrawalPending(): Boolean {
        val session = sessionStore.current() ?: return accounts().isNotEmpty()
        return !isOn() && session.pubky in accounts()
    }

    /** Does nothing while sharing is off or when [copy] is the public one already. */
    suspend fun publish(copy: AccumulatorCopy): Result<Unit> = mutex.withLock {
        val session = sessionStore.current()
        val isPublic = preferences.getInt(PreferenceKeys.PUBKY_SHARED_HEIGHT) == copy.height
        if (session == null || !isOn() || isPublic) return@withLock Result.success(Unit)
        setAccounts(accounts() + session.pubky)
        client.writeOwn(PUBLIC_ACCUMULATOR_PATH, copy.text.encodeToByteArray(), session)
            .onSuccess {
                preferences.setString(PreferenceKeys.PUBKY_SHARED_HEIGHT, copy.height.toString())
            }
    }

    /** Deletes the public copy if there may be one although sharing is off, or if it is wrong. */
    suspend fun withdrawIfUnwanted() {
        val session = sessionStore.current() ?: return
        mutex.withLock { if (!isOn() || isWrong()) withdraw(session) }
    }

    /**
     * Turns sharing off and deletes the public copy, whichever device shared it. Fails if it may
     * still be up.
     */
    suspend fun delete(session: PubkySession): Result<Unit> {
        setOn(false)
        expectLeftovers(session)
        return mutex.withLock {
            // Known from now on, even if the user signs out before it works.
            withdraw(session).onFailure { setAccounts(accounts() + session.pubky) }
        }
    }

    /** Has a public copy that turned out wrong deleted. Sharing stays on for the next one. */
    suspend fun retract() {
        preferences.setBoolean(PreferenceKeys.PUBKY_RETRACT, true)
        withdrawIfUnwanted()
    }

    /** Has the next [withdrawIfUnwanted] delete what an earlier installation may have left. */
    suspend fun expectLeftovers(session: PubkySession) =
        preferences.setString(PreferenceKeys.PUBKY_LEFTOVERS_OF, session.pubky)

    private suspend fun withdraw(session: PubkySession): Result<Unit> {
        val leftoversOf = preferences.getString(PreferenceKeys.PUBKY_LEFTOVERS_OF, "")
        if (session.pubky !in accounts() && session.pubky != leftoversOf) {
            onGone()
            return Result.success(Unit)
        }
        // First, as a deletion that seems to fail may still have worked.
        preferences.setString(PreferenceKeys.PUBKY_SHARED_HEIGHT, "")
        val failure = client.deleteOwn(PUBLIC_ACCUMULATOR_PATH, session).exceptionOrNull()
        if (failure != null && failure !is PubkyException.NotFound) return Result.failure(failure)
        onGone()
        setAccounts(accounts() - session.pubky)
        if (leftoversOf == session.pubky) preferences.setString(PreferenceKeys.PUBKY_LEFTOVERS_OF, "")
        return Result.success(Unit)
    }

    private suspend fun onGone() = preferences.setBoolean(PreferenceKeys.PUBKY_RETRACT, false)

    private suspend fun isWrong() = preferences.getBoolean(PreferenceKeys.PUBKY_RETRACT, false)

    private suspend fun accounts(): Set<String> = preferences
        .getString(PreferenceKeys.PUBKY_PUBLIC_COPIES, "")
        .split(SEPARATOR)
        .filterTo(mutableSetOf()) { it.isNotEmpty() }

    private suspend fun setAccounts(accounts: Set<String>) =
        preferences.setString(PreferenceKeys.PUBKY_PUBLIC_COPIES, accounts.joinToString(SEPARATOR))

    companion object {
        const val PUBLIC_ACCUMULATOR_PATH = "${PubkyPaths.PUBLIC_FOLDER}mainnet-accumulator"
        private const val SEPARATOR = ","
    }
}
