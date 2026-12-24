package com.github.jvsena42.mandacaru.domain.floresta

import com.github.jvsena42.mandacaru.data.PreferenceKeys
import com.github.jvsena42.mandacaru.domain.pubky.InMemoryPreferences
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class SkippedBlocksTest {
    private val preferences = InMemoryPreferences()

    private suspend fun validated(height: Int) =
        preferences.setString(PreferenceKeys.NODE_VALIDATED_HEIGHT, height.toString())

    private suspend fun assertOwed(isOwed: Boolean, from: Int) {
        assertEquals(isOwed, preferences.getBoolean(PreferenceKeys.WALLET_NEEDS_RESCAN, false))
        assertEquals(from, preferences.getInt(PreferenceKeys.WALLET_RESCAN_FROM))
    }

    @Test
    fun `a jump owes a rescan of the blocks it skips`() = runTest {
        validated(1_000)
        preferences.oweRescanOfSkippedBlocks(1_500)
        assertOwed(true, 994)
    }

    @Test
    fun `nothing is owed without a jump`() = runTest {
        preferences.oweRescanOfSkippedBlocks(1_500)
        assertOwed(false, 0)
        validated(1_500)
        preferences.oweRescanOfSkippedBlocks(1_500)
        assertOwed(false, 0)
    }

    @Test
    fun `an earlier owed start is kept`() = runTest {
        validated(1_000)
        preferences.oweRescanOfSkippedBlocks(1_500)
        validated(1_500)
        preferences.oweRescanOfSkippedBlocks(2_000)
        assertOwed(true, 994)
    }

    @Test
    fun `a full rescan is not narrowed`() = runTest {
        validated(1_000)
        preferences.oweFullRescan()
        preferences.oweRescanOfSkippedBlocks(1_500)
        assertOwed(true, 0)
    }

    @Test
    fun `a start left over from a finished rescan is ignored`() = runTest {
        preferences.setString(PreferenceKeys.WALLET_RESCAN_FROM, "10")
        validated(1_000)
        preferences.oweRescanOfSkippedBlocks(1_500)
        assertOwed(true, 994)
    }

    private suspend fun startedFrom(height: Int) =
        preferences.setString(PreferenceKeys.NODE_STARTED_FROM_HEIGHT, height.toString())

    @Test
    fun `the first record after an update owes the jump that is about to happen`() = runTest {
        startedFrom(1_500)
        preferences.recordValidated(1_000, headers = 1_000, now = 0)
        assertOwed(true, 994)
    }

    @Test
    fun `the first record owes everything when the jump may have happened already`() = runTest {
        startedFrom(1_500)
        preferences.recordValidated(1_501, headers = 1_501, now = 0)
        assertOwed(true, 0)
    }

    @Test
    fun `the first record owes nothing to a node well past the accumulator or a new one`() = runTest {
        startedFrom(1_500)
        preferences.recordValidated(5_000, headers = 5_000, now = 0)
        assertOwed(false, 0)
        preferences.setString(PreferenceKeys.NODE_VALIDATED_HEIGHT, "")
        preferences.recordValidated(0, headers = 0, now = 0)
        assertOwed(false, 0)
    }

    @Test
    fun `later records owe nothing`() = runTest {
        startedFrom(1_500)
        preferences.recordValidated(0, headers = 0, now = 0)
        preferences.recordValidated(1_500, headers = 1_500, now = 0)
        assertOwed(false, 0)
    }
}
