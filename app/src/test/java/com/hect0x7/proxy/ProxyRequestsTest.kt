package com.hect0x7.proxy

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProxyRequestsTest {
    @Test
    fun wifiChangesRespectDisabledProxiesAndSupersedeRetries() = runTest {
        val requests = ProxyRequests()
        val settings = ProxySettings(httpEnabled = true, allowlistEnabled = true, allowlistRules = "192.0.2.4")
        requests.submit(1, settings)
        val first = requests.pending.first()
        val retry = launch(start = CoroutineStart.UNDISPATCHED) { requests.retry(first) }
        requests.wifiChanged()
        retry.join()
        val replacement = requests.pending.first()
        assertEquals(first.copy(networkRevision = 1), replacement)
        assertFalse(requests.isCurrent(first))

        val stale = launch(start = CoroutineStart.UNDISPATCHED) { requests.retry(replacement) }
        requests.submit(2, settings.copy(httpEnabled = false))
        val stopped = requests.pending.first()
        requests.wifiChanged()
        stale.join()
        assertTrue(requests.isCurrent(stopped))
        assertFalse(stopped.settings.enabled)
    }

    @Test
    fun automaticRetriesAreBoundedAndResetOnNetworkChange() = runTest {
        val requests = ProxyRequests()
        requests.submit(1, ProxySettings(socksEnabled = true))
        repeat(4) { requests.retry(requests.pending.first()) }
        val last = requests.pending.first()
        assertEquals(3, last.attempt)
        requests.wifiChanged()
        assertEquals(last.copy(networkRevision = 1, attempt = 0), requests.pending.first())
    }

    @Test
    fun editsReplaceThePendingConfigurationDuringRecovery() = runTest {
        val requests = ProxyRequests()
        val initial = ProxySettings(httpEnabled = true)
        requests.submit(1, initial)
        val old = requests.pending.first()
        val retry = launch(start = CoroutineStart.UNDISPATCHED) { requests.retry(old) }
        val edited = initial.copy(allowlistEnabled = true, allowlistRules = "198.51.100.0/24")
        requests.submit(2, edited)
        retry.join()
        assertEquals(SettingsRequest(2, edited), requests.pending.first())
    }
}
