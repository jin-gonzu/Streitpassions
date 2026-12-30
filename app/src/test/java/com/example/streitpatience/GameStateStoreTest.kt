package com.example.streitpatience

import android.content.SharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tests für die Persistenz-Schicht GameStateStore (ausgelagert aus
 * MainActivity). Absicherung der garantierten Randbedingungen:
 * - Game.serialize()/deserialize() wird unverändert durchgereicht
 *   (Multiplayer-Sync und gespeicherte Spielstände hängen am Format).
 * - Checkpoints sind versioniert; unversionierte Alt-Stände werden bewusst verworfen.
 */
class GameStateStoreTest {

    // ========== Spielstand-Checkpoint ==========

    @Test
    fun testSaveGameState_RunningGame_StoresSerializeByteIdentical() {
        val prefs = InMemoryPrefs()
        val store = GameStateStore(prefs)
        val game = Game()
        game.vsAi = true
        game.currentPlayer = 1

        store.saveGameState(game, gameStarted = true)

        // Der gespeicherte String ist exakt Game.serialize() – kein Umschreiben
        assertEquals(game.serialize(), prefs.getString("savedGame", null))
    }

    @Test
    fun testSaveGameState_NotStarted_WritesNothing() {
        val prefs = InMemoryPrefs()
        val store = GameStateStore(prefs)

        store.saveGameState(Game(), gameStarted = false)

        assertNull(prefs.getString("savedGame", null))
    }

    @Test
    fun testSaveGameState_NotStarted_RemovesPreviouslySavedGame() {
        val prefs = InMemoryPrefs()
        val store = GameStateStore(prefs)
        val running = Game()
        store.saveGameState(running, gameStarted = true)

        // Keine laufende Partie mehr (gameStarted false, z. B. nach
        // „Spiel beenden“): der alte Checkpoint darf nicht liegen bleiben
        store.saveGameState(running, gameStarted = false)

        assertNull(prefs.getString("savedGame", null))
    }

    @Test
    fun testEndedGame_DoesNotRestoreAfterAppRestart() {
        // Repro: laufendes Spiel → „Spiel beenden“ bestätigt → App geschlossen
        // → neu geöffnet. Es darf kein Spielstand wiederhergestellt werden.
        val prefs = InMemoryPrefs()
        val store = GameStateStore(prefs)
        val running = Game()
        running.vsAi = true
        store.saveGameState(running, gameStarted = true)

        // „Spiel beenden“ bestätigt (MainActivity: gameStarted = false und
        // clearSavedGame), dann App geschlossen (onPause mit gameStarted = false)
        store.clearSavedGame()
        store.saveGameState(running, gameStarted = false)

        assertNull(prefs.getString("savedGame", null))
        assertFalse(store.restoreSavedGame(Game()))
    }

    @Test
    fun testSaveGameState_FinishedGame_KeepsCheckpointForResultRecovery() {
        val prefs = InMemoryPrefs()
        val store = GameStateStore(prefs)
        val finished = Game()
        finished.winner = 0

        store.saveGameState(finished, gameStarted = true)

        assertEquals(finished.serialize(), prefs.getString("savedGame", null))
    }

    @Test
    fun testRestoreSavedGame_RoundtripRestoresRunningGame() {
        val prefs = InMemoryPrefs()
        val store = GameStateStore(prefs)
        val original = Game()
        original.vsAi = true
        original.currentPlayer = 1
        store.saveGameState(original, gameStarted = true)

        val restored = Game() // neues, anders gemischtes Spiel
        assertTrue(store.restoreSavedGame(restored))

        // Wiederhergestellter Zustand serialisiert identisch zum Original
        assertEquals(original.serialize(), restored.serialize())
        assertEquals(1, restored.currentPlayer)
        assertTrue(restored.vsAi)
    }

    @Test
    fun testRestoreSavedGame_NoSavedGame_ReturnsFalse() {
        val store = GameStateStore(InMemoryPrefs())
        assertFalse(store.restoreSavedGame(Game()))
    }

