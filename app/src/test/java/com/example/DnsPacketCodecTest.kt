package com.example

import com.example.blocker.AdultContentFilter
import com.example.blocker.DnsPacketCodec
import com.example.blocker.WebBlockReason
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

class DnsPacketCodecTest {

    private fun buildIpv4UdpDnsQuery(
        domain: String,
        srcIp: ByteArray = byteArrayOf(10, 8, 0, 2),
        dstIp: ByteArray = byteArrayOf(10, 8, 0, 1),
        srcPort: Int = 54321,
        dstPort: Int = 53,
        protocol: Int = 17,
        txId: Int = 0x1234,
        qType: Int = 1
    ): ByteArray {
        val dns = ByteArrayOutputStream().apply {
            // Header (12 bytes)
            write((txId ushr 8) and 0xFF)
            write(txId and 0xFF)
            write(0x01); write(0x00) // RD=1
            write(0x00); write(0x01) // QDCOUNT=1
            write(0x00); write(0x00) // ANCOUNT=0
            write(0x00); write(0x00) // NSCOUNT=0
            write(0x00); write(0x00) // ARCOUNT=0
            // QNAME
            domain.split('.').forEach { label ->
                write(label.length)
                write(label.toByteArray(Charsets.US_ASCII))
            }
            write(0x00)
            // QTYPE & QCLASS (IN = 1)
            write((qType ushr 8) and 0xFF); write(qType and 0xFF)
            write(0x00); write(0x01)
        }.toByteArray()

        val ipLen = 20
        val udpLen = 8 + dns.size
        val totalLen = ipLen + udpLen
        val packet = ByteArray(totalLen)
        packet[0] = 0x45.toByte()
        packet[2] = ((totalLen ushr 8) and 0xFF).toByte()
        packet[3] = (totalLen and 0xFF).toByte()
        packet[8] = 64
        packet[9] = protocol.toByte()
        System.arraycopy(srcIp, 0, packet, 12, 4)
        System.arraycopy(dstIp, 0, packet, 16, 4)

        packet[20] = ((srcPort ushr 8) and 0xFF).toByte()
        packet[21] = (srcPort and 0xFF).toByte()
        packet[22] = ((dstPort ushr 8) and 0xFF).toByte()
        packet[23] = (dstPort and 0xFF).toByte()
        packet[24] = ((udpLen ushr 8) and 0xFF).toByte()
        packet[25] = (udpLen and 0xFF).toByte()
        System.arraycopy(dns, 0, packet, 28, dns.size)
        return packet
    }

    @Test
    fun parseIpv4DnsQuery_extractsDomainAndPorts() {
        val raw = buildIpv4UdpDnsQuery(domain = "www.Example.COM", srcPort = 41234, qType = 28)
        val parsed = DnsPacketCodec.parseIpv4DnsQuery(raw, raw.size)
        assertNotNull(parsed)
        assertEquals("www.example.com", parsed!!.domain)
        assertEquals(41234, parsed.srcPort)
        assertEquals(53, parsed.dstPort)
        assertEquals(28, parsed.qType)
    }

    @Test
    fun parseIpv4DnsQuery_rejectsNonUdpNon53AndShortPackets() {
        val tcpPacket = buildIpv4UdpDnsQuery(domain = "example.com", protocol = 6)
        assertNull(DnsPacketCodec.parseIpv4DnsQuery(tcpPacket, tcpPacket.size))

        val wrongPort = buildIpv4UdpDnsQuery(domain = "example.com", dstPort = 443)
        assertNull(DnsPacketCodec.parseIpv4DnsQuery(wrongPort, wrongPort.size))

        assertNull(DnsPacketCodec.parseIpv4DnsQuery(ByteArray(16), 16))
        assertNull(DnsPacketCodec.parseIpv4DnsQuery(ByteArray(40), 50))
    }

