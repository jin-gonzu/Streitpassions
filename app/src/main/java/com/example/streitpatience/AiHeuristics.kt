package com.example.streitpatience

import com.example.streitpatience.ai.core.StateSnapshot
import kotlin.math.abs

/**
 * Feste Befüll-Reihenfolge der Ass-Stapel von oben nach unten:
 * Herz, Karo, Kreuz, Pik (jede Reihe umfasst beide Spalten,
 * Slot-Index i -> FOUNDATION_SUIT_ORDER[i % 4]).
 */
private val FOUNDATION_SUIT_ORDER = listOf(Suit.HERZ, Suit.KARO, Suit.KREUZ, Suit.PIK)

/**
 * Feste Befüll-Reihenfolge der Ass-Stapel: von oben nach unten (pro Reihe
 * beide Spalten, also Slot-Index i -> Farbe order[i % 4]) Herz, Karo,
 * Kreuz, Pik. Die KI legt ein Ass also immer auf den leeren Stapel seiner
 * Reihe – unabhängig davon, welcher Stapel zuerst leer war.
 *
 * [foundationSlotOk] true, wenn [card] auf den Ass-Stapel [to] gespielt
 * werden darf: Belegte Stapel folgen der normalen Regel (gleiche Farbe,
 * Rang +1 – kannMove() hat das bereits geprüft). Ein LEERER Stapel nimmt
 * nur das Ass seiner Reihe; ist keiner der leeren Stapel für diese Farbe
 * vorgesehen (z. B. hat der Gegner einen Slot fremdbelegt), greift die
 * Notfallregel und jeder leere Stapel ist erlaubt.
 */
internal fun foundationSlotOk(game: Game, card: Card?, to: Pile): Boolean {
    if (card == null || to.type != PileType.FOUNDATION || to.top != null) return true
    val idx = game.foundations.indexOf(to)
    if (idx < 0) return true
    if (card.suit == FOUNDATION_SUIT_ORDER[idx % FOUNDATION_SUIT_ORDER.size]) return true
    return game.foundations.none {
        it.top == null &&
            FOUNDATION_SUIT_ORDER[game.foundations.indexOf(it) % FOUNDATION_SUIT_ORDER.size] == card.suit
    }
}

/**
 * Issue #30: True, wenn [card] im 13er-Stapel [reserve] direkt auf ihrem
 * Vorgänger aufsetzt – die Karte direkt darunter hat die gleiche Farbe und
 * einen Rang von genau ±1 (gleiche Passung wie die Streit-Regel fitsOpponent
 * in GameRules.kt). Der Gegner kann die Karte nach dem Zug sofort auf den
 * Stapel zurückstapeln. Die faceUp-Bedingung von fitsOpponent entfällt hier,
 * weil move() die neue oberste Reserve-Karte ohnehin aufdeckt.
 */
internal fun sitsOnFittingPredecessor(reserve: Pile, card: Card): Boolean {
    if (reserve.cards.size < 2) return false
    val below = reserve.cards[reserve.cards.lastIndex - 1]
    return below.suit == card.suit && abs(below.rank - card.rank) == 1
}

/**
 * Issue #32: True, wenn die oberste Karte von [from] "foundation-fertig"
 * ist – ein Ass (Rang 1, passt laut baseCanMove auf jeden leeren
 * Ass-Stapel und ist auch ohne freien Ass-Stapel zu wertvoll für einen
 * Streit) oder laut baseCanMove direkt auf einen Ass-Stapel spielbar
 * (gleiche Farbe, Rang genau +1 über der obersten Karte).
 */
internal fun isFoundationReady(game: Game, from: Pile): Boolean {
    val card = from.top ?: return false
    return card.rank == 1 || game.foundations.any { game.baseCanMove(from, it) }
}

