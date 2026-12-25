package com.example.streitpatience

import com.example.streitpatience.multiplayer.MultiplayerProtocol
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder

/**
 * Inhalt eines geparsten Join-Links (Deep Link „Partie teilen“):
 * Server-Adresse, Raumcode und TLS-Flag für den vorbefüllten Online-Dialog.
 */
data class JoinLinkData(val host: String, val port: Int, val room: String, val tls: Boolean)

/**
 * Baut und parst die Join-Links der Funktion „Partie teilen“.
 *
 * Format: `https://<linkHost>/join?server=<host>:<port>&room=<CODE>[&tls=1]`
 * – der Link-Host ist die per App Link verknüpfte Domain (BuildConfig.
 * JOIN_LINK_HOST / Manifest-Placeholder `joinLinkHost`, siehe
 * app/build.gradle.kts), NICHT der Spiel-Server; Server-Adresse und Raumcode
 * stehen in den Query-Parametern.
 *
 * Bewusst reine JVM-Logik (java.net.URI statt android.net.Uri), damit sie in
 * [JoinLinkTest] ohne Android-Framework testbar bleibt. Das Parsen validiert
 * strikt (Scheme, Pfad, Server-Format, Raumcode) – der Link kommt von außen
 * (Messenger, Browser) und darf den Online-Dialog nicht mit Unsinn füllen.
 */
object JoinLink {

    /** Pfad der Join-Links; muss zum intent-filter im Manifest passen. */
    const val PATH = "/join"

    /** Baut einen teilbaren Join-Link für eine gehostete Partie. */
    fun build(linkHost: String, serverHost: String, serverPort: Int, room: String, tls: Boolean): String {
        val query = StringBuilder("server=")
            .append(encode("$serverHost:$serverPort"))
            .append("&room=")
            .append(encode(MultiplayerProtocol.normalizeRoomCode(room)))
        if (tls) query.append("&tls=1")
        return "https://$linkHost$PATH?$query"
    }

    /**
     * Parst einen Join-Link. @return die Daten für den Online-Dialog oder
     * null, wenn der Link ungültig/unvollständig ist.
     */
    fun parse(link: String?): JoinLinkData? {
        if (link.isNullOrBlank()) return null
        val uri = try {
            URI(link.trim())
        } catch (e: Exception) {
            return null
        }
        // http zusätzlich zu https: erlaubt lokale Tests, bevor die Domain
        // steht; produktiv matcht der Manifest-intent-filter nur https.
        if (uri.scheme != "https" && uri.scheme != "http") return null
        if (uri.path?.trimEnd('/') != PATH) return null
        val params = parseQuery(uri.rawQuery) ?: return null

        val server = params["server"]
            ?.let { OnlineSettings.parseServerAddress(it) }
            ?: return null
        val room = params["room"]
            ?.let { MultiplayerProtocol.normalizeRoomCode(it) }
            ?: return null
        if (!MultiplayerProtocol.isValidRoomCode(room)) return null
        val tls = params["tls"] == "1" || params["tls"]?.equals("true", ignoreCase = true) == true
        return JoinLinkData(server.first, server.second, room, tls)
    }

    /** Query-String in eine Map zerlegen; null bei kaputter Kodierung. */
    private fun parseQuery(rawQuery: String?): Map<String, String>? {
        if (rawQuery.isNullOrEmpty()) return null
        val map = LinkedHashMap<String, String>()
        for (pair in rawQuery.split('&')) {
            if (pair.isEmpty()) continue
            val idx = pair.indexOf('=')
            val key = if (idx < 0) pair else pair.substring(0, idx)
            val value = if (idx < 0) "" else pair.substring(idx + 1)
            try {
                map[URLDecoder.decode(key, "UTF-8")] = URLDecoder.decode(value, "UTF-8")
            } catch (e: IllegalArgumentException) {
                return null
            }
        }
        return map
    }

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")
}
