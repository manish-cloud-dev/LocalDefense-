package com.example.localfirewall

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExitToApp
import androidx.compose.material.icons.filled.Security
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.localfirewall.data.FirewallStorage
import com.example.localfirewall.scanner.AppScanner
import com.example.localfirewall.scanner.InstalledAppInfo
import com.example.localfirewall.state.TrafficMonitorState
import com.example.localfirewall.ui.AppsFirewallTab
import com.example.localfirewall.ui.LiveTrafficLogTab
import com.example.localfirewall.vpn.LocalFirewallVpnService
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)

        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                FirewallAppScreen(onQuitApp = {
                    stopService(Intent(this, LocalFirewallVpnService::class.java))
                    finishAndRemoveTask()
                })
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FirewallAppScreen(onQuitApp: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val storage = remember { FirewallStorage(context) }
    val scanner = remember { AppScanner(context) }

    val isVpnRunning by TrafficMonitorState.isVpnRunning.collectAsStateWithLifecycle()
    val packetLogs by TrafficMonitorState.packetLogs.collectAsStateWithLifecycle()
    val blockedPackages by storage.blockedPackagesFlow.collectAsStateWithLifecycle(initialValue = emptySet())

    var includeSystemApps by remember { mutableStateOf(false) }
    var installedApps by remember { mutableStateOf<List<InstalledAppInfo>>(emptyList()) }
    var selectedTab by remember { mutableIntStateOf(0) }

    LaunchedEffect(includeSystemApps) {
        installedApps = scanner.getInstalledApps(includeSystemApps)
    }

    val notificationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    val vpnConsentLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            sendVpnAction(context, LocalFirewallVpnService.ACTION_START)
        }
    }

    fun toggleMasterFirewall(enable: Boolean) {
        if (enable) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
            val prepareIntent = VpnService.prepare(context)
            if (prepareIntent != null) {
                vpnConsentLauncher.launch(prepareIntent)
            } else {
                sendVpnAction(context, LocalFirewallVpnService.ACTION_START)
            }
        } else {
            sendVpnAction(context, LocalFirewallVpnService.ACTION_STOP)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Security, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Local Firewall 16", fontWeight = FontWeight.Bold)
                    }
                },
                actions = {
                    IconButton(onClick = onQuitApp) {
                        Icon(Icons.Default.ExitToApp, contentDescription = "Quit App")
                    }
                }
            )
        }
    ) { padding ->
        Column(modifier = Modifier.padding(padding).fillMaxSize()) {
            Card(
                modifier = Modifier.fillMaxWidth().padding(16.dp),
                colors = CardDefaults.cardColors(
                    containerColor = if (isVpnRunning)
                        MaterialTheme.colorScheme.primaryContainer
                    else MaterialTheme.colorScheme.surfaceVariant
                )
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Text(
                            text = if (isVpnRunning) "Firewall Active" else "Firewall Disabled",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "${blockedPackages.size} apps blocked",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    Switch(checked = isVpnRunning, onCheckedChange = ::toggleMasterFirewall)
                }
            }

            TabRow(selectedTabIndex = selectedTab) {
                Tab(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    text = { Text("Per-App Rules") }
                )
                Tab(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    text = { Text("Live Traffic Log") }
                )
            }

            when (selectedTab) {
                0 -> AppsFirewallTab(
                    apps = installedApps,
                    blockedPackages = blockedPackages,
                    includeSystemApps = includeSystemApps,
                    onToggleSystemApps = { includeSystemApps = it },
                    onTogglePackage = { pkg, blocked ->
                        scope.launch {
                            storage.togglePackageBlocked(pkg, blocked)
                            if (isVpnRunning) {
                                sendVpnAction(context, LocalFirewallVpnService.ACTION_RELOAD)
                            }
                        }
                    }
                )
                1 -> LiveTrafficLogTab(
                    logs = packetLogs,
                    onClearLogs = { TrafficMonitorState.clearLogs() }
                )
            }
        }
    }
}

private fun sendVpnAction(context: android.content.Context, action: String) {
    val intent = Intent(context, LocalFirewallVpnService::class.java).apply {
        this.action = action
    }
    if (action == LocalFirewallVpnService.ACTION_STOP) {
        context.startService(intent)
    } else {
        ContextCompat.startForegroundService(context, intent)
    }
}
