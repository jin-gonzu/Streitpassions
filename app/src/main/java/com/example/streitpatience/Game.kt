package com.example.streitpatience

import android.os.Parcel
import android.os.Parcelable
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs

enum class Suit(val symbol: String, val isRed: Boolean) {
    HERZ("♥", true), KARO("♦", true), KREUZ("♣", false), PIK("♠", false)
}

/** rank: 1 = Ass ... 11 = Bube, 12 = Dame, 13 = König. owner: 0 = Rot, 1 = Schwarz */
class Card(val suit: Suit, val rank: Int, val owner: Int, var faceUp: Boolean = false) : Parcelable {
    val rankText get() = when (rank) { 1 -> "A"; 11 -> "B"; 12 -> "D"; 13 -> "K"; else -> "$rank" }

    private constructor(src: Parcel) : this(
        suit = Suit.values()[src.readInt()],
        rank = src.readInt(),
        owner = src.readInt(),
        faceUp = src.readInt() == 1
    )

    override fun writeToParcel(dest: Parcel, flags: Int) {
        dest.writeInt(suit.ordinal)
        dest.writeInt(rank)
        dest.writeInt(owner)
        dest.writeInt(if (faceUp) 1 else 0)
    }

    override fun describeContents() = 0

    companion object {
        @JvmField
        val CREATOR: Parcelable.Creator<Card> = object : Parcelable.Creator<Card> {
            override fun createFromParcel(src: Parcel) = Card(src)
            override fun newArray(size: Int): Array<Card?> = arrayOfNulls(size)
        }
    }
}

enum class PileType { HAND, WASTE, RESERVE, TABLEAU, FOUNDATION }

/**
 * Priorisierung von Zügen: DREIZEHNER → ASS_STAPEL → TABLEAU → WASTE.
 * Ein Zug mit niedrigerem [order] muss bevorzugt werden.
 * DREIZEHNER: Zug mit einer Dreizehner-Karte (König, Rang 13).
 * ASS_STAPEL: Zug auf einen Ass-Stapel (Foundation).
 * TABLEAU: Zug auf ein Tableau-Feld.
 * WASTE: Ablage auf den eigenen Waste sowie alle übrigen Ziele
 * (z. B. Gegner-Waste und Gegner-Reserve).
 */
enum class MovePriority(val order: Int) {
    DREIZEHNER(0),
    ASS_STAPEL(1),
    TABLEAU(2),
    WASTE(3)
}

class Pile(val type: PileType, val owner: Int = -1) : Parcelable {
    val cards = mutableListOf<Card>()
    val top get() = cards.lastOrNull()

    private constructor(src: Parcel) : this(
        type = PileType.values()[src.readInt()],
        owner = src.readInt()
    ) {
        src.readTypedList(cards, Card.CREATOR)
    }

    override fun writeToParcel(dest: Parcel, flags: Int) {
        dest.writeInt(type.ordinal)
        dest.writeInt(owner)
        dest.writeTypedList(cards)
    }

    override fun describeContents() = 0

    companion object {
        @JvmField
        val CREATOR: Parcelable.Creator<Pile> = object : Parcelable.Creator<Pile> {
            override fun createFromParcel(src: Parcel) = Pile(src)
            override fun newArray(size: Int): Array<Pile?> = arrayOfNulls(size)
        }
    }
}

class Game : Parcelable {
    val hands = List(2) { Pile(PileType.HAND, it) }
    val wastes = List(2) { Pile(PileType.WASTE, it) }
    val reserves = List(2) { Pile(PileType.RESERVE, it) }   // Dreizehner-Stapel
    val tableau = List(8) { Pile(PileType.TABLEAU) }        // 0-3 links, 4-7 rechts
    val foundations = List(8) { Pile(PileType.FOUNDATION) } // Ass-Stapel
    val allPiles = hands + wastes + reserves + tableau + foundations

    var currentPlayer = 0
        internal set
    var winner: Int? = null
        internal set
    var isDraw: Boolean = false
        internal set

    /** Startzeitpunkt der Partie (System.currentTimeMillis) – Statistik im End-Screen (Issue #4). */
    var startedAtMs: Long = System.currentTimeMillis()
        internal set

    /** Zeitpunkt des Spielendes (0, solange die Partie läuft) – friert die Dauer-Anzeige ein. */
    var endedAtMs: Long = 0L
        internal set

    /**
     * Spieler, der nach seinem Ablegen noch einen Pflichtzug (Karte auf den
     * Ass-Stapel) hatte. Dessen Gegner darf sofort "Stopp!" rufen.
     */
    var stoppClaimableFor: Int? = null
        private set

    /** Zeigt an, dass "Stopp!" gerufen wurde und der säumige Spieler den Pflichtzug nun ausführen muss. */
    var stoppHint: Boolean = false
        private set

    /** Details zum zuletzt gerufenen "Stopp!" – für den Fehler-Dialog nach dem Ruf. */
    var lastStopp: StoppInfo? = null
        private set

    /** Konkreter Pflichtzug (Ass-Stapel), der den Stopp-Anspruch ausgelöst hat – für den Fehler-Dialog. */
    var stoppClaimableMove: Triple<Pile, Card, Pile>? = null
        private set

    /** True, wenn Spieler 1 (Schwarz) im Einzelspieler-Modus vom Computergegner gespielt wird. */
    var vsAi: Boolean = false
    
    /** Konfigurierbare Hausregeln (werden aus den Einstellungen geladen). */
    var rules: GameRules = GameRules()

    // Rückgängig-Funktion
    // internal, damit Unit-Tests die Historien-Felder nach einem
    // Parcel-Roundtrip einzeln prüfen können (Issue #20)
    internal val moveHistory = mutableListOf<MoveHistory>()

    init { newGame() }

    fun newGame() {
        allPiles.forEach { it.cards.clear() }
        moveHistory.clear()
        if (BuildConfig.DEBUG) GameLog.clear()
        resetGameState()
        startedAtMs = System.currentTimeMillis()
        stoppClaimableFor = null
        stoppHint = false
        lastStopp = null
        stoppClaimableMove = null
        for (p in 0..1) {
            val deck = Suit.values()
                .flatMap { s -> (1..13).map { Card(s, it, p) } }
                .shuffled().toMutableList()
            repeat(13) { reserves[p].cards.add(deck.removeAt(0)) }
            reserves[p].top?.faceUp = true
            val firstRow = if (p == 0) 4 else 0
            for (i in firstRow until firstRow + 4) {
                tableau[i].cards.add(deck.removeAt(0).apply { faceUp = true })
            }
            hands[p].cards.addAll(deck)
        }
        // Höhere offene Dreizehner-Karte beginnt
        currentPlayer = determineStartPlayer(reserves[0].top!!, reserves[1].top!!)
    }

