package com.example.streitpatience

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * Tests für [GameViewRenderer.computeCardTextSizes] (Issue #76): Karten-Texte
 * (Rang + Suit) skalieren mit dem System-Schriftfaktor scaledDensity/density,
 * mit Clamping nach unten (nie unter heutiges Maß) und oben (max. Faktor) sowie
 * Fit-Clamp per Breitenmessung, damit der Text die Karte nie verlässt.
 * Die Breitenmessung wird als Lambda injiziert – hier deterministische
 * Fake-Messungen ohne Android.
 */
class CardTextSizesTest {

    /** Fake-Messung: 0.6em pro Zeichen (nahe an echten Roboto-Ziffern 0.562em
     *  zzgl. Fake-Bold). */
    private val measure06: (String, Float) -> Float = { s, size -> s.length * size * 0.6f }

    private fun assertClose(expected: Float, actual: Float, what: String) {
        assertTrue("$what: erwartet $expected, war $actual", abs(expected - actual) < 0.01f)
    }

    @Test
    fun font_scale_1_0_reproduces_todays_look_exactly() {
        // cardW 100: Rang 40 px (w*0.40), Suit 42 px (w*0.42) – wie bisher.
        val s = GameViewRenderer.computeCardTextSizes(100f, "A", "♥", 1.0f, measure06)
        assertClose(40f, s.rankSize, "rankSize")
        assertClose(42f, s.suitSize, "suitSize")
    }

    @Test
    fun font_scale_1_0_never_clamps_todays_sizes_even_for_rank_10() {
        // „10“ bei Faktor 1.0: 2 Zeichen * 40 px * 0.6 = 48 px <= maxW 52 px –
        // die heutige Größe wird also nie angetastet.
        val s = GameViewRenderer.computeCardTextSizes(100f, "10", "♥", 1.0f, measure06)
        assertClose(40f, s.rankSize, "rankSize")
        assertClose(42f, s.suitSize, "suitSize")
    }

    @Test
    fun smaller_system_font_never_shrinks_below_todays_size() {
        // font_scale 0.85 (und sogar 0.5): Faktor wird nach unten auf 1.0
        // geclampt – Karten-Texte schrumpfen nie unter das heutige Maß.
        for (scale in listOf(0.85f, 0.5f)) {
            val s = GameViewRenderer.computeCardTextSizes(100f, "A", "♥", scale, measure06)
            assertClose(40f, s.rankSize, "rankSize@$scale")
            assertClose(42f, s.suitSize, "suitSize@$scale")
        }
    }

    @Test
    fun font_scale_1_3_grows_by_factor_1_3() {
        val s = GameViewRenderer.computeCardTextSizes(100f, "A", "♥", 1.3f, measure06)
        assertClose(52f, s.rankSize, "rankSize")   // 40 * 1.3
        assertClose(54.6f, s.suitSize, "suitSize") // 42 * 1.3
    }

    @Test
    fun font_scale_above_max_is_capped() {
        // font_scale 1.5 und 2.0: Faktor auf MAX_FONT_FACTOR (1.3) geclampt.
        for (scale in listOf(1.5f, 2.0f)) {
            val s = GameViewRenderer.computeCardTextSizes(100f, "A", "♥", scale, measure06)
            assertClose(52f, s.rankSize, "rankSize@$scale")
            assertClose(54.6f, s.suitSize, "suitSize@$scale")
        }
    }

    @Test
    fun rank_10_is_fit_clamped_at_font_scale_1_5() {
        // Overflow-Gefahr (Issue #76): „10“ bei Faktor 1.3 wäre
        // 2 * 52 px * 0.6 = 62.4 px > maxW 52 px -> proportional geclampt.
        val s = GameViewRenderer.computeCardTextSizes(100f, "10", "♥", 1.5f, measure06)
        assertTrue("rankSize muss geclampt sein", s.rankSize < 52f)
        assertClose(52f * 52f / 62.4f, s.rankSize, "rankSize")
        // Nach dem Clamp passt die Breite exakt in die Max-Grenze ...
        assertTrue(measure06("10", s.rankSize) <= 52.01f)
        // ... und der Rank wächst trotz Clamp noch über das heutige Maß (40 px).
        assertTrue("rankSize ueber heutigem Maß", s.rankSize > 40f)
        // Der Suit ist schmal und bleibt ungeclampt.
        assertClose(54.6f, s.suitSize, "suitSize")
    }

    @Test
    fun wide_suit_symbol_is_fit_clamped() {
        // Fake-Messung mit breitem Kreuz-Symbol (1.2em), Rest 0.6em.
        val wideClub: (String, Float) -> Float = { s, size ->
            if (s == "♣") size * 1.2f else s.length * size * 0.6f
        }
        val s = GameViewRenderer.computeCardTextSizes(100f, "A", "♣", 1.3f, wideClub)
        // Rang bleibt ungeclampt (31.2 px <= 52 px) ...
        assertClose(52f, s.rankSize, "rankSize")
        // ... Suit wird von 54.6 px auf die Max-Breite geclampt.
        assertTrue("suitSize muss geclampt sein", s.suitSize < 54.6f)
        assertTrue(wideClub("♣", s.suitSize) <= 52.01f)
        assertClose(54.6f * 52f / (54.6f * 1.2f), s.suitSize, "suitSize")
    }

    @Test
    fun clamped_text_never_exceeds_max_width() {
        // Invariante über verschiedene Faktoren und Texte: Nach der Berechnung
        // passt jede Textbreite in maxW (52 % der Kartenbreite).
        for (scale in listOf(1.0f, 1.15f, 1.3f, 1.5f)) {
            for (rank in listOf("A", "10", "K")) {
                val s = GameViewRenderer.computeCardTextSizes(100f, rank, "♣", scale, measure06)
                assertTrue(measure06(rank, s.rankSize) <= 52.01f)
                assertTrue(measure06("♣", s.suitSize) <= 52.01f)
                // Nie unter das heutige Maß (Faktor >= 1), solange der Fit
                // das heutige Maß nicht selbst überschreitet.
                assertTrue(s.rankSize >= 40f || measure06(rank, 40f) > 52f)
                assertTrue(s.suitSize >= 42f || measure06("♣", 42f) > 52f)
            }
        }
    }
}
