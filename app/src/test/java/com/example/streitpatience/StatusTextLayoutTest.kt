package com.example.streitpatience

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * Tests für [BaseGameView.selectStatusTextLayout] (Issue #76, PO-Hybrid):
 * zweizeiliges Ergebnis zunächst einzeilig mit max. ~10 % Shrink versuchen,
 * sonst Umbruch bei voller Größe; vertikaler Guard und Ellipsize-Fallback.
 * Messung und Pillenhöhe werden als Lambdas injiziert – hier deterministische
 * Fake-Funktionen ohne Android (Messung: 0.5em pro Zeichen).
 */
class StatusTextLayoutTest {

    /** Fake-Messung: 0.5 * size pro Zeichen (bei size 10 also 5 px/Zeichen). */
    private val measure: (String, Float) -> Float = { s, size -> s.length * size * 0.5f }

    /** Fake-Pillenhöhe: 1.2 * size pro Zeile. */
    private val pillHeight: (Int, Float) -> Float = { count, size -> count * size * 1.2f }

    private fun assertClose(expected: Float, actual: Float, what: String) {
        assertTrue("$what: erwartet $expected, war $actual", abs(expected - actual) < 0.01f)
    }

    private fun select(
        text: String,
        baseSize: Float = 10f,
        minSize: Float = 5f,
        availTop: Float,
        availBottom: Float = 200f,
        maxPillHeight: Float = 1000f,
        pillHeight: (Int, Float) -> Float = this.pillHeight
    ) = BaseGameView.selectStatusTextLayout(
        text, baseSize, minSize, 0.5f, availTop, availBottom, maxPillHeight,
        measure, pillHeight
    )

    @Test
    fun fits_on_one_line_at_base_size_unchanged() {
        // 14 Zeichen * 5 px = 70 px <= availTop 100 px: keine Verkleinerung.
        val r = select("Du bist am Zug", availTop = 100f)
        assertClose(10f, r.size, "size")
        assertEquals(listOf("Du bist am Zug"), r.lines)
        assertFalse(r.ellipsizeFallback)
    }

    @Test
    fun hybrid_single_line_with_max_10_percent_shrink() {
        // PO-Fall font_scale 1.0: Text (14 Zeichen) passt bei voller Größe
        // nicht auf eine Zeile (70 px > 68 px), wrapStatusText liefert zwei
        // Zeilen – der Hybrid senkt um einen 0.5-Schritt auf 9.5 (95 % der
        // Basisgröße), dort passt der Text einzeilig (66.5 px <= 68 px).
        val r = select("Du bist am Zug", availTop = 68f)
        assertClose(9.5f, r.size, "size")
        assertTrue("max. 10 % Shrink", r.size >= 10f * 0.9f)
        assertEquals(listOf("Du bist am Zug"), r.lines)
        assertFalse(r.ellipsizeFallback)
    }

    @Test
    fun hybrid_keeps_two_lines_at_full_size_when_shrink_floor_not_enough() {
        // PO-Fall font_scale 1.3/1.5: Auch bei shrinkFloor (9 = 90 %) passt
        // der Text nicht einzeilig (63 px > 60 px) – die zweizeilige
        // Variante bei VOLLER Basisgröße bleibt erhalten.
        val r = select("Du bist am Zug", availTop = 60f)
        assertClose(10f, r.size, "size")
        assertEquals(listOf("Du bist am", "Zug"), r.lines)
        assertFalse(r.ellipsizeFallback)
    }

    @Test
    fun vertical_guard_shrinks_single_line_until_pill_fits() {
        // Text passt einzeilig bei Basisgröße, aber die Pille ist zu hoch
        // (3 * size > 25) – der Guard senkt schrittweise bis size 8 (24 <= 25).
        val tallPill: (Int, Float) -> Float = { count, size -> count * size * 3f }
        val r = select(
            "Du bist am Zug", availTop = 100f, maxPillHeight = 25f,
            pillHeight = tallPill
        )
        assertClose(8f, r.size, "size")
        assertTrue(r.size < 10f)
        assertEquals(listOf("Du bist am Zug"), r.lines)
        assertFalse(r.ellipsizeFallback)
    }

    @Test
    fun vertical_guard_rewrap_may_become_single_line() {
        // Vom PO ausdrücklich freigegebenes Zusammenspiel: Hybrid scheitert
        // (auch bei shrinkFloor 9 passt der Text mit 63 px nicht in availTop
        // 60 px – zweizeilig bei voller Größe), der vertikale Guard senkt
        // weiter – ab size 8.5 passt der Text einzeilig in availTop
        // (59.5 px <= 60 px) und die Pille passt auch in die Höhe.
        val midPill: (Int, Float) -> Float = { count, size -> count * size * 1.5f }
        val r = select(
            "Du bist am Zug", availTop = 60f, maxPillHeight = 25f,
            pillHeight = midPill
        )
        assertClose(8.5f, r.size, "size")
        assertEquals(listOf("Du bist am Zug"), r.lines)
        assertFalse(r.ellipsizeFallback)
    }

    @Test
    fun initial_empty_result_shrinks_to_min_size_then_ellipsize_fallback() {
        // availTop 4 px: Selbst das erste Wort („Du“ = size px) passt bei
        // minSize 5 nicht – initial emptyList, Schleife Richtung minSize,
        // dann Ellipsize-Fallback.
        val r = select("Du bist am Zug", availTop = 4f, availBottom = 4f)
        assertTrue(r.ellipsizeFallback)
        assertClose(5f, r.size, "size")
        assertTrue(r.lines.isEmpty())
    }
}
