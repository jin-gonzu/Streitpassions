package com.example.streitpatience

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

class ScoreStoreTest {
    private lateinit var store: ScoreStore

    @Before
    fun setUp() {
        store = ScoreStore()
    }

    // ========== ERGEBNISSE EINTRAGEN ==========

    @Test
    fun testRecordGame_RedWins_CountsWinAndLoss() {
        store.recordGame("Anna", "Ben", 0)
        assertEquals(1, store.statsFor("Anna").wins)
        assertEquals(0, store.statsFor("Anna").losses)
        assertEquals(1, store.statsFor("Ben").losses)
        assertEquals(0, store.statsFor("Ben").wins)
    }

    @Test
    fun testRecordGame_BlackWins_CountsWinAndLoss() {
        store.recordGame("Anna", "Ben", 1)
        assertEquals(1, store.statsFor("Ben").wins)
        assertEquals(1, store.statsFor("Anna").losses)
    }

    @Test
    fun testRecordGame_Draw_CountsDrawForBoth() {
        store.recordGame("Anna", "Ben", null)
        assertEquals(1, store.statsFor("Anna").draws)
        assertEquals(1, store.statsFor("Ben").draws)
        assertEquals(0, store.statsFor("Anna").wins)
        assertEquals(0, store.statsFor("Anna").losses)
    }

    @Test
    fun testRecordGame_MultipleGames_Accumulates() {
        store.recordGame("Anna", "Ben", 0)
        store.recordGame("Anna", "Ben", 0)
        store.recordGame("Anna", "Ben", 1)
        store.recordGame("Anna", "Ben", null)
        val anna = store.statsFor("Anna")
        val ben = store.statsFor("Ben")
        assertEquals(2, anna.wins)
        assertEquals(1, anna.losses)
        assertEquals(1, anna.draws)
        assertEquals(4, anna.games)
        assertEquals(1, ben.wins)
        assertEquals(2, ben.losses)
        assertEquals(1, ben.draws)
    }

    @Test
    fun testRecordGame_EmptyNames_FallBackToDefaults() {
        store.recordGame("  ", "", 0)
        assertEquals(1, store.statsFor(ScoreStore.DEFAULT_RED).wins)
        assertEquals(1, store.statsFor(ScoreStore.DEFAULT_BLACK).losses)
    }

    @Test
    fun testRecordGame_NamesAreTrimmed() {
        store.recordGame("  Anna ", "Ben", 0)
        assertEquals(1, store.statsFor("Anna").wins)
    }

    @Test
    fun testStatsFor_UnknownPlayer_AllZero() {
        val stats = store.statsFor("Niemand")
        assertEquals(0, stats.wins)
        assertEquals(0, stats.losses)
        assertEquals(0, stats.draws)
        assertEquals(0, stats.games)
    }

    // ========== HIGHSCORES ==========

    @Test
    fun testLeaderboard_SortedByWinsDescending() {
        store.recordGame("Anna", "Ben", 0) // Anna 1 Sieg
        store.recordGame("Anna", "Ben", 0) // Anna 2 Siege
        store.recordGame("Ben", "Clara", 1) // Clara 1 Sieg (Schwarz gewinnt)
        val board = store.leaderboard()
        assertEquals(listOf("Anna", "Clara", "Ben"), board.map { it.name })
        assertEquals(2, board[0].wins)
        assertEquals(1, board[1].wins)
        assertEquals(0, board[2].wins)
    }

    @Test
    fun testLeaderboard_SameWins_DrawsAsTiebreaker() {
        store.recordGame("Anna", "Ben", 0) // Anna 1 S
        store.recordGame("Ben", "Clara", 1) // Clara (Schwarz) 1 S
        store.recordGame("Clara", "Dora", null) // Clara 1 U, Dora 1 U
        val board = store.leaderboard()
        // Anna und Clara je 1 Sieg; Clara zuerst wegen des Unentschiedens
        assertEquals(listOf("Clara", "Anna", "Dora", "Ben"), board.map { it.name })
    }

    @Test
    fun testLeaderboard_EmptyStore_EmptyList() {
        assertTrue(store.leaderboard().isEmpty())
    }

