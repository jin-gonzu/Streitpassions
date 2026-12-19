package com.example.streitpatience

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class GameSeedTest {

    @Before
    fun setUp() {
        GameLog.muted = false
        GameLog.clear()
    }

    @After
    fun tearDown() {
        GameLog.muted = false
        GameLog.clear()
    }

    @Test
    fun defaultGameHasSeed() {
        assertNotNull(Game().gameSeed)
    }

    @Test
    fun sameSeedProducesSameDeal() {
        val seed = 123456789L
        val first = Game()
        val second = Game()

        first.newGame(seed)
        second.newGame(seed)

        assertEquals(seed, first.gameSeed)
        assertEquals(seed, second.gameSeed)
        assertEquals(first.currentPlayer, second.currentPlayer)
        assertEquals(cardState(first), cardState(second))
    }

    @Test
    fun seedIsWrittenToGameLog() {
        val game = Game()
        game.newGame(123456L)

        assertTrue(GameLog.dump().contains("Spiel-Seed: 123456"))
    }

    @Test
    fun seedSurvivesJsonRoundTrip() {
        val game = Game()
        game.newGame(42L)
        val restored = Game()

        restored.deserialize(game.serialize())

        assertEquals(42L, restored.gameSeed)
    }

    private fun cardState(game: Game): List<List<String>> = game.allPiles.map { pile ->
        pile.cards.map { card ->
            "${card.suit.name}:${card.rank}:${card.owner}:${card.faceUp}"
        }
    }
}
