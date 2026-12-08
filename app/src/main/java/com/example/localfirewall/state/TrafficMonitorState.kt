package com.example.localfirewall.state

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

data class BlockedPacketLog(
    val id: String = UUID.randomUUID().toString(),
    val timestamp: String,
    val protocol: String,
    val destinationIp: String,
    val destinationPort: Int
)

object TrafficMonitorState {
    private const val MAX_LOG_ENTRIES = 300

    private val _isVpnRunning = MutableStateFlow(false)
    val isVpnRunning: StateFlow<Boolean> = _isVpnRunning.asStateFlow()

    private val _packetLogs = MutableStateFlow<List<BlockedPacketLog>>(emptyList())
    val packetLogs: StateFlow<List<BlockedPacketLog>> = _packetLogs.asStateFlow()

    private val timeFormatter = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)

    fun setVpnRunning(running: Boolean) {
        _isVpnRunning.value = running
    }

    fun recordBlockedPacket(protocol: String, destIp: String, destPort: Int) {
        val entry = BlockedPacketLog(
            timestamp = timeFormatter.format(Date()),
            protocol = protocol,
            destinationIp = destIp,
            destinationPort = destPort
        )
        _packetLogs.update { current ->
            (listOf(entry) + current).take(MAX_LOG_ENTRIES)
        }
    }

    fun clearLogs() {
        _packetLogs.value = emptyList()
    }
}
