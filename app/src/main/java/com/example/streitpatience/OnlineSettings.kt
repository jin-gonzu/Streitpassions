package com.example.streitpatience

import android.content.Context
import android.content.SharedPreferences

/**
 * Persistiert die Online-Multiplayer-Einstellungen (Server-Adresse, Name,
 * TLS-Flag) in SharedPreferences – Vorbelegung für den Online-Dialog.
 * Analoger Aufbau wie [GameSettings].
 */
class OnlineSettings internal constructor(private val prefs: SharedPreferences) {

    constructor(context: Context) : this(
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    )

    fun loadServer(): String = prefs.getString(KEY_SERVER, "") ?: ""
    fun loadName(): String = prefs.getString(KEY_NAME, "") ?: ""
    fun loadTls(): Boolean = prefs.getBoolean(KEY_TLS, false)

    fun save(server: String, name: String, tls: Boolean) {
        prefs.edit()
            .putString(KEY_SERVER, server)
            .putString(KEY_NAME, name)
            .putBoolean(KEY_TLS, tls)
            .apply()
    }

    companion object {
        private const val PREFS_NAME = "streitpatience_online"
        private const val KEY_SERVER = "server"
        private const val KEY_NAME = "name"
        private const val KEY_TLS = "tls"

        const val DEFAULT_PORT = 8080

        /**
         * Parst eine Server-Eingabe der Form `host` oder `host:port`
         * (optionale Präfixe `tcp://`/`tls://` werden entfernt).
         * @return Pair(host, port) oder null bei ungültiger Eingabe.
         */
        fun parseServerAddress(input: String): Pair<String, Int>? {
            val s = input.trim()
                .removePrefix("tcp://")
                .removePrefix("tls://")
            if (s.isEmpty() || s.any { it.isWhitespace() }) return null
            val idx = s.lastIndexOf(':')
            return if (idx < 0) {
                s to DEFAULT_PORT
            } else {
                val host = s.substring(0, idx)
                val port = s.substring(idx + 1).toIntOrNull()
                if (host.isEmpty() || host.contains('/') || port == null || port !in 1..65535) {
                    null
                } else {
                    host to port
                }
            }
        }
    }
}
