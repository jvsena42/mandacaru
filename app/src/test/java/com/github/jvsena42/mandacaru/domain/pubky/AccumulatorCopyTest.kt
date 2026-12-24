package com.github.jvsena42.mandacaru.domain.pubky

import com.github.jvsena42.mandacaru.domain.floresta.SnapshotCodec
import com.github.jvsena42.mandacaru.domain.model.Constants
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class AccumulatorCopyTest {
    @Test
    fun `reads the accumulator built into the app`() {
        assertNotNull(AccumulatorCopy.parse(Constants.BUILTIN_UTREEXO_SNAPSHOT_COMPACT))
    }

    @Test
    fun `keeps every field`() {
        val copy = accumulator(900_000)
        assertEquals(900_000, copy.height)
        assertEquals(blockHash(900_000), copy.blockHash)
        assertEquals(rootsAt(900_000), copy.roots)
    }

    @Test
    fun `refuses what the node could not use`() {
        val valid = accumulatorText(900_000)
        assertNull("other network", AccumulatorCopy.parse(accumulatorText(900_000, network = "signet")))
        assertNull("roots that don't fit the leaves", AccumulatorCopy.parse(accumulatorText(900_000, leaves = 7)))
        assertNull("height 0", AccumulatorCopy.parse(accumulatorText(0)))
        assertNull("truncated", AccumulatorCopy.parse(valid.dropLast(3)))
        assertNull("plain JSON", AccumulatorCopy.parse(SnapshotCodec.normalizeToJson(valid)))
        assertNull("empty", AccumulatorCopy.parse(""))
        assertNull("too long", AccumulatorCopy.parse(valid + "Q".repeat(9_000)))
    }
}
