package com.github.jvsena42.mandacaru.domain.pubky

import com.florestad.Network
import com.github.jvsena42.mandacaru.data.PreferenceKeys
import com.github.jvsena42.mandacaru.domain.settings.TorMode
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class PubkyAccessTest {
    private val preferences = InMemoryPreferences()

    @Test
    fun `mainnet without Tor is allowed by default`() = runTest {
        assertEquals(PubkyAccess.ALLOWED, preferences.pubkyAccess())
    }

    @Test
    fun `every Tor mode pauses Pubky`() = runTest {
        listOf(TorMode.ONION_PEERS, TorMode.ALL).forEach {
            preferences.setString(PreferenceKeys.TOR_MODE, it.name)
            assertEquals(PubkyAccess.PAUSED_FOR_TOR, preferences.pubkyAccess())
        }
    }

    @Test
    fun `the old Tor switch and an unknown mode pause Pubky too`() = runTest {
        preferences.setString(PreferenceKeys.TOR_MODE, "SOMETHING_NEW")
        assertEquals(PubkyAccess.PAUSED_FOR_TOR, preferences.pubkyAccess())
        preferences.setString(PreferenceKeys.TOR_MODE, "")
        preferences.setBoolean(PreferenceKeys.TOR_ENABLED, true)
        assertEquals(PubkyAccess.PAUSED_FOR_TOR, preferences.pubkyAccess())
    }

    @Test
    fun `other networks are refused`() = runTest {
        Network.entries.filter { it != Network.BITCOIN }.forEach {
            preferences.setString(PreferenceKeys.CURRENT_NETWORK, it.name)
            assertEquals(PubkyAccess.MAINNET_ONLY, preferences.pubkyAccess())
        }
    }
}
