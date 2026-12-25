package com.example.streitpatience.multiplayer

import java.net.InetAddress

/**
 * Policy für Cleartext-Verbindungen (tls=false) im Online-Multiplayer:
 * Öffentliche Ziele werden abgelehnt, erlaubt sind nur lokale/private
 * Ziele. Defense-in-Depth zur network_security_config.xml (dort ist
 * Cleartext in Release-Builds generell gesperrt; das Debug-Overlay unter
 * app/src/debug lockert für LAN-Entwicklung).
 *
 * Bewusst ohne eigene DNS-/Netzwerkaufrufe: Der Aufrufer (Transport)
 * übergibt die bereits aufgelöste [InetAddress], dadurch bleibt die Policy
 * in Unit-Tests mit fabrizierten Adressen prüfbar.
 */
object CleartextTargetPolicy {

    /**
     * True, wenn zu [address] bei tls=false (Cleartext) verbunden werden
     * darf: Loopback, site-local (private IPv4-Netze 10/8, 172.16/12,
     * 192.168/16), link-local (169.254/16, fe80::/10) und IPv6
     * Unique-Local (fc00::/7). Alles andere – insbesondere öffentliche
     * Adressen – wird abgelehnt.
     */
    fun isCleartextPermitted(address: InetAddress): Boolean =
        address.isLoopbackAddress ||
            address.isSiteLocalAddress ||
            address.isLinkLocalAddress ||
            isUniqueLocalIPv6(address)

    /** IPv6 Unique-Local-Adressen (fc00::/7) – das IPv6-Gegenstück zu privaten IPv4-Netzen. */
    private fun isUniqueLocalIPv6(address: InetAddress): Boolean {
        val bytes = address.address
        if (bytes.size != 16) return false
        return (bytes[0].toInt() and 0xFF) in 0xFC..0xFD
    }
}
