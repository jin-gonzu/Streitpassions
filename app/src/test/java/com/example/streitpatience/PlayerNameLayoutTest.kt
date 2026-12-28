package com.example.streitpatience

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Tests für die zweizeilige, rechtsbündig gezeichnete Spielername-Darstellung. */
class PlayerNameLayoutTest {

    private val measure: (String, Float) -> Float = { text, size ->
        text.length * size * 0.6f
    }

    private val ellipsize: (String, Float, Float) -> String = { text, size, maxWidth ->
        if (measure(text, size) <= maxWidth) {
            text
        } else {
            var fitted = "…"
            for (length in 1..text.length) {
                val candidate = text.substring(0, length).trimEnd() + "…"
                if (measure(candidate, size) <= maxWidth) fitted = candidate else break
            }
            fitted
        }
    }

    private fun layout(
        name: String,
        baseSize: Float = 40f,
        minSize: Float = 20f,
        maxWidth: Float
    ) = GameViewRenderer.layoutPlayerName(
        name, baseSize, minSize, maxWidth, measure, ellipsize
    )

    @Test
    fun short_name_stays_on_one_line_at_base_size() {
        val result = layout("COMPUTER", maxWidth = 200f)

        assertEquals(listOf("COMPUTER"), result.lines)
        assertEquals(40f, result.textSize, 0.01f)
    }

    @Test
    fun long_single_word_wraps_without_losing_characters() {
        val name = "ALEXANDRIAMAXIMILIOT"
        val result = layout(name, maxWidth = 240f)

        assertEquals(2, result.lines.size)
        assertEquals(name, result.lines.joinToString(""))
        assertEquals(40f, result.textSize, 0.01f)
    }

    @Test
    fun name_with_spaces_wraps_at_word_boundary() {
        val result = layout("MAX MUSTERMANN", maxWidth = 250f)

        assertEquals(listOf("MAX", "MUSTERMANN"), result.lines)
    }

    @Test
    fun long_name_uses_larger_than_minimum_size_when_possible() {
        val name = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcd"
        val result = layout(name, maxWidth = 200f)

        assertTrue(result.lines.size <= 2)
        assertTrue(result.textSize > 20f)
        assertTrue(result.textSize < 40f)
        assertEquals(name, result.lines.joinToString(""))
    }

    @Test
    fun extreme_narrow_width_falls_back_to_two_ellipsized_lines() {
        val result = layout(
            "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmn",
            maxWidth = 100f
        )

        assertEquals(2, result.lines.size)
        assertTrue(result.lines.all { measure(it, result.textSize) <= 100.01f })
        assertTrue(result.lines.last().endsWith("…"))
    }
}
