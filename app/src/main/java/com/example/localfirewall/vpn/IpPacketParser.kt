package com.example.localfirewall.vpn

import java.net.InetAddress

data class ParsedIpPacket(
    val protocol: String,
    val destinationIp: String,
    val destinationPort: Int
)

object IpPacketParser {
    private const val PROTOCOL_ICMP = 1
    private const val PROTOCOL_TCP = 6
    private const val PROTOCOL_UDP = 17
    private const val PROTOCOL_ICMPV6 = 58

    fun parse(buffer: ByteArray, length: Int): ParsedIpPacket? {
        if (length < 20) return null

        val version = (buffer[0].toInt() shr 4) and 0x0F
        return when (version) {
            4 -> parseIpv4(buffer, length)
            6 -> parseIpv6(buffer, length)
            else -> null
        }
    }

    private fun parseIpv4(buffer: ByteArray, length: Int): ParsedIpPacket? {
        val ihlBytes = (buffer[0].toInt() and 0x0F) * 4
        if (ihlBytes < 20 || length < ihlBytes) return null

        val protocolNum = buffer[9].toInt() and 0xFF
        val destIp = "${buffer[16].toInt() and 0xFF}." +
            "${buffer[17].toInt() and 0xFF}." +
            "${buffer[18].toInt() and 0xFF}." +
            "${buffer[19].toInt() and 0xFF}"

        val destPort = extractDestPort(buffer, length, ihlBytes, protocolNum)

        return ParsedIpPacket(
            protocol = protocolLabel(protocolNum, isIpv6 = false),
            destinationIp = destIp,
            destinationPort = destPort
        )
    }

    private fun parseIpv6(buffer: ByteArray, length: Int): ParsedIpPacket? {
        val ipv6HeaderLen = 40
        if (length < ipv6HeaderLen) return null

        val nextHeader = buffer[6].toInt() and 0xFF
        val destBytes = buffer.copyOfRange(24, 40)
        val destIp = runCatching {
            InetAddress.getByAddress(destBytes).hostAddress ?: "unknown-ipv6"
        }.getOrDefault("unknown-ipv6")

        val destPort = extractDestPort(buffer, length, ipv6HeaderLen, nextHeader)

        return ParsedIpPacket(
            protocol = protocolLabel(nextHeader, isIpv6 = true),
            destinationIp = destIp,
            destinationPort = destPort
        )
    }

    private fun protocolLabel(proto: Int, isIpv6: Boolean): String {
        val prefix = if (isIpv6) "IPv6-" else ""
        return when (proto) {
            PROTOCOL_TCP -> "${prefix}TCP"
            PROTOCOL_UDP -> "${prefix}UDP"
            PROTOCOL_ICMP -> "ICMP"
            PROTOCOL_ICMPV6 -> "ICMPv6"
            else -> "${prefix}PROTO($proto)"
        }
    }

    private fun extractDestPort(
        buffer: ByteArray,
        length: Int,
        payloadOffset: Int,
        protocolNum: Int
    ): Int {
        return if (
            (protocolNum == PROTOCOL_TCP || protocolNum == PROTOCOL_UDP) &&
            length >= payloadOffset + 4
        ) {
            ((buffer[payloadOffset + 2].toInt() and 0xFF) shl 8) or
                (buffer[payloadOffset + 3].toInt() and 0xFF)
        } else {
            0
        }
    }
}
