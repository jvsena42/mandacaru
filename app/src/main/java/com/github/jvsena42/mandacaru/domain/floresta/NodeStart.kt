package com.github.jvsena42.mandacaru.domain.floresta

import com.github.jvsena42.mandacaru.data.PreferenceKeys
import com.github.jvsena42.mandacaru.data.PreferencesDataSource
import com.github.jvsena42.mandacaru.domain.pubky.SourcedCopy
import java.io.File
import java.io.IOException

/**
 * What the node built on a wrong accumulator. Its peers go too, because it banned the honest ones
 * for not agreeing with it. The wallet is in other files.
 */
private val START_OVER_FILES = listOf("chaindata", "cfilter_headers.dat", "peers.json")

/**
 * Deletes the mainnet chain data in [dataDir] if that was asked for. Returns whether it did.
 *
 * @throws IOException when something can't be deleted: the node must not start on what is left.
 */
suspend fun PreferencesDataSource.startOverIfAsked(dataDir: File): Boolean {
    if (!getBoolean(PreferenceKeys.NODE_START_OVER, false)) return false
    // The wallet saw no block after this one, and the height is about to be forgotten.
    oweRescanSince(getInt(PreferenceKeys.NODE_VALIDATED_HEIGHT))
    val left = START_OVER_FILES.map { File(dataDir, it) }.filterNot { it.deleteRecursively() }
    if (left.isNotEmpty()) throw IOException("Could not delete ${left.map { it.name }}")
    setString(PreferenceKeys.NODE_VALIDATED_HEIGHT, "0")
    setBoolean(PreferenceKeys.NODE_START_OVER, false)
    return true
}

/**
 * Records the mainnet accumulator the node is about to start from, [copy] if it came from Pubky.
 * Runs before the node does, so a crash right after it jumps ahead can't lose the rescan.
 */
suspend fun PreferencesDataSource.recordStart(height: Int, copy: SourcedCopy?) {
    val validated = getInt(PreferenceKeys.NODE_VALIDATED_HEIGHT)
    // One the node already took stays, to be shown and watched. One it never took is over.
    val isPreviousTaken = getInt(PreferenceKeys.PUBKY_RESTORED_HEIGHT) <= validated
    if (height > validated || !isPreviousTaken) {
        setString(PreferenceKeys.PUBKY_RESTORED_HEIGHT, "")
    }
    if (height > validated && copy != null) {
        setString(PreferenceKeys.PUBKY_RESTORED_FROM, copy.friend.orEmpty())
        setString(PreferenceKeys.PUBKY_RESTORED_BLOCK, copy.copy.blockHash)
        setString(PreferenceKeys.PUBKY_RESTORED_HEIGHT, height.toString())
    }
    setString(PreferenceKeys.NODE_STARTED_FROM_HEIGHT, height.toString())
    oweRescanOfSkippedBlocks(height)
}