    @Test
    fun testRestoreSavedGame_LegacyCheckpointWithoutVersion_IsDiscarded() {
        val prefs = InMemoryPrefs()
        val store = GameStateStore(prefs)
        prefs.edit().putString("savedGame", Game().serialize()).apply()

        assertFalse(store.restoreSavedGame(Game()))
        assertNull(prefs.getString("savedGame", null))
        assertEquals(0, prefs.getInt("savedGameVersion", 0))
    }

    @Test
    fun testSaveGameState_OnlineGame_RemovesLocalCheckpoint() {
        val prefs = InMemoryPrefs()
        val store = GameStateStore(prefs)
        val running = Game()
        store.saveGameState(running, gameStarted = true)

        store.saveGameState(running, gameStarted = true, localRestoreAllowed = false)

        assertNull(prefs.getString("savedGame", null))
        assertFalse(store.restoreSavedGame(Game()))
    }

    @Test
    fun testRestoreSavedGame_CorruptJson_ClearsAndReturnsFalse() {
        val prefs = InMemoryPrefs()
        val store = GameStateStore(prefs)
        prefs.edit().putInt("savedGameVersion", GameStateStore.CHECKPOINT_VERSION).putString("savedGame", "{kein gueltiges json").apply()

        assertFalse(store.restoreSavedGame(Game()))
        assertNull(prefs.getString("savedGame", null))
    }

    @Test
    fun testLoadScores_CorruptJsonAfterValidEntry_LeavesEmptyScores() {
        val prefs = InMemoryPrefs()
        prefs.edit().putString(
            "scores",
            "[{\"name\":\"Anna\",\"wins\":1,\"losses\":0,\"draws\":0}, kaputt]"
        ).apply()
        val store = GameStateStore(prefs)

        store.loadScores()

        assertEquals(0, store.statsFor("Anna").games)
    }

    @Test
    fun testRestoreSavedGame_FinishedGame_ReturnsStateForResultRecovery() {
        val prefs = InMemoryPrefs()
        val store = GameStateStore(prefs)
        val finished = Game()
        finished.winner = 1
        prefs.edit().putInt("savedGameVersion", GameStateStore.CHECKPOINT_VERSION).putString("savedGame", finished.serialize()).apply()
        val restored = Game()

        assertTrue(store.restoreSavedGame(restored))
        assertEquals(1, restored.winner)
    }

    @Test
    fun testRestoreSavedGame_Draw_ReturnsStateForResultRecovery() {
        val prefs = InMemoryPrefs()
        val store = GameStateStore(prefs)
        val drawn = Game()
        drawn.isDraw = true
        prefs.edit().putInt("savedGameVersion", GameStateStore.CHECKPOINT_VERSION).putString("savedGame", drawn.serialize()).apply()
        val restored = Game()

        assertTrue(store.restoreSavedGame(restored))
        assertTrue(restored.isDraw)
    }

    // ========== HUD-Spielzeit der laufenden Partie ==========

    @Test
    fun testHudElapsedMs_RoundtripAcrossRestartForSameGame() {
        val prefs = InMemoryPrefs()
        GameStateStore(prefs).saveHudElapsedMs("seed:123", 125_000L)

        // Nach dem App-Neustart gehört die gespeicherte Zeit zur selben Partie
        assertEquals(125_000L, GameStateStore(prefs).savedHudElapsedMs("seed:123"))
    }

    @Test
    fun testHudElapsedMs_OtherGameIdIsIgnored() {
        val prefs = InMemoryPrefs()
        GameStateStore(prefs).saveHudElapsedMs("seed:123", 125_000L)

        // Neue Partie (andere ID): die alte Zeit darf nicht einschleppen
        assertEquals(0L, GameStateStore(prefs).savedHudElapsedMs("seed:456"))
    }

    @Test
    fun testSaveGameState_NotStarted_RemovesHudElapsedToo() {
        val prefs = InMemoryPrefs()
        val store = GameStateStore(prefs)
        store.saveGameState(Game(), gameStarted = true)
        store.saveHudElapsedMs("seed:123", 60_000L)

        // Partie beendet: Spielstand und HUD-Zeit werden gemeinsam entfernt
        store.saveGameState(Game(), gameStarted = false)

        assertEquals(0L, store.savedHudElapsedMs("seed:123"))
    }

    // ========== Punktestand ==========

