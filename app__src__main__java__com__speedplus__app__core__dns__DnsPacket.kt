package com.speedplus.app.core.dns

import java.io.ByteArrayOutputStream
import java.util.Base64

/** Minimal DNS message handling (RFC 1035): enough to ask for an A record and read the answer. */
data class DnsReply(
    val id: Int,
    val rcode: Int,
    val answers: Int,
    val truncated: Boolean
)

object DnsPacket {
    const val TYPE_A = 1

    /**
     * Builds a standard query for [name] with recursion desired.
     * Returns null when the name cannot be encoded (empty or label longer than 63).
     */
    fun buildQuery(name: String, id: Int, type: Int = TYPE_A): ByteArray? {
        val labels = name.trim().trimEnd('.').split('.')
        if (labels.isEmpty() || labels.any { it.isEmpty() || it.length > 63 }) return null

        val out = ByteArrayOutputStream()
        out.write((id shr 8) and 0xFF)
        out.write(id and 0xFF)
        out.write(0x01) // flags: recursion desired
        out.write(0x00)
        out.write(0x00) // QDCOUNT = 1
        out.write(0x01)
        out.write(0x00) // ANCOUNT
        out.write(0x00)
        out.write(0x00) // NSCOUNT
        out.write(0x00)
        out.write(0x00) // ARCOUNT
        out.write(0x00)
        for (label in labels) {
            val bytes = label.toByteArray(Charsets.US_ASCII)
            out.write(bytes.size)
            out.write(bytes, 0, bytes.size)
        }
        out.write(0x00)
        out.write((type shr 8) and 0xFF)
        out.write(type and 0xFF)
        out.write(0x00) // class IN
        out.write(0x01)
        return out.toByteArray()
    }

    /** Reads the header of a response. Returns null if it is too short or is not a response. */
    fun parseReply(buf: ByteArray, len: Int = buf.size): DnsReply? {
        if (len < 12 || buf.size < 12) return null
        val id = ((buf[0].toInt() and 0xFF) shl 8) or (buf[1].toInt() and 0xFF)
        val flags = ((buf[2].toInt() and 0xFF) shl 8) or (buf[3].toInt() and 0xFF)
        if ((flags and 0x8000) == 0) return null
        val answers = ((buf[6].toInt() and 0xFF) shl 8) or (buf[7].toInt() and 0xFF)
        return DnsReply(
            id = id,
            rcode = flags and 0x000F,
            answers = answers,
            truncated = (flags and 0x0200) != 0
        )
    }

    /** Base64url without padding, as RFC 8484 requires for DNS-over-HTTPS GET requests. */
    fun base64Url(bytes: ByteArray): String =
        Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
}