/**
 * Issue #32: True, wenn die oberste Karte von [from] sofort auf ein
 * BELEGTES Tableau-Feld darf (baseCanMove, Farbe wechselnd, Rang genau
 * -1 unter der obersten Karte – analog zum 70-Punkte-Zweig in
 * scoreMove()). Belegte Tableau-Felder sind sinnvolle Ziele für die
 * Karte; leere Felder nehmen jede Karte an (69er-Zweig, Issue #34) und
 * gelten deshalb nicht als "sofort tableau-fähig".
 */
internal fun hasImmediateTableauTarget(game: Game, from: Pile): Boolean =
    game.tableau.any { it.top != null && game.baseCanMove(from, it) }

/**
 * Issue #53: True, wenn der Streit-Zug mit der Tableau-Karte auf dem
 * Quell-Stapel [from] die bekannte nächste Handkarte des ziehenden
 * Spielers [movingPlayer] ihres einzigen Landeplatzes beraubt: Die
 * bewegte Karte ist der EINZIGE Ass-Stapel-/Tableau-Zielplatz der
 * nächsten Handkarte (Tableau-Karte, auf die sie passt, bzw. Ass-Stapel,
 * auf den sie darf). Nach dem Streit wäre die Handkarte nirgendwo mehr
 * spielbar und stürbe auf der eigenen Ablage – Zugende mit Tempo-Verlust.
 *
 * Die nächste Handkarte wird auf einer Zustandskopie per tapHand
 * aufgedeckt (analog followUpScoreAfterReveals(), Issue #34) – das echte
 * Spiel bleibt unverändert. Landeplätze sind alle Ass-Stapel und Tableau-
 * Felder, die baseCanMove() akzeptiert (belegte Felder mit passender
 * Karte sowie leere Felder, die jede Karte annehmen).
 *
 * Ausnahmen (Streit bleibt erlaubt, Rückgabe false):
 * - Die Handkarte hat einen ZWEITEN Landeplatz (anderes Tableau-Feld
 *   oder Ass-Stapel) – der Streit zerstört dann nichts Unersetzliches.
 * - Der ziehende Spieler hat keine Handkarten mehr.
 * - Die Handkarte liegt bereits offen: Bei MUST_PLAY wäre der Streit
 *   gar nicht legal (scoreMove() hat canMove() schon geprüft), bei FREE
 *   darf die Handkarte offen liegen bleiben.
 */
internal fun streitBuriesSoleHandCardTarget(game: Game, from: Pile, movingPlayer: Int): Boolean {
    val hand = game.hands[movingPlayer]
    if (hand.cards.isEmpty()) return false
    if (hand.top?.faceUp == true) return false
    val fromIndex = game.allPiles.indexOf(from)
    if (fromIndex < 0) return false
    // Zustandskopie + tapHand in der Simulation: nächste Handkarte
    // aufdecken, ohne das echte Spiel zu verändern. Sim-Zug nicht loggen.
    val previousMuted = GameLog.muted
    GameLog.muted = true
    try {
        val sim = StateSnapshot.of(game).game
        val simHand = sim.hands[movingPlayer]
        sim.tapHand(simHand)
        var targets = 0
        var fromIsTarget = false
        for (to in sim.foundations) {
            if (sim.baseCanMove(simHand, to)) targets++
        }
        for (to in sim.tableau) {
            if (sim.baseCanMove(simHand, to)) {
                targets++
                if (sim.allPiles.indexOf(to) == fromIndex) fromIsTarget = true
            }
        }
        return fromIsTarget && targets == 1
    } finally {
        GameLog.muted = previousMuted
    }
}

/** Nur bereits offene Hand- oder Reserve-Spitzen als Folgekarte bewerten. */
internal fun hasVisibleFollowUpCardForEmptyTableau(game: Game, movingPlayer: Int): Boolean {
    // Leeres Tableau-Feld, wie es der Kandidatenzug hinterlässt; Pile ist
    // ein reiner Wert ohne Spielzustand, baseCanMove() wertet nur Quelle
    // und Ziel-Karte aus.
    val emptySpot = Pile(PileType.TABLEAU)
    return game.baseCanMove(game.hands[movingPlayer], emptySpot) ||
        game.baseCanMove(game.reserves[movingPlayer], emptySpot)
}