    @Test
    fun testRecordResult_PersistsScoreStoreJsonUnderScoresKey() {
        val prefs = InMemoryPrefs()
        val store = GameStateStore(prefs)

        store.recordResult("game-1", "Anna", "Ben", winner = 0)

        val json = prefs.getString("scores", null)
        assertTrue(json != null && json.contains("\"name\":\"Anna\""))
        assertEquals(1, store.statsFor("Anna").wins)
        assertEquals(1, store.statsFor("Ben").losses)
    }

    @Test
    fun testLoadScores_RestoresFromPreviouslyWrittenJson() {
        val prefs = InMemoryPrefs()
        GameStateStore(prefs).recordResult("game-1", "Anna", "Ben", winner = 0)

        val reloaded = GameStateStore(prefs)
        reloaded.loadScores()

        assertEquals(1, reloaded.statsFor("Anna").wins)
        assertEquals(1, reloaded.statsFor("Ben").losses)
    }

    @Test
    fun testRecordResult_SameIdAfterReload_CountsOnlyOnce() {
        val prefs = InMemoryPrefs()
        GameStateStore(prefs).recordResult("game-1", "Anna", "Ben", winner = 0)
        val reloaded = GameStateStore(prefs)
        reloaded.loadScores()

        assertFalse(reloaded.recordResult("game-1", "Anna", "Ben", winner = 0))

        assertEquals(1, reloaded.statsFor("Anna").wins)
        assertEquals(1, reloaded.statsFor("Ben").losses)
        assertEquals("game-1", reloaded.lastRecordedResultId())
    }

    @Test
    fun testRecordResult_DifferentId_CountsAgain() {
        val store = GameStateStore(InMemoryPrefs())
        assertTrue(store.recordResult("game-1", "Anna", "Ben", winner = 0))

        assertTrue(store.recordResult("game-2", "Anna", "Ben", winner = 0))

        assertEquals(2, store.statsFor("Anna").wins)
        assertEquals(2, store.statsFor("Ben").losses)
    }

    @Test
    fun testLoadScores_CorruptJson_LeavesEmptyScoresWithoutCrash() {
        val prefs = InMemoryPrefs()
        prefs.edit().putString("scores", "[kein json").apply()
        val store = GameStateStore(prefs)

        store.loadScores()

        assertEquals(0, store.statsFor("Anna").games)
    }

    // ========== Spielernamen & Einzelspieler-Modus ==========

    @Test
    fun testPlayerNamesAndVsAi_Roundtrip() {
        val prefs = InMemoryPrefs()
        val store = GameStateStore(prefs)

        val defaults = store.loadPlayerNames()
        assertEquals(ScoreStore.DEFAULT_RED, defaults.red)
        assertEquals(ScoreStore.DEFAULT_BLACK, defaults.black)
        assertFalse(store.loadVsAi())

        store.savePlayerNames("Anna", "Ben", vsAi = true)

        val second = GameStateStore(prefs)
        val names = second.loadPlayerNames()
        assertEquals("Anna", names.red)
        assertEquals("Ben", names.black)
        assertTrue(second.loadVsAi())
    }

    // ========== Schwierigkeit des Computergegners (Issue #17) ==========

    @Test
    fun testAiDifficulty_DefaultMediumAndRoundtrip() {
        val prefs = InMemoryPrefs()
        val store = GameStateStore(prefs)

        // Ohne gespeicherten Wert: Standard MEDIUM
        assertEquals(AiDifficulty.MEDIUM, store.loadAiDifficulty())

        store.saveAiDifficulty(AiDifficulty.EASY)
        assertEquals(AiDifficulty.EASY, GameStateStore(prefs).loadAiDifficulty())

        store.saveAiDifficulty(AiDifficulty.HARD)
        assertEquals(AiDifficulty.HARD, GameStateStore(prefs).loadAiDifficulty())
    }

    // ========== Onboarding-Flag (Issue #39) ==========

    @Test
    fun testOnboarding_DefaultNotDone() {
        val store = GameStateStore(InMemoryPrefs())

        // Frische Installation: Dialog wird beim ersten Start angezeigt
        assertFalse(store.isOnboardingDone())
    }

