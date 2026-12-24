package com.hect0x7.proxy.core

import com.hect0x7.proxy.core.internal.ProxyRuntime
import com.hect0x7.proxy.core.internal.StatsTracker
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Controls the lifecycle of the HTTP and SOCKS5 proxy listeners. */
public class ProxyServerController {
  private val lifecycleMutex = Mutex()
  private val statsTracker = StatsTracker()
  private val mutableConfig = MutableStateFlow<ProxyConfig?>(null)
  private var runtime: ProxyRuntime? = null

  public val stats: StateFlow<ProxyStats> = statsTracker.stats

  /** The active configuration, or null while stopped. */
  public val config: StateFlow<ProxyConfig?> = mutableConfig.asStateFlow()

  /** Starts all enabled listeners. Calling start while running is an error. */
  public suspend fun start(config: ProxyConfig): Unit =
      lifecycleMutex.withLock {
        check(runtime == null) { "Proxy server is already running" }
        startLocked(config)
      }

  /** On a network change, keep healthy wildcard listeners and repair failed ones under the same lock. */
  public suspend fun reconfigure(config: ProxyConfig, verifyListeners: Boolean = false): Unit =
      lifecycleMutex.withLock {
        val current = runtime
        if (current != null && mutableConfig.value == config) {
          if (!verifyListeners) return@withLock
          try {
            current.verifyListeners()
            return@withLock
          } catch (_: java.io.IOException) {
            // The loopback probe could not bind a local socket.
          } catch (_: IllegalStateException) {
            // A listener failed its acceptance probe. Replace the entire configuration below.
          }
        }
        stopLocked()
        startLocked(config)
      }

  /** Stops listeners and all active proxied connections. */
  public suspend fun stop(): Unit = lifecycleMutex.withLock { stopLocked() }

  private suspend fun startLocked(config: ProxyConfig) {
    val nextRuntime = ProxyRuntime(statsTracker, config)
    statsTracker.starting()
    try {
      nextRuntime.start()
      runtime = nextRuntime
      mutableConfig.value = config
      statsTracker.running()
    } catch (error: Throwable) {
      nextRuntime.stop()
      mutableConfig.value = null
      statsTracker.failed(error)
      throw error
    }
  }

  private suspend fun stopLocked() {
    val runningRuntime = runtime
    runtime = null
    mutableConfig.value = null
    try {
      runningRuntime?.stop()
    } finally {
      statsTracker.stopped()
    }
  }
}