    // ========== PERSISTENZ ==========

    @Test
    fun testSerializeParse_RoundTrip() {
        store.recordGame("Anna", "Ben", 0)
        store.recordGame("Anna", "Ben", null)
        store.recordGame("Clara", "Anna", 1)
        val json = store.serialize()

        val restored = ScoreStore()
        restored.parse(json)
        assertEquals(store.leaderboard(), restored.leaderboard())
    }

    @Test
    fun testParse_EmptyArray_KeepsStoreEmpty() {
        store.parse("[]")
        assertTrue(store.leaderboard().isEmpty())
    }

    @Test
    fun testParse_ReplacesPreviousContent() {
        store.recordGame("Anna", "Ben", 0)
        val other = ScoreStore()
        other.recordGame("Clara", "Dora", 1) // Dora (Schwarz) gewinnt
        store.parse(other.serialize())
        assertEquals(0, store.statsFor("Anna").games)
        assertEquals(0, store.statsFor("Clara").wins)
        assertEquals(1, store.statsFor("Clara").losses)
        assertEquals(1, store.statsFor("Dora").wins)
    }

    @Test
    fun testParse_MalformedJsonAfterValidEntry_KeepsPreviousContent() {
        store.recordGame("Anna", "Ben", 0)
        val malformed = "[{\"name\":\"Clara\",\"wins\":1,\"losses\":0,\"draws\":0}, kaputt]"

        try {
            store.parse(malformed)
            fail("Kaputtes JSON hätte abgelehnt werden müssen")
        } catch (expected: Exception) {
            // Erwartet: Der vorherige Stand bleibt unangetastet.
        }

        assertEquals(1, store.statsFor("Anna").wins)
        assertEquals(0, store.statsFor("Clara").games)
    }

    // ========== NAMENS-NORMALISIERUNG ==========

    @Test
    fun testNormalize_EmptyName_UsesFallback() {
        assertEquals("Rot", ScoreStore.normalize("", "Rot"))
        assertEquals("Rot", ScoreStore.normalize("   ", "Rot"))
    }

    @Test
    fun testNormalize_TrimsWhitespace() {
        assertEquals("Anna", ScoreStore.normalize("  Anna  ", "Rot"))
    }

    @Test
    fun testNormalize_KeepsCase() {
        assertEquals("anNA", ScoreStore.normalize("anNA", "Rot"))
    }

    @Test
    fun testNormalize_CapsAt20Chars() {
        assertEquals(20, ScoreStore.normalize("a".repeat(100), "Rot").length)
        assertEquals("abcdefghijklmnopqrst", ScoreStore.normalize("abcdefghijklmnopqrstuvwxyz", "Rot"))
    }

    @Test
    fun testNormalize_ShortNamesStayUnchanged() {
        assertEquals("Anna", ScoreStore.normalize("Anna", "Rot"))
        assertEquals("abcdefghijklmnop", ScoreStore.normalize("abcdefghijklmnop", "Rot"))
    }

    @Test
    fun testRecordGame_LongNames_AreCappedConsistently() {
        // Issue #77: recordGame und statsFor normalisieren beide – ein langer
        // Name wird überall auf 20 Zeichen gekappt und bleibt auffindbar.
        val longName = "abcdefghijklmnopqrstuvwxyz"
        store.recordGame(longName, "Ben", 0)
        assertEquals(1, store.statsFor(longName).wins)
        assertEquals(1, store.statsFor("abcdefghijklmnopqrst").wins)
    }

    // ========== KI-STUFEN-BILANZ (Unfair-Freischaltung) ==========

    @Test
    fun testRecordAiGame_HumanWins_CountsWinForDifficulty() {
        store.recordAiGame(AiDifficulty.HARD, 0)
        val stats = store.aiStatsFor(AiDifficulty.HARD)
        assertEquals(1, stats.wins)
        assertEquals(0, stats.losses)
        assertEquals(0, stats.draws)
        assertTrue(store.hasBeaten(AiDifficulty.HARD))
    }

