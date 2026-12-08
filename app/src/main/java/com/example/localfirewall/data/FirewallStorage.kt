package com.example.localfirewall.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.firewallDataStore by preferencesDataStore(name = "firewall_rules")

class FirewallStorage(private val context: Context) {
    private val blockedPackagesKey = stringSetPreferencesKey("blocked_packages")

    val blockedPackagesFlow: Flow<Set<String>> = context.firewallDataStore.data
        .map { prefs -> prefs[blockedPackagesKey] ?: emptySet() }

    suspend fun getBlockedPackagesSnapshot(): Set<String> {
        return blockedPackagesFlow.first()
    }

    suspend fun togglePackageBlocked(packageName: String, isBlocked: Boolean) {
        context.firewallDataStore.edit { prefs ->
            val current = prefs[blockedPackagesKey] ?: emptySet()
            prefs[blockedPackagesKey] = if (isBlocked) {
                current + packageName
            } else {
                current - packageName
            }
        }
    }
}
