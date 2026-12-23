package com.github.jvsena42.mandacaru.domain.logs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import kotlin.io.path.createTempFile

class LogRedactorTest {

    private val xpub =
        "xpub6CUGRUonZSQ4TWtTMmzXdrXDtypWKiKrhko4egpiMZbpiaQL2jkwSB1icqYh2cfDfVxdx4df189oLKnC5fSwqPfgyP3hooxujYzAu3fDVmz"

    @Test
    fun `masks the descriptor the node logs on loaddescriptor`() {
        val line = "2026-12-04T10:00:00Z INFO floresta_node::json_rpc::wallet: " +
            "Descriptor pushed: wpkh([d34db33f/84h/0h/0h]$xpub/0/*)#abcd1234"

        assertEquals(
            "2026-12-04T10:00:00Z INFO floresta_node::json_rpc::wallet: Descriptor pushed: [redacted]",
            LogRedactor.redact(line),
        )
    }

    @Test
    fun `masks descriptors echoed in other node messages`() {
        val duplicate = "Descriptor is already cached: wpkh([d34db33f/84h/0h/0h]$xpub/0/*)"
        val invalid = "loaddescriptor failure: Invalid descriptor: unexpected «wpkh(02abcdef)»"

        assertEquals("Descriptor is already cached: [redacted]", LogRedactor.redact(duplicate))
        assertEquals("loaddescriptor failure: [redacted]", LogRedactor.redact(invalid))
    }

    @Test
    fun `masks txids of failed wallet broadcasts`() {
        val txid = "4a5e1e4baab89f3a32518a88c31bc87f618f76673e2cc77ab2127b7afdeda33b"
        val line = "ERROR Could not rebroadcast transaction $txid due to timeout"

        assertEquals(
            "ERROR Could not rebroadcast transaction [redacted] due to timeout",
            LogRedactor.redact(line),
        )
    }

    @Test
    fun `masks script debug output listing wallet scripts`() {
        val line = "INFO Catching up with addresses [Script(OP_0 OP_PUSHBYTES_20 " +
            "751e76e8199196d454941c45d1b3a323f1433bd6), Script(OP_1 OP_PUSHBYTES_32 " +
            "79be667ef9dcbbac55a06295ce870b07029bfcdb2dce28d959f2815b16f81798)]"

        assertEquals(
            "INFO Catching up with addresses [Script([redacted]), Script([redacted])]",
            LogRedactor.redact(line),
        )
    }

    @Test
    fun `masks a script that was cut short`() {
        val line = "INFO Catching up with addresses [Script(OP_0 OP_PUSHBYTES_20 751e76e8199196d4"

        assertEquals("INFO Catching up with addresses [Script([redacted])", LogRedactor.redact(line))
    }

    @Test
    fun `masks extended keys anywhere in a line`() {
        val tpub =
            "tpubDC8msFGeGuwnKG9Upg7DM2b4DaRqg3CUZa5g8v2SRQ6K4NSkxUgd7HsL2XVWbVm39yBA4LAxysQAm397zwQSQoQgewGiYZqrA9DsP4zbQ1M"

        val redacted = LogRedactor.redact("key=$xpub other=$tpub")

        assertEquals("key=[redacted] other=[redacted]", redacted)
    }

    @Test
    fun `masks segwit addresses on every network`() {
        val line = "bc1qw508d6qejxtdg4y87cr7tzm3c7l0qhqhm3xpfq " +
            "tb1qw508d6qejxtdg4y87cr7tzm3c7l0qhqhm3gqz9 " +
            "BCRT1QW508D6QEJXTDG4Y87CR7TZM3C7L0QHQHM3E2XS"

        assertEquals("[redacted] [redacted] [redacted]", LogRedactor.redact(line))
    }

    @Test
    fun `leaves hashes and peer addresses untouched`() {
        val line = "INFO New block 00000000000000000002abc1234567890abcdef0123456789abcdef012345678 " +
            "from peer 203.0.113.5:8333 height=870000"

        assertEquals(line, LogRedactor.redact(line))
    }

    @Test
    fun `copyRedacted writes a masked copy`() {
        val source = createTempFile().toFile()
        val target = createTempFile().toFile()
        source.writeText("first line\nDescriptor pushed: wpkh($xpub/0/*)\n")

        LogRedactor.copyRedacted(listOf(source), target)

        val copied = target.readText()
        assertEquals("first line\nDescriptor pushed: [redacted]\n", copied)
        assertFalse(copied.contains(xpub))
        source.delete()
        target.delete()
    }
}
