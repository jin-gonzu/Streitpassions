package com.example.streitpatience

import android.content.SharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Persistenz-Tests für GameSettings (Hausregeln in SharedPreferences):
 * Roundtrip ohne Datenverlust, Defaults ohne gespeicherte Werte und die
 * neue Hausregel wasteCardsPlayable.
 */
class GameSettingsTest {

    @Test
    fun testLoad_WithoutSavedValues_ReturnsDefaultRules() {
        val settings = GameSettings(InMemoryPrefs())
        assertEquals(GameRules(), settings.load())
    }

    @Test
    fun testSaveLoad_RoundtripPreservesAllRules() {
        val settings = GameSettings(InMemoryPrefs())
        val rules = GameRules(
            stoppRuleEnabled = false,
            movePriorityEnforced = true,
            handCardRule = HandCardRuleOption.MUST_PLAY,
            sequenceMovesEnabled = false,
            wasteCardsPlayable = true,
            autoRevealReserveTop = false
        )
        settings.save(rules)
        assertEquals(rules, settings.load())
    }

    @Test
    fun testSaveLoad_AutoRevealReserveTop() {
        val settings = GameSettings(InMemoryPrefs())
        assertFalse("Standard der Hausregel ist aus", settings.load().autoRevealReserveTop)
        settings.save(GameRules(autoRevealReserveTop = true))
        assertTrue(settings.load().autoRevealReserveTop)
    }

    @Test
    fun testSaveLoad_OldPrefsWithoutAutoRevealKey_ReadsDefaultFalse() {
        // Installationen vor der Hausregel haben den Schlüssel nicht:
        // getBoolean-Default false = Standardregel (aus).
        val prefs = InMemoryPrefs()
        val settings = GameSettings(prefs)
        settings.save(GameRules(stoppRuleEnabled = false, autoRevealReserveTop = true))
        @Suppress("UNCHECKED_CAST")
        (prefs.values as HashMap<String, Any?>).remove("auto_reveal_reserve_top")
        val loaded = settings.load()
        assertFalse(loaded.autoRevealReserveTop)
        assertFalse(loaded.stoppRuleEnabled)
    }

    @Test
    fun testSaveLoad_WasteCardsPlayable() {
        val settings = GameSettings(InMemoryPrefs())
        assertTrue("Default der Hausregel ist an (Standard des Product Owners)", settings.load().wasteCardsPlayable)
        settings.save(GameRules(wasteCardsPlayable = true))
        assertTrue(settings.load().wasteCardsPlayable)
    }

    @Test
    fun testSaveLoad_OldPrefsWithoutWasteKey_ReadsDefaultTrue() {
        // Installationen vor der Hausregel haben den Schlüssel nicht:
        // getBoolean-Default true = Standard-Hausregel des Product Owners.
        val prefs = InMemoryPrefs()
        val settings = GameSettings(prefs)
        settings.save(GameRules(stoppRuleEnabled = false))
        @Suppress("UNCHECKED_CAST")
        (prefs.values as HashMap<String, Any?>).remove("waste_cards_playable")
        val loaded = settings.load()
        assertTrue(loaded.wasteCardsPlayable)
        assertFalse(loaded.stoppRuleEnabled)
    }

    @Test
    fun testSaveLoad_OldPrefsWithoutSequenceKey_ReadsDefaultFalse() {
        // Installationen vor der Hausregel haben den Schlüssel nicht:
        // getBoolean-Default false = Standardregel (Kartenfolgen aus).
        val prefs = InMemoryPrefs()
        val settings = GameSettings(prefs)
        settings.save(GameRules(sequenceMovesEnabled = true))
        @Suppress("UNCHECKED_CAST")
        (prefs.values as HashMap<String, Any?>).remove("sequence_moves_enabled")
        assertFalse(settings.load().sequenceMovesEnabled)
    }

    @Test
    fun testSaveLoad_OldPrefsWithoutHandKey_ReadsDefaultMustPlay() {
        // Installationen vor der Hausregel haben den Schlüssel nicht:
        // Default MUST_PLAY = Standardregel (Handkarte sofort spielen).
        val prefs = InMemoryPrefs()
        val settings = GameSettings(prefs)
        settings.save(GameRules(handCardRule = HandCardRuleOption.FREE))
        @Suppress("UNCHECKED_CAST")
        (prefs.values as HashMap<String, Any?>).remove("hand_card_rule")
        assertEquals(HandCardRuleOption.MUST_PLAY, settings.load().handCardRule)
    }

    /** Minimale In-Memory-SharedPreferences (Muster wie GameStateStoreTest). */
    private class InMemoryPrefs : SharedPreferences {
        val values = HashMap<String, Any?>()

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
        ) = Unit

        override fun unregisterOnSharedPreferenceChangeListener(
            listener: SharedPreferences.OnSharedPreferenceChangeListener?
        ) = Unit

        private inner class Editor : SharedPreferences.Editor {
            private val pending = HashMap<String, Any?>()
            private val removals = HashSet<String>()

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
                pending.clear()
                values.clear()
                return this
            }

            override fun commit(): Boolean {
                apply()
                return true
            }

            override fun apply() {
                values.putAll(pending)
                removals.forEach { values.remove(it) }
                pending.clear()
                removals.clear()
            }
        }
    }
}
