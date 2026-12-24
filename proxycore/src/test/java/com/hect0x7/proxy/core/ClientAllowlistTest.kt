package com.hect0x7.proxy.core

import java.net.InetAddress
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ClientAllowlistTest {
  @Test
  fun exactAddressesAndNetworksMatchOnlyTheirOwnRanges() {
    val rules = ClientAllowlist.parse(" 192.0.2.14 \r\n\n198.51.100.128/25\n192.0.2.14/32")
    assertEquals(2, rules.size)
    assertTrue(rules.allows(InetAddress.getByName("192.0.2.14")))
    assertFalse(rules.allows(InetAddress.getByName("192.0.2.15")))
    assertFalse(rules.allows(InetAddress.getByName("198.51.100.127")))
    assertTrue(rules.allows(InetAddress.getByName("198.51.100.128")))
    assertTrue(rules.allows(InetAddress.getByName("198.51.100.255")))
    assertFalse(rules.allows(InetAddress.getByName("203.0.113.0")))
    assertEquals(rules, ClientAllowlist.parse("198.51.100.128/25\n192.0.2.14"))
  }

  @Test
  fun zeroPrefixIsExplicitAndUnknownSourcesAreDenied() {
    val all = ClientAllowlist.parse("0.0.0.0/0")
    assertTrue(all.allowsAll)
    assertTrue(all.allows(InetAddress.getByName("203.0.113.255")))
    assertFalse(all.allows(null))
    assertFalse(all.allows(InetAddress.getByName("2001:db8::1")))
    assertFalse(ClientAllowlist.DENY_ALL.allows(InetAddress.getByName("192.0.2.1")))
  }

  @Test
  fun malformedEntriesAreNeverSkippedOrResolved() {
    val invalid = listOf(
        "", "  \n ", "example.com", "192.0.2", "192.0.2.256", "192.0.2.-1", "192.0.2.00",
        "192.0.2.0/33", "192.0.2.0/-1", "192.0.2.0/24/1", "192.0.2.0/", "192.0.2.7/24",
        "192.0.2.7\ninvalid", "192.0.2.1:80", "2001:db8::1", "192.0.2.0/+1",
    )
    invalid.forEach { entry ->
      assertFailsWith<IllegalArgumentException>(entry) { ClientAllowlist.parse(entry) }
    }
  }
}
