package com.hect0x7.proxy

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private lateinit var preferences: ProxyPreferences
    private var settings by mutableStateOf(ProxySettings())
    private var addresses by mutableStateOf(emptyList<String>())
    private var batteryOptimizationIgnored by mutableStateOf(true)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT))
        preferences = ProxyPreferences(this)
        settings = preferences.read()
        addresses = localIpv4Addresses()
        refreshBatteryOptimizationState()
        requestRuntimePermissions()

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                wifiChanges()
                    .catch { /* onResume still refreshes addresses if callbacks are unavailable. */ }
                    .collect { addresses = localIpv4Addresses() }
            }
        }

        if (settings.enabled) {
            ProxyService.applySettings(this)
        }

        setContent {
            val runtime by ProxyService.runtime.collectAsState()
            ProxyTheme {
                ProxyScreen(
                    settings = settings,
                    runtime = runtime,
                    addresses = addresses,
                    batteryOptimizationIgnored = batteryOptimizationIgnored,
                    onSettingsChanged = ::updateSettings,
                    onRequestBatteryOptimizationExemption = ::requestBatteryOptimizationExemption,
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        addresses = localIpv4Addresses()
        refreshBatteryOptimizationState()
    }

    private fun updateSettings(updated: ProxySettings) {
        if (updated == settings) return
        val needsServiceUpdate = settings.enabled || updated.enabled
        settings = updated
        preferences.write(updated)
        if (needsServiceUpdate) ProxyService.applySettings(this)
    }

    private fun refreshBatteryOptimizationState() {
        batteryOptimizationIgnored = Build.VERSION.SDK_INT < Build.VERSION_CODES.M ||
            getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)
    }

    private fun requestBatteryOptimizationExemption() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M || batteryOptimizationIgnored) return
        val request = Intent(
            Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
            Uri.parse("package:$packageName"),
        )
        runCatching { startActivity(request) }
            .onFailure { startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
    }

    private fun requestRuntimePermissions() {
        val missing = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        if (missing.isNotEmpty()) requestPermissions(missing.toTypedArray(), REQUEST_PERMISSIONS)
    }

    private companion object {
        const val REQUEST_PERMISSIONS = 100
    }
}