    @Test
    fun testRecordAiGame_KitWins_CountsLossWithoutUnlock() {
        store.recordAiGame(AiDifficulty.HARD, 1)
        val stats = store.aiStatsFor(AiDifficulty.HARD)
        assertEquals(0, stats.wins)
        assertEquals(1, stats.losses)
        assertFalse(store.hasBeaten(AiDifficulty.HARD))
    }

    @Test
    fun testRecordAiGame_Draw_CountsDrawWithoutUnlock() {
        store.recordAiGame(AiDifficulty.HARD, null)
        assertEquals(1, store.aiStatsFor(AiDifficulty.HARD).draws)
        assertFalse(store.hasBeaten(AiDifficulty.HARD))
    }

    @Test
    fun testAiStatsPerDifficulty_AreIndependent() {
        store.recordAiGame(AiDifficulty.HARD, 0)
        store.recordAiGame(AiDifficulty.HARD, 0)
        store.recordAiGame(AiDifficulty.EASY, 1)
        assertEquals(2, store.aiStatsFor(AiDifficulty.HARD).wins)
        assertEquals(1, store.aiStatsFor(AiDifficulty.EASY).losses)
        assertEquals(0, store.aiStatsFor(AiDifficulty.MEDIUM).games)
        assertEquals(0, store.aiStatsFor(AiDifficulty.EXPERT).games)
    }

    @Test
    fun testAiStatsFor_UnknownDifficulty_IsZero() {
        assertEquals(0, store.aiStatsFor(AiDifficulty.EXPERT).games)
        assertFalse(store.hasBeaten(AiDifficulty.EXPERT))
    }

    @Test
    fun testAiStatsSerialize_Roundtrip() {
        store.recordAiGame(AiDifficulty.HARD, 0)
        store.recordAiGame(AiDifficulty.HARD, 1)
        store.recordAiGame(AiDifficulty.EASY, null)

        val restored = ScoreStore()
        restored.parseAiStats(store.serializeAiStats())

        assertEquals(1, restored.aiStatsFor(AiDifficulty.HARD).wins)
        assertEquals(1, restored.aiStatsFor(AiDifficulty.HARD).losses)
        assertEquals(1, restored.aiStatsFor(AiDifficulty.EASY).draws)
        assertEquals(0, restored.aiStatsFor(AiDifficulty.MEDIUM).games)
        assertTrue(restored.hasBeaten(AiDifficulty.HARD))
    }

    @Test
    fun testAiStatsSerialize_OmitsEmptyDifficulties() {
        store.recordAiGame(AiDifficulty.MEDIUM, 0)
        val json = store.serializeAiStats()
        assertTrue(json.contains("MEDIUM"))
        assertFalse(json.contains("HARD"))
        assertFalse(json.contains("EXPERT"))
    }

    @Test
    fun testParseAiStats_SkipsUnknownDifficultyNames() {
        // Zukunfts- oder Alt-Namen dürfen den Import nicht abbrechen.
        store.parseAiStats("""[{"difficulty":"LEGENDARY","wins":5},{"difficulty":"HARD","wins":1}]""")
        assertEquals(1, store.aiStatsFor(AiDifficulty.HARD).wins)
        assertEquals(0, store.aiStatsFor(AiDifficulty.EASY).games)
    }

    @Test
    fun testClear_RemovesAiStatsToo() {
        store.recordAiGame(AiDifficulty.HARD, 0)
        store.clear()
        assertEquals(0, store.aiStatsFor(AiDifficulty.HARD).games)
        assertFalse(store.hasBeaten(AiDifficulty.HARD))
    }

    @Test
    fun testPlayerSerialize_FormatUnchangedByAiStats() {
        // Formatgarantie: serialize() bleibt das reine Spieler-Array, auch
        // wenn KI-Stufen-Bilanzen existieren (eigener Prefs-Schlüssel).
        store.recordGame("Anna", "Ben", 0)
        store.recordAiGame(AiDifficulty.HARD, 0)
        val json = store.serialize()
        assertTrue(json.startsWith("["))
        assertFalse(json.contains("difficulty"))
    }
}