    @Test
    fun testOnboarding_MarkDone_PersistsAcrossRestarts() {
        val prefs = InMemoryPrefs()
        GameStateStore(prefs).markOnboardingDone()

        // Nach dem ersten App-Start erscheint der Dialog nie wieder
        assertTrue(GameStateStore(prefs).isOnboardingDone())
    }

    @Test
    fun testOnboarding_FlagDoesNotTouchSavedGame() {
        val prefs = InMemoryPrefs()
        val store = GameStateStore(prefs)
        val game = Game()
        store.saveGameState(game, gameStarted = true)
        val savedJson = prefs.getString("savedGame", null)

        // Onboarding-Flag setzen lässt laufende Partien unberührt
        store.markOnboardingDone()

        assertEquals(savedJson, prefs.getString("savedGame", null))
        assertTrue(store.isOnboardingDone())
    }

    @Test
    fun testAiDifficulty_CorruptValueFallsBackToMedium() {
        val prefs = InMemoryPrefs()
        prefs.edit().putString("aiDifficulty", "Katastrophe").apply()

        assertEquals(AiDifficulty.MEDIUM, GameStateStore(prefs).loadAiDifficulty())
    }

    // ========== KI-Stufen-Bilanz & Unfair-Freischaltung ==========

    @Test
    fun testRecordResult_WithoutAiDifficulty_KeepsNoAiStats() {
        val prefs = InMemoryPrefs()
        val store = GameStateStore(prefs)

        store.recordResult("id1", "Anna", "Ben", 0)

        assertEquals(0, store.scores.aiStatsFor(AiDifficulty.HARD).games)
        assertFalse(store.isUnfairUnlocked())
        assertNull(prefs.getString("aiScores", null))
    }

    @Test
    fun testRecordResult_HardWin_UnlocksUnfairAndPersistsAiStats() {
        val prefs = InMemoryPrefs()
        val store = GameStateStore(prefs)

        store.recordResult("id1", "Anna", "Computer", 0, AiDifficulty.HARD)

        assertTrue(store.isUnfairUnlocked())
        assertEquals(1, store.scores.aiStatsFor(AiDifficulty.HARD).wins)
        // Über einen Neustart hinweg (neue Store-Instanz, gleiche Prefs)
        val restarted = GameStateStore(prefs)
        restarted.loadScores()
        assertTrue(restarted.isUnfairUnlocked())
        assertEquals(1, restarted.scores.aiStatsFor(AiDifficulty.HARD).wins)
    }

    @Test
    fun testRecordResult_HardLossOrDraw_DoesNotUnlock() {
        val prefs = InMemoryPrefs()
        val store = GameStateStore(prefs)

        store.recordResult("id1", "Anna", "Computer", 1, AiDifficulty.HARD)
        store.recordResult("id2", "Anna", "Computer", null, AiDifficulty.HARD)

        assertFalse(store.isUnfairUnlocked())
        assertEquals(1, store.scores.aiStatsFor(AiDifficulty.HARD).losses)
        assertEquals(1, store.scores.aiStatsFor(AiDifficulty.HARD).draws)
    }

    @Test
    fun testRecordResult_WinAgainstOtherDifficulty_DoesNotUnlock() {
        val prefs = InMemoryPrefs()
        val store = GameStateStore(prefs)

        store.recordResult("id1", "Anna", "Computer", 0, AiDifficulty.MEDIUM)

        assertFalse(store.isUnfairUnlocked())
        assertEquals(1, store.scores.aiStatsFor(AiDifficulty.MEDIUM).wins)
    }

    @Test
    fun testRecordResult_DuplicateResultId_RecordsAiStatsOnlyOnce() {
        val prefs = InMemoryPrefs()
        val store = GameStateStore(prefs)

        store.recordResult("id1", "Anna", "Computer", 0, AiDifficulty.HARD)
        store.recordResult("id1", "Anna", "Computer", 0, AiDifficulty.HARD)

        assertEquals(1, store.scores.aiStatsFor(AiDifficulty.HARD).wins)
    }