/**
 * Issue #34: True, wenn [movingPlayer] nach dem Kandidatenzug im selben
 * Zug eine eigene spielbare Karte auf das neu entstandene leere
 * Tableau-Feld legen kann: die aufgedeckte Hand-Top oder die Reserve-Top.
 * Geprüft wird baseCanMove() gegen ein leeres Tableau-Feld (wie es nach
 * dem Zug entsteht) – ein leeres Tableau nimmt jede Karte an, entschei-
 * dend ist also die gültige Quelle (isSource: eigene, offene Karte des
 * Spielers am Zug; scoreMove läuft nur für den ziehenden Spieler).
 *
 * Bug-Report 18.12. (Freistellen übersehen): Auch VERDECKTE Hand- und
 * 13er-Spitzen sind Folgekarten – tapHand()/tapReserve() decken sie als
 * freie Aktion im selben Zug auf, und ein leeres Tableau nimmt danach
 * jede Karte an (MUST_PLAY erfüllt der Handzug gleich mit). Ohne diese
 * Wertung wurde der Freistellen-Zug (z. B. ♣7 allein → ♥8) auf 0
 * abgewertet, obwohl die KI direkt danach ihre aufgedeckte Handkarte
 * dorthin spielen kann. Diesen Look-ahead verwendet nur HARD; MEDIUM
 * nutzt ausschließlich [hasVisibleFollowUpCardForEmptyTableau].
 */
internal fun hasFollowUpCardForEmptyTableau(game: Game, movingPlayer: Int): Boolean {
    if (hasVisibleFollowUpCardForEmptyTableau(game, movingPlayer)) return true
    // Verdeckte Spitzen: im selben Zug kostenlos aufdeckbar und damit
    // als Folgekarte nutzbar (Quelle gehört per Konstruktion movingPlayer,
    // das Aufdecken läuft über den Spieler am Zug – scoreMove bewertet
    // nur Züge des Spielers am Zug).
    return game.hands[movingPlayer].top?.faceUp == false ||
        game.reserves[movingPlayer].top?.faceUp == false
}

/** Restkarten eines Spielers: Hand + Ablage + Dreizehner (Issue #35). */
internal fun remainingCards(game: Game, playerIdx: Int): Int =
    game.hands[playerIdx].cards.size +
        game.wastes[playerIdx].cards.size +
        game.reserves[playerIdx].cards.size

/**
 * Issue #36: True, wenn die aufgedeckte Reserve-Karte des Zugs [move]
 * sofort spielbar ist – offen liegt und der Zug im aktuellen Zustand
 * gültig bleibt (bei Kandidaten aus scoreMove() stets erfüllt; die
 * Prüfung macht die Bedingung des 99er-Tiebreaks explizit testbar).
 */
internal fun reserveTopImmediatelyPlayable(game: Game, move: AiAction.CardMove): Boolean {
    val top = move.from.top ?: return false
    return top.faceUp && game.canMove(move.from, move.to)
}

/** Legale Einzelkarten, die durch einen Tableau-Zug eine Freistelle erzeugen. */
internal fun freistellenCandidates(game: Game): List<AiAction.Play> {
    val moves = mutableListOf<AiAction.Play>()
    for (from in game.tableau) {
        if (from.cards.size != 1 || !game.isSource(from)) continue
        for (to in game.tableau) {
            if (from !== to && to.top != null && game.canMove(from, to)) {
                moves.add(AiAction.Play(from, to))
            }
        }
    }
    return moves
}

