package com.example.localfirewall.vpn

data class ParsedIpv4Packet(
    val protocol: String,
    val destinationIp: String,
    val destinationPort: Int
)

object Ipv4PacketParser {
    private const val PROTOCOL_ICMP = 1
    private const val PROTOCOL_TCP = 6
    private const val PROTOCOL_UDP = 17

    fun parse(buffer: ByteArray, length: Int): ParsedIpv4Packet? {
        if (length < 20) return null

        val version = (buffer[0].toInt() shr 4) and 0x0F
        if (version != 4) return null

        val ihlBytes = (buffer[0].toInt() and 0x0F) * 4
        if (ihlBytes < 20 || length < ihlBytes) return null

        val protocolNum = buffer[9].toInt() and 0xFF
        val protocolName = when (protocolNum) {
            PROTOCOL_TCP -> "TCP"
            PROTOCOL_UDP -> "UDP"
            PROTOCOL_ICMP -> "ICMP"
            else -> "OTHER($protocolNum)"
        }

        val destIp = "${buffer[16].toInt() and 0xFF}." +
            "${buffer[17].toInt() and 0xFF}." +
            "${buffer[18].toInt() and 0xFF}." +
            "${buffer[19].toInt() and 0xFF}"

        val destPort = if (
            (protocolNum == PROTOCOL_TCP || protocolNum == PROTOCOL_UDP) &&
            length >= ihlBytes + 4
        ) {
            ((buffer[ihlBytes + 2].toInt() and 0xFF) shl 8) or
                (buffer[ihlBytes + 3].toInt() and 0xFF)
        } else {
            0
        }

        return ParsedIpv4Packet(
            protocol = protocolName,
            destinationIp = destIp,
            destinationPort = destPort
        )
    }
}
