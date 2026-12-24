package com.github.jvsena42.mandacaru.data.pubky

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import uniffi.pubkycore.PubkyCoreException

class UniffiPubkyClientTest {

    @Test
    fun `payload is returned on success`() {
        assertEquals("ok", listOf("false", "ok").payload())
    }

    @Test
    fun `a rejected session is told apart from other errors`() {
        assertThrows(PubkyException.SessionRejected::class.java) {
            listOf("true", "Session rejected: the homeserver refused").payload()
        }
        assertThrows(PubkyException.Failed::class.java) {
            listOf("true", "Failed to put: HTTP transport error").payload()
        }
        assertThrows(PubkyException.Failed::class.java) { emptyList<String>().payload() }
    }

    @Test
    fun `an approved sign-in carries the session`() {
        val status = parseSignInStatus(
            """{"status":"approved","session":{"pubky":"abc","grant_secret":"s3cret",
                "capabilities":["/priv/mandacaru/:rw"],"homeserver":"hs"}}""",
        ) as PubkySignInStatus.Approved
        assertEquals("abc", status.session.pubky)
        assertEquals("s3cret", status.session.secret)
        assertEquals(listOf("/priv/mandacaru/:rw"), status.session.capabilities)
        assertFalse(status.toString().contains("s3cret"))
    }

    @Test
    fun `pending and expired sign-ins are recognised`() {
        assertEquals(PubkySignInStatus.Pending, parseSignInStatus("""{"status":"pending"}"""))
        assertEquals(PubkySignInStatus.Expired, parseSignInStatus("""{"status":"expired"}"""))
    }

    @Test
    fun `a refused public read does not end the user's session`() {
        assertTrue(PubkyException.SessionRejected().withoutSession() is PubkyException.Failed)
        assertTrue(PubkyException.NotFound().withoutSession() is PubkyException.NotFound)
    }

    @Test
    fun `server answers map to what the caller can do about them`() {
        fun server(status: Int) = PubkyCoreException.Server(status.toUShort(), "", null).toPubkyException()
        assertTrue(server(404) is PubkyException.NotFound)
        assertTrue(server(401) is PubkyException.SessionRejected)
        assertTrue(server(403) is PubkyException.SessionRejected)
        assertTrue(server(500) is PubkyException.Failed)
        assertTrue(server(429) is PubkyException.Failed)
    }
}
