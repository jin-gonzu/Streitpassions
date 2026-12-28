package com.example.streitpatience

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tests für [BaseGameView.wrapStatusText] (Issue #76): zweizeiliger Umbruch
 * des TopBar-Zugstatus statt Verkleinern/Abschneiden. Die Breitenmessung wird
 * als Lambda injiziert – hier eine deterministische Fake-Messung ohne Android
 * (0.5em pro Zeichen, d. h. bei size 10 genau 5 px pro Zeichen).
 */
class WrapStatusTextTest {

    /** Fake-Messung: 0.5 * size pro Zeichen. */
    private val measure: (String, Float) -> Float = { s, size -> s.length * size * 0.5f }

    @Test
    fun fits_on_one_line_returns_single_line() {
        // 15 Zeichen * 5 px = 75 px <= availTop 100 px; availBottom ist fuer
        // die Ein-Zeilen-Entscheidung irrelevant (hier absichtlich klein).
        val lines = BaseGameView.wrapStatusText("Du bist am Zug", 10f, 100f, 10f, measure)
        assertEquals(listOf("Du bist am Zug"), lines)
    }

    @Test
    fun exact_fit_on_one_line_is_not_wrapped() {
        // 12 Zeichen * 5 px = 60 px == availTop 60 px (Grenze zaehlt als passt)
        val lines = BaseGameView.wrapStatusText("aaaa bbb ccc", 10f, 60f, 10f, measure)
        assertEquals(listOf("aaaa bbb ccc"), lines)
    }

    @Test
    fun wraps_greedy_into_two_lines() {
        // availTop 60 px = 12 Zeichen: Zeile 1 wird so voll wie moeglich
        // gefuellt ("aa bb cc dd" = 11 Zeichen = 55 px), Zeile 2 so kurz
        // wie moeglich („ee“).
        val lines = BaseGameView.wrapStatusText("aa bb cc dd ee", 10f, 60f, 200f, measure)
        assertEquals(listOf("aa bb cc dd", "ee"), lines)
        // Die Zeilen reproduzieren zusammen den Originaltext.
        assertEquals("aa bb cc dd ee", lines.joinToString(" "))
    }

    @Test
    fun second_line_must_fit_availBottom_otherwise_empty() {
        // Zeile 2 („ee“ = 10 px) passt nicht in availBottom 5 px.
        val lines = BaseGameView.wrapStatusText("aa bb cc dd ee", 10f, 60f, 5f, measure)
        assertTrue(lines.isEmpty())
    }

    @Test
    fun second_line_exact_fit_on_availBottom_is_accepted() {
        // Zeile 2 („ee“ = 10 px) == availBottom 10 px (Grenze zaehlt als passt)
        val lines = BaseGameView.wrapStatusText("aa bb cc dd ee", 10f, 60f, 10f, measure)
        assertEquals(listOf("aa bb cc dd", "ee"), lines)
    }

    @Test
    fun single_word_longer_than_availTop_returns_empty() {
        // Ein einzelnes Wort (15 Zeichen = 75 px) passt nicht in availTop
        // 60 px – auch availBottom hilft nicht, der Aufrufer senkt die Size.
        val lines = BaseGameView.wrapStatusText("Superlangeswort", 10f, 60f, 500f, measure)
        assertTrue(lines.isEmpty())
    }

    @Test
    fun first_word_alone_exceeding_availTop_returns_empty() {
        // Erstes Wort zu breit fuer Zeile 1 -> kein Umbruch moeglich.
        val lines = BaseGameView.wrapStatusText("Superlangeswort ist am Zug", 10f, 60f, 500f, measure)
        assertTrue(lines.isEmpty())
    }

    @Test
    fun empty_text_returns_single_empty_line() {
        // Doku des Ist-Verhaltens: leerer Text "passt" auf jede Zeile.
        val lines = BaseGameView.wrapStatusText("", 10f, 100f, 50f, measure)
        assertEquals(listOf(""), lines)
    }

    @Test
    fun long_status_text_wraps_into_two_lines() {
        // Praxisfall: langer Stopp-Hinweis (Issue #76). availTop 60 px
        // (12 Zeichen), availBottom 200 px (40 Zeichen).
        val text = "Klopfen Rot muss den Pflichtzug ausfuehren"
        val lines = BaseGameView.wrapStatusText(text, 10f, 60f, 200f, measure)
        assertEquals(2, lines.size)
        assertEquals(text, lines.joinToString(" "))
        assertTrue(lines[0].length * 5f <= 60f)
        assertTrue(lines[1].length * 5f <= 200f)
    }

    @Test
    fun middle_dot_is_omitted_at_wrap_boundary() {
        // „Computer · Schwer“ darf nicht als „Computer ·“ / „Schwer“ oder
        // „Computer“ / „· Schwer“ umbrechen.
        val text = "Computer · Schwer"
        val trailingDot = BaseGameView.wrapStatusText(text, 10f, 60f, 200f, measure)
        assertEquals(listOf("Computer", "Schwer"), trailingDot)

        val leadingDot = BaseGameView.wrapStatusText(text, 10f, 45f, 200f, measure)
        assertEquals(listOf("Computer", "Schwer"), leadingDot)
    }
}
