package com.github.jvsena42.mandacaru.domain.pubky

import com.github.jvsena42.mandacaru.data.PreferenceKeys
import com.github.jvsena42.mandacaru.data.PreferencesDataSource
import com.github.jvsena42.mandacaru.data.pubky.PubkyClient
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlin.time.Duration.Companion.minutes
import kotlin.time.TimeSource

/** An accumulator and who it came from: a followed account, or null for the user's own copy. */
data class SourcedCopy(val copy: AccumulatorCopy, val friend: String? = null)

/** The accumulators shared by the people the user follows. */
class FriendsAccumulators(
    private val client: PubkyClient,
    private val followedAccounts: FollowedAccounts,
    private val preferences: PreferencesDataSource,
    private val timeSource: TimeSource = TimeSource.Monotonic,
) {
    suspend fun isOn(): Boolean = preferences.getBoolean(PreferenceKeys.PUBKY_USE_FRIENDS, false)

    /** Turning it off forgets which friends share, and also the ones that were being ignored. */
    suspend fun setOn(isOn: Boolean) {
        if (!isOn) {
            preferences.setString(PreferenceKeys.PUBKY_SHARING_FRIENDS, "")
            preferences.setString(PreferenceKeys.PUBKY_IGNORED_FRIENDS, "")
        }
        preferences.setBoolean(PreferenceKeys.PUBKY_USE_FRIENDS, isOn)
    }

    /** Asks everyone [account] follows, and remembers who had something. */
    suspend fun lookUp(account: String): Result<List<SourcedCopy>> {
        if (!isOn()) return Result.success(emptyList())
        val followed = followedAccounts.of(account).getOrElse { return Result.failure(it) }
        val found = readAll(followed)
        // A friend that didn't answer this time may next time.
        val sharing = found.mapNotNull { it.friend } + (remembered() intersect followed.toSet())
        preferences.setString(
            PreferenceKeys.PUBKY_SHARING_FRIENDS,
            sharing.distinct().take(MAX_REMEMBERED).joinToString(SEPARATOR),
        )
        return Result.success(found)
    }

    /** The friends that shared before, for when there is no time to ask everybody. */
    suspend fun remembered(): List<String> =
        if (isOn()) list(PreferenceKeys.PUBKY_SHARING_FRIENDS) - ignored() else emptyList()

    suspend fun read(friend: String): SourcedCopy? =
        client.readPublic(friend, AccumulatorSharing.PUBLIC_ACCUMULATOR_PATH).getOrNull()
            ?.let { AccumulatorCopy.parse(it.decodeToString()) }
            ?.let { SourcedCopy(it, friend) }

    /** Never uses [friend] again, until the setting is turned off and on. */
    suspend fun ignore(friend: String) = preferences.setString(
        PreferenceKeys.PUBKY_IGNORED_FRIENDS,
        (ignored() + friend).joinToString(SEPARATOR),
    )

    private suspend fun readAll(friends: List<String>): List<SourcedCopy> = coroutineScope {
        val known = remembered().toSet()
        val connections = Semaphore(MAX_CONNECTIONS)
        // Everything else waits for this, so a long list of slow servers is cut short.
        val deadline = timeSource.markNow() + MAX_LOOKUP_TIME
        // The ones that shared before first.
        (friends.sortedByDescending { it in known } - ignored())
            .map { friend -> async { connections.withPermit { if (deadline.hasPassedNow()) null else read(friend) } } }
            .awaitAll()
            .filterNotNull()
    }

    suspend fun ignored(): Set<String> = list(PreferenceKeys.PUBKY_IGNORED_FRIENDS).toSet()

    private suspend fun list(key: PreferenceKeys): List<String> =
        preferences.getString(key, "").split(SEPARATOR).filter { it.isNotEmpty() }

    private companion object {
        const val SEPARATOR = ","
        const val MAX_CONNECTIONS = 8
        const val MAX_REMEMBERED = 20
        val MAX_LOOKUP_TIME = 1.minutes
    }
}

/** How far ahead of the user's own copy a friend's has to be. */
private const val MIN_FRIEND_LEAD = 2

/**
 * The copies worth using, best first. The user's own wins over a friend's unless that is at least
 * [MIN_FRIEND_LEAD] blocks ahead. Copies that disagree about the same block are left out, since
 * there is no telling which is right, except that the user's own is believed.
 */
fun rankCopies(own: AccumulatorCopy?, friends: List<SourcedCopy>): List<SourcedCopy> {
    val agreed = friends
        .groupBy { it.copy.blockHash }
        .values
        .filter { copies ->
            val sameBlock = copies.map { it.copy } +
                listOfNotNull(own?.takeIf { it.blockHash == copies.first().copy.blockHash })
            sameBlock.distinctBy { it.toJson() }.size == 1
        }
        .map { it.first() }
        .sortedByDescending { it.copy.height }
    if (own == null) return agreed
    return agreed.filter { it.copy.height - own.height >= MIN_FRIEND_LEAD } + SourcedCopy(own)
}
