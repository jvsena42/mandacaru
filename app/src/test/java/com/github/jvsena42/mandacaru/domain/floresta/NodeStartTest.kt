package com.github.jvsena42.mandacaru.domain.floresta

import com.github.jvsena42.mandacaru.data.PreferenceKeys
import com.github.jvsena42.mandacaru.domain.pubky.InMemoryPreferences
import com.github.jvsena42.mandacaru.domain.pubky.SourcedCopy
import com.github.jvsena42.mandacaru.domain.pubky.accumulator
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

class NodeStartTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val preferences = InMemoryPreferences()
    private val dir get() = folder.root

    private suspend fun int(key: PreferenceKeys) = preferences.getInt(key)

    private suspend fun askToStartOver(validated: Int) {
        preferences.setBoolean(PreferenceKeys.NODE_START_OVER, true)
        preferences.setString(PreferenceKeys.NODE_VALIDATED_HEIGHT, "$validated")
        listOf("chaindata/headers.bin", "cfilter_headers.dat", "peers.json", "db", "conf").forEach {
            File(dir, it).apply { parentFile?.mkdirs() }.writeText("x")
        }
    }

    @Test
    fun `starting over keeps the wallet and owes it the blocks it has not seen`() = runTest {
        askToStartOver(validated = 1_000)
        assertTrue(preferences.startOverIfAsked(dir))
        assertEquals(setOf("db", "conf"), dir.list().orEmpty().toSet())
        assertTrue(preferences.getBoolean(PreferenceKeys.WALLET_NEEDS_RESCAN, false))
        assertEquals(994, int(PreferenceKeys.WALLET_RESCAN_FROM))
        // Jumping again at once must not lose where the wallet was.
        preferences.recordStart(1_500, SourcedCopy(accumulator(1_500)))
        assertEquals(994, int(PreferenceKeys.WALLET_RESCAN_FROM))
        assertFalse("only once", preferences.startOverIfAsked(dir))
    }

    @Test
    fun `does not start on half deleted data`() = runTest {
        askToStartOver(validated = 1_000)
        val chain = File(dir, "chaindata")
        chain.setWritable(false)
        try {
            assertThrows(IOException::class.java) {
                runBlocking { preferences.startOverIfAsked(dir) }
            }
            assertTrue(preferences.getBoolean(PreferenceKeys.NODE_START_OVER, false))
        } finally {
            chain.setWritable(true)
        }
    }

    @Test
    fun `records which copy the node starts from`() = runTest {
        preferences.setString(PreferenceKeys.NODE_VALIDATED_HEIGHT, "1000")
        preferences.recordStart(1_500, SourcedCopy(accumulator(1_500), "alice"))
        assertEquals(1_500, int(PreferenceKeys.PUBKY_RESTORED_HEIGHT))
        assertEquals("alice", preferences.getString(PreferenceKeys.PUBKY_RESTORED_FROM, ""))
        assertEquals(1_500, int(PreferenceKeys.NODE_STARTED_FROM_HEIGHT))
        assertEquals(994, int(PreferenceKeys.WALLET_RESCAN_FROM))
    }

    @Test
    fun `an older accumulator leaves the applied copy watched`() = runTest {
        preferences.setString(PreferenceKeys.NODE_VALIDATED_HEIGHT, "1510")
        preferences.setString(PreferenceKeys.PUBKY_RESTORED_HEIGHT, "1500")
        preferences.recordStart(900, null)
        assertEquals(1_500, int(PreferenceKeys.PUBKY_RESTORED_HEIGHT))
        preferences.recordStart(1_600, null)
        assertEquals("the built-in one replaced it", 0, int(PreferenceKeys.PUBKY_RESTORED_HEIGHT))
    }
}
