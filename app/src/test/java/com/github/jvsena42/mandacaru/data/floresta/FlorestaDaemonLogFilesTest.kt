package com.github.jvsena42.mandacaru.data.floresta

import com.florestad.Network
import com.github.jvsena42.mandacaru.data.PreferenceKeys
import com.github.jvsena42.mandacaru.data.PreferencesDataSource
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class FlorestaDaemonLogFilesTest {

    @get:Rule
    val folder = TemporaryFolder()

    private fun logOf(dir: String): File =
        File(folder.root, dir).apply { mkdirs() }.resolve("debug.log").apply { writeText("log\n") }

    private fun daemon(network: Network) =
        FlorestaDaemonImpl(folder.root.path, FakePreferences(network.name))

    @Test
    fun `each network has its own log`() = runTest {
        val mainnet = logOf("")
        val signet = logOf("signet")

        assertEquals(listOf(mainnet), daemon(Network.BITCOIN).logFiles())
        assertEquals(listOf(signet), daemon(Network.SIGNET).logFiles())
    }

    @Test
    fun `a network without a log does not fall back to mainnet`() = runTest {
        logOf("")

        assertEquals(emptyList<File>(), daemon(Network.REGTEST).logFiles())
    }

    private class FakePreferences(private val network: String) : PreferencesDataSource {
        override suspend fun setString(key: PreferenceKeys, value: String) = Unit
        override suspend fun getString(key: PreferenceKeys, defaultValue: String): String =
            if (key == PreferenceKeys.CURRENT_NETWORK) network else defaultValue
        override suspend fun setBoolean(key: PreferenceKeys, value: Boolean) = Unit
        override suspend fun getBoolean(key: PreferenceKeys, defaultValue: Boolean) = defaultValue
    }
}
