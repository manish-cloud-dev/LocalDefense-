package com.example.localfirewall.vpn

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.core.app.NotificationCompat
import com.example.localfirewall.MainActivity
import com.example.localfirewall.R
import com.example.localfirewall.data.FirewallStorage
import com.example.localfirewall.state.TrafficMonitorState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.FileInputStream
import java.net.InetAddress

class LocalFirewallVpnService : VpnService() {

    companion object {
        const val ACTION_START = "com.example.localfirewall.ACTION_START"
        const val ACTION_RELOAD = "com.example.localfirewall.ACTION_RELOAD"
        const val ACTION_STOP = "com.example.localfirewall.ACTION_STOP"
        private const val CHANNEL_ID = "local_firewall_vpn_channel"
        private const val NOTIFICATION_ID = 1001
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var vpnInterface: ParcelFileDescriptor? = null
    private var packetReaderJob: Job? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopFirewall()
                return START_NOT_STICKY
            }
            ACTION_START, ACTION_RELOAD, null -> {
                promoteToForeground()
                serviceScope.launch {
                    configureAndStartTunnel()
                }
            }
        }
        return START_STICKY
    }

    private fun promoteToForeground() {
        createNotificationChannel()
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val notification: Notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Local Firewall Active")
            .setContentText("Monitoring and filtering blocked app traffic")
            .setSmallIcon(R.drawable.ic_firewall_logo)
            .setContentIntent(openAppIntent)
            .setOngoing(true)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

        private suspend fun configureAndStartTunnel() {
        packetReaderJob?.cancel()
        vpnInterface?.close()
        vpnInterface = null

        val blockedApps = FirewallStorage(applicationContext).getBlockedPackagesSnapshot()

        // IPv4 sinkhole interface & default route (no CIDR strings)
        val ipv4Address = InetAddress.getByAddress(byteArrayOf(10, 0, 0, 2))
        val ipv4DefaultRoute = InetAddress.getByAddress(byteArrayOf(0, 0, 0, 0))

        // IPv6 sinkhole interface (fd00::2) & default route (::) (no CIDR strings)
        val ipv6Address = InetAddress.getByAddress(
            byteArrayOf(0xfd.toByte(), 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 2)
        )
        val ipv6DefaultRoute = InetAddress.getByAddress(ByteArray(16))

        val builder = Builder()
            .setSession("LocalFirewall16")
            .setMtu(1500)
            .addAddress(ipv4Address, 32)
            .addRoute(ipv4DefaultRoute, 0)
            .addAddress(ipv6Address, 128)
            .addRoute(ipv6DefaultRoute, 0)
            .setBlocking(true)

        if (blockedApps.isEmpty()) {
            // Route only self so no external apps are affected when blocklist is empty
            runCatching { builder.addAllowedApplication(packageName) }
        } else {
            blockedApps.forEach { pkg ->
                runCatching { builder.addAllowedApplication(pkg) }
            }
        }

        val established = builder.establish() ?: run {
            TrafficMonitorState.setVpnRunning(false)
            stopSelf()
            return
        }

        vpnInterface = established
        TrafficMonitorState.setVpnRunning(true)

        packetReaderJob = serviceScope.launch {
            val inputStream = FileInputStream(established.fileDescriptor)
            val packetBuffer = ByteArray(32767)
            while (isActive) {
                val bytesRead = runCatching { inputStream.read(packetBuffer) }.getOrDefault(-1)
                if (bytesRead > 0) {
                    Ipv4PacketParser.parse(packetBuffer, bytesRead)?.let { parsed ->
                        TrafficMonitorState.recordBlockedPacket(
                            protocol = parsed.protocol,
                            destIp = parsed.destinationIp,
                            destPort = parsed.destinationPort
                        )
                    }
                } else if (bytesRead < 0) {
                    break
                }
            }
        }
    }


    private fun stopFirewall() {
        packetReaderJob?.cancel()
        vpnInterface?.close()
        vpnInterface = null
        TrafficMonitorState.setVpnRunning(false)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Local Firewall VPN",
            NotificationManager.IMPORTANCE_LOW
        )
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    override fun onRevoke() {
        stopFirewall()
        super.onRevoke()
    }

    override fun onDestroy() {
        packetReaderJob?.cancel()
        vpnInterface?.close()
        TrafficMonitorState.setVpnRunning(false)
        serviceScope.cancel()
        super.onDestroy()
    }
}
