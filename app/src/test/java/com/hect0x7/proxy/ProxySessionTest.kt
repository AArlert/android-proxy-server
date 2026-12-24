package com.hect0x7.proxy

import com.hect0x7.proxy.core.ClientAllowlist
import com.hect0x7.proxy.core.ProxyConfig
import com.hect0x7.proxy.core.ProxyStats
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProxySessionTest {
    @Test
    fun stopClearsLogLastErrorAndAllCountersBeforeNextSession() {
        val session = ProxySession()
        val config = ProxyConfig(httpEnabled = true, socksEnabled = false)
        val stats = ProxyStats(true, 1, 5, 10, 20, "Connection failed")
        session.appendLog("Listening")
        session.publish(stats, config, TransferRate(5, 4))
        session.publish(stats, config, TransferRate(6, 5))
        assertEquals(2, session.runtime.value.log.size)
        assertEquals("Connection failed", session.runtime.value.lastError)
        session.clear()
        assertEquals(RuntimeSnapshot(), session.runtime.value)
        session.publish(ProxyStats(true, 0, 0, 0, 0, null), config, TransferRate())
        assertTrue(session.runtime.value.log.isEmpty())
    }

    @Test
    fun enabledAllowlistFailsClosedOnMissingOrInvalidSavedRules() {
        assertNull(ProxySettings().clientAllowlist)
        val settings = ProxySettings(allowlistEnabled = true)
        assertEquals(ClientAllowlist.DENY_ALL, settings.clientAllowlist)
        assertEquals(ClientAllowlist.DENY_ALL, settings.copy(allowlistRules = "invalid").clientAllowlist)
        val valid = settings.copy(allowlistRules = "192.0.2.0/24")
        assertEquals(ClientAllowlist.parse("192.0.2.0/24"), valid.clientAllowlist)
        assertNull(valid.copy(allowlistEnabled = false).clientAllowlist)
    }
}
