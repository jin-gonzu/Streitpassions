package com.example.streitpatience.multiplayer

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress

/**
 * Tests fuer [CleartextTargetPolicy]: Cleartext (tls=false) nur zu lokalen/
 * privaten Zielen, oeffentliche Ziele ablehnen. Die Adressen werden per
 * [InetAddress.getByAddress] fabriziert – die Policy macht selbst keine
 * DNS-/Netzwerkaufrufe, die Tests brauchen kein Netz.
 */
class CleartextTargetPolicyTest {

    private fun ipv4(a: Int, b: Int, c: Int, d: Int): InetAddress =
        InetAddress.getByAddress(byteArrayOf(a.toByte(), b.toByte(), c.toByte(), d.toByte()))

    private fun ipv6(firstByte: Int, vararg rest: Int): InetAddress {
        val raw = ByteArray(16)
        raw[0] = firstByte.toByte()
        rest.forEachIndexed { index, value -> raw[index + 1] = value.toByte() }
        return InetAddress.getByAddress(raw)
    }

    @Test
    fun `Loopback ist erlaubt`() {
        assertTrue(CleartextTargetPolicy.isCleartextPermitted(ipv4(127, 0, 0, 1)))
        assertTrue(CleartextTargetPolicy.isCleartextPermitted(ipv6(0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1)))
    }

    @Test
    fun `private site-local IPv4-Netze sind erlaubt`() {
        assertTrue(CleartextTargetPolicy.isCleartextPermitted(ipv4(10, 0, 0, 5)))
        assertTrue(CleartextTargetPolicy.isCleartextPermitted(ipv4(172, 16, 0, 9)))
        assertTrue(CleartextTargetPolicy.isCleartextPermitted(ipv4(172, 31, 255, 254)))
        assertTrue(CleartextTargetPolicy.isCleartextPermitted(ipv4(192, 168, 1, 20)))
    }

    @Test
    fun `link-local ist erlaubt`() {
        assertTrue(CleartextTargetPolicy.isCleartextPermitted(ipv4(169, 254, 1, 1)))
        assertTrue(CleartextTargetPolicy.isCleartextPermitted(ipv6(0xFE, 0x80, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1)))
    }

    @Test
    fun `IPv6 Unique-Local ist erlaubt`() {
        assertTrue(CleartextTargetPolicy.isCleartextPermitted(ipv6(0xFC, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1)))
        assertTrue(CleartextTargetPolicy.isCleartextPermitted(ipv6(0xFD, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1)))
    }

    @Test
    fun `oeffentliche IPv4-Adressen werden abgelehnt`() {
        assertFalse(CleartextTargetPolicy.isCleartextPermitted(ipv4(8, 8, 8, 8)))
        assertFalse(CleartextTargetPolicy.isCleartextPermitted(ipv4(1, 1, 1, 1)))
        // Knapp außerhalb der privaten Bereiche
        assertFalse(CleartextTargetPolicy.isCleartextPermitted(ipv4(11, 0, 0, 1)))
        assertFalse(CleartextTargetPolicy.isCleartextPermitted(ipv4(172, 15, 0, 1)))
        assertFalse(CleartextTargetPolicy.isCleartextPermitted(ipv4(172, 32, 0, 1)))
        assertFalse(CleartextTargetPolicy.isCleartextPermitted(ipv4(192, 169, 0, 1)))
    }

    @Test
    fun `oeffentliche IPv6-Adressen werden abgelehnt`() {
        // 2001:4860:4860::8888 (Google DNS)
        assertFalse(CleartextTargetPolicy.isCleartextPermitted(ipv6(0x20, 0x01, 0x48, 0x60, 0x48, 0x60, 0, 0, 0, 0, 0, 0, 0, 0, 0x88, 0x88)))
    }

    @Test
    fun `Multicast und AnyLocal werden abgelehnt`() {
        assertFalse(CleartextTargetPolicy.isCleartextPermitted(ipv4(224, 0, 0, 1)))
        assertFalse(CleartextTargetPolicy.isCleartextPermitted(ipv4(0, 0, 0, 0)))
    }
}
