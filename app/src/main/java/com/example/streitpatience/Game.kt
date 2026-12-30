package com.example.streitpatience

import android.os.Parcel
import android.os.Parcelable
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import kotlin.random.Random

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

class Pile(val type: PileType, val owner: Int = -1, val slot: Int = -1) : Parcelable {
    val cards = mutableListOf<Card>()
    val top get() = cards.lastOrNull()

    // Der Slot wird von Game vergeben und bewusst nicht parcelled. Game stellt
    // den Zustand in die vorhandenen, bereits korrekt indizierten Stapel wieder her.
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

class Game private constructor(skipNewGame: Boolean) : Parcelable {
    val hands = List(2) { Pile(PileType.HAND, it, it) }
    val wastes = List(2) { Pile(PileType.WASTE, it, 2 + it) }
    val reserves = List(2) { Pile(PileType.RESERVE, it, 4 + it) }   // Dreizehner-Stapel
    val tableau = List(8) { Pile(PileType.TABLEAU, -1, 6 + it) }        // 0-3 links, 4-7 rechts
    val foundations = List(8) { Pile(PileType.FOUNDATION, -1, 14 + it) } // Ass-Stapel
    val allPiles = hands + wastes + reserves + tableau + foundations

    var currentPlayer = 0
        internal set
    var winner: Int? = null
        internal set
    var isDraw: Boolean = false
        internal set

    /** Offenes Remis-Angebot nach der dritten Wiederholung; pausiert die Partie bis zur Entscheidung. */
    var drawOfferPending: Boolean = false
        internal set

    /** UI-Callback für das Remis-Angebot. Ohne Callback (und in KI-vs-KI) wird automatisch angenommen. */
    var onDrawOffer: (() -> Unit)? = null

    /** Startzeitpunkt der Partie (System.currentTimeMillis) – Statistik im End-Screen (Issue #4). */
    var startedAtMs: Long = System.currentTimeMillis()
        internal set

    /** Zeitpunkt des Spielendes (0, solange die Partie läuft) – friert die Dauer-Anzeige ein. */
    var endedAtMs: Long = 0L
        internal set

    /**
     * Spieler, der nach seinem Ablegen noch einen Pflichtzug (Karte auf den
     * Ass-Stapel) hatte. Dessen Gegner darf sofort "Stopp!" rufen.
     * Setter internal: Die Undo-Logik in MoveHistory.kt stellt den Stand
     * vor dem Zug wieder her.
     */
    var stoppClaimableFor: Int? = null
        internal set

    /** Zeigt an, dass "Stopp!" gerufen wurde und der säumige Spieler den Pflichtzug nun ausführen muss. */
    var stoppHint: Boolean = false
        internal set

    /** Details zum zuletzt gerufenen "Stopp!" – für den Fehler-Dialog nach dem Ruf. */
    var lastStopp: StoppInfo? = null
        private set

    /** Konkreter Pflichtzug (Ass-Stapel), der den Stopp-Anspruch ausgelöst hat – für den Fehler-Dialog. */
    var stoppClaimableMove: Triple<Pile, Card, Pile>? = null
        internal set

    /** True, wenn Spieler 1 (Schwarz) im Einzelspieler-Modus vom Computergegner gespielt wird. */
    var vsAi: Boolean = false

    /**
     * Nur Debug-Build: KI spielt beide Seiten (KI vs KI). Wird nicht
     * serialisiert (kein Multiplayer-Sync nötig) und im Release nie gesetzt.
     */
    var aiVsAi: Boolean = false

    /**
     * Setzt die KI-Modus-Flags ([vsAi], [aiVsAi]) zurück – Online-Partien
     * werden immer als lokale 2-Spieler-Partie geführt. Ohne diesen
     * Reset würde ein vor der Online-Session gesetztes `vsAi = true`
     * (z. B. aus einer vorherigen KI-Partie) im geteilten Game-Objekt
     * weiter gelten: [BaseGameView.isAiTurn] ließe dann die lokale KI
     * für Spieler 1 ziehen und [BaseGameView.inputAllowed] sperrte die
     * eigene Eingabe – der Host spielte gegen den Computer statt gegen
     * den Gegner. Achtung: [newGame] setzt die Flags bewusst NICHT
     * zurück (das Startmenü setzt [vsAi] vor jedem lokalen Start selbst).
     */
    fun clearAiModes() {
        vsAi = false
        aiVsAi = false
    }

    /** Seed der Karteauscheidung dieser Partie; für reproduzierbare Unit-Tests. */
    var gameSeed: Long? = null
        private set

    /** Konfigurierbare Hausregeln (werden aus den Einstellungen geladen). */
    var rules: GameRules = GameRules()

    // Rückgängig-Funktion
    // internal, damit Unit-Tests die Historien-Felder nach einem
    // Parcel-Roundtrip einzeln prüfen können (Issue #20)
    internal val moveHistory = mutableListOf<MoveHistory>()

    /** Häufigkeit der vollständigen Stellungen für die Dreifachwiederholungs-Regel. */
    private val positionRepetitions = mutableMapOf<String, Int>()

    /**
     * Letzter über deserialize() wiederhergestellter Zug (Multiplayer-Sync):
     * deserialize() leert die Zug-Historie; das optionale „lastMove“-Feld der
     * Serialisierung liefert den letzten Zug für die Gegnerzug-Hervorhebung
     * weiter. Private Datenhaltung für [lastMove], solange die Historie
     * keinen Kartenzug enthält.
     */
    private var deserializedLastMove: LastMove? = null

    /**
     * Letzter ausgeführter Kartenzug (Start- und Zielfeld + ziehender
     * Spieler) für die Gegnerzug-Hervorhebung: bevorzugt aus der Zug-Historie
     * (lokale Züge, KI, Undo, Stopp-Ruf – diese pflegen ihn automatisch mit),
     * sonst aus dem deserialisierten Zustand (Multiplayer-Gast). Ein eigener
     * Folgezug oder ein neues Spiel verdrängt ihn. Nicht Teil von Parcel
     * (flüchtiger UI-Zustand; die Hervorhebung verschwindet bis zum nächsten
     * Zug).
     */
    val lastMove: LastMove?
        get() = moveHistory.lastOrNull { it.kind == MoveKind.MOVE }
            ?.let { LastMove(it.from, it.to, it.previousCurrentPlayer) }
            ?: deserializedLastMove

    // Ruft newGame() auf, außer der Zustand wird ohnehin sofort per
    // deserialize() gefüllt (Zustandsklon für die KI, siehe emptyState()).
    init { if (!skipNewGame) newGame() }

    /** Standard-Konstruktor: neues, gemischtes Spiel (bisheriges Verhalten). */
    constructor() : this(skipNewGame = false)

    /**
     * Mischt und teilt ein neues Spiel aus. [rng] erlaubt deterministische
     * Tests; der Standard erzeugt einen partspezifischen Seed.
     */
    fun newGame(rng: Random = Random.Default) {
        if (rng === Random.Default) {
            newGame(Random.Default.nextLong())
        } else {
            gameSeed = null
            newGameInternal(rng, null)
        }
    }

    /** Startet eine Partie mit einem dauerhaft gespeicherten Seed. */
    fun newGame(seed: Long) {
        gameSeed = seed
        newGameInternal(Random(seed), seed)
    }

