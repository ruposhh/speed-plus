package com.speedplus.app.core.dns

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class DnsPacketTest {

    private fun header(id: Int, flags: Int, answers: Int): ByteArray = byteArrayOf(
        (id shr 8).toByte(), id.toByte(),
        (flags shr 8).toByte(), flags.toByte(),
        0, 1,
        (answers shr 8).toByte(), answers.toByte(),
        0, 0, 0, 0
    )

    @Test
    fun queryHasCorrectLayout() {
        val q = DnsPacket.buildQuery("example.com", 0x1234)!!
        // 12 header + (1+7) + (1+3) + 1 root + 4 type/class
        assertEquals(29, q.size)
        assertEquals(0x12, q[0].toInt() and 0xFF)
        assertEquals(0x34, q[1].toInt() and 0xFF)
        assertEquals(0x01, q[2].toInt() and 0xFF) // recursion desired
        assertEquals(0x00, q[3].toInt() and 0xFF)
        assertEquals(1, q[5].toInt()) // QDCOUNT
        assertEquals(7, q[12].toInt()) // length of "example"
        assertEquals('e'.code, q[13].toInt())
        assertEquals(3, q[20].toInt()) // length of "com"
        assertArrayEquals(byteArrayOf(0, 0, 1, 0, 1), q.copyOfRange(24, 29))
    }

    @Test
    fun trailingDotIsAccepted() {
        val a = DnsPacket.buildQuery("example.com", 7)!!
        val b = DnsPacket.buildQuery("example.com.", 7)!!
        assertArrayEquals(a, b)
    }

    @Test
    fun badNamesAreRejected() {
        assertNull(DnsPacket.buildQuery("", 1))
        assertNull(DnsPacket.buildQuery("a..b", 1))
        assertNull(DnsPacket.buildQuery("a".repeat(64) + ".com", 1))
        assertNotNull(DnsPacket.buildQuery("a".repeat(63) + ".com", 1))
    }

    @Test
    fun parsesASuccessfulReply() {
        val r = DnsPacket.parseReply(header(0xABCD, 0x8180, 2))!!
        assertEquals(0xABCD, r.id)
        assertEquals(0, r.rcode)
        assertEquals(2, r.answers)
        assertFalse(r.truncated)
    }

    @Test
    fun parsesNxdomainAndTruncation() {
        assertEquals(3, DnsPacket.parseReply(header(1, 0x8183, 0))!!.rcode)
        assertTrue(DnsPacket.parseReply(header(1, 0x8380, 1))!!.truncated)
    }

    @Test
    fun queriesAndShortDataAreNotReplies() {
        assertNull(DnsPacket.parseReply(header(1, 0x0100, 0))) // QR bit not set
        assertNull(DnsPacket.parseReply(ByteArray(5)))
        assertNull(DnsPacket.parseReply(header(1, 0x8180, 1), len = 8))
    }

    @Test
    fun base64UrlHasNoPaddingOrUnsafeCharacters() {
        val q = DnsPacket.buildQuery("example.com", 0)!!
        val text = DnsPacket.base64Url(q)
        assertFalse(text.contains('='))
        assertFalse(text.contains('+'))
        assertFalse(text.contains('/'))
        assertArrayEquals(q, Base64.getUrlDecoder().decode(text))
    }
}
