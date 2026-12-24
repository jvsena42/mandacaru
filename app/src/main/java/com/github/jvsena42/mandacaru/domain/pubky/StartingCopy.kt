package com.github.jvsena42.mandacaru.domain.pubky

import com.github.jvsena42.mandacaru.data.PreferenceKeys
import com.github.jvsena42.mandacaru.data.PreferencesDataSource
import com.github.jvsena42.mandacaru.data.pubky.PubkySessionStore
import com.github.jvsena42.mandacaru.domain.floresta.getInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.time.Clock
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/** An accumulator to start the node from, newer than the one built into the app. */
fun interface StartingAccumulator {
    suspend fun find(): SourcedCopy?
}

/**
 * Finds the newest accumulator as the node starts. The wait is short, because the node can't start
 * meanwhile: whoever is slow to answer is asked again while the node runs.
 */
class StartingCopy(
    private val backup: AccumulatorBackup,
    private val friends: FriendsAccumulators,
    private val sessionStore: PubkySessionStore,
    private val preferences: PreferencesDataSource,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    private val now: () -> Long = { Clock.System.now().toEpochMilliseconds() },
) : StartingAccumulator {

    override suspend fun find(): SourcedCopy? {
        if (preferences.pubkyAccess() != PubkyAccess.ALLOWED || sessionStore.current() == null) return null
        val found = ConcurrentLinkedQueue<SourcedCopy>()
        // In another scope: the library blocks its threads, which a timeout can't interrupt.
        val requests = listOf(scope.launch { backup.read().getOrNull()?.let { found += SourcedCopy(it) } }) +
            friends.remembered().map { friend -> scope.launch { friends.read(friend)?.let(found::add) } }
        withTimeoutOrNull(START_WAIT) { requests.joinAll() }

        // The one kept for this start was checked by the node when it was running, so a friend's
        // that wasn't can't take its place.
        val kept = backup.toApplyAtStart()
        val usable = listOfNotNull(kept) +
            found.filter { (kept == null || it.friend == null) && isPlausible(it.copy) }
        val (own, shared) = usable.partition { it.friend == null }
        return rankCopies(own.map { it.copy }.maxByOrNull { it.height }, shared).firstOrNull()
    }

    /**
     * The node isn't running yet to tell whether the block exists, and one that doesn't would hold up
     * its start. A new node has nothing to fall back on, so it starts from the built-in one.
     */
    private suspend fun isPlausible(copy: AccumulatorCopy): Boolean {
        val validated = preferences.getInt(PreferenceKeys.NODE_VALIDATED_HEIGHT)
        val at = preferences.getString(PreferenceKeys.NODE_VALIDATED_AT, "").toLongOrNull() ?: return false
        if (validated <= 0) return false
        val elapsed = (now() - at).coerceAtLeast(0).milliseconds
        val newBlocks = (elapsed / FASTEST_BLOCK).toLong() + SPARE_BLOCKS
        return copy.height <= preferences.getInt(PreferenceKeys.NODE_HEADER_HEIGHT) + newBlocks
    }

    private companion object {
        val START_WAIT = 5.seconds

        /** Half the average, so a lucky streak of blocks still fits. */
        val FASTEST_BLOCK = 5.minutes

        const val SPARE_BLOCKS = 6
    }
}
