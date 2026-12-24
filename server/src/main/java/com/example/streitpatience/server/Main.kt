package com.example.streitpatience.server

import java.security.KeyStore
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext

/**
 * Einstiegspunkt des Relay-Servers (läuft auf dem Raspberry Pi 3, siehe
 * server/README.md).
 *
 * Konfiguration über Kommandozeilen-Argumente oder Umgebungsvariablen
 * (systemd-Service):
 * - `--port` / `PORT`             : Lausch-Port (Default 8080)
 * - `--bind` / `BIND`             : Bind-Adresse (Default 0.0.0.0)
 * - `--keystore` / `TLS_KEYSTORE_PATH`       : PKCS12-Keystore mit Zertifikat
 * - `--ks-password` / `TLS_KEYSTORE_PASSWORD`: Passwort des Keystores
 *
 * Mit Keystore lauscht der Server mit TLS direkt (Let's Encrypt via certbot,
 * zu PKCS12 konvertiert) – ohne Keystore im Klartext, nur für das LAN.
 */
fun main(args: Array<String>) {
    fun arg(name: String): String? {
        val i = args.indexOf(name)
        return if (i >= 0 && i + 1 < args.size) args[i + 1] else null
    }

    val port = (arg("--port") ?: System.getenv("PORT") ?: "8080").toInt()
    val bind = arg("--bind") ?: System.getenv("BIND") ?: "0.0.0.0"
    val ksPath = arg("--keystore") ?: System.getenv("TLS_KEYSTORE_PATH")

    val sslContext = if (ksPath != null) {
        val password = (arg("--ks-password") ?: System.getenv("TLS_KEYSTORE_PASSWORD") ?: "").toCharArray()
        val ks = KeyStore.getInstance("PKCS12")
        java.io.File(ksPath).inputStream().use { ks.load(it, password) }
        val kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm())
        kmf.init(ks, password)
        SSLContext.getInstance("TLS").apply { init(kmf.keyManagers, null, null) }
    } else {
        null
    }

    val server = RelayServer(port = port, bindAddress = bind, sslContext = sslContext)
    Runtime.getRuntime().addShutdownHook(Thread { server.stop() })
    server.start()
}