    private fun newGameInternal(rng: Random, seed: Long?) {
        allPiles.forEach { it.cards.clear() }
        moveHistory.clear()
        deserializedLastMove = null
        if (BuildConfig.DEBUG) {
            GameLog.clear()
            seed?.let { GameLog.add("Spiel-Seed: $it") }
        }
        resetGameState()
        startedAtMs = System.currentTimeMillis()
        stoppClaimableFor = null
        stoppHint = false
        lastStopp = null
        stoppClaimableMove = null
        for (p in 0..1) {
            val deck = Suit.values()
                .flatMap { s -> (1..13).map { Card(s, it, p) } }
                .shuffled(rng).toMutableList()
            repeat(13) { reserves[p].cards.add(deck.removeAt(0)) }
            reserves[p].top?.faceUp = true
            val firstRow = if (p == 0) 4 else 0
            for (i in firstRow until firstRow + 4) {
                tableau[i].cards.add(deck.removeAt(0).apply { faceUp = true })
            }
            hands[p].cards.addAll(deck)
        }
        // Höhere offene Dreizehner-Karte beginnt
        currentPlayer = determineStartPlayer(reserves[0].top!!, reserves[1].top!!, rng)
        resetRepetitionHistory()
    }

    /**
     * Bestimmt den Startspieler anhand der offenen Dreizehner-Karten:
     * 1. Höherer Rang beginnt.
     * 2. Bei gleichem Rang gewinnt die rote Farbe (Herz/Karo vor Kreuz/Pik).
     * 3. Bei gleichem Rang und gleicher Farbe entscheidet der Zufall.
     */
    internal fun determineStartPlayer(card0: Card, card1: Card): Int =
        determineStartPlayer(card0, card1, Random.Default)

    /** Wie [determineStartPlayer], aber mit seedbarem Zufall für deterministische Tests. */
    internal fun determineStartPlayer(card0: Card, card1: Card, rng: Random): Int = when {
        card1.rank > card0.rank -> 1
        card0.rank > card1.rank -> 0
        card1.suit.isRed && !card0.suit.isRed -> 1
        card0.suit.isRed && !card1.suit.isRed -> 0
        else -> if (rng.nextBoolean()) 1 else 0
    }

    fun canMove(from: Pile, to: Pile): Boolean =
        baseCanMove(from, to) && rules.allowsMove(this, from, to)
    // isSource()/baseCanMove() (Basis-Regel-Validierung) und
    // mustPlayHandCard() sind als Erweiterungen nach GameRules.kt
    // ausgelagert; die Aufrufe hier und in Views/Tests bleiben gleich.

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
        if (isGameOver() || !isSource(from) || !isRun(from, startIndex)) return false
        // Hausregeln wie die Handkarten-Regel (MUST_PLAY) gelten auch für
        // Folgen-Züge – sonst ließe sich die Pflicht über einen Folgen-Zug
        // umgehen (siehe canMove).
        if (!rules.allowsMove(this, from, to)) return false
        val bottom = from.cards[startIndex]
        val target = to.top
        return target == null ||
            (bottom.suit.isRed != target.suit.isRed && bottom.rank == target.rank - 1)
    }