    @Test
    fun buildBlockedDnsResponse_returnsNxDomainWithValidIpHeaderAndSwappedEndpoints() {
        val raw = buildIpv4UdpDnsQuery(
            domain = "pornhub.com",
            srcIp = byteArrayOf(10, 8, 0, 2),
            dstIp = byteArrayOf(10, 8, 0, 1),
            srcPort = 51000,
            txId = 0xBEEF
        )
        val query = DnsPacketCodec.parseIpv4DnsQuery(raw, raw.size)!!
        val reply = DnsPacketCodec.buildBlockedDnsResponse(query)

        // Swapped IPs: src=10.8.0.1, dst=10.8.0.2
        assertEquals(10, reply[12].toInt() and 0xFF)
        assertEquals(1, reply[15].toInt() and 0xFF)
        assertEquals(10, reply[16].toInt() and 0xFF)
        assertEquals(2, reply[19].toInt() and 0xFF)

        // Check IPv4 checksum verifies cleanly (sum over header including checksum == 0xFFFF)
        val headerChecksum = DnsPacketCodec.computeIpv4Checksum(reply, 20)
        val storedChecksum = ((reply[10].toInt() and 0xFF) shl 8) or (reply[11].toInt() and 0xFF)
        assertEquals(headerChecksum, storedChecksum)

        // Swapped UDP ports: src=53, dst=51000
        val outSrcPort = ((reply[20].toInt() and 0xFF) shl 8) or (reply[21].toInt() and 0xFF)
        val outDstPort = ((reply[22].toInt() and 0xFF) shl 8) or (reply[23].toInt() and 0xFF)
        assertEquals(53, outSrcPort)
        assertEquals(51000, outDstPort)

        // DNS transaction ID & NXDOMAIN flags (0x8183)
        assertEquals(0xBE, reply[28].toInt() and 0xFF)
        assertEquals(0xEF, reply[29].toInt() and 0xFF)
        assertEquals(0x81, reply[30].toInt() and 0xFF)
        assertEquals(0x83, reply[31].toInt() and 0xFF)
    }

    @Test
    fun evaluateDomain_blocksAdultCustomAndAllowsAcademicDomains() {
        val adult = AdultContentFilter.evaluateDomain(
            domain = "m.pornhub.com",
            adultFilterEnabled = true,
            customBlockedSites = emptySet(),
            customBlockedKeywords = emptySet()
        )
        assertEquals(WebBlockReason.ADULT_CONTENT, adult?.reason)

        val tld = AdultContentFilter.evaluateDomain(
            domain = "videos.xxx",
            adultFilterEnabled = true,
            customBlockedSites = emptySet(),
            customBlockedKeywords = emptySet()
        )
        assertEquals(WebBlockReason.ADULT_CONTENT, tld?.reason)

        val customSite = AdultContentFilter.evaluateDomain(
            domain = "old.reddit.com",
            adultFilterEnabled = true,
            customBlockedSites = setOf("reddit.com"),
            customBlockedKeywords = emptySet()
        )
        assertEquals(WebBlockReason.CUSTOM_SITE, customSite?.reason)

        val customKeyword = AdultContentFilter.evaluateDomain(
            domain = "shorts-feed.example.org",
            adultFilterEnabled = true,
            customBlockedSites = emptySet(),
            customBlockedKeywords = setOf("shorts")
        )
        assertEquals(WebBlockReason.CUSTOM_KEYWORD, customKeyword?.reason)

        assertNull(
            AdultContentFilter.evaluateDomain(
                domain = "www.khanacademy.org",
                adultFilterEnabled = true,
                customBlockedSites = setOf("reddit.com"),
                customBlockedKeywords = setOf("shorts")
            )
        )
        assertNull(
            AdultContentFilter.evaluateDomain(
                domain = "essex.ac.uk",
                adultFilterEnabled = true,
                customBlockedSites = emptySet(),
                customBlockedKeywords = emptySet()
            )
        )
        assertTrue(
            AdultContentFilter.evaluateDomain(
                domain = "localhost",
                adultFilterEnabled = true,
                customBlockedSites = setOf("localhost"),
                customBlockedKeywords = emptySet()
            ) == null
        )
    }
}
