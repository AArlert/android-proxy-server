package com.hect0x7.proxy.core

import java.net.Inet4Address
import java.net.InetAddress

/** A compiled source-address filter. A null filter in ProxyConfig disables filtering. */
public class ClientAllowlist private constructor(private val rules: Set<Subnet>) {
  private data class Subnet(val network: Int, val mask: Int)

  public val size: Int get() = rules.size
  public val allowsAll: Boolean get() = rules.any { it.mask == 0 }

  public fun allows(address: InetAddress?): Boolean {
    if (address !is Inet4Address) return false
    val ip = address.address.fold(0) { n, octet -> (n shl 8) or (octet.toInt() and 255) }
    return rules.any { (ip and it.mask) == it.network }
  }

  override fun equals(other: Any?): Boolean = other is ClientAllowlist && rules == other.rules
  override fun hashCode(): Int = rules.hashCode()

  public companion object {
    /** Safe fallback for an enabled filter with missing or damaged saved rules. */
    public val DENY_ALL: ClientAllowlist = ClientAllowlist(emptySet())

    /** Parse literal IPv4 addresses and network prefixes. Never resolve user input via DNS. */
    public fun parse(text: String): ClientAllowlist {
      val rules = mutableSetOf<Subnet>()
      text.lineSequence().forEachIndexed { index, raw ->
        val entry = raw.trim()
        if (entry.isEmpty()) return@forEachIndexed
        val line = index + 1
        val parts = entry.substringBefore('/').split('.')
        require(parts.size == 4) { "Line $line needs an IPv4 address." }
        val ip = parts.fold(0) { n, part -> (n shl 8) or decimal(part, 255, line) }
        val prefix = if ('/' in entry) decimal(entry.substringAfter('/'), 32, line) else 32
        val mask = if (prefix == 0) 0 else -1 shl (32 - prefix)
        require((ip and mask) == ip) { "Use the network address for the subnet on line $line." }
        rules.add(Subnet(ip, mask))
      }
      require(rules.isNotEmpty()) { "Add at least one client address or network." }
      return ClientAllowlist(rules)
    }

    private fun decimal(value: String, max: Int, line: Int): Int {
      require(value.length in 1..3 && value.all { it in '0'..'9' } &&
          (value.length == 1 || value.first() != '0') && value.toInt() <= max) {
        "Check the IPv4 address and prefix on line $line."
      }
      return value.toInt()
    }
  }
}
