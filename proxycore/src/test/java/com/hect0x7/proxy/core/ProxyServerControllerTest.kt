package com.hect0x7.proxy.core

import java.net.ServerSocket
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

class ProxyServerControllerTest {
  @Test
  fun initialStateIsStopped() {
    val controller = ProxyServerController()

    assertEquals(null, controller.config.value)
    assertEquals(
        ProxyStats(
            running = false,
            activeConnections = 0,
            totalConnections = 0,
            sentBytes = 0,
            receivedBytes = 0,
            lastError = null,
        ),
        controller.stats.value,
    )
  }

  @Test
  fun occupiedSocksPortReportsProtocolAndPort() = runBlocking {
    ServerSocket(0).use { occupiedSocket ->
      val controller = ProxyServerController()
      val error = assertFailsWith<IllegalStateException> {
        controller.start(
            ProxyConfig(
                httpEnabled = false,
                socksEnabled = true,
                socksPort = occupiedSocket.localPort,
            )
        )
      }

      assertContains(error.message.orEmpty(), "SOCKS port ${occupiedSocket.localPort}")
      assertContains(error.message.orEmpty(), "already in use")
      assertEquals(null, controller.config.value)
    }
  }

  @Test
  fun networkVerificationPreservesHealthyListenersEvenWhenAllClientsAreDenied() = runBlocking {
    val config = ServerSocket(0).use { http ->
      ServerSocket(0).use { socks ->
        ProxyConfig(true, http.localPort, true, socks.localPort, ClientAllowlist.DENY_ALL)
      }
    }
    val controller = ProxyServerController()
    try {
      controller.start(config)
      controller.reconfigure(config.copy(), verifyListeners = true)
      assertSame(config, controller.config.value)
      assertTrue(controller.stats.value.running)
      assertEquals(0, controller.stats.value.totalConnections)
      assertEquals(null, controller.stats.value.lastError)
      val restricted = config.copy(clientAllowlist = ClientAllowlist.parse("192.0.2.14"))
      controller.reconfigure(restricted)
      assertEquals(restricted, controller.config.value)
    } finally {
      controller.stop()
    }
  }

  @Test
  fun networkRecoveryCanRebindAfterPortBecomesAvailable() = runBlocking {
    val controller = ProxyServerController()
    try {
      val config = ServerSocket(0).use { occupied ->
        val requested = ProxyConfig(true, occupied.localPort, false)
        assertFailsWith<IllegalStateException> { controller.start(requested) }
        requested
      }
      controller.reconfigure(config, verifyListeners = true)
      assertEquals(config, controller.config.value)
      assertTrue(controller.stats.value.running)
      assertEquals(null, controller.stats.value.lastError)
    } finally {
      controller.stop()
    }
  }

  @Test
  fun successfulStartPassesListenerSelfTestWithoutRecordingAConnection() = runBlocking {
    val port = ServerSocket(0).use { it.localPort }
    val controller = ProxyServerController()

    try {
      controller.start(ProxyConfig(httpEnabled = false, socksEnabled = true, socksPort = port))

      assertTrue(controller.stats.value.running)
      assertEquals(0, controller.stats.value.activeConnections)
      assertEquals(0, controller.stats.value.totalConnections)
    } finally {
      controller.stop()
    }
  }
}
