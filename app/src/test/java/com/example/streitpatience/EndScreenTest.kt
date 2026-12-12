package com.example.streitpatience

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tests zum End-Screen (Issue #4): Dauer-Formatierung und die
 * Spieldauer-Statistik in Game (Start-/Endzeitstempel, Serialisierung).
 */
class EndScreenTest {

    // ========== EndScreen.formatDuration ==========

    @Test
    fun formatDuration_minutes_and_seconds() {
        assertEquals("0:00", EndScreen.formatDuration(0))
        assertEquals("0:59", EndScreen.formatDuration(59))
        assertEquals("1:00", EndScreen.formatDuration(60))
        assertEquals("12:05", EndScreen.formatDuration(725))
    }

    @Test
    fun formatDuration_negative_is_clamped() {
        assertEquals("0:00", EndScreen.formatDuration(-5))
    }

    // ========== Game: Spieldauer für die End-Screen-Statistik ==========

    @Test
    fun elapsedSeconds_while_game_running() {
        val game = Game()
        assertEquals(0L, game.elapsedSeconds(game.startedAtMs))
        assertEquals(42L, game.elapsedSeconds(game.startedAtMs + 42_000))
    }

    @Test
    fun elapsedSeconds_frozen_after_game_end() {
        val game = Game()
        game.startedAtMs = 1_000_000L
        game.endedAtMs = 1_061_000L
        // Nach Partieende bleibt die Dauer stehen, egal wie spät gefragt wird
        assertEquals(61L, game.elapsedSeconds(999_999_999L))
    }

    @Test
    fun elapsedSeconds_negative_is_clamped() {
        val game = Game()
        game.startedAtMs = 100L
        assertEquals(0L, game.elapsedSeconds(0L))
    }

    @Test
    fun newGame_resets_timestamps() {
        val game = Game()
        game.endedAtMs = 123L
        game.newGame()
        assertEquals(0L, game.endedAtMs)
        assertTrue(game.startedAtMs > 0L)
    }

    @Test
    fun serialize_keeps_duration_timestamps() {
        val game = Game()
        game.startedAtMs = 111L
        game.endedAtMs = 222L
        val restored = Game()
        restored.deserialize(game.serialize())
        assertEquals(111L, restored.startedAtMs)
        assertEquals(222L, restored.endedAtMs)
    }
}
