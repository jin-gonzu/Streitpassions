package com.example.streitpatience

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tests zur vergrößerten Anzeige der aufgedeckten Handkarte (Issue #1).
 */
class HandCardZoomTest {

    @Test
    fun autoModus_zeigtImmerWennAufgedeckt() {
        assertTrue(HandCardZoom.showEnlarged(HandCardZoomMode.AUTO, tapZoomed = false, topFaceUp = true))
        assertTrue(HandCardZoom.showEnlarged(HandCardZoomMode.AUTO, tapZoomed = true, topFaceUp = true))
    }

    @Test
    fun verdeckteKarte_wirdNieVergroessert() {
        assertFalse(HandCardZoom.showEnlarged(HandCardZoomMode.AUTO, tapZoomed = true, topFaceUp = false))
        assertFalse(HandCardZoom.showEnlarged(HandCardZoomMode.TAP, tapZoomed = true, topFaceUp = false))
    }

    @Test
    fun tippModus_nurNachTipp() {
        assertFalse(HandCardZoom.showEnlarged(HandCardZoomMode.TAP, tapZoomed = false, topFaceUp = true))
        assertTrue(HandCardZoom.showEnlarged(HandCardZoomMode.TAP, tapZoomed = true, topFaceUp = true))
    }
}
