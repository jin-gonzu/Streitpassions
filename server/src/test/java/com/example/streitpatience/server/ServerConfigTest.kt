package com.example.streitpatience.server

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * Tests für das Argument-/Env-Parsing der Server-Konfiguration.
 *
 * Das Keystore-Passwort darf NIE von der Kommandozeile kommen (in `ps` für
 * alle lokalen Nutzer lesbar), sondern nur aus der Umgebungsvariable
 * `TLS_KEYSTORE_PASSWORD` oder einer Datei laut `TLS_KEYSTORE_PASSWORD_FILE`.
 */
class ServerConfigTest {

    @get:Rule
    val tempOrdner = TemporaryFolder()

    @Test
    fun `ks-password auf der Kommandozeile wird nicht mehr als Passwortquelle akzeptiert`() {
        val config = ServerConfig.resolve(arrayOf("--ks-password", "secret"), env = { null })
        assertNull("Passwort darf nicht von der Kommandozeile stammen", config.keystorePassword)
    }

    @Test
    fun `Passwort kommt aus der Umgebungsvariable TLS_KEYSTORE_PASSWORD`() {
        val config = ServerConfig.resolve(
            emptyArray(),
            env = { name -> if (name == "TLS_KEYSTORE_PASSWORD") "geheim" else null }
        )
        assertEquals("geheim", config.keystorePassword)
    }

    @Test
    fun `Passwort kommt aus der Datei laut TLS_KEYSTORE_PASSWORD_FILE und wird getrimmt`() {
        val passwortDatei = tempOrdner.newFile("ks-pass.txt")
        passwortDatei.writeText("  file-secret \n")
        val config = ServerConfig.resolve(
            emptyArray(),
            env = { name -> if (name == "TLS_KEYSTORE_PASSWORD_FILE") passwortDatei.absolutePath else null }
        )
        assertEquals("file-secret", config.keystorePassword)
    }

    @Test
    fun `Port, Bind und Keystore-Pfad kommen aus Argumenten mit Env-Fallback und Defaults`() {
        val nurArgs = ServerConfig.resolve(
            arrayOf("--port", "9000", "--bind", "10.0.0.1", "--keystore", "/tmp/ks.p12"),
            env = { null }
        )
        assertEquals(9000, nurArgs.port)
        assertEquals("10.0.0.1", nurArgs.bind)
        assertEquals("/tmp/ks.p12", nurArgs.keystorePath)

        // Argumente haben Vorrang vor Env, Env Vorrang vor Default
        val nurEnv = ServerConfig.resolve(
            emptyArray(),
            env = { name ->
                mapOf(
                    "PORT" to "1234",
                    "BIND" to "192.168.1.1",
                    "TLS_KEYSTORE_PATH" to "/env/ks.p12"
                )[name]
            }
        )
        assertEquals(1234, nurEnv.port)
        assertEquals("192.168.1.1", nurEnv.bind)
        assertEquals("/env/ks.p12", nurEnv.keystorePath)

        val defaults = ServerConfig.resolve(emptyArray(), env = { null })
        assertEquals(8080, defaults.port)
        assertEquals("0.0.0.0", defaults.bind)
        assertNull(defaults.keystorePath)
        assertNull(defaults.keystorePassword)
    }
}
