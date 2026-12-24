package com.example.streitpatience.server

import java.io.File
import java.security.KeyStore
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext

/**
 * Einstiegspunkt des Relay-Servers (läuft auf dem Raspberry Pi 3, siehe
 * server/README.md).
 *
 * Konfiguration über Kommandozeilen-Argumente oder Umgebungsvariablen
 * (systemd-Service):
 * - `--port` / `PORT`                 : Lausch-Port (Default 8080)
 * - `--bind` / `BIND`                 : Bind-Adresse (Default 0.0.0.0)
 * - `--keystore` / `TLS_KEYSTORE_PATH`: PKCS12-Keystore mit Zertifikat
 * - `TLS_KEYSTORE_PASSWORD`           : Passwort des Keystores (nur Env!)
 * - `TLS_KEYSTORE_PASSWORD_FILE`      : Pfad zu einer Datei mit dem Passwort
 *
 * Das Keystore-Passwort wird bewusst NICHT mehr als Kommandozeilen-Argument
 * akzeptiert (`--ks-password` ist entfernt): Argumente sind in `ps` für alle
 * lokalen Nutzer lesbar. Es kommt nur aus der Umgebungsvariable
 * `TLS_KEYSTORE_PASSWORD` oder aus der Datei laut `TLS_KEYSTORE_PASSWORD_FILE`
 * (Inhalt wird getrimmt) – siehe [ServerConfig].
 *
 * Mit Keystore lauscht der Server mit TLS direkt (Let's Encrypt via certbot,
 * zu PKCS12 konvertiert) – ohne Keystore im Klartext, nur für das LAN.
 */
fun main(args: Array<String>) {
    val config = ServerConfig.resolve(args)

    val sslContext = if (config.keystorePath != null) {
        val password = (config.keystorePassword ?: "").toCharArray()
        val ks = KeyStore.getInstance("PKCS12")
        File(config.keystorePath).inputStream().use { ks.load(it, password) }
        val kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm())
        kmf.init(ks, password)
        SSLContext.getInstance("TLS").apply { init(kmf.keyManagers, null, null) }
    } else {
        null
    }

    val server = RelayServer(port = config.port, bindAddress = config.bind, sslContext = sslContext)
    Runtime.getRuntime().addShutdownHook(Thread { server.stop() })
    server.start()
}

/**
 * Testbares Argument-/Env-Parsing der Server-Konfiguration ([main] startet
 * sonst nur Threads und Sockets, was ohne Prozessstart nicht prüfbar ist).
 *
 * Regeln: Kommandozeilen-Argument schlagen Umgebungsvariablen,
 * Umgebungsvariablen schlagen Defaults. Ausnahme Passwort: nur Env bzw.
 * Passwort-Datei (siehe KDoc von [main]).
 */
internal object ServerConfig {

    data class Config(
        val port: Int,
        val bind: String,
        val keystorePath: String?,
        val keystorePassword: String?
    )

    fun resolve(args: Array<String>, env: (String) -> String? = System::getenv): Config {
        fun arg(name: String): String? {
            val i = args.indexOf(name)
            return if (i >= 0 && i + 1 < args.size) args[i + 1] else null
        }

        val port = (arg("--port") ?: env("PORT") ?: "8080").toInt()
        val bind = arg("--bind") ?: env("BIND") ?: "0.0.0.0"
        val keystorePath = arg("--keystore") ?: env("TLS_KEYSTORE_PATH")

        // Passwort NUR aus Env oder Passwort-Datei – niemals Kommandozeile.
        val keystorePassword = env("TLS_KEYSTORE_PASSWORD")
            ?: env("TLS_KEYSTORE_PASSWORD_FILE")?.let { pfad ->
                File(pfad).readText().trim()
            }

        return Config(port, bind, keystorePath, keystorePassword)
    }
}
