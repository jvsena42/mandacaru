package com.github.jvsena42.mandacaru.domain.floresta

import com.github.jvsena42.mandacaru.data.PreferenceKeys
import com.github.jvsena42.mandacaru.data.PreferencesDataSource

/** Room for a reorg that happened since the height was recorded. */
private const val REORG_MARGIN = 6

/** The blocks a node can validate, at most, before it is looked at for the first time. */
private const val FIRST_LOOK_BLOCKS = 144

/**
 * Starting from an accumulator ahead of the last validated block skips the blocks in between, and
 * the wallet only sees the blocks the node validates. This owes the wallet a rescan of the gap, or
 * a payment in it would stay missing.
 *
 * Does nothing for a node that never validated a block: loading a descriptor already rescans.
 */
suspend fun PreferencesDataSource.oweRescanOfSkippedBlocks(snapshotHeight: Int) {
    val validated = getInt(PreferenceKeys.NODE_VALIDATED_HEIGHT)
    if (snapshotHeight > validated) oweRescanSince(validated)
}

/** Owes a rescan of what comes after [validated], unless more than that is owed already. */
suspend fun PreferencesDataSource.oweRescanSince(validated: Int) {
    if (validated <= 0) return
    val from = (validated - REORG_MARGIN).coerceAtLeast(1)
    if (getBoolean(PreferenceKeys.WALLET_NEEDS_RESCAN, false)) {
        // 0 is a rescan of everything, which covers the gap too.
        val owedFrom = getInt(PreferenceKeys.WALLET_RESCAN_FROM)
        if (owedFrom in 1..from || owedFrom == 0) return
    }
    setString(PreferenceKeys.WALLET_RESCAN_FROM, from.toString())
    setBoolean(PreferenceKeys.WALLET_NEEDS_RESCAN, true)
}

/**
 * Records how far the mainnet node has validated. The first record is made after an update from a
 * version that kept none, and the node may have jumped in that very start: owes a rescan if it is
 * about to, or if it can't be told whether it did.
 */
suspend fun PreferencesDataSource.recordValidated(height: Int, headers: Int, now: Long) {
    val isFirst = getString(PreferenceKeys.NODE_VALIDATED_HEIGHT, "").isEmpty()
    setString(PreferenceKeys.NODE_VALIDATED_HEIGHT, height.toString())
    setString(PreferenceKeys.NODE_HEADER_HEIGHT, headers.toString())
    setString(PreferenceKeys.NODE_VALIDATED_AT, now.toString())
    if (!isFirst || height <= 0) return
    val startedFrom = getInt(PreferenceKeys.NODE_STARTED_FROM_HEIGHT)
    when {
        startedFrom <= 0 -> Unit
        height < startedFrom -> oweRescanOfSkippedBlocks(startedFrom)
        height <= startedFrom + FIRST_LOOK_BLOCKS -> oweFullRescan()
    }
}

/** Owes the wallet a rescan from its birthday on. */
suspend fun PreferencesDataSource.oweFullRescan() {
    setString(PreferenceKeys.WALLET_RESCAN_FROM, "")
    setBoolean(PreferenceKeys.WALLET_NEEDS_RESCAN, true)
}

suspend fun PreferencesDataSource.clearOwedRescan() {
    setBoolean(PreferenceKeys.WALLET_NEEDS_RESCAN, false)
    setString(PreferenceKeys.WALLET_RESCAN_FROM, "")
}

suspend fun PreferencesDataSource.getInt(key: PreferenceKeys): Int =
    getString(key, "").toIntOrNull() ?: 0
