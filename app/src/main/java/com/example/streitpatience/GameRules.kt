package com.example.streitpatience

import org.json.JSONObject
import kotlin.math.abs

/**
 * Konfigurierbare Hausregeln (Hausregeln-Dialog im Spiel / Onboarding).
 * Standardwerte = die Standardregeln des Product Owners:
 * Stopp-Regel an, Handkarte sofort spielen an, Kartenfolgen aus,
 * Ablage-Karte spielbar an, 13er-Top-Karte automatisch aufdecken aus.
 */
data class GameRules(
    /** "Stopp!"-Regel: Der Gegner darf Stopp rufen, wenn beim Zugwechsel ein Pflichtzug (Ass-Stapel) übersehen wurde. */
    val stoppRuleEnabled: Boolean = true,
    /** Zugpriorisierung erzwingen: Züge sind nur in der Reihenfolge Dreizehner → Ass-Stapel → Tableau → Waste erlaubt. */
    val movePriorityEnforced: Boolean = false,
    /**
     * Handkarten-Regel: Eine aufgedeckte Handkarte muss sofort gespielt
     * werden; ist sie nirgendwo spielbar, geht sie sofort auf die eigene
     * Ablage (Zugende). Solange sie offen liegt, ist keine andere Karte
     * spielbar.
     */
    val handCardRule: HandCardRuleOption = HandCardRuleOption.MUST_PLAY,
    /** Kartenfolgen verschieben: Eine gültige Reihe im Tableau darf gemeinsam gezogen werden. Standard false (aus). */
    val sequenceMovesEnabled: Boolean = false,
    /**
     * Hausregel: Die oberste aufgedeckte Karte des eigenen Waste (Ablage) darf
     * jederzeit als Zug-Quelle genommen und gelegt werden (Foundation, Tableau,
     * gegnerische Stapel – nicht auf den eigenen Waste). Standard true =
     * Hausregel des Product Owners („immer erlaubt"); false = Vollregeln, in
     * denen der Waste nur über das Wenden auf die Hand zurückkommt.
     */
    val wasteCardsPlayable: Boolean = true,
    /**
     * Hausregel: Nach einem Zug vom eigenen 13er-Stapel (RESERVE) wird die
     * neue oberste Karte automatisch aufgedeckt. Standard false (aus);
     * true = bisheriges Verhalten (immer automatisch aufdecken). Bei false
     * bleibt die Top-Karte des 13er-Stapels nach dem Zug verdeckt und ist erst
     * spielbar, wenn der Spieler sie per Tap aufdeckt ([Game.tapReserve]).
     * Eine verdeckte Karte ist nie eine gültige Zug-Quelle – sie kann nicht
     * „blind" genommen werden.
     */
    val autoRevealReserveTop: Boolean = false,
) {
    /**
     * Hausregel-Prüfung, die zusätzlich zu Game.baseCanMove() läuft.
     * Nutzt bewusst nur baseCanMove() (nie canMove()), damit keine Rekursion entsteht.
     */
    fun allowsMove(game: Game, from: Pile, to: Pile): Boolean {
        if (movePriorityEnforced && MovePrioritizer.hasHigherPriorityBaseMove(game, from, to)) return false
        if (handCardRule == HandCardRuleOption.MUST_PLAY) {
            val hand = game.hands[game.currentPlayer]
            // Strikte Regel: Liegt die oberste Handkarte offen, ist sie die
            // einzige spielbare Quelle. Ist sie auf Ass-Stapel/Tableau
            // spielbar, darf sie nicht auf die eigene Ablage gelegt werden
            // (Pflichtzug); ist sie dort nirgendwo spielbar, bleibt als
            // möglicher Zug die Ablage – sie beendet den Zug. Ein Streit-Zug
            // auf einen gegnerischen Stapel zählt nicht als Pflichtzug.
            // Erst danach bzw. mit verdeckter Handkarte sind andere
            // Quellen wieder frei.
            if (hand.top?.faceUp == true) {
                if (from !== hand) return false
                if (game.mustPlayHandCard() && to === game.wastes[game.currentPlayer]) return false
            }
        }
        return true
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
        .put("wasteCardsPlayable", wasteCardsPlayable)
        .put("autoRevealReserveTop", autoRevealReserveTop)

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
         *   in GameSettings.load() als MUST_PLAY gelesen. Version 1 kennt
         *   "wasteCardsPlayable" noch nicht – der opt-Default true entspricht
         *   der Standard-Hausregel des Product Owners.
         * - Version 2 fügt "wasteCardsPlayable" hinzu (Hausregel: oberste
         *   Ablage-Karte als Zug-Quelle).
         * - Version 3 fügt "autoRevealReserveTop" hinzu (Hausregel: automatische
         *   Aufdeckung der 13er-Top-Karte nach einem Zug vom Stapel; Standard
         *   false = bleibt verdeckt und muss per Tap aufgedeckt werden – spielbar
         *   ist nur eine aufgedeckte Karte). Versionen 1/2 kennen das Feld
         *   noch nicht – der opt-Default false entspricht der Standardregel
         *   (aus).
         * - Eine neuere Version (v > [RULES_JSON_VERSION], zukünftiges Format)
         *   wird bewusst als Standard-GameRules gelesen, statt Felder
         *   fehlzuinterpretieren. Sollte sich das Format je ändern, muss
         *   zusätzlich MultiplayerProtocol.VERSION hochgezählt werden, damit
         *   gemischte App-Versionen schon am hello-Handshake abgewiesen werden.
         *   Umgekehrt brechen neue Serialisierungen alte App-Versionen nicht:
         *   org.json ignoriert das unbekannte Feld "rules" einfach.
         */
        const val RULES_JSON_VERSION = 3

        /** Liest Hausregeln; fehlendes Objekt → Standard-GameRules. */
        fun fromJson(json: JSONObject?): GameRules {
            if (json == null) return GameRules()
            if (json.optInt("v", RULES_JSON_VERSION) !in 1..RULES_JSON_VERSION) return GameRules()
            return GameRules(
                stoppRuleEnabled = json.optBoolean("stoppRuleEnabled", true),
                movePriorityEnforced = json.optBoolean("movePriorityEnforced", false),
                handCardRule = enumOrDefault(
                    // optString liefert "" für fehlenden/unlesbaren Wert;
                    // enumOrDefault fällt dafür auf MUST_PLAY zurück
                    json.optString("handCardRule"), HandCardRuleOption.MUST_PLAY
                ),
                sequenceMovesEnabled = json.optBoolean("sequenceMovesEnabled", false),
                wasteCardsPlayable = json.optBoolean("wasteCardsPlayable", true),
                autoRevealReserveTop = json.optBoolean("autoRevealReserveTop", false)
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
    /** Aufgedeckte Handkarte darf liegen bleiben. */
    FREE,
    /**
     * Offizielle Streitpatience-Regel (Standard): Eine aufgedeckte Handkarte muss sofort
     * gespielt werden, wenn sie auf Ass-Stapel oder Tableau spielbar ist; ist sie dort
     * nirgendwo spielbar, geht sie sofort auf die eigene Ablage und der Zug endet.
     * Ein möglicher Streit-Zug auf einen gegnerischen Stapel zählt nicht als Pflichtzug.
     * Solange sie offen liegt, sind nur Züge mit dieser Karte erlaubt und die
     * Ablage auf den eigenen Waste ist nur zulässig, wenn kein Ass-Stapel-/Tableau-Zug
     * existiert.
     */
    MUST_PLAY
}

// ========== Basis-Regel-Validierung (aus Game.kt ausgelagert) ==========

/**
 * Prüft, ob ein Stapel im aktuellen Spielzustand als Zug-Quelle in Frage
 * kommt (Basis-Spielregeln): Tableau-Stapel grundsätzlich, Hand- und
 * Dreizehner-Stapel nur beim Spieler am Zug – jeweils nur mit offener
 * oberster Karte und nur, solange das Spiel läuft.
 *
 * Hausregel wasteCardsPlayable: Der eigene Waste (Ablage) wird zusätzlich
 * als Quelle zugelassen – ebenfalls nur die oberste, aufgedeckte Karte des
 * Spielers am Zug. Die möglichen Ziele bestimmt weiterhin baseCanMove()
 * (Foundation, Tableau, gegnerische Stapel; der eigene Waste bleibt als
 * Ziel der Hand vorbehalten).
 *
 * Hausregel autoRevealReserveTop: Bei false bleibt die Top-Karte des eigenen
 * 13er-Stapels nach einem Zug verdeckt; sie ist dann nicht spielbar, bis
 * der Spieler sie per Tap aufdeckt (Game.tapReserve). Eine verdeckte Karte
 * ist nie eine gültige Zug-Quelle – Blind Draw gibt es nicht.
 */
fun Game.isSource(pile: Pile): Boolean {
    if (winner != null) return false
    val topFaceUp = pile.top?.faceUp == true
    return when (pile.type) {
        PileType.TABLEAU -> topFaceUp
        PileType.HAND -> topFaceUp && pile.owner == currentPlayer
        PileType.RESERVE -> pile.owner == currentPlayer && topFaceUp
        PileType.WASTE -> topFaceUp && pile.owner == currentPlayer && rules.wasteCardsPlayable
        else -> false
    }
}

/** Zug-Validierung nach den Basis-Spielregeln (ohne Hausregeln). */
internal fun Game.baseCanMove(from: Pile, to: Pile): Boolean {
    if (from === to || !isSource(from)) return false
    val card = from.top ?: return false
    val target = to.top
    return when (to.type) {
        PileType.FOUNDATION ->
            if (target == null) card.rank == 1
            else card.suit == target.suit && card.rank == target.rank + 1
        PileType.TABLEAU ->
            target == null ||
                (card.suit.isRed != target.suit.isRed && card.rank == target.rank - 1)
        PileType.WASTE ->
            if (to.owner == currentPlayer) from.type == PileType.HAND
            else fitsOpponent(card, target)
        PileType.RESERVE -> to.owner != currentPlayer && fitsOpponent(card, target)
        PileType.HAND -> false
    }
}

/** Passt [card] auf die offene Karte [target] eines Gegner-Stapels (gleiche Farbe, Rang ±1)? */
private fun fitsOpponent(card: Card, target: Card?) =
    target != null && target.faceUp && card.suit == target.suit &&
        abs(card.rank - target.rank) == 1

/** Debug-Hilfe: Grund, warum [GameRules.allowsMove] false liefert – oder null, wenn erlaubt. */
private fun allowsMoveRejectionReason(rules: GameRules, game: Game, from: Pile, to: Pile): String? {
    if (rules.movePriorityEnforced && MovePrioritizer.hasHigherPriorityBaseMove(game, from, to))
        return "Hausregel movePriorityEnforced: höherpriorisierter Zug vorhanden"
    if (rules.handCardRule == HandCardRuleOption.MUST_PLAY) {
        val hand = game.hands[game.currentPlayer]
        if (hand.top?.faceUp == true) {
            if (from !== hand)
                return "Hausregel MUST_PLAY: offene Handkarte ${GameLog.card(hand.top)} – nur Züge von der Hand erlaubt (from=${from.type}[owner=${from.owner}])"
            if (game.mustPlayHandCard() && to === game.wastes[game.currentPlayer])
                return "Hausregel MUST_PLAY: Pflichtzug vorhanden – Ablage auf eigenen Waste verboten"
        }
    }
    return null
}

/**
 * Debug-Hilfe: Erklärt als Klartext, warum [canMove] den Zug [from] → [to]
 * ablehnt. Spiegelt die Prüfreihenfolge von [canMove] ([isSource] →
 * [baseCanMove] → [GameRules.allowsMove]); nur für Debug-Logs (z. B. AiPlayer),
 * nicht für die Spiellogik selbst.
 */
internal fun Game.moveRejectionReason(from: Pile, to: Pile): String {
    if (winner != null) return "Spiel vorbei (winner=$winner)"
    if (from === to) return "Quelle und Ziel sind derselbe Stapel"
    if (!isSource(from)) {
        val top = from.top
        return "Quelle nicht spielbar: type=${from.type} owner=${from.owner} (currentPlayer=$currentPlayer) " +
            "top=${GameLog.card(top)} faceUp=${top?.faceUp} wasteCardsPlayable=${rules.wasteCardsPlayable}"
    }
    val card = from.top ?: return "Quelle ist leer"
    val target = to.top
    when (to.type) {
        PileType.FOUNDATION -> when {
            target == null && card.rank != 1 ->
                return "Ass-Stapel leer, aber ${GameLog.card(card)} ist kein Ass"
            target != null && card.suit != target.suit ->
                return "Ass-Stapel: Farbe falsch – ${GameLog.card(card)} auf ${GameLog.card(target)}"
            target != null && card.rank != target.rank + 1 ->
                return "Ass-Stapel: Rang falsch – ${GameLog.card(card)} auf ${GameLog.card(target)} (Rang +1 nötig)"
        }
        PileType.TABLEAU -> when {
            target != null && card.suit.isRed == target.suit.isRed ->
                return "Tableau: gleiche Farbe – ${GameLog.card(card)} auf ${GameLog.card(target)}"
            target != null && card.rank != target.rank - 1 ->
                return "Tableau: Rang falsch – ${GameLog.card(card)} auf ${GameLog.card(target)} (Rang ${target.rank - 1} der anderen Farbe nötig)"
        }
        PileType.WASTE -> when {
            to.owner == currentPlayer && from.type != PileType.HAND ->
                return "eigene Ablage nur von der Hand spielbar (from=${from.type})"
            to.owner != currentPlayer && !fitsOpponent(card, target) ->
                return "Streit auf gegnerische Ablage: ${GameLog.card(card)} passt nicht auf ${GameLog.card(target)} (gleiche Farbe, Rang ±1 nötig)"
        }
        PileType.RESERVE -> when {
            to.owner == currentPlayer -> return "eigener Dreizehner ist kein Ziel"
            !fitsOpponent(card, target) ->
                return "Streit auf gegnerischen Dreizehner: ${GameLog.card(card)} passt nicht auf ${GameLog.card(target)} (gleiche Farbe, Rang ±1 nötig)"
        }
        PileType.HAND -> return "Hand-Stapel ist kein Ziel"
    }
    allowsMoveRejectionReason(rules, this, from, to)?.let { return it }
    return "unbekannter Grund"
}

/**
 * Debug-Hilfe: Erklärt als Klartext, warum [canMoveSequence] den Folgen-Zug
 * ablehnt (Spiegel der Prüfreihenfolge). Nur für Debug-Logs.
 */
internal fun Game.moveSequenceRejectionReason(from: Pile, startIndex: Int, to: Pile): String {
    if (!rules.sequenceMovesEnabled) return "Hausregel sequenceMovesEnabled ist aus"
    if (from === to) return "Quelle und Ziel sind derselbe Stapel"
    if (from.type != PileType.TABLEAU || to.type != PileType.TABLEAU)
        return "Folgen-Zug nur Tableau -> Tableau (from=${from.type}, to=${to.type})"
    if (winner != null) return "Spiel vorbei (winner=$winner)"
    if (!isSource(from))
        return "Quelle nicht spielbar: type=${from.type} top=${GameLog.card(from.top)} faceUp=${from.top?.faceUp}"
    if (startIndex < 0 || startIndex > from.cards.lastIndex)
        return "startIndex=$startIndex außerhalb des Stapels (n=${from.cards.size})"
    if (!isRun(from, startIndex))
        return "keine gültige Folge ab Index $startIndex in ${GameLog.pile(from)}"
    allowsMoveRejectionReason(rules, this, from, to)?.let { return it }
    val bottom = from.cards[startIndex]
    val target = to.top
    if (target != null && (bottom.suit.isRed == target.suit.isRed || bottom.rank != target.rank - 1))
        return "Folge passt nicht: unterste Folgekarte ${GameLog.card(bottom)} auf ${GameLog.card(target)}"
    return "unbekannter Grund"
}

/**
 * Prüft, ob die aufgedeckte Handkarte des aktuellen Spielers sofort
 * gespielt werden muss.
 *
 * Regel (Streitpatience/Crapette): Eine durch tapHand() aufgedeckte
 * Handkarte muss sofort gespielt werden, wenn sie einen gültigen Zug
 * auf ein echtes Ziel hat – das sind Ass-Stapel (Foundation) und Tableau.
 * Die Ablage auf den eigenen Waste zählt nicht als "spielen", und ein
 * Streit-Zug auf einen gegnerischen Stapel (Waste/Reserve des Gegners)
 * zählt ebenfalls nicht als Pflichtzug: Passt die Karte nur dorthin,
 * ist sie nicht "spielbar" im Sinne dieser Regel und darf auf die eigene
 * Ablage gelegt werden (Zugende).
 *
 * @return true, wenn die offene Handkarte einen Pflichtzug (Ass-Stapel/Tableau) hat
 */
fun Game.mustPlayHandCard(): Boolean {
    val hand = hands[currentPlayer]
    if (hand.top?.faceUp != true) return false
    // Nur echte Ziele (Ass-Stapel, Tableau) zählen als Pflichtzug.
    // Eigener Waste wäre die Ablage selbst, gegnerische Stapel sind ein
    // freiwilliger Streit-Zug – beides darf die Ablage nicht sperren.
    return allPiles.any {
        (it.type == PileType.FOUNDATION || it.type == PileType.TABLEAU) &&
            baseCanMove(hand, it)
    }
}
