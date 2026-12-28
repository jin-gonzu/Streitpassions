package com.example.streitpatience

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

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

    // ========== EndScreen.computeTextSizes (Issue #70) ==========

    private fun assertClose(expected: Float, actual: Float, what: String) {
        assertTrue("$what: erwartet $expected, war $actual", abs(expected - actual) < 0.5f)
    }

    @Test
    fun textSizes_default_device_matches_previous_look() {
        // Typisches Gerät (h ~2200 px, density 3, Systemschrift normal):
        // die sp-Werte reproduzieren das bisherige h-basierte Aussehen.
        val s = EndScreen.computeTextSizes(2200f, 3f, 3f, 0)
        assertClose(66f, s.titleSize, "titleSize")      // 22 sp * 3
        assertClose(87f, s.resultSize, "resultSize")    // 29 sp * 3
        assertClose(54f, s.lineSize, "lineSize")        // 18 sp * 3
        assertClose(57f, s.btnTextSize, "btnTextSize")  // 19 sp * 3
        assertClose(144f, s.btnH, "btnH")               // 48-dp-Mindesthöhe greift
        assertTrue(s.panelH <= 2200f * 0.92f)
        // Proportionen wie bisher (0.042/0.032 = 1.31)
        assertTrue(s.resultSize / s.titleSize > 1.25f)
    }

    @Test
    fun textSizes_grow_with_system_font_scale() {
        val normal = EndScreen.computeTextSizes(2200f, 3f, 3f, 0)
        val large = EndScreen.computeTextSizes(2200f, 3f, 3.9f, 0) // Schriftgröße 1.3
        assertTrue(large.titleSize > normal.titleSize)
        assertTrue(large.resultSize > normal.resultSize)
        assertTrue(large.lineSize > normal.lineSize)
        assertTrue(large.panelH <= 2200f * 0.92f)
        assertTrue(large.btnH >= 48f * 3f)
    }

    @Test
    fun textSizes_clamped_at_lower_bound() {
        // Winzige Systemschrift: Untergrenze 12 dp greift.
        val s = EndScreen.computeTextSizes(2200f, 3f, 0.5f, 0)
        assertClose(36f, s.titleSize, "titleSize") // 12 dp * 3
        assertClose(36f, s.lineSize, "lineSize")
    }

    @Test
    fun textSizes_upper_bound_is_previous_size_times_1_5() {
        // Sehr große Systemschrift: Obergrenze = bisheriges h-Maß * 1.5.
        val s = EndScreen.computeTextSizes(2200f, 3f, 30f, 0)
        assertClose(2200f * 0.032f * 1.5f, s.titleSize, "titleSize")
        assertClose(2200f * 0.042f * 1.5f, s.resultSize, "resultSize")
        assertClose(2200f * 0.026f * 1.5f, s.lineSize, "lineSize")
        assertClose(2200f * 0.028f * 1.5f, s.btnTextSize, "btnTextSize")
    }

    @Test
    fun textSizes_panel_guard_shrinks_text_when_panel_would_overflow() {
        // Viele Punktestand-Zeilen plus große Schrift: Das Panel darf nie
        // über 92 % der View-Höhe hinauswachsen – die Textgrößen werden
        // proportional verkleinert, die 48-dp-Mindesthöhe der Buttons bleibt.
        val s = EndScreen.computeTextSizes(2200f, 3f, 3.9f, 12)
        assertTrue(s.panelH <= 2200f * 0.92f)
        assertTrue(s.titleSize < 85.8f) // ungekürzt wäre 22 sp * 3.9
        assertTrue(s.btnH >= 48f * 3f)
    }

    @Test
    fun textSizes_tiny_view_does_not_throw() {
        // Sehr kleine View (z. B. Freeform-Fenster): Obergrenze darf nicht
        // unter die Untergrenze rutschen (coerceIn würde sonst werfen).
        val s = EndScreen.computeTextSizes(600f, 3f, 3f, 0)
        assertTrue(s.panelH <= 600f * 0.92f)
        assertTrue(s.titleSize >= 12f * 3f)
    }

    // ========== EndScreen.fitButtonTextSize (Issue #70) ==========

    /** Lineare Ersatzmessung: Breite = Zeichen * Groesse * 0.5. */
    private val linearMeasure = { text: String, size: Float -> text.length * size * 0.5f }

    @Test
    fun fitButtonText_passes_through_when_it_fits() {
        // 10 Zeichen * 57 * 0.5 = 285 <= 400: Groesse bleibt unveraendert.
        val size = EndScreen.fitButtonTextSize("x".repeat(10), 57f, 400f, 30f, linearMeasure)
        assertEquals(57f, size)
    }

    @Test
    fun fitButtonText_shrinks_proportionally_when_too_wide() {
        // 10 Zeichen * 57 * 0.5 = 285 > 250: proportional verkleinert und
        // passt danach (10 * 50 * 0.5 = 250).
        val size = EndScreen.fitButtonTextSize("x".repeat(10), 57f, 250f, 25f, linearMeasure)
        assertEquals(50f, size)
        assertTrue(linearMeasure("x".repeat(10), size) <= 250f)
    }

    @Test
    fun fitButtonText_stops_at_minimum_size() {
        // 100 Zeichen * 57 * 0.5 = 2850 >> 200: nie unter die Mindestgroesse.
        val size = EndScreen.fitButtonTextSize("x".repeat(100), 57f, 200f, 30f, linearMeasure)
        assertEquals(30f, size)
    }

    @Test
    fun fitButtonText_ellipsize_precondition_when_min_still_overflows() {
        // Auch auf Mindestgroesse noch zu breit -> Ellipsize-Vorbedingung:
        // Rueckgabe ist minSize UND die Messung ueberschreitet maxWidth.
        val size = EndScreen.fitButtonTextSize("x".repeat(100), 57f, 200f, 30f, linearMeasure)
        assertEquals(30f, size)
        assertTrue("min-Size muss noch zu breit sein", linearMeasure("x".repeat(100), size) > 200f)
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
