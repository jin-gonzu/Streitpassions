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
import java.util.UUID
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Kapselt eine Bluetooth-RFCOMM-Verbindung (Server oder Client).
 *
 * - Server: `startServer()` öffnet einen Service-Socket und wartet auf den Gast.
 * - Client: `connect(device)` verbindet sich mit einem gekoppelten Gerät.
 * - Nachrichten werden zeilenweise (getrennt durch '\n') als JSON ausgetauscht.
 * - send() blockiert nicht: Die Nachricht wird nur in eine Warteschlange gelegt;
 *   der eigentliche, potenziell blockierende Socket-Write läuft im Sender-Thread
 *   ("bt-send"). Dadurch sind Aufrufe vom UI-Thread (Zustand senden, Hello, BYE)
 *   ohne ANR-Risiko, und die Sendereihenfolge bleibt als FIFO garantiert.
 *
 * Alle Callbacks werden auf dem Main-Thread ausgeliefert. Die Berechtigungen
 * (BLUETOOTH_CONNECT ab API 31) muss der Aufrufer prüfen/anfordern.
 */
class BluetoothGameConnection(
    private val adapter: BluetoothAdapter?,
    private val onConnected: () -> Unit,
    private val onMessage: (MultiplayerProtocol.Message) -> Unit,
    private val onDisconnected: (String?) -> Unit
) : GameConnection {
    companion object {
        private const val TAG = "BtGameConnection"
        private const val SERVICE_NAME = "Streitpatience"
        /** Feste UUID für den RFCOMM-Dienst; muss auf beiden Geräten identisch sein. */
        val SERVICE_UUID: UUID = UUID.fromString("8f7a3c1e-6b2d-4e5a-9c40-3d2f1a0b5c7e")
        /**
         * Maximale Wartezeit beim Schließen: So lange bekommt der Sender-Thread
         * nach close() noch Gelegenheit, anstehende Nachrichten (z. B. BYE) zu
         * schreiben, bevor der Socket erzwungen geschlossen wird. Verhindert,
         * dass ein festhängender Write den Sender-Thread oder die Verbindung
         * ewig offen hält.
         */
        private const val CLOSE_GRACE_MS = 1000L
    }

    private val main = Handler(Looper.getMainLooper())
    private val closed = AtomicBoolean(false)
    private var socket: BluetoothSocket? = null
    private var serverSocket: BluetoothServerSocket? = null
    /**
     * Warteschlange der ausgehenden Nachrichten (FIFO). `null` dient als
     * Close-Marker: Der Sender-Thread beendet sich, sobald er ihn erreicht.
     */
    private val sendQueue = LinkedBlockingQueue<MultiplayerProtocol.Message?>()
    private var senderThread: Thread? = null
    /**
     * Schützt die Warteschlange gegen die Einfüge-Race zwischen send() und
     * close(), damit der Close-Marker immer hinter allen offenen Nachrichten liegt.
     */
    private val sendLock = Any()

    override val isConnected: Boolean get() = socket?.isConnected == true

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
        senderThread = Thread({ senderLoop(s) }, "bt-send").apply { start() }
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

    /**
     * Legt eine Nachricht in die Sende-Warteschlange; blockiert nicht.
     * Der eigentliche Socket-Write passiert im Sender-Thread ("bt-send"),
     * damit der aufrufende Thread (i. d. R. der UI-Thread) nie auf RFCOMM wartet.
     *
     * @return false, wenn die Verbindung nicht (mehr) steht oder bereits
     *         geschlossen ist. Ein Fehler beim eigentlichen Write wird
     *         asynchron wie ein Verbindungsabbruch über [onDisconnected]
     *         gemeldet, da der Write nicht mehr auf dem aufrufenden Thread läuft.
     */
    override fun send(message: MultiplayerProtocol.Message): Boolean {
        if (closed.get() || socket == null) return false
        synchronized(sendLock) {
            if (closed.get()) return false
            sendQueue.add(message)
        }
        return true
    }

    /**
     * Sender-Thread: schreibt die Nachrichten der Warteschlange in
     * FIFO-Reihenfolge auf den Socket. `null` in der Warteschlange
     * (Close-Marker von close()) beendet die Schleife. Ein Write-Fehler
     * wird wie ein Verbindungsabbruch behandelt (gleicher Pfad wie beim Lesen).
     */
    private fun senderLoop(s: BluetoothSocket) {
        try {
            while (true) {
                val message = sendQueue.take() ?: break
                val out = s.outputStream
                out.write((message.encode() + "\n").toByteArray(Charsets.UTF_8))
                out.flush()
            }
        } catch (e: InterruptedException) {
            // close(): Thread darf jederzeit beendet werden
        } catch (e: IOException) {
            Log.e(TAG, "Senden fehlgeschlagen", e)
            if (!closed.getAndSet(true)) main.post { onDisconnected(e.message) }
        }
    }

    /**
     * Trennt die Verbindung. Vor dem Close eingereihte Nachrichten (z. B. BYE)
     * schreibt der Sender-Thread noch raus. Blockiert den Aufrufer nicht:
     * Das endgültige Schließen des Sockets übernimmt ein Hilfs-Thread, damit
     * ein festhängender Write den Sender-Thread nicht ewig am Leben hält.
     */
    override fun close() {
        closed.set(true)
        runCatching { serverSocket?.close() }
        serverSocket = null
        val s = socket
        socket = null
        val sender = senderThread
        if (s == null) return
        if (sender == null || !sender.isAlive) {
            runCatching { s.close() }
            return
        }
        // Close-Marker hinter alle noch offenen Nachrichten einreihen
        synchronized(sendLock) { sendQueue.add(null) }
        Thread({
            runCatching { sender.join(CLOSE_GRACE_MS) }
            runCatching { s.close() }
        }, "bt-close").start()
    }
}
