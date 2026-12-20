package com.example.blocker

import java.util.Locale

data class ParsedDnsQuery(
    val srcIp: ByteArray,
    val dstIp: ByteArray,
    val srcPort: Int,
    val dstPort: Int,
    val dnsPayload: ByteArray,
    val domain: String,
    val questionEndOffset: Int,
    val qType: Int
)

/**
 * Pure Kotlin IPv4 + UDP port-53 DNS packet parser and response builder.
 * Zero Android dependencies so it can be thoroughly unit-tested on the JVM.
 */
object DnsPacketCodec {

    private const val IPV4_PROTOCOL_UDP = 17
    private const val DNS_PORT = 53
    private const val DNS_HEADER_LEN = 12

    fun parseIpv4DnsQuery(packet: ByteArray, length: Int): ParsedDnsQuery? {
        if (length < 28 || length > packet.size) return null
        val version = (packet[0].toInt() ushr 4) and 0x0F
        if (version != 4) return null

        val ihlBytes = (packet[0].toInt() and 0x0F) * 4
        if (ihlBytes < 20 || length < ihlBytes + 8) return null

        val protocol = packet[9].toInt() and 0xFF
        if (protocol != IPV4_PROTOCOL_UDP) return null

        val srcPort = readU16(packet, ihlBytes)
        val dstPort = readU16(packet, ihlBytes + 2)
        if (dstPort != DNS_PORT) return null

        val udpLength = readU16(packet, ihlBytes + 4)
        if (udpLength < 8 + DNS_HEADER_LEN || ihlBytes + udpLength > length) return null

        val dnsOffset = ihlBytes + 8
        val dnsLength = udpLength - 8
        val dnsPayload = packet.copyOfRange(dnsOffset, dnsOffset + dnsLength)

        val qdCount = readU16(dnsPayload, 4)
        if (qdCount < 1) return null

        val (domain, questionEnd) = parseQuestionDomain(dnsPayload) ?: return null
        val qType = if (questionEnd >= 4) readU16(dnsPayload, questionEnd - 4) else 0

        return ParsedDnsQuery(
            srcIp = packet.copyOfRange(12, 16),
            dstIp = packet.copyOfRange(16, 20),
            srcPort = srcPort,
            dstPort = dstPort,
            dnsPayload = dnsPayload,
            domain = domain,
            questionEndOffset = questionEnd,
            qType = qType
        )
    }

    /**
     * Parses the first DNS question QNAME and returns (lowercaseDomain, offsetAfterQClass).
     */
    fun parseQuestionDomain(dnsPayload: ByteArray): Pair<String, Int>? {
        if (dnsPayload.size < DNS_HEADER_LEN + 5) return null
        var pos = DNS_HEADER_LEN
        val labels = mutableListOf<String>()

        while (pos < dnsPayload.size) {
            val labelLen = dnsPayload[pos].toInt() and 0xFF
            if (labelLen == 0) {
                pos += 1
                break
            }
            // Reject compression pointers / invalid lengths in a standard query question.
            if ((labelLen and 0xC0) != 0 || labelLen > 63 || pos + 1 + labelLen > dnsPayload.size) {
                return null
            }
            val label = String(dnsPayload, pos + 1, labelLen, Charsets.US_ASCII)
            labels.add(label)
            pos += 1 + labelLen
        }

        // Need 4 more bytes for QTYPE (2) + QCLASS (2).
        if (labels.isEmpty() || pos + 4 > dnsPayload.size) return null
        return labels.joinToString(".").lowercase(Locale.ROOT) to (pos + 4)
    }

    /**
     * Builds an NXDOMAIN DNS reply packet wrapped in IPv4 + UDP so A, AAAA, HTTPS, and SVCB
     * queries for blocked domains fail immediately across all browsers and apps.
     */
    fun buildBlockedDnsResponse(query: ParsedDnsQuery): ByteArray {
        val questionLen = (query.questionEndOffset - DNS_HEADER_LEN)
            .coerceIn(0, query.dnsPayload.size - DNS_HEADER_LEN)
        val dnsReply = ByteArray(DNS_HEADER_LEN + questionLen)

        // Transaction ID
        dnsReply[0] = query.dnsPayload[0]
        dnsReply[1] = query.dnsPayload[1]
        // Flags: QR=1 (response), RD=1, RA=1, RCODE=3 (NXDOMAIN)
        dnsReply[2] = 0x81.toByte()
        dnsReply[3] = 0x83.toByte()
        // QDCOUNT = 1
        dnsReply[4] = 0x00
        dnsReply[5] = 0x01
        // ANCOUNT/NSCOUNT/ARCOUNT = 0 (already zeroed)

        if (questionLen > 0) {
            System.arraycopy(query.dnsPayload, DNS_HEADER_LEN, dnsReply, DNS_HEADER_LEN, questionLen)
        }
        return wrapUdpIpv4Response(query, dnsReply)
    }

    /**
     * Wraps an upstream DNS UDP reply inside an IPv4 + UDP packet addressed back to the requester.
     */
    fun wrapUdpIpv4Response(query: ParsedDnsQuery, dnsReply: ByteArray): ByteArray {
        val ipHeaderLen = 20
        val udpHeaderLen = 8
        val totalLen = ipHeaderLen + udpHeaderLen + dnsReply.size
        val out = ByteArray(totalLen)

        // IPv4 header
        out[0] = 0x45.toByte() // Version 4, IHL 5 (20 bytes)
        out[1] = 0x00
        writeU16(out, 2, totalLen)
        out[4] = 0x00
        out[5] = 0x00
        out[6] = 0x40.toByte() // Don't Fragment
        out[7] = 0x00
        out[8] = 64.toByte()   // TTL
        out[9] = IPV4_PROTOCOL_UDP.toByte()
        // Checksum placeholder at 10..11
        System.arraycopy(query.dstIp, 0, out, 12, 4)
        System.arraycopy(query.srcIp, 0, out, 16, 4)
        writeU16(out, 10, computeIpv4Checksum(out, ipHeaderLen))

        // UDP header (checksum 0 is valid for IPv4 per RFC 768)
        writeU16(out, ipHeaderLen, query.dstPort)
        writeU16(out, ipHeaderLen + 2, query.srcPort)
        writeU16(out, ipHeaderLen + 4, udpHeaderLen + dnsReply.size)
        out[ipHeaderLen + 6] = 0x00
        out[ipHeaderLen + 7] = 0x00

        System.arraycopy(dnsReply, 0, out, ipHeaderLen + udpHeaderLen, dnsReply.size)
        return out
    }

    internal fun computeIpv4Checksum(header: ByteArray, length: Int): Int {
        var sum = 0
        var i = 0
        while (i < length) {
            if (i == 10) {
                i += 2
                continue
            }
            val word = ((header[i].toInt() and 0xFF) shl 8) or (header[i + 1].toInt() and 0xFF)
            sum += word
            if ((sum and 0xFFFF0000.toInt()) != 0) {
                sum = (sum and 0xFFFF) + (sum ushr 16)
            }
            i += 2
        }
        while ((sum ushr 16) != 0) {
            sum = (sum and 0xFFFF) + (sum ushr 16)
        }
        return sum.inv() and 0xFFFF
    }

    private fun readU16(buf: ByteArray, offset: Int): Int =
        ((buf[offset].toInt() and 0xFF) shl 8) or (buf[offset + 1].toInt() and 0xFF)

    private fun writeU16(buf: ByteArray, offset: Int, value: Int) {
        buf[offset] = ((value ushr 8) and 0xFF).toByte()
        buf[offset + 1] = (value and 0xFF).toByte()
    }
}
