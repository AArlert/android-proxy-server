package com.hect0x7.proxy

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.content.ContextCompat
import com.hect0x7.proxy.core.ProxyConfig
import com.hect0x7.proxy.core.ProxyServerController
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.isActive
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

class ProxyService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val controller = ProxyServerController()
    private val requests = ProxyRequests()
    private val transferRate = MutableStateFlow(TransferRate())
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        scope.launch {
            combine(controller.stats, controller.config, transferRate) { stats, config, rate ->
                Triple(stats, config, rate)
            }.collect { (stats, config, rate) -> session.publish(stats, config, rate) }
        }
        scope.launch {
            var previousReceived = 0L
            var previousSent = 0L
            var previousSampleTime = SystemClock.elapsedRealtime()
            while (isActive) {
                delay(TRANSFER_RATE_INTERVAL_MILLIS)
                val stats = controller.stats.value
                val sampleTime = SystemClock.elapsedRealtime()
                val elapsedMillis = (sampleTime - previousSampleTime).coerceAtLeast(1)
                transferRate.value = if (stats.running) {
                    TransferRate(
                        received = ratePerSecond(stats.receivedBytes - previousReceived, elapsedMillis),
                        sent = ratePerSecond(stats.sentBytes - previousSent, elapsedMillis),
                    )
                } else {
                    TransferRate()
                }
                previousReceived = stats.receivedBytes
                previousSent = stats.sentBytes
                previousSampleTime = sampleTime
            }
        }
        scope.launch {
            requests.pending.collect { request -> reconcile(request) }
        }
        scope.launch {
            wifiChanges()
                .catch { session.appendLog("Wi-Fi monitoring unavailable") }
                .collect { requests.wifiChanged() }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val settings = ProxyPreferences(this).read()
        startForeground(NOTIFICATION_ID, buildNotification(settings))
        requests.submit(startId, settings)
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        try {
            runBlocking(Dispatchers.IO) {
                // Unregister callbacks and drain publishers before clearing the shared UI state.
                scope.coroutineContext.job.cancelAndJoin()
                controller.stop()
            }
        } finally {
            releaseWakeLock()
            session.clear()
            super.onDestroy()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private suspend fun reconcile(request: SettingsRequest) {
        if (!requests.isCurrent(request)) return
        val settings = request.settings
        if (!settings.enabled) {
            controller.stop()
            releaseWakeLock()
            transferRate.value = TransferRate()
            session.clear()
            if (requests.isCurrent(request) && stopSelfResult(request.startId)) {
                stopForeground(STOP_FOREGROUND_REMOVE)
            }
            return
        }

        val config = ProxyConfig(
            httpEnabled = settings.httpEnabled,
            httpPort = settings.httpPort,
            socksEnabled = settings.socksEnabled,
            socksPort = settings.socksPort,
            clientAllowlist = settings.clientAllowlist,
        )
        try {
            controller.reconfigure(config, verifyListeners = request.networkRevision > 0)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // The controller publishes the failure to the session. A new request supersedes this retry.
            releaseWakeLock()
            if (requests.isCurrent(request)) scope.launch { requests.retry(request) }
            return
        }
        if (!requests.isCurrent(request)) return
        acquireWakeLock()
        val listeners = buildList {
            if (config.httpEnabled) add("HTTP:${config.httpPort}")
            if (config.socksEnabled) add("SOCKS:${config.socksPort}")
        }.joinToString("  ")
        val reason = when {
            request.attempt > 0 -> "Recovered"
            request.networkRevision > 0 -> "Wi-Fi · Verified"
            else -> "Verified listening on"
        }
        session.appendLog("$reason $listeners")
    }

    private fun acquireWakeLock() {
        val lock = wakeLock ?: getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "$packageName:proxy-service")
            .apply { setReferenceCounted(false) }
            .also { wakeLock = it }
        if (!lock.isHeld) lock.acquire()
    }

    private fun releaseWakeLock() {
        wakeLock?.takeIf { it.isHeld }?.release()
        wakeLock = null
    }

    private fun ratePerSecond(byteDelta: Long, elapsedMillis: Long): Long =
        byteDelta.coerceAtLeast(0) * 1_000L / elapsedMillis

    private fun createNotificationChannel() {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "HTTP and SOCKS proxy status"
                setShowBadge(false)
            },
        )
    }

    private fun buildNotification(settings: ProxySettings): Notification {
        val details = buildList {
            if (settings.httpEnabled) add("HTTP ${settings.httpPort}")
            if (settings.socksEnabled) add("SOCKS ${settings.socksPort}")
        }.joinToString("  |  ").ifEmpty { "Stopping proxy listeners" }
        val openApp = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_proxy)
            .setContentTitle(getString(R.string.notification_title))
            .setContentText(details)
            .setContentIntent(openApp)
            .setOngoing(true)
            .setCategory(Notification.CATEGORY_SERVICE)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "proxy_service"
        private const val NOTIFICATION_ID = 71
        private const val TRANSFER_RATE_INTERVAL_MILLIS = 1_000L
        private val session = ProxySession()
        val runtime: StateFlow<RuntimeSnapshot> = session.runtime

        fun applySettings(context: Context) {
            ContextCompat.startForegroundService(context, Intent(context, ProxyService::class.java))
        }
    }
}
