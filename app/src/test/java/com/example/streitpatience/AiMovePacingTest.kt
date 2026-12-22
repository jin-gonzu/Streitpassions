package com.example.streitpatience

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Unit-Tests für [AiMovePacing] (TODO „KI baut in einem Zug eine Folge auf
 * eine Spalte auf – wirkt wie 2 Karten auf einmal“): Die KI spielt
 * regelkonform einzelne Züge; die Mindest-Sichtzeit zwischen zwei
 * KI-Kartenzügen und der kurze Ziel-Puls stellen sicher, dass zwei
 * Einzelzüge auf derselben Spalte nie wie ein Sequenz-Zug wirken.
 */
class AiMovePacingTest {

    // ========== nextStepDelayMs: Mindest-Sichtzeit ==========

    @Test
    fun delay_withoutCardMove_isConfiguredTempo() {
        // Kein Kartenzug seit Zugbeginn: Tempo unverändert (auch „schnell“).
        assertEquals(200L, AiMovePacing.nextStepDelayMs(200L, 1_000L, null))
        assertEquals(1_000L, AiMovePacing.nextStepDelayMs(1_000L, 1_000L, null))
        assertEquals(2_000L, AiMovePacing.nextStepDelayMs(2_000L, 1_000L, null))
    }

    @Test
    fun delay_fastTempo_rightAfterMove_isMinVisibleTime() {
        // Tempo „schnell“ (200 ms): Direkt nach einem Kartenzug wartet der
        // nächste Schritt die volle Mindest-Sichtzeit, statt nach 200 ms
        // sofort den Folgezug auf dieselbe Spalte zu setzen.
        val now = 10_000L
        assertEquals(
            AiMovePacing.MOVE_MIN_VISIBLE_MS,
            AiMovePacing.nextStepDelayMs(200L, now, now)
        )
    }

    @Test
    fun delay_fastTempo_partlyElapsedMove_restsOfVisibleTime() {
        // 350 ms des Sichtbarkeitsfensters sind verstrichen → Restzeit.
        val moveAt = 10_000L
        val now = moveAt + 350L
        assertEquals(
            AiMovePacing.MOVE_MIN_VISIBLE_MS - 350L,
            AiMovePacing.nextStepDelayMs(200L, now, moveAt)
        )
    }

    @Test
    fun delay_fastTempo_afterVisibleWindow_isConfiguredTempo() {
        // Fenster abgelaufen (bzw. überfällig): nur noch das eingestellte
        // Tempo – die Mindest-Sichtzeit verzögert nichts unnötig.
        val moveAt = 10_000L
        assertEquals(
            200L,
            AiMovePacing.nextStepDelayMs(200L, moveAt + AiMovePacing.MOVE_MIN_VISIBLE_MS, moveAt)
        )
        assertEquals(
            200L,
            AiMovePacing.nextStepDelayMs(200L, moveAt + 60_000L, moveAt)
        )
    }

    @Test
    fun delay_slowerTempo_isNeverShortenedByPacing() {
        // Tempo „normal“/„langsam“ (>= Mindest-Sichtzeit): pacing darf das
        // eingestellte Tempo nie verkürzen – es bleibt unverändert.
        val moveAt = 10_000L
        for (configured in longArrayOf(600L, 1_000L, 2_000L)) {
            assertEquals(
                configured,
                AiMovePacing.nextStepDelayMs(configured, moveAt, moveAt)
            )
            assertEquals(
                configured,
                AiMovePacing.nextStepDelayMs(configured, moveAt + 250L, moveAt)
            )
        }
    }

    @Test
    fun delay_mediumTempo_belowVisibleTime_isWidenedNotShortened() {
        // Zwischen-Tempo (500 ms): Direkt nach dem Zug wird auf die
        // Mindest-Sichtzeit geweitet; das eingestellte Tempo wird nur
        // verlängert, nie verkürzt.
        val moveAt = 10_000L
        assertEquals(
            AiMovePacing.MOVE_MIN_VISIBLE_MS,
            AiMovePacing.nextStepDelayMs(500L, moveAt, moveAt)
        )
        // Nach 200 ms verstrichener Sichtzeit: Rest 400 ms > Tempo 500 ms?
        // Nein – Restzeit 400 ms, Tempo 500 ms → Tempo gewinnt.
        assertEquals(
            500L,
            AiMovePacing.nextStepDelayMs(500L, moveAt + 200L, moveAt)
        )
    }

    // ========== flashProgress: Ziel-Puls ==========

    @Test
    fun flash_withoutMove_isNull() {
        assertNull(AiMovePacing.flashProgress(1_000L, null))
    }

    @Test
    fun flash_atMoveTime_isFull() {
        val moveAt = 5_000L
        assertEquals(1f, AiMovePacing.flashProgress(moveAt, moveAt)!!, 0.0001f)
    }

    @Test
    fun flash_decaysLinearly() {
        val moveAt = 5_000L
        val half = AiMovePacing.flashProgress(moveAt + AiMovePacing.MOVE_MIN_VISIBLE_MS / 2, moveAt)
        assertEquals(0.5f, half!!, 0.01f)
        val quarter = AiMovePacing.flashProgress(moveAt + 3 * AiMovePacing.MOVE_MIN_VISIBLE_MS / 4, moveAt)
        assertEquals(0.25f, quarter!!, 0.01f)
    }

    @Test
    fun flash_afterVisibleWindow_isNull() {
        val moveAt = 5_000L
        assertNull(AiMovePacing.flashProgress(moveAt + AiMovePacing.MOVE_MIN_VISIBLE_MS, moveAt))
        assertNull(AiMovePacing.flashProgress(moveAt + 60_000L, moveAt))
    }

    @Test
    fun flash_forFutureTimestamp_isNull() {
        // Uhr noch vor dem Zug (z. B. Zeitstempel-Reset): kein Puls.
        assertNull(AiMovePacing.flashProgress(4_999L, 5_000L))
    }
}
