package com.example.streitpatience

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Unit-Tests für [Game.lastMove] (Gegnerzug-Hervorhebung): Start-/Zielfeld
 * und ziehender Spieler des letzten Kartenzugs sind die Grundlage für die
 * farbige Markierung des gegnerischen Zuges (KI und Multiplayer-Gegner) in
 * allen vier Layouts. Ein eigener Folgezug, Undo, Stopp-Ruf und ein neues
 * Spiel pflegen das Feld automatisch mit; serialize()/deserialize() führen
 * es für den Multiplayer-Sync optional mit (die Zug-Historie wird beim
 * Deserialisieren geleert). Alte Serialisierungen ohne das Feld bleiben
 * lesbar.
 */
class LastMoveHighlightTest {
    private lateinit var game: Game

    @Before
    fun setUp() {
        game = Game()
    }

    /** Legt ein offenes Ass für [player] auf die Hand, damit move() gültig ist. */
    private fun giveAce(player: Int) {
        game.currentPlayer = player
        game.hands[player].cards.add(Card(Suit.HERZ, 1, player, true))
    }

    @Test
    fun lastMove_isNullOnNewGame() {
        game.newGame()
        assertNull(game.lastMove)
    }

    @Test
    fun lastMove_recordsFromToAndPlayer() {
        giveAce(0)
        assertTrue(game.move(game.hands[0], game.foundations[0]))
        val lm = game.lastMove
        assertNotNull(lm)
        assertSame(game.hands[0], lm!!.from)
        assertSame(game.foundations[0], lm.to)
        assertEquals(0, lm.player)
    }

    @Test
    fun lastMove_ownMoveDisplacesOpponentMove() {
        // "Gegner" (Spieler 1) zieht, danach eigener Zug: Der letzte Zug
        // gehört dem lokalen Spieler, die Markierung wird ausgeblendet.
        giveAce(1)
        assertTrue(game.move(game.hands[1], game.foundations[0]))
        assertEquals(1, game.lastMove!!.player)
        giveAce(0)
        assertTrue(game.move(game.hands[0], game.foundations[1]))
        assertEquals(0, game.lastMove!!.player)
    }

    @Test
    fun lastMove_undoOfOwnMoveRestoresOpponentMove() {
        giveAce(1)
        assertTrue(game.move(game.hands[1], game.foundations[0]))
        giveAce(0)
        assertTrue(game.move(game.hands[0], game.foundations[1]))
        assertTrue(game.undo())
        assertEquals(
            "nach Undo des eigenen Zugs ist wieder der Gegnerzug markiert",
            1, game.lastMove!!.player
        )
        assertSame(game.hands[1], game.lastMove!!.from)
        assertSame(game.foundations[0], game.lastMove!!.to)
    }

    @Test
    fun lastMove_newGameClearsHighlight() {
        giveAce(1)
        assertTrue(game.move(game.hands[1], game.foundations[0]))
        game.newGame()
        assertNull(game.lastMove)
    }

    @Test
    fun serializeCarriesLastMove_forMultiplayerSync() {
        // Multiplayer-Gast: deserialize() leert die Historie; der letzte Zug
        // kommt aus dem optionalen „lastMove“-Feld und liegt auf den eigenen
        // Stapel-Objekten.
        giveAce(1)
        assertTrue(game.move(game.hands[1], game.foundations[0]))
        val guest = Game.emptyState()
        guest.deserialize(game.serialize())
        val lm = guest.lastMove
        assertNotNull(lm)
        assertSame(guest.hands[1], lm!!.from)
        assertSame(guest.foundations[0], lm.to)
        assertEquals(1, lm.player)
    }

    @Test
    fun deserializeFreshState_clearsPreviousHighlight() {
        // Der Gast behält keine alte Markierung, wenn ein Zustand ohne
        // lastMove eintrifft (z. B. neues Spiel nach sendNewGame).
        giveAce(1)
        assertTrue(game.move(game.hands[1], game.foundations[0]))
        game.deserialize(game.serialize())
        assertNotNull(game.lastMove)
        val fresh = Game()
        fresh.newGame()
        game.deserialize(fresh.serialize())
        assertNull(game.lastMove)
    }

    @Test
    fun newGameAfterDeserialize_clearsPreviousHighlight() {
        giveAce(1)
        assertTrue(game.move(game.hands[1], game.foundations[0]))
        val restored = Game.emptyState()
        restored.deserialize(game.serialize())
        assertNotNull(restored.lastMove)

        restored.newGame(42L)

        assertNull(restored.lastMove)
    }

    @Test
    fun oldSerializedFormat_withoutLastMove_stillDeserializes() {
        giveAce(0)
        assertTrue(game.move(game.hands[0], game.foundations[0]))
        // Serialisierungen ohne das neue Feld (ältere App-Version) bleiben lesbar
        val json = JSONObject(game.serialize())
        json.remove("lastMove")
        val restored = Game.emptyState()
        restored.deserialize(json.toString())
        assertEquals(1, restored.foundations[0].cards.size)
        assertNull(restored.lastMove)
    }

    @Test
    fun serializeRoundTrip_isStable() {
        // Serialisieren des wiederhergestellten Zustands liefert dasselbe
        // JSON zurück (Protocol-Tests vergleichen beide Seiten String-gleich).
        giveAce(1)
        assertTrue(game.move(game.hands[1], game.foundations[0]))
        val json = game.serialize()
        val restored = Game.emptyState()
        restored.deserialize(json)
        assertEquals(json, restored.serialize())
    }
}
