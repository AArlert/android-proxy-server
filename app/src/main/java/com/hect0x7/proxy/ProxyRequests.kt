package com.hect0x7.proxy

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.update

internal data class SettingsRequest(
    val startId: Int,
    val settings: ProxySettings,
    val networkRevision: Long = 0,
    val attempt: Int = 0,
)

/** Serialize reconfiguration and discard queued repairs when a newer command or network arrives. */
internal class ProxyRequests {
    private val latest = MutableStateFlow<SettingsRequest?>(null)
    val pending = latest.filterNotNull()

    fun submit(startId: Int, settings: ProxySettings) {
        latest.value = SettingsRequest(startId, settings)
    }

    fun wifiChanged() {
        latest.update { current ->
            if (current == null || !current.settings.enabled) current
            else current.copy(networkRevision = current.networkRevision + 1, attempt = 0)
        }
    }

    fun isCurrent(request: SettingsRequest): Boolean = latest.value == request

    suspend fun retry(request: SettingsRequest) {
        if (!request.settings.enabled || request.attempt >= RETRY_DELAYS.size) return
        delay(RETRY_DELAYS[request.attempt])
        latest.compareAndSet(request, request.copy(attempt = request.attempt + 1))
    }

    private companion object {
        val RETRY_DELAYS = longArrayOf(1_000, 3_000, 10_000)
    }
}
