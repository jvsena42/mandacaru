package com.github.jvsena42.mandacaru.data.pubky

import com.github.jvsena42.mandacaru.domain.pubky.PubkySession
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.security.GeneralSecurityException

class EncryptedPubkySessionStoreTest {
    @get:Rule
    val folder = TemporaryFolder()

    private lateinit var file: File
    private val cipher = FakeCipher()
    private val session = PubkySession("abc", "s3cret", listOf("/priv/mandacaru/:rw"))

    @Before
    fun setUp() {
        file = File(folder.root, "session")
    }

    private fun store() = EncryptedPubkySessionStore(file, cipher)

    @Test
    fun `starts signed out`() = runTest {
        assertNull(store().current())
    }

    @Test
    fun `a saved session survives a restart and is not in plain text`() = runTest {
        assertTrue(store().save(session).isSuccess)
        assertEquals(session, store().current())
        assertEquals(session, store().session.first())
        assertFalse(file.readBytes().decodeToString().contains("s3cret"))
    }

    @Test
    fun `clear signs out for good`() = runTest {
        val store = store()
        store.save(session)
        store.clear()
        assertNull(store.current())
        assertNull(store().current())
    }

    @Test
    fun `a session that cannot be decrypted reads as signed out and is kept`() = runTest {
        store().save(session)
        cipher.isBroken = true
        assertNull(store().current())
        cipher.isBroken = false
        assertEquals(session, store().current())
    }

    @Test
    fun `a failed save keeps the previous session`() = runTest {
        val store = store()
        store.save(session)
        cipher.isBroken = true
        assertTrue(store.save(session.copy(pubky = "other")).isFailure)
        assertEquals(session, store.current())
    }

    private class FakeCipher : SessionCipher {
        var isBroken = false
        override fun encrypt(plain: ByteArray) = flip(plain)
        override fun decrypt(encrypted: ByteArray) = flip(encrypted)
        private fun flip(bytes: ByteArray): ByteArray {
            if (isBroken) throw GeneralSecurityException()
            return ByteArray(bytes.size) { (bytes[it].toInt() xor 0x5A).toByte() }
        }
    }
}