    /** Verschiebt die gültige Folge ab [startIndex] gemeinsam auf [to]. */
    fun moveSequence(from: Pile, startIndex: Int, to: Pile): Boolean {
        if (!canMoveSequence(from, startIndex, to)) return false
        val count = from.cards.size - startIndex
        // Issue #38: Auch ein Folgen-Zug muss den Stopp-Anspruch pflegen wie
        // move() – vorher übersah moveSequence() einen offenen Pflichtzug
        // komplett, und undo() löschte einen bestehenden Anspruch (der Status
        // vor dem Zug wurde nicht in der Historie vermerkt).
        val preTableauMoves = if (rules.stoppRuleEnabled) findAllFoundationMovesFrom(currentPlayer, PileType.TABLEAU) else emptyList()
        val preOwnMove = if (rules.stoppRuleEnabled) findOwnPileFoundationMove(currentPlayer) else null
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
                insertIndex = startIndex,
                previousStoppClaimableFor = stoppClaimableFor,
                previousStoppHint = stoppHint
            )
        )
        to.cards.addAll(from.cards.subList(startIndex, from.cards.size))
        from.cards.subList(startIndex, from.cards.size).clear()
        stoppHint = false
        checkWinner()
        val stoppMove = computeStoppClaimableFor(from, to, preTableauMoves, preOwnMove)
        stoppClaimableFor = if (stoppMove != null) currentPlayer else null
        stoppClaimableMove = stoppMove
        recordPositionRepetition()
        return true
    }

    // ========== Zugpriorisierung: Dreizehner → Ass-Stapel → Tableau → Waste ==========
    // Heuristiken (Priorisierung, bester Zug, Stopp-Grundlage) sind als
    // MovePrioritizer nach AiPlayer.kt ausgelagert; Game behält die
    // öffentliche API als dünne Delegaten (Views, Unit-Tests).

    /**
     * Bestimmt die Priorität eines möglichen Zugs des aktuellen Spielers.
     * Reihenfolge: Dreizehner (König, Rang 13) → Ass-Stapel → Tableau → Waste.
     *
     * @return Priorität des Zugs oder null, wenn der Zug aktuell nicht zulässig ist.
     */
    fun movePriority(from: Pile, to: Pile): MovePriority? =
        MovePrioritizer.movePriority(this, from, to)

    /**
     * Alle aktuell gültigen Züge des aktuellen Spielers, nach Priorität
     * sortiert (Dreizehner → Ass-Stapel → Tableau → Waste).
     */
    fun prioritizedMoves(): List<Pair<Pile, Pile>> = MovePrioritizer.prioritizedMoves(this)

    /**
     * Der aktuell gültige Zug des aktuellen Spielers mit der höchsten
     * Priorität, oder null, wenn kein Zug möglich ist.
     */
    fun bestMove(): Pair<Pile, Pile>? = MovePrioritizer.bestMove(this)

    /**
     * Prüft, ob der aktuelle Spieler neben dem Kandidatenzug (from → to)
     * einen gültigen Zug mit höherer Priorität hat.
     * Grundlage für die "Stopp!"-Regel und Zug-Hinweise.
     */
    fun hasHigherPriorityMove(from: Pile, to: Pile): Boolean =
        MovePrioritizer.hasHigherPriorityMove(this, from, to)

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
        // Issue #38: ALLE Tableau-Pflichtzüge erfassen (Liste, nicht nur der
        // erste) – erfüllt der Spieler einen von ihnen, bleiben die übrigen
        // anrechenbar.
        val preTableauMoves = if (rules.stoppRuleEnabled) findAllFoundationMovesFrom(currentPlayer, PileType.TABLEAU) else emptyList()
        val preOwnMove = if (rules.stoppRuleEnabled) findOwnPileFoundationMove(currentPlayer) else null

        to.cards.add(from.cards.removeAt(from.cards.lastIndex))
        if (from.type == PileType.RESERVE) {
            // Hausregel autoRevealReserveTop (Default true = bisheriges
            // Verhalten): Nur bei automatischer Aufdeckung wird die neue
            // Top-Karte des 13er-Stapels aufgedeckt; bei false bleibt sie
            // verdeckt, bis der Spieler sie per tapReserve() aufdeckt.
            // Die genommene Karte war bereits offen (isSource verlangt
            // faceUp) und bleibt offen.
            if (rules.autoRevealReserveTop) from.top?.faceUp = true
        }
        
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
        val stoppMove = computeStoppClaimableFor(from, to, preTableauMoves, preOwnMove)
        stoppClaimableFor = if (stoppMove != null) currentPlayer else null
        stoppClaimableMove = stoppMove
        if (endsTurn) {
            currentPlayer = 1 - currentPlayer
            if (BuildConfig.DEBUG) GameLog.add("Spielerwechsel: Spieler $currentPlayer ist am Zug")
        }
        recordPositionRepetition()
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
        if (isGameOver() || pile !== hands[currentPlayer]) return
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
                recordPositionRepetition()
                return
            }
            // Ablage wenden: Historien-Eintrag (Issue #14), damit undo() das
            // Wenden zurücknehmen kann. PO-Regel: Ist ein Pflichtzug (P1/P2)
            // offen, ist das Wenden eine Pflichtzugverletzung -> Stopp-Anspruch.
            // Die Prüfung läuft VOR dem Wenden: Die offene Waste-Top ist jetzt
            // noch Quelle (bei wasteCardsPlayable) und wird als P2 erkannt.
            val stoppMove = if (rules.stoppRuleEnabled) findFoundationMove(currentPlayer) else null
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
            if (stoppMove != null) {
                stoppClaimableFor = currentPlayer
                stoppClaimableMove = stoppMove
                if (BuildConfig.DEBUG) Log.d("Game", "tapHand Wenden: Stopp-Anspruch gegen Spieler $currentPlayer (${stoppMove.second})")
            }
            // Das Wenden der Ablage ist eine freie Aktion und kein eigener Zug
            // (Issue #3): Der Spieler bleibt am Zug. (Ein offener Pflichtzug
            // begründet aber den Stopp-Anspruch, s. o.)
            recordPositionRepetition()
        } else {
            val top = hand.top ?: return
            if (!top.faceUp) {
                // PO-Regel: Deckt der Spieler die Handkarte auf, obwohl ein
                // Pflichtzug (P1/P2, Ass-Stapel) offen ist, wurde dieser
                // übersehen -> Stopp-Anspruch. Die Prüfung läuft VOR dem
                // Aufdecken: Die Hand-Top ist noch verdeckt und damit keine
                // P2-Quelle – deckt der Spieler z. B. ein Hand-Ass auf, ist
                // das kein Fehler (Aufdecken ist der Weg, es zu spielen).
                val stoppMove = if (rules.stoppRuleEnabled) findFoundationMove(currentPlayer) else null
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
                if (stoppMove != null) {
                    stoppClaimableFor = currentPlayer
                    stoppClaimableMove = stoppMove
                    if (BuildConfig.DEBUG) Log.d("Game", "tapHand Reveal: Stopp-Anspruch gegen Spieler $currentPlayer (${stoppMove.second})")
                }
                recordPositionRepetition()
            }
        }
    }

    /**
     * Antippen eines 13er-Stapels (Issue #42): Oberste Karte manuell umdrehen
     * ([Card.faceUp] toggeln) – nur auf dem eigenen Stapel des Spielers am Zug
     * (Issue #46, analog zur Besitzer-Prüfung in tapHand()), für beide
     * Spieler-Slots ansonsten identisch. Das
     * Umdrehen ist wie tapHand() eine freie Aktion ohne Zugwechsel
     * (Issue #3); der Historien-Eintrag ([MoveKind.REVEAL_RESERVE]) macht
     * undo() die Umkehrung rückgängig. Außer dem faceUp der obersten Karte
     * ändert sich nichts am Spielzustand.
     * @return true, wenn die Karte umgedreht wurde
     */
    fun tapReserve(pile: Pile): Boolean {
        if (isGameOver() || pile.type != PileType.RESERVE ||
            pile.owner != currentPlayer
        ) return false
        val top = pile.top ?: return false
        if (BuildConfig.DEBUG) {
            GameLog.add("Spieler $currentPlayer tapReserve: ${GameLog.pile(pile)} " +
                "Top=${GameLog.card(top)} faceUp=${top.faceUp}")
        }
        // PO-Regel (wie Reveal/Wenden): Dreht der Spieler die 13er-Top um,
        // obwohl ein Pflichtzug (P1/P2) offen ist, entsteht ein Stopp-Anspruch.
        // Pre-State: Die Reserve-Top ist noch im Ausgangszustand.
        val stoppMove = if (rules.stoppRuleEnabled) findFoundationMove(currentPlayer) else null
        val wasFaceUp = top.faceUp
        moveHistory.add(MoveHistory(
            from = pile,
            to = pile,
            card = top,
            previousFromSize = pile.cards.size,
            previousToSize = pile.cards.size,
            fromWasFaceUp = wasFaceUp,
            previousCurrentPlayer = currentPlayer,
            wasEndsTurn = false,
            kind = MoveKind.REVEAL_RESERVE,
            previousStoppClaimableFor = stoppClaimableFor,
            previousStoppHint = stoppHint
        ))
        top.faceUp = !wasFaceUp
        if (stoppMove != null) {
            stoppClaimableFor = currentPlayer
            stoppClaimableMove = stoppMove
            if (BuildConfig.DEBUG) Log.d("Game", "tapReserve: Stopp-Anspruch gegen Spieler $currentPlayer (${stoppMove.second})")
        }
        recordPositionRepetition()
        return true
    }

    internal fun checkWinner() {
        val p = currentPlayer
        if (hands[p].top == null && wastes[p].top == null && reserves[p].top == null) {
            winner = p
            isDraw = false
            endedAtMs = System.currentTimeMillis()
        }
    }

    /**
     * Diagnostische Prüfung auf fehlende Karten-/Freiaktionen (ohne PASS).
     * Wird nicht mehr für Remis verwendet; maßgeblich ist die Dreifachwiederholung.
     */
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
     * Sucht Karten- und Freiaktionen für die Diagnose [isBlocked].
     * PASS bei leerer Hand und Ablage zählt hier bewusst nicht als Kartenaktion.
     * canMove()/canMoveSequence() berücksichtigen dabei auch die Hausregeln.
     */
    private fun hasAvailableAction(): Boolean {
        val player = currentPlayer
        val hand = hands[player]
        val waste = wastes[player]

        // 1. Kann der Spieler die oberste Handkarte aufdecken? (tapHand)
        if (hand.cards.isNotEmpty() && !hand.top!!.faceUp) return true

        // 2. Kann der Spieler die Waste auf die Hand zurücklegen? (tapHand)
        if (hand.cards.isEmpty() && waste.cards.isNotEmpty()) return true

        // 3. Kann der Spieler die verdeckte 13er-Spitze aufdecken? (tapReserve,
        //    Issue #47: sonst meldet isBlocked() fälschlich ein Unentschieden)
        if (reserves[player].top?.faceUp == false) return true

        // 4. Normaler Zug von jedem Stapel zu jedem Stapel (inkl. Hausregeln)
        for (from in allPiles) {
            for (to in allPiles) {
                if (from !== to && canMove(from, to)) return true
            }
        }

        // 5. Kartenfolgen verschieben (Hausregel): gültige Folge aus einem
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
     * Prüft, ob der Spieler [player] einen Pflichtzug hat (Ass-Stapel), in zwei
     * Prioritätsstufen: P1 = Tableau → Ass-Stapel (immer Pflicht, Vorrang vor
     * allem); P2 = beliebiger eigener Stapel (Dreizehner/Waste/Hand) →
     * Ass-Stapel, Pflicht nur wenn P1 nicht möglich. Bleibt ein Pflichtzug
     * nach dem Ablegen möglich, darf der Gegner "Stopp!" rufen.
     */
    fun hasFoundationMove(player: Int): Boolean = findFoundationMove(player) != null

    fun hasFoundationMoveFrom(player: Int, sourceType: PileType): Boolean =
        findFoundationMoveFrom(player, sourceType) != null

    /**
     * True, wenn [pile] ein vollendeter Ass-Stapel ist (Ass bis König =
     * 13 Karten, Regel über baseCanMove erzwungen). Die UI zeigt einen
     * vollendeten Ass-Stapel wie im realen Spiel umgedreht: statt des
     * Königs liegt der Kartenrücken oben (Issue „Ass-Stapel markieren“).
     * Bewusst Typ-Prüfung: Auch der Dreizehner-Stapel hat 13 Karten.
     */
    fun isFoundationComplete(pile: Pile): Boolean =
        pile.type == PileType.FOUNDATION && pile.cards.size == 13

    /**
     * Erster möglicher Pflichtzug (Ass-Stapel) des Spielers [player] in zwei
     * Prioritätsstufen: P1 = Tableau → Ass-Stapel (immer Pflicht und Vorrang
     * vor allem), sonst P2 = eigener Stapel (Dreizehner/Waste/Hand) → Ass-Stapel.
     */
    private fun findFoundationMove(player: Int): Triple<Pile, Card, Pile>? =
        findFoundationMoveFrom(player, PileType.TABLEAU) ?: findOwnPileFoundationMove(player)

    /**
     * Sucht einen möglichen Pflichtzug (Ass-Stapel) von einer Quelle des Typs [sourceType]
     * des Spielers [player].
     */
    private fun findFoundationMoveFrom(player: Int, sourceType: PileType): Triple<Pile, Card, Pile>? =
        findAllFoundationMovesFrom(player, sourceType).firstOrNull()

    /**
     * Alle aktuell möglichen Pflichtzüge (Ass-Stapel) von Quellen des Typs
     * [sourceType] des Spielers [player]. Issue #38: Liste statt nur des
     * ersten Treffers – sind mehrere Tableau-Pflichtzüge gleichzeitig offen,
     * bleibt bei Erfüllung eines davon der Rest anrechenbar.
     *
     * Issue #51: KEIN Owner-Check auf der Karte. Das Tableau ist gemeinsam –
     * auf Tableau-Stapeln liegen regelmäßig auch gegnerische Karten, und
     * jede offene Tableau-Spitze ist für den Spieler am Zug eine legale
     * Quelle (isSource() prüft für TABLEAU nur die Offenheit). Für P1 zählt
     * allein die Legitimität des Zugs für den Spieler am Zug, nicht der
     * Besitz der Karte.
     */
    private fun findAllFoundationMovesFrom(player: Int, sourceType: PileType): List<Triple<Pile, Card, Pile>> {
        val originalPlayer = currentPlayer
        return try {
            currentPlayer = player
            val moves = mutableListOf<Triple<Pile, Card, Pile>>()
            for (from in allPiles) {
                if (from.type != sourceType) continue
                val card = from.top ?: continue
                if (!isSource(from)) continue
                for (to in foundations) {
                    if (canMove(from, to)) {
                        moves.add(Triple(from, card, to))
                        break
                    }
                }
            }
            moves
        } finally {
            currentPlayer = originalPlayer
        }
    }

    /**
     * Sucht einen möglichen Pflichtzug der Stufe P2 (Ass-Stapel) von einem
     * eigenen Stapel (Dreizehner, Waste oder Hand) des Spielers [player].
     * P2 ist nur Pflicht, wenn kein Tableau-Pflichtzug (P1) möglich ist –
     * von welchem eigenen Stapel die Karte dabei kommt, ist egal.
     *
     * Die Quelle wird wie überall über isSource() geprüft (Issue #44): Ist
     * die Hausregel wasteCardsPlayable deaktiviert, ist der eigene Waste keine
     * gültige Quelle – auch nicht für die Stopp-Pflichtzug-Prüfung. Eine
     * oberste Waste-Karte, die auf einen Ass-Stapel passen würde, begründet dann
     * keinen Stopp-Anspruch.
     *
     * Issue #51: KEIN Owner-Check auf der Karte. Eigene Stapel (Reserve/Waste)
     * können per Streit-Zug eine gegnerische Karte oben tragen – auch diese
     * P2-Pflichtzüge müssen erkannt werden. isSource() prüft bereits den
     * Besitz des STAPELS (pile.owner == currentPlayer) und die Offenheit.
     */
    private fun findOwnPileFoundationMove(player: Int): Triple<Pile, Card, Pile>? {
        val originalPlayer = currentPlayer
        return try {
            currentPlayer = player
            for (from in listOf(reserves[player], wastes[player], hands[player])) {
                val card = from.top ?: continue
                if (!isSource(from)) continue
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
     * ([preTableauMoves]/[preOwnMove]): Nur die schon offene oberste Karte war
     * spielbar – ein erst durch den Zug aufgedeckter Pflichtzug (z. B. die Karte
     * unter der vom Dreizehner-Stapel genommenen Karte oder ♦2 erst nach ♦A)
     * kann nicht übersehen worden sein.
     * Pflichtzüge in zwei Prioritätsstufen: P1 = Tableau → Ass-Stapel (immer
     * Pflicht und Vorrang vor allem); P2 = beliebiger eigener Stapel
     * (Dreizehner/Waste/Hand) → Ass-Stapel, Pflicht nur wenn P1 nicht möglich.
     * - Tableau → Ass-Stapel: Der Pflichtzug P1 wurde gerade erfüllt. Weitere
     *   schon VOR dem Zug offene Tableau-Pflichtzüge (P1) sind GLEICHWERTIG zum
     *   gespielten Zug und begründen keinen Anspruch – sonst könnte der Gegner
     *   mitten im Zug klopfen und die geplante Folge unterbrechen, obwohl nichts
     *   übersehen wurde. (Endet der Zug danach trotzdem mit offenem P1 – z. B.
     *   durch Ablegen/Passen –, greift der Anspruch dort, siehe letzter Zweig
     *   bzw. tapHand().)
     * - Eigener Stapel → Ass-Stapel: Der Pflichtzug P2 wurde gerade erfüllt
     *   (egal von welchem eigenen Stapel die Karte kam); nur ein bereits
     *   möglicher Tableau-Pflichtzug (P1) bleibt anrechenbar – P1 hat Vorrang
     *   vor P2, ist also nicht gleichwertig.
     * - Jeder andere Zug: Anspruch nur, wenn schon VOR dem Zug ein Tableau-
     *   (P1) oder Stapel-Pflichtzug (P2) möglich war.
     */
    private fun computeStoppClaimableFor(
        from: Pile,
        to: Pile,
        preTableauMoves: List<Triple<Pile, Card, Pile>>,
        preOwnMove: Triple<Pile, Card, Pile>?
    ): Triple<Pile, Card, Pile>? {
        if (!rules.stoppRuleEnabled || winner != null) return null
        return when {
            to.type == PileType.FOUNDATION && from.type == PileType.TABLEAU ->
                // Gleichwertige P1-Restzüge begründen keinen Stopp-Anspruch.
                null
            to.type == PileType.FOUNDATION ->
                // P2 wurde gerade erfüllt (egal von welchem eigenen Stapel):
                // Nur ein zuvor möglicher Tableau-Pflichtzug (P1) bleibt
                // anrechenbar.
                remainingPreTableauMove(preTableauMoves)
            else -> preTableauMoves.firstOrNull() ?: preOwnMove
        }
    }

    /**
     * Issue #38: Erster der VOR dem Zug erfassten Tableau-Pflichtzüge, der auch
     * NACH dem Zug noch ausführbar ist – die Karte liegt noch oben auf ihrem
     * Stapel und passt noch auf einen Ass-Stapel. Der gerade erfüllte Pflichtzug
     * (Karte liegt nicht mehr oben) und neu ermöglichte Karten (z. B. ♦2 erst
     * nach ♦A, weil sich der Ass-Stapel-Inhalt geändert hat) fallen heraus.
     */
    private fun remainingPreTableauMove(
        preTableauMoves: List<Triple<Pile, Card, Pile>>
    ): Triple<Pile, Card, Pile>? =
        preTableauMoves.firstOrNull { candidate ->
            candidate.first.top === candidate.second &&
                foundations.any { foundation -> canMove(candidate.first, foundation) }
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
        // isGameOver() deckt Sieg, angenommenes Remis und ein offenes
        // Remis-Angebot ab: Währenddessen darf nicht gestoppt werden.
        if (isGameOver() || offender == byPlayer) return false
        // Letzten relevanten Eintrag des Säumigen rückgängig machen: ein
        // Reveal (Handkarte aufdecken trotz offenem Pflichtzug) oder ein
        // Wenden der Ablage (PO-Regel: beides Pflichtzugverletzung) wird
        // zurückgenommen, ein Kartenzug (MOVE) wie bisher zurückgelegt.
        val lastEntry = moveHistory.lastOrNull {
            it.previousCurrentPlayer == offender &&
                (it.kind == MoveKind.MOVE || it.kind == MoveKind.REVEAL_HAND ||
                    it.kind == MoveKind.WASTE_TO_HAND || it.kind == MoveKind.REVEAL_RESERVE)
        }
        if (lastEntry != null) {
            when (lastEntry.kind) {
                MoveKind.REVEAL_HAND -> {
                    // Aufgedeckte Handkarte wieder zudecken.
                    lastEntry.card?.faceUp = false
                    moveHistory.remove(lastEntry)
                    if (BuildConfig.DEBUG) GameLog.add("Stopp: Handkarte von Spieler $offender wieder zugedeckt")
                }
                MoveKind.REVEAL_RESERVE -> {
                    // Manuell umgedrehte 13er-Karte in den Ausgangszustand zurück.
                    lastEntry.card?.faceUp = lastEntry.fromWasFaceUp ?: false
                    moveHistory.remove(lastEntry)
                    if (BuildConfig.DEBUG) GameLog.add("Stopp: 13er-Karte von Spieler $offender zurückgedreht")
                }
                MoveKind.WASTE_TO_HAND -> {
                    // Gewendete Karten zurück auf die Ablage: umgekehrte
                    // Hand-Reihenfolge = ursprüngliche Ablage-Reihenfolge,
                    // Karten wieder offen (wie undoLastMove).
                    val fromIndex = lastEntry.to.cards.size - lastEntry.cardCount
                    val moved = lastEntry.to.cards.subList(fromIndex, lastEntry.to.cards.size).toList()
                    lastEntry.to.cards.subList(fromIndex, lastEntry.to.cards.size).clear()
                    lastEntry.from.cards.addAll(moved.asReversed())
                    moved.forEach { it.faceUp = true }
                    moveHistory.remove(lastEntry)
                    if (BuildConfig.DEBUG) GameLog.add("Stopp: Ablage von Spieler $offender wiederhergestellt")
                }
                else -> {
                    // Letzten Zug des säumigen Spielers rückgängig machen (Karte zurück auf die Hand)
                    // Der säumige Ablegezug kann auch ohne Zugende erfolgt sein (Prüfung
                    // läuft direkt nach jedem move()), deshalb nur kind == MOVE.
                    repeat(lastEntry.cardCount) {
                        if (lastEntry.to.cards.isNotEmpty()) {
                            val c = lastEntry.to.cards.removeAt(lastEntry.to.cards.lastIndex)
                            if (lastEntry.insertIndex in lastEntry.from.cards.indices) {
                                lastEntry.from.cards.add(lastEntry.insertIndex, c)
                            } else {
                                lastEntry.from.cards.add(c)
                            }
                        }
                    }
                    // Bewegte Karte bleibt aufgedeckt (sie war spielbar); die darunterliegende
                    // Reserve-Karte wird wieder so verdeckt wie vor dem Zug.
                    if (lastEntry.fromWasFaceUp != null && lastEntry.from.cards.size >= 2) {
                        lastEntry.from.cards[lastEntry.from.cards.lastIndex - 1].faceUp = lastEntry.fromWasFaceUp
                    }
                    moveHistory.remove(lastEntry)
                    if (BuildConfig.DEBUG) GameLog.add("Stopp: Zug von Spieler $offender rückgängig (Karte zurück auf Hand)")
                }
            }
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
            playedCard = lastEntry?.card,
            playedFrom = lastEntry?.from,
            playedTo = lastEntry?.to,
            missedCard = missed?.second,
            missedFrom = missed?.first,
            missedTo = missed?.third
        )
        currentPlayer = byPlayer
        resetRepetitionHistory()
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
        !isGameOver() && stoppClaimableFor != null &&
            (localPlayer == null || stoppClaimableFor != localPlayer)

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
     * Aufdecken, Ablage-Wenden und Passen). Die Mechanik liegt in
     * MoveHistory.kt (undoLastMove).
     * Issue #48: Im Einzelspieler-Modus werden KI-Einträge nie zurückgenommen
     * (siehe [canUndo]) – der Mensch darf gegnerische Züge nicht manipulieren.
     * @return true, wenn der Zug erfolgreich rückgängig gemacht wurde
     */
    fun undo(): Boolean {
        if (!canUndo()) return false
        val undone = undoLastMove()
        if (undone) resetRepetitionHistory()
        return undone
    }

    /**
     * Gegen die KI: Macht den letzten menschlichen Zug rückgängig – inklusive
     * aller KI-Züge, die danach erfolgt sind. Geht rückwärts durch die Historie
     * bis zum letzten Eintrag mit [MoveHistory.previousCurrentPlayer] == 0
     * (menschlicher Spieler) und nimmt alle Einträge ab dort zurück.
     *
     * Das löst das Problem, dass Undo bisher unbrauchbar war, sobald die KI
     * auch nur einen Zug gemacht hatte: Der Button ist jetzt jederzeit
     * verfügbar, solange mindestens ein menschlicher Zug in der Historie liegt.
     *
     * @return true, wenn mindestens ein Zug rückgängig gemacht wurde
     */
    fun undoToLastHumanMove(): Boolean {
        if (drawOfferPending || moveHistory.isEmpty()) return false
        if (!vsAi) return undo() // Hot-Seat: unverändertes Verhalten

        // Letzten menschlichen Eintrag finden (rückwärts suchen)
        val lastHumanIndex = moveHistory.indexOfLast { it.previousCurrentPlayer == 0 }
        if (lastHumanIndex < 0) return false

        // Alle Einträge ab dem letzten menschlichen Zug rückgängig machen
        // (einschließlich der KI-Züge danach)
        var undoneAny = false
        while (moveHistory.size > lastHumanIndex) {
            if (undoLastMove()) {
                undoneAny = true
            } else {
                // Sicherheitsprüfung in undoLastMove() hat den Eintrag
                // zurückgelegt – abbrechen, um inkonsistenten Zustand zu vermeiden
                break
            }
        }
        if (undoneAny) resetRepetitionHistory()
        return undoneAny
    }

    /**
     * Gibt zurück, ob ein Rückgängig möglich ist.
     * Issue #48: Im Einzelspieler-Modus ([vsAi]) nimmt Undo nur Einträge des
     * menschlichen Spielers (Spieler 0) zurück. Liegt die Zugende-Ablage der
     * KI oder ein KI-Mittelzug oben auf der Historie
     * (previousCurrentPlayer == 1), wäre ein Undo ein regelwidriges
     * Zurücksetzen des KI-Zugs – bei EASY zusätzlich ein Re-Roll-Exploit,
     * weil die KI den Zug danach neu auswürfelt. Hot-Seat-Partien ohne KI
     * bleiben unverändert: Dort darf weiterhin jeder Eintrag zurückgenommen
     * werden.
     */
    fun canUndo(): Boolean =
        !drawOfferPending && moveHistory.isNotEmpty() &&
            !(vsAi && moveHistory.last().previousCurrentPlayer != 0)

    /**
     * Gegen die KI: True, wenn [undoToLastHumanMove] einen Zug zurücknehmen
     * könnte – also mindestens ein menschlicher Eintrag in der Historie liegt.
     * Im Gegensatz zu [canUndo] ist dabei egal, ob die KI dazwischen oder
     * zuletzt gezogen hat.
     */
    fun canUndoToLastHumanMove(): Boolean =
        !drawOfferPending && vsAi && moveHistory.any { it.previousCurrentPlayer == 0 }

    /**
     * Löscht die Zug-Historie und startet die Wiederholungszählung am aktuellen Zustand neu.
     */
    fun clearMoveHistory() {
        moveHistory.clear()
        resetRepetitionHistory()
    }

    /**
     * Gibt die Anzahl der gespeicherten Züge zurück. tapHand-Aktionen wie
     * Aufdecken, Wenden und Passen sind zwar rückgängig machbar, zählen aber
     * nicht als Zug (Issue #14: Statistik bleibt unverändert).
     */
    fun getMoveCount(): Int = moveHistory.count { it.kind == MoveKind.MOVE }

    /** True bei Sieger, angenommenem Remis oder pausierendem Remis-Angebot. */
    fun isGameOver(): Boolean = winner != null || isDraw || drawOfferPending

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
        drawOfferPending = false
        endedAtMs = 0L
        positionRepetitions.clear()
    }

    /** Kompakter Hash der vollständigen Stellung inklusive Regeln, Stopp-Status und Spieler. */
    private fun repetitionKey(): String {
        val fullKey = planStateKey(this) + "|" + currentPlayer + "|" +
            stoppClaimableFor + "|" + stoppHint
        return MessageDigest.getInstance("SHA-256")
            .digest(fullKey.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }

    /** Startet die Zählung am aktuellen Zustand neu (neues Spiel, Undo, Stopp-Ruf). */
    private fun resetRepetitionHistory() {
        drawOfferPending = false
        positionRepetitions.clear()
        recordPositionRepetition()
    }

    /** Zählt eine erreichte Stellung und öffnet beim dritten Vorkommen ein Remis-Angebot. */
    private fun recordPositionRepetition() {
        if (winner != null || isDraw || drawOfferPending) return
        val key = repetitionKey()
        val count = (positionRepetitions[key] ?: 0) + 1
        positionRepetitions[key] = count
        if (count >= 3) {
            if (aiVsAi || onDrawOffer == null) {
                finishDraw()
            } else {
                drawOfferPending = true
                onDrawOffer?.invoke()
            }
        }
    }

    private fun finishDraw() {
        drawOfferPending = false
        isDraw = true
        endedAtMs = System.currentTimeMillis()
    }

    /** Nimmt das offene Remis-Angebot an und beendet die Partie. */
    fun acceptDrawOffer() {
        if (!drawOfferPending) return
        finishDraw()
    }

    /** Lehnt das Remis-Angebot ab; die Partie läuft mit Zählerstand 0 weiter. */
    fun declineDrawOffer() {
        if (!drawOfferPending) return
        drawOfferPending = false
        isDraw = false
        endedAtMs = 0L
        positionRepetitions.clear()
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
        root.put("drawOfferPending", drawOfferPending)
        val repetitions = JSONArray()
        for ((key, count) in positionRepetitions) {
            repetitions.put(JSONObject().put("key", key).put("count", count))
        }
        root.put("positionRepetitions", repetitions)
        root.put("vsAi", vsAi)
        root.put("stoppClaimableFor", stoppClaimableFor ?: JSONObject.NULL)
        root.put("stoppHint", stoppHint)
        // Letzter „Stopp!“-Ruf mitführen (Online: beide Geräte zeigen den
        // Fehler-Dialog). Karten als Suit/Rang/Owner, Stapel über allPiles-Index.
        lastStopp?.let { st ->
            root.put("lastStopp", JSONObject()
                .put("offender", st.offender)
                .put("caller", st.caller)
                .put("playedCard", st.playedCard?.let(::cardToJson) ?: JSONObject.NULL)
                .put("playedFrom", st.playedFrom?.let { allPiles.indexOf(it) } ?: -1)
                .put("playedTo", st.playedTo?.let { allPiles.indexOf(it) } ?: -1)
                .put("missedCard", st.missedCard?.let(::cardToJson) ?: JSONObject.NULL)
                .put("missedFrom", st.missedFrom?.let { allPiles.indexOf(it) } ?: -1)
                .put("missedTo", st.missedTo?.let { allPiles.indexOf(it) } ?: -1))
        }
        root.put("startedAtMs", startedAtMs)
        root.put("endedAtMs", endedAtMs)
        gameSeed?.let { root.put("gameSeed", it) }
        // Hausregeln mitführen (Issue #24): Im Multiplayer übernimmt die Gegenseite
        // per deserialize() das Regelwerk des Senders – ohne dieses Feld würden beide
        // Geräte nach ihren eigenen Einstellungen validieren (Desync).
        // Abwärtskompatibilität: siehe GameRules.fromJson().
        root.put("rules", rules.toJson())
        // Letzter Zug für die Gegnerzug-Hervorhebung (optional; Stapel über
        // ihren Index in allPiles). Fehlt das Feld – z. B. in Serialisierungen
        // älterer App-Versionen oder nach newGame() –, ergibt deserialize()
        // null.
        lastMove?.let { lm ->
            root.put("lastMove", JSONObject()
                .put("from", allPiles.indexOf(lm.from))
                .put("to", allPiles.indexOf(lm.to))
                .put("player", lm.player))
        }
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
     *
     * Security (Online-Multiplayer): Der Zustand kommt vom Gegenpart und ist
     * potentiell feindlich. Es wird in zwei Phasen gearbeitet: Erst wird der
     * komplette Zustand geparst und validiert ([parseState]), erst danach
     * committed ([commitState]). Ungültige Zustände werden mit
     * [IllegalArgumentException] abgelehnt – das Spiel bleibt dabei
     * garantiert unverändert, es entsteht kein halb deserialisierter Stand,
     * der anschließend persistiert oder an den Gegner weitergesendet würde.
     *
     * Validiert werden: Spieler-Indizes (0..1), Karten-Ränge (1..13) und
     * Owner (0..1), Stapel-Anzahlen (2/2/2/8/8) sowie die Stapel-Indizes im
     * optionalen lastStopp. Karten-Eindeutigkeit wird nur im strikten Modus
     * geprüft ([strict] = true, am Multiplayer-Empfangsrand): Der leniente
     * Modus bleibt der Bestandsvertrag für künstliche Zustände (Tests, alte
     * Spielstände mit Doppelkarten, siehe GameDeserializeSecurityTest).
     *
     * @param strict true am Empfangsrand für Remote-Zustände (Multiplayer):
     *               zusätzlich Karten-Eindeutigkeit (Suit/Rang/Owner) erzwingen.
     */
    fun deserialize(json: String, strict: Boolean = false) {
        val state = try {
            parseState(json, strict)
        } catch (e: IllegalArgumentException) {
            throw e
        } catch (e: Exception) {
            // Strukturfehler (fehlende/falsch typisierte JSON-Felder) ebenfalls
            // als Ablehnung melden – einheitlicher Vertrag für alle Aufrufer.
            throw IllegalArgumentException("Ungültiger Spielzustand: ${e.message}", e)
        }
        commitState(state)
    }

    /** Vollständig geparster und validierter Zustand aus [deserialize] (Phase 1). */
    private class ParsedState(
        val currentPlayer: Int,
        val winner: Int?,
        val isDraw: Boolean,
        val drawOfferPending: Boolean,
        val vsAi: Boolean,
        val stoppClaimableFor: Int?,
        val stoppHint: Boolean,
        val lastStopp: StoppInfo?,
        val startedAtMs: Long,
        val endedAtMs: Long,
        val gameSeed: Long?,
        val rules: GameRules,
        val handsCards: List<List<Card>>,
        val wastesCards: List<List<Card>>,
        val reservesCards: List<List<Card>>,
        val tableauCards: List<List<Card>>,
        val foundationsCards: List<List<Card>>,
        /** null = Feld fehlt (Altformat, Kompatibilitätszweig in [commitState]). */
        val repetitions: Map<String, Int>?,
        val lastMove: LastMove?
    )

    /** Phase 1 von [deserialize]: komplett parsen + validieren, ohne das Spiel zu verändern. */
    private fun parseState(json: String, strict: Boolean): ParsedState {
        val root = JSONObject(json)

        val newCurrentPlayer = root.getInt("currentPlayer")
        require(newCurrentPlayer in 0..1) { "currentPlayer außerhalb 0..1: $newCurrentPlayer" }
        val newWinner = if (root.isNull("winner")) null else root.getInt("winner").also {
            require(it in 0..1) { "winner außerhalb 0..1: $it" }
        }
        val newIsDraw = root.getBoolean("isDraw")
        val newDrawOfferPending = root.optBoolean("drawOfferPending", false)
        val newVsAi = root.optBoolean("vsAi", false)
        val newStoppClaimableFor = if (root.isNull("stoppClaimableFor")) null else root.getInt("stoppClaimableFor").also {
            require(it in 0..1) { "stoppClaimableFor außerhalb 0..1: $it" }
        }
        val newStoppHint = root.optBoolean("stoppHint", false)
        val newLastStopp = root.optJSONObject("lastStopp")?.let(::parseStoppInfo)
        val newStartedAtMs = root.optLong("startedAtMs", System.currentTimeMillis())
        val newEndedAtMs = root.optLong("endedAtMs", 0L)
        val newGameSeed = if (root.has("gameSeed") && !root.isNull("gameSeed")) root.getLong("gameSeed") else null
        val newRules = GameRules.fromJson(root.optJSONObject("rules"))

        // Stapel: Anzahl muss exakt zum Spielfeld passen, Karten werden
        // validiert geparst (Rang 1..13, Owner 0..1).
        val handsCards = parsePiles(root.getJSONArray("hands"), hands.size, "hands")
        val wastesCards = parsePiles(root.getJSONArray("wastes"), wastes.size, "wastes")
        val reservesCards = parsePiles(root.getJSONArray("reserves"), reserves.size, "reserves")
        val tableauCards = parsePiles(root.getJSONArray("tableau"), tableau.size, "tableau")
        val foundationsCards = parsePiles(root.getJSONArray("foundations"), foundations.size, "foundations")

        if (strict) {
            // Remote-Rand (Multiplayer): Karten-Eindeutigkeit erzwingen, damit
            // ein Gegner keine Karten herbeizaubern kann. Der leniente Modus
            // bleibt der Bestandsvertrag für künstliche Zustände (Tests).
            val seen = HashSet<Triple<Suit, Int, Int>>()
            for (pile in handsCards + wastesCards + reservesCards + tableauCards + foundationsCards) {
                for (card in pile) {
                    require(seen.add(Triple(card.suit, card.rank, card.owner))) {
                        "Karte doppelt im Zustand: ${card.suit.symbol}${card.rank} (Owner ${card.owner})"
                    }
                }
            }
        }

        // Wiederholungszählung (optional; fehlendes Feld = Altformat).
        val repetitionsArray = root.optJSONArray("positionRepetitions")
        val repetitions = if (repetitionsArray == null) null else {
            val map = mutableMapOf<String, Int>()
            for (i in 0 until repetitionsArray.length()) {
                val entry = repetitionsArray.getJSONObject(i)
                val key = entry.getString("key")
                val count = entry.getInt("count")
                if (key.isNotEmpty() && count > 0) map[key] = count
            }
            map
        }

        // Letzter Zug (optional, nur UI-Hervorhebung): ungültige Referenzen
        // werden wie bisher toleriert und zu null.
        val lastMove = root.optJSONObject("lastMove")?.let { o ->
            val from = allPiles.getOrNull(o.optInt("from", -1))
            val to = allPiles.getOrNull(o.optInt("to", -1))
            val player = o.optInt("player", -1)
            if (from != null && to != null && player in 0..1) LastMove(from, to, player) else null
        }

        return ParsedState(
            currentPlayer = newCurrentPlayer,
            winner = newWinner,
            isDraw = newIsDraw,
            drawOfferPending = newDrawOfferPending,
            vsAi = newVsAi,
            stoppClaimableFor = newStoppClaimableFor,
            stoppHint = newStoppHint,
            lastStopp = newLastStopp,
            startedAtMs = newStartedAtMs,
            endedAtMs = newEndedAtMs,
            gameSeed = newGameSeed,
            rules = newRules,
            handsCards = handsCards,
            wastesCards = wastesCards,
            reservesCards = reservesCards,
            tableauCards = tableauCards,
            foundationsCards = foundationsCards,
            repetitions = repetitions,
            lastMove = lastMove
        )
    }

    /** Phase 2 von [deserialize]: Übernehmen des validierten Zustands. */
    private fun commitState(s: ParsedState) {
        currentPlayer = s.currentPlayer
        winner = s.winner
        isDraw = s.isDraw
        drawOfferPending = s.drawOfferPending
        vsAi = s.vsAi
        stoppClaimableFor = s.stoppClaimableFor
        stoppHint = s.stoppHint
        lastStopp = s.lastStopp
        startedAtMs = s.startedAtMs
        endedAtMs = s.endedAtMs
        gameSeed = s.gameSeed
        rules = s.rules
        restorePiles(hands, s.handsCards)
        restorePiles(wastes, s.wastesCards)
        restorePiles(reserves, s.reservesCards)
        restorePiles(tableau, s.tableauCards)
        restorePiles(foundations, s.foundationsCards)
        moveHistory.clear()
        positionRepetitions.clear()
        if (s.repetitions == null) {
            // Altformat ohne Zählung: neue Zählung am restaurierten Zustand
            // starten. Ein vorhandener Sieger hat Vorrang vor einem alten
            // Remis-Flag (unverändert gegenüber dem bisherigen Verhalten).
            if (winner != null) {
                isDraw = false
                drawOfferPending = false
            } else if (isDraw) {
                isDraw = false
                endedAtMs = 0L
            }
            resetRepetitionHistory()
        } else {
            positionRepetitions.putAll(s.repetitions)
        }
        deserializedLastMove = s.lastMove
    }

    /** Parst eine Stapel-Liste; die Anzahl muss exakt [expectedPiles] entsprechen. */
    private fun parsePiles(array: JSONArray, expectedPiles: Int, name: String): List<List<Card>> {
        require(array.length() == expectedPiles) {
            "$name: $expectedPiles Stapel erwartet, ${array.length()} geliefert"
        }
        return List(expectedPiles) { i ->
            val cards = array.getJSONArray(i)
            List(cards.length()) { j -> parseCardJson(cards.getJSONObject(j), faceUpOptional = false) }
        }
    }

    /**
     * Parst und validiert eine Karte (Rang 1..13, Owner 0..1).
     * [faceUpOptional] = true entspricht dem früheren cardFromJson-Verhalten
     * für lastStopp-Karten (fehlendes faceUp = false).
     */
    private fun parseCardJson(c: JSONObject, faceUpOptional: Boolean): Card {
        val card = Card(
            suit = Suit.valueOf(c.getString("suit")),
            rank = c.getInt("rank"),
            owner = c.getInt("owner"),
            faceUp = if (faceUpOptional) c.optBoolean("faceUp", false) else c.getBoolean("faceUp")
        )
        require(card.rank in 1..13) { "Kartenrang außerhalb 1..13: ${card.rank}" }
        require(card.owner in 0..1) { "Karten-Owner außerhalb 0..1: ${card.owner}" }
        return card
    }

    /** Parst und validiert das optionale lastStopp-Objekt (Indizes gegen allPiles). */
    private fun parseStoppInfo(st: JSONObject): StoppInfo {
        val offender = st.getInt("offender")
        val caller = st.getInt("caller")
        require(offender in 0..1) { "lastStopp.offender außerhalb 0..1: $offender" }
        require(caller in 0..1) { "lastStopp.caller außerhalb 0..1: $caller" }
        fun pileRef(key: String): Pile? {
            val index = st.optInt(key, -1)
            if (index < 0) return null
            return allPiles.getOrNull(index)
                ?: throw IllegalArgumentException("lastStopp.$key außerhalb der Stapel: $index")
        }
        return StoppInfo(
            offender = offender,
            caller = caller,
            playedCard = st.optJSONObject("playedCard")?.let { parseCardJson(it, faceUpOptional = true) },
            playedFrom = pileRef("playedFrom"),
            playedTo = pileRef("playedTo"),
            missedCard = st.optJSONObject("missedCard")?.let { parseCardJson(it, faceUpOptional = true) },
            missedFrom = pileRef("missedFrom"),
            missedTo = pileRef("missedTo")
        )
    }

    private fun cardToJson(card: Card): JSONObject = JSONObject()
        .put("suit", card.suit.name)
        .put("rank", card.rank)
        .put("owner", card.owner)
        .put("faceUp", card.faceUp)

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

    /** Übernimmt validierte Karten in die bestehenden Stapel (Identität bleibt erhalten). */
    private fun restorePiles(piles: List<Pile>, cards: List<List<Card>>) {
        for (i in piles.indices) {
            piles[i].cards.clear()
            piles[i].cards.addAll(cards[i])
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
        dest.writeInt(if (gameSeed == null) 0 else 1)
        gameSeed?.let { dest.writeLong(it) }
        // Hausregeln (Issue #24): Boolesche Regeln als int-Flags, Handkarten-Option
        // als Enum-Ordinal (wie Card.suit). Parcel ist Instance-State innerhalb
        // derselben App-Version (z. B. Rotation/Prozess-Tod in einer
        // Multiplayer-Partie), die Ordinal-Kopplung ist daher unproblematisch.
        dest.writeInt(if (rules.stoppRuleEnabled) 1 else 0)
        dest.writeInt(rules.handCardRule.ordinal)
        dest.writeInt(if (rules.sequenceMovesEnabled) 1 else 0)
        dest.writeInt(if (rules.wasteCardsPlayable) 1 else 0)
        dest.writeInt(if (rules.autoRevealReserveTop) 1 else 0)
        // Stapel in fester Reihenfolge von allPiles (Hände, Wastes, Reserven, Tableau, Fundamente)
        dest.writeTypedList(allPiles)
        // Zug-Historie: Stapel werden über ihren Index in allPiles referenziert
        // (Schreiben/Lesen in MoveHistory.kt)
        writeMoveHistory(dest, moveHistory, allPiles, flags)
        // Wiederholungszählung wird hinter der bisherigen Historie angehängt.
        dest.writeInt(positionRepetitions.size)
        for ((key, count) in positionRepetitions) {
            dest.writeString(key)
            dest.writeInt(count)
        }
        dest.writeInt(if (drawOfferPending) 1 else 0)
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
        gameSeed = if (src.readInt() == 1) src.readLong() else null
        // Hausregeln: gleiche Reihenfolge wie writeToParcel (Issue #24)
        rules = GameRules(
            stoppRuleEnabled = src.readInt() == 1,
            handCardRule = HandCardRuleOption.values().getOrNull(src.readInt())
                ?: HandCardRuleOption.FREE,
            sequenceMovesEnabled = src.readInt() == 1,
            wasteCardsPlayable = src.readInt() == 1,
            autoRevealReserveTop = src.readInt() == 1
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
        // Zug-Historie über Stapel-Indizes wiederherstellen (MoveHistory.kt),
        // sodass Rückgängig auch nach dem Wiederherstellen funktioniert.
        moveHistory.addAll(readMoveHistory(src, allPiles))
        positionRepetitions.clear()
        repeat(src.readInt()) {
            val key = src.readString() ?: ""
            val count = src.readInt()
            if (key.isNotEmpty() && count > 0) positionRepetitions[key] = count
        }
        drawOfferPending = src.readInt() == 1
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
        drawOfferPending = other.drawOfferPending
        stoppClaimableFor = other.stoppClaimableFor
        stoppHint = other.stoppHint
        vsAi = other.vsAi
        // Hausregeln mit übernehmen (Issue #24): restoreFrom() wird nach dem
        // Parcel-Roundtrip in onRestoreInstanceState() aufgerufen; ohne diese
        // Zeile fielen die gesicherten Regeln dort weg.
        rules = other.rules
        startedAtMs = other.startedAtMs
        endedAtMs = other.endedAtMs
        gameSeed = other.gameSeed
        allPiles.forEachIndexed { i, pile ->
            pile.cards.clear()
            pile.cards.addAll(other.allPiles[i].cards)
        }
        moveHistory.clear()
        moveHistory.addAll(remapMoveHistory(other.moveHistory, other.allPiles, allPiles))
        positionRepetitions.clear()
        positionRepetitions.putAll(other.positionRepetitions)
    }

    companion object {
        /**
         * Leeres Spiel-Objekt OHNE newGame()-Initialisierung (Issue #31):
         * Für Zustandsklone, die sofort per deserialize() aus serialize()
         * gefüllt werden – ohne die Debug-Log zu leeren und ohne nutzlos
         * Kartenstapel zu mischen. Das serialize()-Format bleibt unangetastet.
         */
        internal fun emptyState(): Game = Game(skipNewGame = true)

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