/** True, wenn [card] ein produktives Ziel hat (leere Freistelle zählt nicht). */
internal fun hasProductiveTarget(game: Game, card: Card, except: Pile, player: Int): Boolean {
    if (!card.faceUp) return false
    val source = Pile(PileType.TABLEAU).apply { cards.add(card) }
    return game.foundations.any { game.baseCanMove(source, it) } ||
        game.tableau.any { it !== except && it.top != null && game.baseCanMove(source, it) } ||
        game.baseCanMove(source, game.wastes[1 - player]) ||
        game.baseCanMove(source, game.reserves[1 - player])
}

/**
 * Issue #40 (Prefilter): True, wenn die Karte, die der Kandidatenzug im
 * Tableau-Stapel [from] neu aufdeckt, schon jetzt ein sofortiges Ziel
 * hat – foundation-fertig ist (Ass bzw. laut baseCanMove auf einen
 * Ass-Stapel spielbar, Logik wie isFoundationReady()), als Streit auf
 * einen Gegnerstapel passt (fitsOpponent-Logik: gleiche Farbe, Rang
 * ±1, über baseCanMove gegen gegnerische Ablage/Dreizehner geprüft)
 * oder auf ein BELEGTES Tableau-Feld darf (wie hasImmediateTableau-
 * Target()). Nur dann wird der Zug simuliert, sonst bleibt er 0 Punkte.
 *
 * Geprüft wird ohne Zustandskopie: Der Kandidatenzug ändert weder
 * Ass-Stapel noch Gegnerstapel noch andere Tableau-Felder, und der
 * eigene Quell-Stapel scheidet als Ziel der freigelegten Karte aus.
 * Die freigelegte Karte selbst muss offen liegen, sonst hätte der
 * Folgezug keine gültige Quelle.
 */
internal fun exposedCardHasImmediateTarget(game: Game, from: Pile, player: Int): Boolean {
    val exposed = from.cards[from.cards.size - 2]
    if (!exposed.faceUp) return false
    // Pile ist ein reiner Wert ohne Spielzustand; baseCanMove() wertet
    // nur die offene oberste Karte der Quelle und das Ziel aus (wie in
    // hasFollowUpCardForEmptyTableau()).
    val source = Pile(PileType.TABLEAU).apply { cards.add(exposed) }
    val foundationReady = exposed.rank == 1 ||
        game.foundations.any { game.baseCanMove(source, it) }
    val streitTarget = game.baseCanMove(source, game.wastes[1 - player]) ||
        game.baseCanMove(source, game.reserves[1 - player])
    val tableauTarget = game.tableau.any {
        it !== from && it.top != null && game.baseCanMove(source, it)
    }
    return foundationReady || streitTarget || tableauTarget
}

/** Übersetzt eine auf der Kopie [sim] geplante Aktion in echte Spiel-Stapel. */
internal fun toRealAction(game: Game, sim: Game, action: AiAction): AiAction =
    when (action) {
        is AiAction.Play -> AiAction.Play(
            game.allPiles[sim.allPiles.indexOf(action.from)],
            game.allPiles[sim.allPiles.indexOf(action.to)]
        )
        is AiAction.PlaySequence -> AiAction.PlaySequence(
            game.allPiles[sim.allPiles.indexOf(action.from)],
            action.startIndex,
            game.allPiles[sim.allPiles.indexOf(action.to)]
        )
        else -> action // TapHand/TapReserve/None referenzieren keine Stapel
    }

/** Debug: Sim-Zug als Logzeile inkl. canMove-Prüfung auf der Sim (vor dem Ausführen). */
internal fun describeCardMove(game: Game, move: AiAction.CardMove): String = when (move) {
    is AiAction.Play ->
        "Play(${GameLog.pile(move.from)} -> ${GameLog.pile(move.to)}) canMove(sim)=${game.canMove(move.from, move.to)}"
    is AiAction.PlaySequence ->
        "PlaySequence(${GameLog.pile(move.from)} ab ${move.startIndex} -> ${GameLog.pile(move.to)}) " +
            "canMoveSequence(sim)=${game.canMoveSequence(move.from, move.startIndex, move.to)}"
}