    @Test
    fun testGrandfather_ExpertSaved_UnlocksUnfair() {
        val prefs = InMemoryPrefs()
        val store = GameStateStore(prefs)
        store.saveAiDifficulty(AiDifficulty.EXPERT)

        store.grandfatherUnfairIfExpertSaved()

        assertTrue(store.isUnfairUnlocked())
        // Bestandsschutz überlebt einen Neustart
        assertTrue(GameStateStore(prefs).isUnfairUnlocked())
    }

    @Test
    fun testGrandfather_OtherDifficultySaved_KeepsLocked() {
        val prefs = InMemoryPrefs()
        val store = GameStateStore(prefs)
        store.saveAiDifficulty(AiDifficulty.HARD)

        store.grandfatherUnfairIfExpertSaved()

        assertFalse(store.isUnfairUnlocked())
    }

    @Test
    fun testLoadScores_LoadsAiStatsIndependentlyOfPlayerScores() {
        val prefs = InMemoryPrefs()
        // Nur KI-Bilanz vorhanden (kein Spieler-JSON): darf nicht übersprungen werden.
        prefs.edit().putString("aiScores", """[{"difficulty":"HARD","wins":2}]""").apply()

        val store = GameStateStore(prefs)
        store.loadScores()

        assertEquals(2, store.scores.aiStatsFor(AiDifficulty.HARD).wins)
        assertTrue(store.isUnfairUnlocked())
    }

    /**
     * Minimale In-Memory-Implementierung von SharedPreferences für Unit-Tests
     * (wie sich Android bei put/apply/getString verhält, ohne Emulator).
     */
    private class InMemoryPrefs : SharedPreferences {
        private val values = HashMap<String, Any?>()
        private val listeners = ArrayList<SharedPreferences.OnSharedPreferenceChangeListener>()

        override fun getAll(): MutableMap<String, *> = HashMap(values)
        override fun getString(key: String?, defValue: String?): String? =
            values[key] as? String ?: defValue

        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
            values[key] as? MutableSet<String> ?: defValues

        override fun getInt(key: String?, defValue: Int): Int = values[key] as? Int ?: defValue
        override fun getLong(key: String?, defValue: Long): Long = values[key] as? Long ?: defValue
        override fun getFloat(key: String?, defValue: Float): Float = values[key] as? Float ?: defValue
        override fun getBoolean(key: String?, defValue: Boolean): Boolean =
            values[key] as? Boolean ?: defValue

        override fun contains(key: String?): Boolean = values.containsKey(key)
        override fun edit(): SharedPreferences.Editor = Editor()

        override fun registerOnSharedPreferenceChangeListener(
            listener: SharedPreferences.OnSharedPreferenceChangeListener?
        ) {
            listener?.let { listeners.add(it) }
        }

        override fun unregisterOnSharedPreferenceChangeListener(
            listener: SharedPreferences.OnSharedPreferenceChangeListener?
        ) {
            listener?.let { listeners.remove(it) }
        }

        private inner class Editor : SharedPreferences.Editor {
            private val pending = HashMap<String, Any?>()
            private val removals = HashSet<String>()
            private var clearAll = false

            override fun putString(key: String?, value: String?): SharedPreferences.Editor {
                pending[key!!] = value
                return this
            }

            override fun putStringSet(
                key: String?,
                values: MutableSet<String>?
            ): SharedPreferences.Editor {
                pending[key!!] = values
                return this
            }

            override fun putInt(key: String?, value: Int): SharedPreferences.Editor {
                pending[key!!] = value
                return this
            }

            override fun putLong(key: String?, value: Long): SharedPreferences.Editor {
                pending[key!!] = value
                return this
            }

            override fun putFloat(key: String?, value: Float): SharedPreferences.Editor {
                pending[key!!] = value
                return this
            }

            override fun putBoolean(key: String?, value: Boolean): SharedPreferences.Editor {
                pending[key!!] = value
                return this
            }

            override fun remove(key: String?): SharedPreferences.Editor {
                removals.add(key!!)
                return this
            }

            override fun clear(): SharedPreferences.Editor {
                clearAll = true
                return this
            }

            override fun commit(): Boolean {
                if (clearAll) {
                    values.clear()
                    clearAll = false
                }
                values.putAll(pending)
                removals.forEach { values.remove(it) }
                pending.clear()
                removals.clear()
                return true
            }

            override fun apply() {
                commit()
            }
        }
    }
}
