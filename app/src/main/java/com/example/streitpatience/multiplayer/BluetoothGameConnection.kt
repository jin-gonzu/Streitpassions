package com.example.streitpatience.multiplayer

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothServerSocket
import android.bluetooth.BluetoothSocket
import android.os.Handler
import android.os.Looper
import android.util.Log
import java.io.BufferedReader
import java.io.IOException
import java.io.InputStreamReader
import java.io.OutputStream
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Kapselt eine Bluetooth-RFCOMM-Verbindung (Server oder Client).
 *
 * - Server: `startServer()` öffnet einen Service-Socket und wartet auf den Gast.
 * - Client: `connect(device)` verbindet sich mit einem gekoppelten Gerät.
 * - Nachrichten werden zeilenweise (getrennt durch '\n') als JSON ausgetauscht.
 *
 * Alle Callbacks werden auf dem Main-Thread ausgeliefert. Die Berechtigungen
 * (BLUETOOTH_CONNECT ab API 31) muss der Aufrufer prüfen/anfordern.
 */
class BluetoothGameConnection(
    private val adapter: BluetoothAdapter?,
    private val onConnected: () -> Unit,
    private val onMessage: (MultiplayerProtocol.Message) -> Unit,
    private val onDisconnected: (String?) -> Unit
) {
    companion object {
        private const val TAG = "BtGameConnection"
        private const val SERVICE_NAME = "Streitpatience"
        /** Feste UUID für den RFCOMM-Dienst; muss auf beiden Geräten identisch sein. */
        val SERVICE_UUID: UUID = UUID.fromString("8f7a3c1e-6b2d-4e5a-9c40-3d2f1a0b5c7e")
    }

    private val main = Handler(Looper.getMainLooper())
    private val closed = AtomicBoolean(false)
    private var socket: BluetoothSocket? = null
    private var serverSocket: BluetoothServerSocket? = null
    private val writeLock = Any()

    val isConnected: Boolean get() = socket?.isConnected == true

    /** Öffnet den Server-Socket und wartet im Hintergrund auf einen Gast. */
    @SuppressLint("MissingPermission")
    fun startServer(): Boolean {
        val a = adapter ?: return false
        return try {
            val server = a.listenUsingRfcommWithServiceRecord(SERVICE_NAME, SERVICE_UUID)
            serverSocket = server
            Thread({ acceptLoop(server) }, "bt-accept").start()
            true
        } catch (e: IOException) {
            Log.e(TAG, "Server-Socket konnte nicht geöffnet werden", e)
            false
        }
    }

    @SuppressLint("MissingPermission")
    private fun acceptLoop(server: BluetoothServerSocket) {
        try {
            val client = server.accept()
            runCatching { server.close() }
            serverSocket = null
            main.post { setUpConnection(client) }
        } catch (e: IOException) {
            runCatching { server.close() }
            if (!closed.get()) main.post { onDisconnected(e.message) }
        }
    }

    /** Baut als Client die Verbindung zu einem gekoppelten Gerät auf. */
    @SuppressLint("MissingPermission")
    fun connect(device: BluetoothDevice) {
        Thread({
            try {
                adapter?.cancelDiscovery()
                val s = device.createRfcommSocketToServiceRecord(SERVICE_UUID)
                s.connect()
                main.post { setUpConnection(s) }
            } catch (e: IOException) {
                Log.e(TAG, "Verbindung zu ${device.name} fehlgeschlagen", e)
                main.post { onDisconnected(e.message) }
            }
        }, "bt-connect").start()
    }

    @SuppressLint("MissingPermission")
    private fun setUpConnection(s: BluetoothSocket) {
        if (closed.get()) {
            runCatching { s.close() }
            return
        }
        socket = s
        onConnected()
        Thread({
            try {
                val reader = BufferedReader(InputStreamReader(s.inputStream, Charsets.UTF_8))
                while (!closed.get()) {
                    val line = reader.readLine() ?: break
                    if (line.isBlank()) continue
                    val msg = try {
                        MultiplayerProtocol.decode(line)
                    } catch (e: Exception) {
                        Log.w(TAG, "Ungültige Nachricht ignoriert", e)
                        null
                    } ?: continue
                    main.post { onMessage(msg) }
                }
            } catch (e: IOException) {
                // Socket geschlossen oder Verbindung verloren – unten behandeln
            }
            if (!closed.getAndSet(true)) main.post { onDisconnected(null) }
        }, "bt-read").start()
    }

    /** Sendet eine Nachricht; false, wenn die Verbindung nicht (mehr) steht. */
    fun send(message: MultiplayerProtocol.Message): Boolean {
        val s = socket ?: return false
        return try {
            synchronized(writeLock) {
                val out: OutputStream = s.outputStream
                out.write((message.encode() + "\n").toByteArray(Charsets.UTF_8))
                out.flush()
            }
            true
        } catch (e: IOException) {
            Log.e(TAG, "Senden fehlgeschlagen", e)
            false
        }
    }

    fun close() {
        closed.set(true)
        runCatching { serverSocket?.close() }
        runCatching { socket?.close() }
        serverSocket = null
        socket = null
    }
}
