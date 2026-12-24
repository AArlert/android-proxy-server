package com.hect0x7.proxy

import com.hect0x7.proxy.core.ProxyConfig
import com.hect0x7.proxy.core.ProxyStats
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

internal data class TransferRate(val received: Long = 0, val sent: Long = 0)

/** Keep one copy of the session log. Concurrent stats and log updates must not overwrite each other. */
internal class ProxySession {
    private val state = MutableStateFlow(RuntimeSnapshot())
    val runtime = state.asStateFlow()

    fun publish(stats: ProxyStats, config: ProxyConfig?, rate: TransferRate) {
        state.update { previous ->
            val snapshot = RuntimeSnapshot(
                running = stats.running,
                httpRunning = stats.running && config?.httpEnabled == true,
                socksRunning = stats.running && config?.socksEnabled == true,
                bytesReceived = stats.receivedBytes,
                bytesSent = stats.sentBytes,
                receiveBytesPerSecond = if (stats.running) rate.received else 0,
                sendBytesPerSecond = if (stats.running) rate.sent else 0,
                activeConnections = stats.activeConnections,
                totalConnections = stats.totalConnections,
                lastError = stats.lastError,
                log = previous.log,
            )
            val error = stats.lastError
            if (error != null && error != previous.lastError) snapshot.withLog("Error: $error") else snapshot
        }
    }

    fun appendLog(message: String) = state.update { it.withLog(message) }

    fun clear() {
        state.value = RuntimeSnapshot()
    }

    private fun RuntimeSnapshot.withLog(message: String): RuntimeSnapshot {
        val line = "${LocalTime.now().format(TIME_FORMAT)}  $message"
        return copy(log = (log + line).takeLast(MAX_LOG_LINES))
    }

    private companion object {
        const val MAX_LOG_LINES = 40
        val TIME_FORMAT = DateTimeFormatter.ofPattern("HH:mm:ss")
    }
}
