package com.example.streitpatience

import org.junit.Assert.assertEquals
import org.junit.Test

class FoundationPlaceholderTest {

    @Test
    fun redSuitsKeepOriginalSymbol() {
        assertEquals("♥", GameViewRenderer.foundationSymbol(Suit.HERZ))
        assertEquals("♦", GameViewRenderer.foundationSymbol(Suit.KARO))
    }

    @Test
    fun blackSuitsUseTextVariationSelector() {
        assertEquals("♣\uFE0E", GameViewRenderer.foundationSymbol(Suit.KREUZ))
        assertEquals("♠\uFE0E", GameViewRenderer.foundationSymbol(Suit.PIK))
    }
}