    /**
     * Bestimmt den Startspieler anhand der offenen Dreizehner-Karten:
     * 1. Höherer Rang beginnt.
     * 2. Bei gleichem Rang gewinnt die rote Farbe (Herz/Karo vor Kreuz/Pik).
     * 3. Bei gleichem Rang und gleicher Farbe entscheidet der Zufall.
     */
    internal fun determineStartPlayer(card0: Card, card1: Card): Int = when {
        card1.rank > card0.rank -> 1
        card0.rank > card1.rank -> 0
        card1.suit.isRed && !card0.suit.isRed -> 1
        card0.suit.isRed && !card1.suit.isRed -> 0
        else -> if (kotlin.random.Random.nextBoolean()) 1 else 0
    }

    fun isSource(pile: Pile): Boolean {
        if (winner != null || pile.top?.faceUp != true) return false
        return when (pile.type) {
            PileType.TABLEAU -> true
            PileType.HAND, PileType.RESERVE -> pile.owner == currentPlayer
            else -> false
        }
    }

    fun canMove(from: Pile, to: Pile): Boolean =
        baseCanMove(from, to) && rules.allowsMove(this, from, to)

    /** Zug-Validierung nach den Basis-Spielregeln (ohne Hausregeln). */
    internal fun baseCanMove(from: Pile, to: Pile): Boolean {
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

    private fun fitsOpponent(card: Card, target: Card?) =
        target != null && target.faceUp && card.suit == target.suit &&
            abs(card.rank - target.rank) == 1

    /**
     * Kartenfolgen verschieben (Hausregel): Prüft, ob die Karten ab [startIndex]
     * bis zur obersten Karte eine gültige Folge bilden – von unten nach oben
     * fällt der Rang um genau 1 und die Farben wechseln sich ab.
     * Nur Tableau-Stapel enthalten Folgen.
     */
    fun isRun(pile: Pile, startIndex: Int): Boolean {
        if (pile.type != PileType.TABLEAU) return false
        if (startIndex < 0 || startIndex > pile.cards.lastIndex) return false
        for (i in startIndex until pile.cards.lastIndex) {
            val below = pile.cards[i]
            val above = pile.cards[i + 1]
            if (below.suit.isRed == above.suit.isRed || below.rank != above.rank + 1) return false
        }
        return true
    }

    /**
     * Kartenfolgen verschieben (Hausregel): Eine gültige Folge aus einem
     * Tableau-Stapel kann als Ganzes auf einen anderen Tableau-Stapel gezogen
     * werden, wenn die unterste Karte der Folge dort passt
     * (abwechselnde Farbe, Rang genau eins niedriger – oder leeres Ziel).
     */
    fun canMoveSequence(from: Pile, startIndex: Int, to: Pile): Boolean {
        if (!rules.sequenceMovesEnabled) return false
        if (from === to || from.type != PileType.TABLEAU || to.type != PileType.TABLEAU) return false
        if (winner != null || !isSource(from) || !isRun(from, startIndex)) return false
        val bottom = from.cards[startIndex]
        val target = to.top
        return target == null ||
            (bottom.suit.isRed != target.suit.isRed && bottom.rank == target.rank - 1)
    }

    /** Verschiebt die gültige Folge ab [startIndex] gemeinsam auf [to]. */
    fun moveSequence(from: Pile, startIndex: Int, to: Pile): Boolean {
        if (!canMoveSequence(from, startIndex, to)) return false
        val count = from.cards.size - startIndex
        moveHistory.add(
            MoveHistory(
                from = from,
                to = to,
                card = from.cards[startIndex],
                previousFromSize = from.cards.size,
                previousToSize = to.cards.size,
                fromWasFaceUp = null,
                previousCurrentPlayer = currentPlayer,
                wasEndsTurn = false,
                cardCount = count,
                insertIndex = startIndex
            )
        )
        to.cards.addAll(from.cards.subList(startIndex, from.cards.size))
        from.cards.subList(startIndex, from.cards.size).clear()
        checkWinner()
        return true
    }

    // ========== Zugpriorisierung: Dreizehner → Ass-Stapel → Tableau → Waste ==========

    /**
     * Bestimmt die Priorität eines möglichen Zugs des aktuellen Spielers.
     * Reihenfolge: Dreizehner (König, Rang 13) → Ass-Stapel → Tableau → Waste.
     *
     * @return Priorität des Zugs oder null, wenn der Zug aktuell nicht zulässig ist.
     */
    fun movePriority(from: Pile, to: Pile): MovePriority? {
        if (!canMove(from, to)) return null
        val card = from.top ?: return null
        return when {
            card.rank == 13 -> MovePriority.DREIZEHNER
            to.type == PileType.FOUNDATION -> MovePriority.ASS_STAPEL
            to.type == PileType.TABLEAU -> MovePriority.TABLEAU
            else -> MovePriority.WASTE
        }
    }

    /**
     * Alle aktuell gültigen Züge des aktuellen Spielers, nach Priorität
     * sortiert (Dreizehner → Ass-Stapel → Tableau → Waste).
     */
    fun prioritizedMoves(): List<Pair<Pile, Pile>> {
        val moves = mutableListOf<Pair<Pile, Pile>>()
        for (from in allPiles) {
            if (!isSource(from)) continue
            for (to in allPiles) {
                if (to !== from && movePriority(from, to) != null) moves.add(from to to)
            }
        }
        return moves.sortedBy { movePriority(it.first, it.second)!!.order }
    }

    /**
     * Der aktuell gültige Zug des aktuellen Spielers mit der höchsten
     * Priorität, oder null, wenn kein Zug möglich ist.
     */
    fun bestMove(): Pair<Pile, Pile>? = prioritizedMoves().firstOrNull()

    /**
     * Prüft, ob der aktuelle Spieler neben dem Kandidatenzug (from → to)
     * einen gültigen Zug mit höherer Priorität hat.
     * Grundlage für die "Stopp!"-Regel und Zug-Hinweise.
     */
    fun hasHigherPriorityMove(from: Pile, to: Pile): Boolean {
        val candidate = movePriority(from, to) ?: return false
        for (source in allPiles) {
            if (!isSource(source)) continue
            for (target in allPiles) {
                if (target === source) continue
                val priority = movePriority(source, target) ?: continue
                if (priority.order < candidate.order) return true
            }
        }
        return false
    }

    fun move(from: Pile, to: Pile): Boolean {
        if (!canMove(from, to)) return false
        val endsTurn = to.type == PileType.WASTE && to.owner == currentPlayer
        val card = from.cards[from.cards.lastIndex]
        if (BuildConfig.DEBUG) {
            GameLog.add("Spieler $currentPlayer: ${GameLog.pile(from)} -> ${GameLog.pile(to)} " +
                "Karte=${GameLog.card(card)}${if (endsTurn) " (Zugende)" else ""}")
        }
        val previousFromSize = from.cards.size
        val previousToSize = to.cards.size
        val fromWasFaceUp = if (from.type == PileType.RESERVE && from.cards.size > 1) from.cards[from.cards.lastIndex - 1].faceUp else null
        
        // Pflichtzüge VOR dem Zug erfassen: Ein Zug auf den Ass-Stapel darf keinen
        // Stopp-Anspruch wegen eines erst dadurch freigeschalteten Pflichtzugs
        // (z. B. ♦2 erst nach ♦A) erzeugen – dieser Zug war dann korrekt.
        val preTableauMove = if (rules.stoppRuleEnabled) findFoundationMoveFrom(currentPlayer, PileType.TABLEAU) else null
        val preReserveMove = if (rules.stoppRuleEnabled) findFoundationMoveFrom(currentPlayer, PileType.RESERVE) else null

        to.cards.add(from.cards.removeAt(from.cards.lastIndex))
        if (from.type == PileType.RESERVE) from.top?.faceUp = true
        
        // Speichere den Zug in der Historie
        moveHistory.add(MoveHistory(
            from = from,
            to = to,
            card = card,
            previousFromSize = previousFromSize,
            previousToSize = previousToSize,
            fromWasFaceUp = fromWasFaceUp,
            previousCurrentPlayer = currentPlayer,
            wasEndsTurn = endsTurn,
            previousStoppClaimableFor = stoppClaimableFor,
            previousStoppHint = stoppHint
        ))

        stoppHint = false
        checkWinner()
        // Stopp-Anspruch direkt nach dem Ablegen prüfen (nicht erst beim Zugwechsel):
        // Hat der ziehende Spieler danach noch einen Pflichtzug (Ass-Stapel) von
        // Tableau oder eigenem Stapel, darf der Gegner sofort "Stopp!" rufen.
        val stoppMove = computeStoppClaimableFor(from, to, preTableauMove, preReserveMove)
        stoppClaimableFor = if (stoppMove != null) currentPlayer else null
        stoppClaimableMove = stoppMove
        if (endsTurn) {
            currentPlayer = 1 - currentPlayer
            if (BuildConfig.DEBUG) GameLog.add("Spielerwechsel: Spieler $currentPlayer ist am Zug")
        }
        return true
    }

    /**
     * Antippen des eigenen Handstapels: Karte aufdecken oder Ablage wenden.
     * Das Wenden der Ablage (Hand leer, Waste nicht leer) ist eine freie
     * Aktion ohne Zugwechsel; nur bei leerer Hand UND leerer Ablage wird der
     * Zug abgegeben. Alle tapHand-Aktionen werden in der Zug-Historie
     * vermerkt (Issue #14), damit undo() sie gezielt zurücknehmen kann,
     * statt beim letzten Kartenzug stumm zu fehlschlagen oder einen halben
     * Zustand zu hinterlassen.
     */
    fun tapHand(pile: Pile) {
        if (winner != null || pile !== hands[currentPlayer]) return
        val hand = hands[currentPlayer]
        val waste = wastes[currentPlayer]
        if (BuildConfig.DEBUG) {
            GameLog.add("Spieler $currentPlayer tapHand: Hand=${GameLog.pile(hand)} Waste=${GameLog.pile(waste)}")
        }
        if (hand.cards.isEmpty()) {
            if (waste.cards.isEmpty()) {
                // Zugwechsel ohne Kartenplay: Historien-Eintrag (Issue #14),
                // damit undo() den Zugwechsel zurücknehmen kann. Auch hier
                // Pflichtzug-Check (nur bei aktivierter Stopp-Regel).
                moveHistory.add(MoveHistory(
                    from = hand,
                    to = hand,
                    card = null,
                    previousFromSize = 0,
                    previousToSize = 0,
                    previousCurrentPlayer = currentPlayer,
                    wasEndsTurn = true,
                    kind = MoveKind.PASS,
                    previousStoppClaimableFor = stoppClaimableFor,
                    previousStoppHint = stoppHint
                ))
                stoppHint = false
                val stoppMove = if (rules.stoppRuleEnabled) findFoundationMove(currentPlayer) else null
                stoppClaimableFor = if (stoppMove != null) currentPlayer else null
                stoppClaimableMove = stoppMove
                currentPlayer = 1 - currentPlayer
                return
            }
            // Ablage wenden: Historien-Eintrag (Issue #14), damit undo() das
            // Wenden zurücknehmen kann
            moveHistory.add(MoveHistory(
                from = waste,
                to = hand,
                card = waste.top,
                previousFromSize = waste.cards.size,
                previousToSize = 0,
                previousCurrentPlayer = currentPlayer,
                wasEndsTurn = false,
                cardCount = waste.cards.size,
                kind = MoveKind.WASTE_TO_HAND,
                previousStoppClaimableFor = stoppClaimableFor,
                previousStoppHint = stoppHint
            ))
            hand.cards.addAll(waste.cards.asReversed())
            hand.cards.forEach { it.faceUp = false }
            waste.cards.clear()
            // Das Wenden der Ablage ist eine freie Aktion und kein eigener Zug
            // (Issue #3): Der Spieler bleibt am Zug, es entsteht kein
            // Stopp-Anspruch. Keine Endlosschleife: Nach dem Wenden kann der
            // Spieler Karten aufdecken bzw. ablegen (isBlocked berücksichtigt
            // das Wenden als mögliche Aktion).
        } else {
            val top = hand.top ?: return
            if (!top.faceUp) {
                // Karte aufdecken: Historien-Eintrag (Issue #14), damit undo()
                // die Karte wieder zudeckt, statt den letzten Kartenzug
                // halb zurückzunehmen
                moveHistory.add(MoveHistory(
                    from = hand,
                    to = hand,
                    card = top,
                    previousFromSize = hand.cards.size,
                    previousToSize = hand.cards.size,
                    fromWasFaceUp = false,
                    previousCurrentPlayer = currentPlayer,
                    wasEndsTurn = false,
                    kind = MoveKind.REVEAL_HAND,
                    previousStoppClaimableFor = stoppClaimableFor,
                    previousStoppHint = stoppHint
                ))
                top.faceUp = true
            }
        }
    }

    internal fun checkWinner() {
        val p = currentPlayer
        if (hands[p].top == null && wastes[p].top == null && reserves[p].top == null) {
            winner = p
            isDraw = false
            endedAtMs = System.currentTimeMillis()
        } else if (isBlocked()) {
            // Wenn das Spiel blockiert ist, ist es unentschieden
            winner = null
            isDraw = true
            endedAtMs = System.currentTimeMillis()
        } else {
            isDraw = false
        }
    }

    /** Prüft, ob das Spiel blockiert ist (kein Spieler kann einen gültigen Zug machen). */
    fun isBlocked(): Boolean {
        if (winner != null) return false

        // Temporär currentPlayer für jeden Spieler setzen und prüfen
        val originalPlayer = currentPlayer
        try {
            for (p in 0..1) {
                currentPlayer = p
                if (hasAvailableAction()) return false
            }
            return true // Kein Spieler kann einen Zug machen
        } finally {
            currentPlayer = originalPlayer
        }
    }

    /**
     * Prüft für den (temporär gesetzten) aktuellen Spieler, ob irgendeine
     * Aktion möglich ist. Nutzt bewusst canMove()/canMoveSequence(), damit
     * auch die Hausregeln (Zugpriorisierung, Handkarten-Regel und das
     * Verschieben von Kartenfolgen) berücksichtigt werden – ohne duplizierte
     * Zug-Logik.
     */
    private fun hasAvailableAction(): Boolean {
        val player = currentPlayer
        val hand = hands[player]
        val waste = wastes[player]

        // 1. Kann der Spieler die oberste Handkarte aufdecken? (tapHand)
        if (hand.cards.isNotEmpty() && !hand.top!!.faceUp) return true

        // 2. Kann der Spieler die Waste auf die Hand zurücklegen? (tapHand)
        if (hand.cards.isEmpty() && waste.cards.isNotEmpty()) return true

        // 3. Normaler Zug von jedem Stapel zu jedem Stapel (inkl. Hausregeln)
        for (from in allPiles) {
            for (to in allPiles) {
                if (from !== to && canMove(from, to)) return true
            }
        }

        // 4. Kartenfolgen verschieben (Hausregel): gültige Folge aus einem
        // Tableau-Stapel als Ganzes auf einen anderen Tableau-Stapel.
        if (rules.sequenceMovesEnabled) {
            for (from in tableau) {
                for (startIndex in 0 until from.cards.size) {
                    for (to in tableau) {
                        if (canMoveSequence(from, startIndex, to)) return true
                    }
                }
            }
        }
        return false
    }

    /**
     * Prüft, ob der aktuelle Spieler einen Pflichtzug hat.
     * Züge auf Ass-Stapel haben Vorrang – darunter fallen auch König auf Dame
     * und Ass auf leeren Stapel; beide Fälle sind über canMove() abgedeckt
     * (Issue #16: die früher separate, hartkodierte König-auf-Dame-Prüfung
     * war eine Duplikat der Foundation-Logik und ist entfallen).
     * Danach folgen Tableau- und übrige Züge.
     *
     * @return true, wenn der aktuelle Spieler einen Pflichtzug hat
     */
    fun hasMandatoryMove(): Boolean {
        // Prüfe Priorität 1: Ass auf leeren Ass-Stapel
        for (from in allPiles) {
            if (isSource(from) && from.top?.rank == 1) {
                // Prüfe, ob es einen leeren Ass-Stapel gibt
                for (foundation in foundations) {
                    if (foundation.cards.isEmpty()) {
                        return true
                    }
                }
            }
        }
        
        // Prüfe Priorität 2: Andere gültige Züge
        // Laut Regeln: Ass-Stapel hat Vorrang vor Tableau
        // Also prüfe zuerst Ass-Stapel Züge, dann Tableau

        // Prüfe Ass-Stapel
        for (from in allPiles) {
            if (isSource(from)) {
                if (from.top == null) continue
                for (foundation in foundations) {
                    if (canMove(from, foundation)) {
                        return true
                    }
                }
            }
        }
        
        // Prüfe Tableau
        for (from in allPiles) {
            if (isSource(from)) {
                if (from.top == null) continue
                for (tableauPile in tableau) {
                    if (canMove(from, tableauPile)) {
                        return true
                    }
                }
            }
        }
        
        // Prüfe Waste/Reserve
        for (from in allPiles) {
            if (isSource(from)) {
                for (to in allPiles) {
                    if (canMove(from, to)) {
                        return true
                    }
                }
            }
        }
        
        return false
    }

    /**
     * Prüft, ob ein bestimmter Spieler einen Pflichtzug hat.
     */
    fun hasMandatoryMove(player: Int): Boolean {
        val originalPlayer = currentPlayer
        try {
            currentPlayer = player
            return hasMandatoryMove()
        } finally {
            currentPlayer = originalPlayer
        }
    }

    /**
     * Prüft, ob der Spieler [player] einen Pflichtzug hat: Eine seiner offenen
     * Karten (Tableau oder Dreizehner-Stapel) könnte auf einen Ass-Stapel
     * gelegt werden. Solche Züge sind Pflicht; bleibt einer nach dem Ablegen
     * möglich, darf der Gegner "Stopp!" rufen.
     */
    fun hasFoundationMove(player: Int): Boolean = findFoundationMove(player) != null

    fun hasFoundationMoveFrom(player: Int, sourceType: PileType): Boolean =
        findFoundationMoveFrom(player, sourceType) != null

    /** Erster möglicher Pflichtzug (Ass-Stapel) von Tableau oder Dreizehner-Stapel des Spielers [player]. */
    private fun findFoundationMove(player: Int): Triple<Pile, Card, Pile>? =
        findFoundationMoveFrom(player, PileType.TABLEAU) ?: findFoundationMoveFrom(player, PileType.RESERVE)

    /**
     * Sucht einen möglichen Pflichtzug (Ass-Stapel) von einer Quelle des Typs [sourceType]
     * (Tableau oder eigener Dreizehner-Stapel) des Spielers [player].
     */
    private fun findFoundationMoveFrom(player: Int, sourceType: PileType): Triple<Pile, Card, Pile>? {
        val originalPlayer = currentPlayer
        return try {
            currentPlayer = player
            for (from in allPiles) {
                if (from.type != sourceType) continue
                val card = from.top ?: continue
                if (card.owner != player || !isSource(from)) continue
                for (to in foundations) {
                    if (canMove(from, to)) return Triple(from, card, to)
                }
            }
            null
        } finally {
            currentPlayer = originalPlayer
        }
    }

    /**
     * Stopp-Anspruch direkt nach einem Ablegen von [from] nach [to] – als konkreter
     * Pflichtzug, der übersehen wurde (für den Fehler-Dialog nach "Stopp!").
     * Maßstab sind ausschließlich die VOR dem Zug erfassten Pflichtzüge
     * ([preTableauMove]/[preReserveMove]): Nur die schon offene oberste Karte war
     * spielbar – ein erst durch den Zug aufgedeckter Pflichtzug (z. B. die Karte
     * unter der vom Dreizehner-Stapel genommenen Karte oder ♦2 erst nach ♦A)
     * kann nicht übersehen worden sein.
     * - Tableau → Ass-Stapel ist der Pflichtzug selbst: kein Anspruch.
     * - Stapel (Reserve) → Ass-Stapel: Der Stapel-Pflichtzug wurde gerade ausgeführt;
     *   nur ein bereits möglicher Tableau-Pflichtzug bleibt anrechenbar.
     * - Jeder andere Zug: Anspruch nur, wenn schon VOR dem Zug ein Tableau- oder
     *   Stapel-Pflichtzug möglich war.
     */
    private fun computeStoppClaimableFor(
        from: Pile,
        to: Pile,
        preTableauMove: Triple<Pile, Card, Pile>?,
        preReserveMove: Triple<Pile, Card, Pile>?
    ): Triple<Pile, Card, Pile>? {
        if (!rules.stoppRuleEnabled || winner != null) return null
        return when {
            to.type == PileType.FOUNDATION && from.type == PileType.TABLEAU -> null
            to.type == PileType.FOUNDATION && from.type == PileType.RESERVE -> preTableauMove
            to.type == PileType.FOUNDATION -> preTableauMove ?: preReserveMove
            else -> preTableauMove ?: preReserveMove
        }
    }

    /**
     * Der Gegner [byPlayer] ruft "Stopp!", weil der in [stoppClaimableFor]
     * vermerkte Spieler einen Pflichtzug (Ass-Stapel) übersehen hat.
     * Bei erfolgreichem Ruf ist der rufende Spieler direkt am Zug; der säumige
     * Spieler muss die Karte, die er in der Hand hatte, zurücklegen (sein
     * letzter Zug wird rückgängig gemacht).
     *
     * @return true, wenn der Stopp-Ruf zulässig war
     */
    fun claimStopp(byPlayer: Int): Boolean {
        if (!rules.stoppRuleEnabled) return false
        val offender = stoppClaimableFor ?: return false
        if (winner != null || offender == byPlayer) return false
        // Letzten Zug des säumigen Spielers rückgängig machen (Karte zurück auf die Hand)
        // Der säumige Ablegezug kann auch ohne Zugende erfolgt sein (Prüfung
        // läuft direkt nach jedem move()), deshalb nur kind == MOVE.
        val lastMove = moveHistory.lastOrNull {
            it.previousCurrentPlayer == offender && it.kind == MoveKind.MOVE
        }
        if (lastMove != null) {
            repeat(lastMove.cardCount) {
                if (lastMove.to.cards.isNotEmpty()) {
                    val c = lastMove.to.cards.removeAt(lastMove.to.cards.lastIndex)
                    if (lastMove.insertIndex in lastMove.from.cards.indices) {
                        lastMove.from.cards.add(lastMove.insertIndex, c)
                    } else {
                        lastMove.from.cards.add(c)
                    }
                }
            }
            // Bewegte Karte bleibt aufgedeckt (sie war spielbar); die darunterliegende
            // Reserve-Karte wird wieder so verdeckt wie vor dem Zug.
            if (lastMove.fromWasFaceUp != null && lastMove.from.cards.size >= 2) {
                lastMove.from.cards[lastMove.from.cards.lastIndex - 1].faceUp = lastMove.fromWasFaceUp
            }
            moveHistory.remove(lastMove)
            if (BuildConfig.DEBUG) GameLog.add("Stopp: Zug von Spieler $offender rückgängig (Karte zurück auf Hand)")
        }
        // Der übersehene Pflichtzug wurde beim Ablegen gespeichert; nach dem
        // Rückgängigmachen wäre er evtl. nicht mehr auffindbar.
        val missed = stoppClaimableMove ?: findFoundationMove(offender)
        stoppClaimableFor = null
        stoppClaimableMove = null
        stoppHint = true
        lastStopp = StoppInfo(
            offender = offender,
            caller = byPlayer,
            playedCard = lastMove?.card,
            playedFrom = lastMove?.from,
            playedTo = lastMove?.to,
            missedCard = missed?.second,
            missedFrom = missed?.first,
            missedTo = missed?.third
        )
        currentPlayer = byPlayer
        if (BuildConfig.DEBUG) GameLog.add("Stopp gerufen von Spieler $byPlayer – Spieler $byPlayer ist am Zug")
        return true
    }

    /**
     * true, wenn [localPlayer] den offenen Stopp-Anspruch gerade einlösen darf
     * (Issue #22): Der Anspruch entsteht direkt nach dem Ablegen, also mitten
     * im Zug des säumigen Spielers – die Stopp-Eingabe ist deshalb vom Zug-Input
     * (currentPlayer) entkoppelt. Im lokalen 2-Spieler-Modus ([localPlayer] ==
     * null) ruft der Gegner des Säumigen am selben Gerät.
     */
    fun stoppClaimAllowedFor(localPlayer: Int?): Boolean =
        stoppClaimableFor != null && (localPlayer == null || stoppClaimableFor != localPlayer)

    /**
     * Säumiger Spieler des letzten "Stopp!"-Rufs, solange der Hinweis aktiv
     * ist (stoppHint), sonst null. Nach claimStopp() ist der Rufende am Zug
     * ([currentPlayer]); die Statuszeile der Layouts nennt deshalb über
     * diese Eigenschaft den Säumigen statt currentPlayer. Fehlt [lastStopp]
     * (nicht serialisiert, z. B. nach Parcel- oder JSON-Restore beim
     * Multiplayer-Gast), ist der Säumige der Gegner des Rufenden –
     * claimStopp() verweigert den Selbst-Ruf.
     */
    val stoppOffender: Int?
        get() = if (!stoppHint) null
        else lastStopp?.offender ?: 1 - currentPlayer

    /**
     * Macht den letzten Eintrag der Zug-Historie rückgängig (auch den
     * spielentscheidenden Zug; seit Issue #14 auch tapHand-Aktionen wie
     * Aufdecken, Ablage-Wenden und Passen).
     * @return true, wenn der Zug erfolgreich rückgängig gemacht wurde
     */
    fun undo(): Boolean {
        if (moveHistory.isEmpty()) return false

        val lastMove = moveHistory.removeAt(moveHistory.lastIndex)

        // Sicherheitsprüfung: Die Karte(n) muss/müssen noch auf dem Ziel-Stapel
        // liegen. Passen verschiebt keine Karten; beim Aufdecken/Wenden muss
        // die betroffene Karte noch oben auf der Hand liegen.
        val stillOnTarget = when (lastMove.kind) {
            MoveKind.PASS -> true
            MoveKind.REVEAL_HAND ->
                lastMove.to.cards.lastOrNull() === lastMove.card
            MoveKind.WASTE_TO_HAND ->
                // Die gewendeten Karten liegen unverändert unten auf der Hand;
                // die alte Waste-Top-Karte ist die erste davon (die Hand wird
                // ja umgekehrt befüllt).
                lastMove.to.cards.size >= lastMove.cardCount &&
                    lastMove.to.cards.getOrNull(lastMove.to.cards.size - lastMove.cardCount) === lastMove.card
            else -> if (lastMove.cardCount > 1) {
                lastMove.to.cards.size >= lastMove.cardCount
            } else {
                lastMove.to.cards.lastOrNull() === lastMove.card
            }
        }
        if (!stillOnTarget) {
            // Zustand hat sich unerwartet geändert (z. B. Restore): Zug nicht zurücknehmen
            moveHistory.add(lastMove)
            return false
        }

        // Setze den Spielzustand auf den Stand vor dem Zug zurück.
        // Vor einem aufgezeichneten Zug war das Spiel nie beendet, deshalb
        // werden Gewinner/Unentschieden hier zurückgesetzt.
        currentPlayer = lastMove.previousCurrentPlayer
        winner = null
        isDraw = false
        endedAtMs = 0L
        if (lastMove.kind == MoveKind.MOVE) {
            // move() zeichnet den Stopp-Stand vor dem Zug auf
            stoppClaimableFor = lastMove.previousStoppClaimableFor
            stoppClaimableMove = null
            stoppHint = lastMove.previousStoppHint
        } else {
            // tapHand-Aktionen verändern den Stopp-Status nicht – der Stand
            // vor der Aktion wird wiederhergestellt
            stoppClaimableFor = lastMove.previousStoppClaimableFor
            stoppHint = lastMove.previousStoppHint
        }

        when (lastMove.kind) {
            MoveKind.PASS -> return true
            MoveKind.REVEAL_HAND -> {
                // Aufgedeckte Handkarte wieder zudecken
                lastMove.card?.faceUp = lastMove.fromWasFaceUp ?: false
                return true
            }
            MoveKind.WASTE_TO_HAND -> {
                // Gewendete Karten zurück auf die Ablage legen: umgekehrte
                // Hand-Reihenfolge = ursprüngliche Ablage-Reihenfolge, Karten
                // wieder offen
                val fromIndex = lastMove.to.cards.size - lastMove.cardCount
                val moved = lastMove.to.cards.subList(fromIndex, lastMove.to.cards.size).toList()
                lastMove.to.cards.subList(fromIndex, lastMove.to.cards.size).clear()
                lastMove.from.cards.addAll(moved.asReversed())
                moved.forEach { it.faceUp = true }
                return true
            }
            MoveKind.MOVE -> { /* normale Kartenbewegung: unten weiter */ }
        }

        if (lastMove.cardCount > 1 && lastMove.insertIndex >= 0) {
            // Kartenfolgen-Zug: gesamte Folge zurückverschieben
            val fromIndex = lastMove.to.cards.size - lastMove.cardCount
            val moved = lastMove.to.cards.subList(fromIndex, lastMove.to.cards.size).toList()
            lastMove.to.cards.subList(fromIndex, lastMove.to.cards.size).clear()
            lastMove.from.cards.addAll(lastMove.insertIndex, moved)
            return true
        }

        // Entferne die Karte aus dem Ziel-Stapel und lege sie zurück auf den Quell-Stapel
        lastMove.from.cards.add(lastMove.to.cards.removeAt(lastMove.to.cards.lastIndex))

        // Stelle den Face-Up-Status der freigelegten Reserve-Karte wieder her
        if (lastMove.from.type == PileType.RESERVE && lastMove.fromWasFaceUp != null) {
            lastMove.from.cards.getOrNull(lastMove.from.cards.lastIndex - 1)
                ?.faceUp = lastMove.fromWasFaceUp
        }

        return true
    }

    /**
     * Gibt zurück, ob ein Rückgängig möglich ist.
     */
    fun canUndo(): Boolean = moveHistory.isNotEmpty()

    /**
     * Löscht die gesamte Zug-Historie (z. B. bei neuem Spiel).
     */
    fun clearMoveHistory() {
        moveHistory.clear()
    }

    /**
     * Gibt die Anzahl der gespeicherten Züge zurück. tapHand-Aktionen wie
     * Aufdecken, Wenden und Passen sind zwar rückgängig machbar, zählen aber
     * nicht als Zug (Issue #14: Statistik bleibt unverändert).
     */
    fun getMoveCount(): Int = moveHistory.count { it.kind == MoveKind.MOVE }

    /**
     * Gibt zurück, ob das Spiel vorbei ist (Gewinner oder Unentschieden).
     */
    fun isGameOver(): Boolean = winner != null || isDraw

    /**
     * Vergangene Spielzeit in Sekunden; nach Partieende eingefroren
     * (End-Screen-Statistik, Issue #4).
     */
    fun elapsedSeconds(nowMs: Long = System.currentTimeMillis()): Long {
        val end = if (endedAtMs > 0L) endedAtMs else nowMs
        return ((end - startedAtMs) / 1000L).coerceAtLeast(0L)
    }

    /**
     * Setzt das Spiel zurück (für neue Spiele).
     */
    fun resetGameState() {
        winner = null
        isDraw = false
        endedAtMs = 0L
    }

    /**
     * Prüft, ob die aufgedeckte Handkarte des aktuellen Spielers sofort
     * gespielt werden muss.
     *
     * Regel (Streitpatience/Crapette): Eine durch tapHand() aufgedeckte
     * Handkarte muss sofort gespielt werden, wenn sie einen gültigen Zug
     * auf ein echtes Ziel hat. Die Ablage auf den eigenen Waste zählt nicht
     * als "spielen" – sie ist nur zulässig, wenn die Karte nirgendwo sonst
     * spielbar ist (und beendet dann den Zug).
     *
     * @return true, wenn die offene Handkarte einen Pflichtzug (echten Zug) hat
     */
    fun mustPlayHandCard(): Boolean {
        val hand = hands[currentPlayer]
        if (hand.top?.faceUp != true) return false
        // Eigener Waste zählt nicht als Ziel – sonst wäre das Ergebnis immer
        // true, sobald eine Handkarte offen liegt.
        return allPiles.any {
            it !== hand && it !== wastes[currentPlayer] && baseCanMove(hand, it)
        }
    }

    /**
     * Spielt die aufgedeckte Handkarte automatisch: Hat sie einen gültigen
     * Zug, wird der erste solche Zug ausgeführt (nie die Ablage auf den
     * eigenen Waste). Nur wenn die Karte nirgendwo spielbar ist, wird sie
     * auf den eigenen Waste gelegt (Zug endet).
     *
     * @return true, wenn eine Karte bewegt wurde
     */
    fun autoPlayHandCard(): Boolean {
        val hand = hands[currentPlayer]
        if (hand.top?.faceUp != true) return false

        val ownWaste = wastes[currentPlayer]
        // Zuerst echte Spielzüge suchen (eigener Waste ausgeschlossen)
        for (to in allPiles) {
            if (to !== hand && to !== ownWaste && canMove(hand, to)) {
                return move(hand, to)
            }
        }
        // Nirgendwo spielbar → Ablage auf den eigenen Waste
        return canMove(hand, ownWaste) && move(hand, ownWaste)
    }

    // ========== Persistenz (JSON-Serialisierung) ==========

    /**
     * Serialisiert den kompletten Spielzustand als JSON-String.
     * Die Zug-Historie wird nicht mitgespeichert.
     */
    fun serialize(): String {
        val root = JSONObject()
        root.put("currentPlayer", currentPlayer)
        root.put("winner", winner ?: JSONObject.NULL)
        root.put("isDraw", isDraw)
        root.put("vsAi", vsAi)
        root.put("stoppClaimableFor", stoppClaimableFor ?: JSONObject.NULL)
        root.put("stoppHint", stoppHint)
        root.put("startedAtMs", startedAtMs)
        root.put("endedAtMs", endedAtMs)
        // Hausregeln mitführen (Issue #24): Im Multiplayer übernimmt die Gegenseite
        // per deserialize() das Regelwerk des Senders – ohne dieses Feld würden beide
        // Geräte nach ihren eigenen Einstellungen validieren (Desync).
        // Abwärtskompatibilität: siehe GameRules.fromJson().
        root.put("rules", rules.toJson())
        root.put("hands", pilesToJson(hands))
        root.put("wastes", pilesToJson(wastes))
        root.put("reserves", pilesToJson(reserves))
        root.put("tableau", pilesToJson(tableau))
        root.put("foundations", pilesToJson(foundations))
        return root.toString()
    }

    /**
     * Stellt den Spielzustand aus einem serialize()-String wieder her.
     * Ersetzt alle Karten; die Zug-Historie wird geleert
     * (Rückgängig ist nach der Wiederherstellung nicht möglich).
     */
    fun deserialize(json: String) {
        val root = JSONObject(json)
        currentPlayer = root.getInt("currentPlayer")
        winner = if (root.isNull("winner")) null else root.getInt("winner")
        isDraw = root.getBoolean("isDraw")
        vsAi = root.optBoolean("vsAi", false)
        stoppClaimableFor = if (root.isNull("stoppClaimableFor")) null else root.getInt("stoppClaimableFor")
        stoppHint = root.optBoolean("stoppHint", false)
        startedAtMs = root.optLong("startedAtMs", System.currentTimeMillis())
        endedAtMs = root.optLong("endedAtMs", 0L)
        // Hausregeln des Senders übernehmen (Issue #24). Fehlt das rules-Objekt
        // (Serialisierungen älterer App-Versionen), greift der Standard
        // (Default-GameRules), statt die lokalen Einstellungen zu behalten.
        rules = GameRules.fromJson(root.optJSONObject("rules"))
        restorePiles(hands, root.getJSONArray("hands"))
        restorePiles(wastes, root.getJSONArray("wastes"))
        restorePiles(reserves, root.getJSONArray("reserves"))
        restorePiles(tableau, root.getJSONArray("tableau"))
        restorePiles(foundations, root.getJSONArray("foundations"))
        moveHistory.clear()
    }

    private fun pilesToJson(piles: List<Pile>): JSONArray {
        val pilesArray = JSONArray()
        for (pile in piles) {
            val cards = JSONArray()
            for (card in pile.cards) {
                cards.put(JSONObject()
                    .put("suit", card.suit.name)
                    .put("rank", card.rank)
                    .put("owner", card.owner)
                    .put("faceUp", card.faceUp))
            }
            pilesArray.put(cards)
        }
        return pilesArray
    }

    private fun restorePiles(piles: List<Pile>, pilesArray: JSONArray) {
        for (i in piles.indices) {
            val cards = pilesArray.getJSONArray(i)
            val pile = piles[i]
            pile.cards.clear()
            for (j in 0 until cards.length()) {
                val c = cards.getJSONObject(j)
                pile.cards.add(Card(
                    suit = Suit.valueOf(c.getString("suit")),
                    rank = c.getInt("rank"),
                    owner = c.getInt("owner"),
                    faceUp = c.getBoolean("faceUp")
                ))
            }
        }
    }

    // ========== Parcelable (Instance-State, z. B. onSaveInstanceState) ==========

    override fun writeToParcel(dest: Parcel, flags: Int) {
        dest.writeInt(currentPlayer)
        dest.writeInt(winner ?: -1)
        dest.writeInt(if (isDraw) 1 else 0)
        dest.writeInt(stoppClaimableFor ?: -1)
        dest.writeInt(if (stoppHint) 1 else 0)
        dest.writeInt(if (vsAi) 1 else 0)
        dest.writeLong(startedAtMs)
        dest.writeLong(endedAtMs)
        // Hausregeln (Issue #24): Boolesche Regeln als int-Flags, Handkarten-Option
        // als Enum-Ordinal (wie Card.suit). Parcel ist Instance-State innerhalb
        // derselben App-Version (z. B. Rotation/Prozess-Tod in einer
        // Multiplayer-Partie), die Ordinal-Kopplung ist daher unproblematisch.
        dest.writeInt(if (rules.stoppRuleEnabled) 1 else 0)
        dest.writeInt(if (rules.movePriorityEnforced) 1 else 0)
        dest.writeInt(rules.handCardRule.ordinal)
        dest.writeInt(if (rules.sequenceMovesEnabled) 1 else 0)
        // Stapel in fester Reihenfolge von allPiles (Hände, Wastes, Reserven, Tableau, Fundamente)
        dest.writeTypedList(allPiles)
        // Zug-Historie: Stapel werden über ihren Index in allPiles referenziert
        dest.writeInt(moveHistory.size)
        for (m in moveHistory) {
            dest.writeInt(allPiles.indexOf(m.from))
            dest.writeInt(allPiles.indexOf(m.to))
            dest.writeTypedObject(m.card, flags)
            // kind direkt nach card: Die Schreibreihenfolge muss exakt der
            // Lese-Reihenfolge in readFromParcel() entsprechen (Issue #20)
            dest.writeInt(m.kind.ordinal)
            dest.writeInt(m.previousFromSize)
            dest.writeInt(m.previousToSize)
            dest.writeInt(when (m.fromWasFaceUp) { null -> -1; false -> 0; true -> 1 })
            dest.writeInt(m.previousCurrentPlayer)
            dest.writeInt(if (m.wasEndsTurn) 1 else 0)
            dest.writeInt(m.cardCount)
            dest.writeInt(m.insertIndex)
            dest.writeInt(m.previousStoppClaimableFor ?: -1)
            dest.writeInt(if (m.previousStoppHint) 1 else 0)
        }
    }

    override fun describeContents() = 0

    /**
     * Übernimmt den gespeicherten Zustand in dieses Spiel. Die Karten werden in
     * die bestehenden Stapel-Objekte kopiert (Identität bleibt erhalten, z. B.
     * für GameView.positions), die Zug-Historie wird über Stapel-Indizes
     * wiederhergestellt, sodass Rückgängig auch nach dem Wiederherstellen funktioniert.
     */
    private fun readFromParcel(src: Parcel) {
        currentPlayer = src.readInt()
        winner = src.readInt().takeIf { it >= 0 }
        isDraw = src.readInt() == 1
        stoppClaimableFor = src.readInt().takeIf { it >= 0 }
        stoppHint = src.readInt() == 1
        vsAi = src.readInt() == 1
        startedAtMs = src.readLong()
        endedAtMs = src.readLong()
        // Hausregeln: gleiche Reihenfolge wie writeToParcel (Issue #24)
        rules = GameRules(
            stoppRuleEnabled = src.readInt() == 1,
            movePriorityEnforced = src.readInt() == 1,
            handCardRule = HandCardRuleOption.values().getOrNull(src.readInt())
                ?: HandCardRuleOption.FREE,
            sequenceMovesEnabled = src.readInt() == 1
        )
        val saved = ArrayList<Pile>()
        src.readTypedList(saved, Pile.CREATOR)
        require(saved.size == allPiles.size) {
            "Gespeicherter Zustand passt nicht zum Spielfeld (${saved.size} != ${allPiles.size} Stapel)"
        }
        allPiles.forEachIndexed { i, pile ->
            pile.cards.clear()
            pile.cards.addAll(saved[i].cards)
        }
        moveHistory.clear()
        repeat(src.readInt()) {
            val from = allPiles.getOrNull(src.readInt()) ?: return@repeat
            val to = allPiles.getOrNull(src.readInt()) ?: return@repeat
            val card = src.readTypedObject(Card.CREATOR)
            val kind = MoveKind.values().getOrNull(src.readInt()) ?: MoveKind.MOVE
            // Nur Passen (Issue #14) ist ein Eintrag ohne Karte
            if (card == null && kind != MoveKind.PASS) return@repeat
            moveHistory.add(MoveHistory(
                from = from,
                to = to,
                card = card,
                previousFromSize = src.readInt(),
                previousToSize = src.readInt(),
                fromWasFaceUp = src.readInt().let { v -> if (v < 0) null else v == 1 },
                previousCurrentPlayer = src.readInt(),
                wasEndsTurn = src.readInt() == 1,
                cardCount = src.readInt(),
                insertIndex = src.readInt(),
                kind = kind,
                previousStoppClaimableFor = src.readInt().takeIf { it >= 0 },
                previousStoppHint = src.readInt() == 1
            ))
        }
    }

    /**
     * Übernimmt den vollständigen Zustand von [other] in dieses Spiel.
     * Die Karten werden in die bestehenden Stapel-Objekte kopiert (Identität bleibt
     * erhalten, z. B. für GameView.positions), die Zug-Historie wird auf die
     * Stapel dieses Spiels umgebogen. Für onRestoreInstanceState.
     */
    fun restoreFrom(other: Game) {
        require(other.allPiles.size == allPiles.size) {
            "Spielzustand passt nicht zum Spielfeld (${other.allPiles.size} != ${allPiles.size} Stapel)"
        }
        currentPlayer = other.currentPlayer
        winner = other.winner
        isDraw = other.isDraw
        stoppClaimableFor = other.stoppClaimableFor
        stoppHint = other.stoppHint
        vsAi = other.vsAi
        // Hausregeln mit übernehmen (Issue #24): restoreFrom() wird nach dem
        // Parcel-Roundtrip in onRestoreInstanceState() aufgerufen; ohne diese
        // Zeile fielen die gesicherten Regeln dort weg.
        rules = other.rules
        startedAtMs = other.startedAtMs
        endedAtMs = other.endedAtMs
        allPiles.forEachIndexed { i, pile ->
            pile.cards.clear()
            pile.cards.addAll(other.allPiles[i].cards)
        }
        moveHistory.clear()
        for (m in other.moveHistory) {
            val from = allPiles.getOrNull(other.allPiles.indexOf(m.from)) ?: continue
            val to = allPiles.getOrNull(other.allPiles.indexOf(m.to)) ?: continue
            moveHistory.add(m.copy(from = from, to = to))
        }
    }

    companion object {
        @JvmField
        val CREATOR: Parcelable.Creator<Game> = object : Parcelable.Creator<Game> {
            override fun createFromParcel(src: Parcel): Game {
                val game = Game()
                game.readFromParcel(src)
                return game
            }

            override fun newArray(size: Int): Array<Game?> = arrayOfNulls(size)
        }
    }
}
