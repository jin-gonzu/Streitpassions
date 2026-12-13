package com.example.streitpatience

import org.json.JSONObject

/**
 * Konfigurierbare Hausregeln (aus der Einstellungen-Aktivität).
 * Standardwerte entsprechen dem Verhalten der Vollregeln:
 * Stopp-Regel aktiv, keine erzwungene Zugreihenfolge, Handkarte frei.
 */
data class GameRules(
    /** "Stopp!"-Regel: Der Gegner darf Stopp rufen, wenn beim Zugwechsel ein Pflichtzug (Ass-Stapel) übersehen wurde. */
    val stoppRuleEnabled: Boolean = true,
    /** Zugpriorisierung erzwingen: Züge sind nur in der Reihenfolge Dreizehner → Ass-Stapel → Tableau → Waste erlaubt. */
    val movePriorityEnforced: Boolean = false,
    /** Handkarten-Regel: Eine aufgedeckte Handkarte mit gültigem Zug muss sofort gespielt werden. */
    val handCardRule: HandCardRuleOption = HandCardRuleOption.FREE,
    /** Kartenfolgen verschieben: Eine gültige Reihe im Tableau darf gemeinsam gezogen werden. */
    val sequenceMovesEnabled: Boolean = true,
) {
    /**
     * Hausregel-Prüfung, die zusätzlich zu Game.baseCanMove() läuft.
     * Nutzt bewusst nur baseCanMove() (nie canMove()), damit keine Rekursion entsteht.
     */
    fun allowsMove(game: Game, from: Pile, to: Pile): Boolean {
        if (movePriorityEnforced && hasHigherPriorityMove(game, from, to)) return false
        if (handCardRule == HandCardRuleOption.MUST_PLAY) {
            val hand = game.hands[game.currentPlayer]
            if (handCardMustBePlayed(game)) {
                // Solange die aufgedeckte Handkarte spielbar ist, darf nur diese
                // Karte gespielt werden – und nicht auf den eigenen Waste gelegt
                // werden (die Ablage beendet den Zug und ist nur bei unspielbarer
                // Karte zulässig).
                if (from !== hand) return false
                if (to === game.wastes[game.currentPlayer]) return false
            }
        }
        return true
    }

    /**
     * true, wenn es neben dem Kandidatenzug (from → to) einen Basis-zulässigen
     * Zug mit höherer Priorität gibt (Dreizehner → Ass-Stapel → Tableau → Waste).
     */
    private fun hasHigherPriorityMove(game: Game, from: Pile, to: Pile): Boolean {
        val candidate = priorityOf(from, to) ?: return false
        for (source in game.allPiles) {
            if (!game.isSource(source)) continue
            for (target in game.allPiles) {
                if (target === source || !game.baseCanMove(source, target)) continue
                val priority = priorityOf(source, target) ?: continue
                if (priority.order < candidate.order) return true
            }
        }
        return false
    }

    /** Klassifiziert die Zugpriorität analog zu Game.movePriority (ohne Gültigkeitsprüfung). */
    private fun priorityOf(from: Pile, to: Pile): MovePriority? {
        val card = from.top ?: return null
        return when {
            card.rank == 13 -> MovePriority.DREIZEHNER
            to.type == PileType.FOUNDATION -> MovePriority.ASS_STAPEL
            to.type == PileType.TABLEAU -> MovePriority.TABLEAU
            else -> MovePriority.WASTE
        }
    }

    /**
     * true, wenn die oberste, aufgedeckte Handkarte des aktuellen Spielers einen
     * Basis-zulässigen Zug auf ein echtes Ziel hat. Die Ablage auf den eigenen
     * Waste zählt dabei nicht als "spielen" – sonst wäre die Methode immer true,
     * sobald eine Handkarte offen liegt.
     */
    private fun handCardMustBePlayed(game: Game): Boolean {
        val player = game.currentPlayer
        val hand = game.hands[player]
        val card = hand.top ?: return false
        if (!card.faceUp) return false
        return game.allPiles.any {
            it !== hand && it !== game.wastes[player] && game.baseCanMove(hand, it)
        }
    }

    /**
     * Serialisiert die Hausregeln als JSON-Objekt, inkl. Formatversion "v"
     * (Issue #24: Synchronisation im Bluetooth-Multiplayer über
     * Game.serialize()). Spätere Formatänderungen werden beim Lesen über die
     * Version erkannt – siehe [RULES_JSON_VERSION].
     */
    fun toJson(): JSONObject = JSONObject()
        .put("v", RULES_JSON_VERSION)
        .put("stoppRuleEnabled", stoppRuleEnabled)
        .put("movePriorityEnforced", movePriorityEnforced)
        .put("handCardRule", handCardRule.name)
        .put("sequenceMovesEnabled", sequenceMovesEnabled)

    companion object {
        /**
         * Formatversion des rules-JSON ("v" in toJson()).
         *
         * Abwärtskompatibilität (Issue #24):
         * - Serialisierungen vor diesem Issue enthalten gar kein "rules"-Objekt:
         *   fromJson(null) liefert die Standard-GameRules (gleiche Werte wie
         *   GameSettings.load() ohne gespeicherte Einstellungen).
         * - Fehlt "v" oder ist es 1, werden die bekannten Felder gelesen;
         *   einzelne fehlende Felder fallen über die opt*-Defaults auf die
         *   Standardwerte zurück, ein unbekannter "handCardRule"-Name wird wie
         *   in GameSettings.load() als FREE gelesen.
         * - Eine neuere Version (v > 1, zukünftiges Format) wird bewusst als
         *   Standard-GameRules gelesen, statt Felder fehlzuinterpretieren.
         *   Sollte sich das Format je ändern, muss zusätzlich
         *   MultiplayerProtocol.VERSION hochgezählt werden, damit gemischte
         *   App-Versionen schon am hello-Handshake abgewiesen werden.
         *   Umgekehrt brechen neue Serialisierungen alte App-Versionen nicht:
         *   org.json ignoriert das unbekannte Feld "rules" einfach.
         */
        const val RULES_JSON_VERSION = 1

        /** Liest Hausregeln; fehlendes Objekt → Standard-GameRules. */
        fun fromJson(json: JSONObject?): GameRules {
            if (json == null) return GameRules()
            if (json.optInt("v", RULES_JSON_VERSION) != RULES_JSON_VERSION) return GameRules()
            return GameRules(
                stoppRuleEnabled = json.optBoolean("stoppRuleEnabled", true),
                movePriorityEnforced = json.optBoolean("movePriorityEnforced", false),
                handCardRule = enumOrDefault(
                    // optString liefert "" für fehlenden/unlesbaren Wert;
                    // enumOrDefault fällt dafür auf FREE zurück
                    json.optString("handCardRule"), HandCardRuleOption.FREE
                ),
                sequenceMovesEnabled = json.optBoolean("sequenceMovesEnabled", true)
            )
        }

        /** Enum aus Namen, bei null/unbekanntem Namen der Standard (wie GameSettings.load()). */
        private inline fun <reified T : Enum<T>> enumOrDefault(name: String?, default: T): T =
            if (name == null) default
            else runCatching { enumValueOf<T>(name) }.getOrDefault(default)
    }
}

/** Behandlung einer aufgedeckten Handkarte. */
enum class HandCardRuleOption {
    /** Aufgedeckte Handkarte darf liegen bleiben (Standard). */
    FREE,
    /**
     * Offizielle Streitpatience-Regel: Eine aufgedeckte Handkarte muss sofort
     * gespielt werden, wenn sie einen gültigen Zug hat. Solange das der Fall
     * ist, sind nur Züge mit dieser Karte erlaubt und die Ablage auf den
     * eigenen Waste ist gesperrt. Erst wenn die Karte nirgendwo spielbar ist,
     * darf sie auf den eigenen Waste gelegt werden (Zug endet).
     */
    MUST_PLAY
}
