package com.example.streitpatience

import com.example.streitpatience.multiplayer.MultiplayerProtocol
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class MultiplayerProtocolTest {

    // ========== Stapel-IDs ==========

    @Test
    fun `pileId liefert für jeden Stapel eine ID und pileById loest sie auf`() {
        val game = Game()
        for (pile in game.allPiles) {
            val id = MultiplayerProtocol.pileId(game, pile)
            assertTrue("Keine ID für Stapel $pile", id != null)
            assertSame(pile, MultiplayerProtocol.pileById(game, id!!))
        }
    }

    @Test
    fun `pileById liefert eindeutige Stapel fuer alle IDs`() {
        val game = Game()
        val ids = listOf("H0", "H1", "W0", "W1", "R0", "R1") +
            (0..7).map { "T$it" } + (0..7).map { "F$it" }
        val piles = ids.map { MultiplayerProtocol.pileById(game, it) }
        assertEquals(22, piles.size)
        piles.forEach { assertTrue("Unbekannte ID", it != null) }
        assertEquals(piles.size, piles.toSet().size)
    }

    @Test
    fun `pileById akzeptiert keine ungueltigen IDs`() {
        val game = Game()
        assertNull(MultiplayerProtocol.pileById(game, ""))
        assertNull(MultiplayerProtocol.pileById(game, "X1"))
        assertNull(MultiplayerProtocol.pileById(game, "H"))
        assertNull(MultiplayerProtocol.pileById(game, "H9"))
    }

    // ========== Nachrichten ==========

    @Test
    fun `hello Nachricht ueberlebt encode und decode`() {
        val msg = MultiplayerProtocol.hello("Pixel 8")
        val decoded = MultiplayerProtocol.decode(msg.encode())
        assertEquals(MultiplayerProtocol.TYPE_HELLO, decoded.type)
        assertEquals(MultiplayerProtocol.VERSION, decoded.payload.getInt("version"))
        assertEquals("Pixel 8", decoded.payload.getString("name"))
    }

    @Test
    fun `state Nachricht traegt den serialisierten Spielzustand`() {
        val game = Game()
        val json = game.serialize()
        val decoded = MultiplayerProtocol.decode(MultiplayerProtocol.state(json).encode())
        assertEquals(MultiplayerProtocol.TYPE_STATE, decoded.type)
        assertEquals(json, MultiplayerProtocol.gameOf(decoded))
    }

    @Test
    fun `newGame Anfrage vom Gast hat keinen Zustand`() {
        val decoded = MultiplayerProtocol.decode(MultiplayerProtocol.newGameRequest().encode())
        assertEquals(MultiplayerProtocol.TYPE_NEW_GAME, decoded.type)
        assertNull(MultiplayerProtocol.gameOf(decoded))
    }

    @Test
    fun `bye Nachricht round trip`() {
        val decoded = MultiplayerProtocol.decode(MultiplayerProtocol.bye().encode())
        assertEquals(MultiplayerProtocol.TYPE_BYE, decoded.type)
        assertEquals(0, decoded.payload.length())
    }

    // ========== Zustands-Synchronisation ==========

    @Test
    fun `Zustand des Hosts stellt sich beim Gast identisch wieder her`() {
        val host = Game()
        // Host spielt einen Zug, falls einer möglich ist
        outer@ for (from in host.allPiles) {
            for (to in host.allPiles) {
                if (host.canMove(from, to) && host.move(from, to)) break@outer
            }
        }
        val guest = Game()
        val msg = MultiplayerProtocol.decode(MultiplayerProtocol.state(host.serialize()).encode())
        guest.deserialize(MultiplayerProtocol.gameOf(msg)!!)
        assertEquals("Zustand weicht nach Synchronisation ab", host.serialize(), guest.serialize())
        assertEquals(host.currentPlayer, guest.currentPlayer)
        assertEquals(host.winner, guest.winner)
    }

    @Test
    fun `Neustart durch Host synchronisiert beide Geraete`() {
        val host = Game()
        val guest = Game()
        // Gast hat zuvor einen abweichenden Zustand
        val before = guest.serialize()
        assertTrue(before != host.serialize())
        val msg = MultiplayerProtocol.decode(MultiplayerProtocol.newGame(host.serialize()).encode())
        guest.deserialize(MultiplayerProtocol.gameOf(msg)!!)
        assertEquals(host.serialize(), guest.serialize())
    }

    @Test
    fun `Mehrere Zuege hintereinander bleiben synchron`() {
        // Deterministisch: feste Seeds statt Zufallsblatt – ein zufälliges
        // Spiel mit zufälligen Zügen ist per se flaky (kein Zug möglich,
        // seltene Stopp-Konstellationen). 10 feste Deals decken die Fälle ab.
        var totalMoves = 0
        for (seed in 1..10) {
            val host = Game()
            host.newGame(kotlin.random.Random(seed))
            val guest = Game()
            guest.deserialize(MultiplayerProtocol.gameOf(
                MultiplayerProtocol.decode(MultiplayerProtocol.newGame(host.serialize()).encode())
            )!!)
            var moves = 0
            for (round in 0 until 20) {
                var moved = false
                outer@ for (from in host.allPiles) {
                    for (to in host.allPiles) {
                        if (host.canMove(from, to) && host.move(from, to)) {
                            moved = true
                            break@outer
                        }
                    }
                }
                if (!moved) {
                    // Ausgangsblatt ohne legalen Zug: Hand antippen (deckt auf /
                    // wendet die Ablage / gibt ab) – wie im echten Spiel.
                    host.tapHand(host.hands[host.currentPlayer])
                    if (host.winner != null) break
                    moved = true
                }
                if (!moved) break
                moves++
                guest.deserialize(MultiplayerProtocol.gameOf(
                    MultiplayerProtocol.decode(MultiplayerProtocol.state(host.serialize()).encode())
                )!!)
                assertEquals("seed=$seed round=$round", host.serialize(), guest.serialize())
            }
            totalMoves += moves
        }
        assertTrue("Kein Zug möglich – Szenario prüfen", totalMoves > 0)
    }

    // ========== Hausregeln im synchronisierten Zustand (Issue #24) ==========

    @Test
    fun `Serialize-Deserialize-Roundtrip mit nicht-Default-GameRules haelt rules fest`() {
        val host = Game()
        host.rules = GameRules(
            stoppRuleEnabled = false,
            movePriorityEnforced = true,
            handCardRule = HandCardRuleOption.MUST_PLAY,
            sequenceMovesEnabled = false,
            wasteCardsPlayable = true
        )
        // Gast startet mit eigenen, davon abweichenden Hausregeln
        val guest = Game()
        guest.rules = GameRules(stoppRuleEnabled = true, movePriorityEnforced = true)

        val msg = MultiplayerProtocol.decode(MultiplayerProtocol.state(host.serialize()).encode())
        guest.deserialize(MultiplayerProtocol.gameOf(msg)!!)

        assertEquals(host.rules, guest.rules)
        // Beide Geräte serialisieren identisch -> gleiche Regelbasis für die
        // Zug-Validierung auf beiden Geräten
        assertEquals(host.serialize(), guest.serialize())
    }

    @Test
    fun `State-Roundtrip mit wasteCardsPlayable uebernimmt die Hausregel`() {
        // Hausregel (eigene Waste-Karte als Zug-Quelle): Der Gast muss sie
        // aus dem synchronisierten Zustand übernehmen, sonst validieren die
        // Geräte die Züge unterschiedlich (Desync).
        val host = Game()
        host.rules = GameRules(wasteCardsPlayable = true)
        val guest = Game()
        guest.rules = GameRules(wasteCardsPlayable = false)

        guest.deserialize(MultiplayerProtocol.gameOf(
            MultiplayerProtocol.decode(MultiplayerProtocol.state(host.serialize()).encode())
        )!!)

        assertTrue(guest.rules.wasteCardsPlayable)
        assertEquals(host.rules, guest.rules)
        assertEquals(host.serialize(), guest.serialize())
    }

    @Test
    fun `Protokoll-Version ist mit der rules-JSON-Version gekoppelt`() {
        // Regel-Format v2 (Hausregel wasteCardsPlayable) erfordert
        // Protokoll-Version 2: Gemischte App-Versionen werden schon am
        // hello-Handshake abgewiesen (siehe GameRules.RULES_JSON_VERSION).
        assertEquals(2, MultiplayerProtocol.VERSION)
        assertEquals(2, GameRules.RULES_JSON_VERSION)
    }

    @Test
    fun `Serialisierung ohne rules-Feld faellt auf Default-GameRules zurueck`() {
        // Altes Format (App-Versionen vor Issue #24): serialize() ohne
        // rules-Objekt. Der Empfänger muss die Standardregeln übernehmen,
        // statt seine eigenen Hausregeln beizubehalten.
        val game = Game()
        val root = JSONObject(game.serialize())
        assertTrue("Voraussetzung: rules ist Teil der Serialisierung", root.has("rules"))
        root.remove("rules")

        game.rules = GameRules(
            stoppRuleEnabled = false,
            movePriorityEnforced = true,
            handCardRule = HandCardRuleOption.MUST_PLAY,
            sequenceMovesEnabled = false
        )
        game.deserialize(root.toString())

        assertEquals(GameRules(), game.rules)
    }
}
