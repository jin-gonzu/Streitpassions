package com.example.streitpatience

import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class GameLogTest {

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
    fun newGameRemovesEntriesFromPreviousGame() {
        val game = Game()
        GameLog.add("altes Spiel")

        game.newGame()
        GameLog.add("aktuelles Spiel")

        val currentLog = GameLog.dump()
        assertFalse(currentLog.contains("altes Spiel"))
        assertTrue(currentLog.contains("aktuelles Spiel"))
    }
}
