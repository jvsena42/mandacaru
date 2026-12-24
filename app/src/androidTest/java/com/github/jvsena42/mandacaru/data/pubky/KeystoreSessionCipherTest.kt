package com.github.jvsena42.mandacaru.data.pubky

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import java.security.GeneralSecurityException

@RunWith(AndroidJUnit4::class)
class KeystoreSessionCipherTest {
    private val plain = "a session".encodeToByteArray()

    @Test
    fun decryptsWhatAnotherInstanceEncrypted() {
        val encrypted = KeystoreSessionCipher(ALIAS).encrypt(plain)
        assertArrayEquals(plain, KeystoreSessionCipher(ALIAS).decrypt(encrypted))
    }

    @Test
    fun neverRepeatsItsOutput() {
        val cipher = KeystoreSessionCipher(ALIAS)
        assertFalse(cipher.encrypt(plain).contentEquals(cipher.encrypt(plain)))
    }

    @Test
    fun refusesDataThatWasChanged() {
        val encrypted = KeystoreSessionCipher(ALIAS).encrypt(plain)
        encrypted[encrypted.lastIndex] = (encrypted.last() + 1).toByte()
        assertThrows(GeneralSecurityException::class.java) {
            KeystoreSessionCipher(ALIAS).decrypt(encrypted)
        }
    }

    private companion object {
        const val ALIAS = "pubky_session_test"
    }
}
