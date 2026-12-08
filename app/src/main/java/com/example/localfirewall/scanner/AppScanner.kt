package com.example.localfirewall.scanner

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class InstalledAppInfo(
    val appName: String,
    val packageName: String,
    val icon: Drawable?,
    val isSystemApp: Boolean
)

class AppScanner(private val context: Context) {

    suspend fun getInstalledApps(includeSystemApps: Boolean): List<InstalledAppInfo> =
        withContext(Dispatchers.IO) {
            val pm = context.packageManager
            val selfPackage = context.packageName
            val packages = pm.getInstalledApplications(PackageManager.GET_META_DATA)

            packages.asSequence()
                .filter { it.packageName != selfPackage }
                .map { appInfo ->
                    val isSystem = (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0
                    InstalledAppInfo(
                        appName = pm.getApplicationLabel(appInfo).toString(),
                        packageName = appInfo.packageName,
                        icon = runCatching { pm.getApplicationIcon(appInfo) }.getOrNull(),
                        isSystemApp = isSystem
                    )
                }
                .filter { includeSystemApps || !it.isSystemApp }
                .sortedBy { it.appName.lowercase() }
                .toList()
        }
}
