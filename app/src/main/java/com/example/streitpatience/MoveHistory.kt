package com.example.streitpatience

import android.os.Parcel

/**
 * Art eines Historien-Eintrags (Issue #14): Neben normalen Kartenbewegungen
 * ([MOVE]) werden auch tapHand-Aktionen in der Zug-Historie vermerkt, damit
 * undo() sie konsistent zurücknehmen kann: Aufdecken einer Handkarte
 * ([REVEAL_HAND]), Wenden der Ablage zurück auf die Hand ([WASTE_TO_HAND]),
 * Passen bei leerer Hand und leerer Ablage ([PASS]) und das manuelle Umdrehen
 * der obersten 13er-Stapel-Karte ([REVEAL_RESERVE], Issue #42).
 */
enum class MoveKind { MOVE, REVEAL_HAND, WASTE_TO_HAND, PASS, REVEAL_RESERVE }

/**
 * Letzter ausgeführter Kartenzug für die Gegnerzug-Hervorhebung (TODO
 * „Gegnerzug-Highlight“): Start- und Zielfeld sowie der ziehende Spieler.
 * Wird bevorzugt aus der Zug-Historie abgeleitet ([Game.lastMove]) und beim
 * Multiplayer-Sync über das optionale serialize()-Feld „lastMove“
 * mitgeführt, da deserialize() die Historie leert.
 */
data class LastMove(val from: Pile, val to: Pile, val player: Int)

/**
 * Speichert einen Spielzug bzw. eine tapHand-Aktion für die
 * Rückgängig-Funktion.
 * Enthält alle Informationen, die benötigt werden, um eine Aktion rückgängig zu machen.
 */
data class MoveHistory(
    val from: Pile,
    val to: Pile,
    val card: Card?,
    val previousFromSize: Int,
    val previousToSize: Int,
    val fromWasFaceUp: Boolean? = null,
    /**
     * Face-Up-Zustand der GEBENENEN Karte vor dem Zug (null = unverändert).
     * Nur gesetzt, wenn eine verdeckte Top-Karte des 13er-Stapels genommen
     * wurde (Hausregel autoRevealReserveTop = false) – undo() deckt sie
     * wieder zu.
     */
    val takenWasFaceUp: Boolean? = null,
    val previousCurrentPlayer: Int,
    val wasEndsTurn: Boolean,
    /** Anzahl der Karten bei einem Kartenfolgen-Zug (1 = normaler Einzelzug). */
    val cardCount: Int = 1,
    /** Index, an dem die Folge im Quell-Stapel lag (nur bei cardCount > 1). */
    val insertIndex: Int = -1,
    /** Art der Aktion; nur [MoveKind.MOVE] ist eine echte Kartenbewegung. */
    val kind: MoveKind = MoveKind.MOVE,
    /** Stopp-Status vor der Aktion (für tapHand-Einträge, da diese ihn nicht verändern). */
    val previousStoppClaimableFor: Int? = null,
    val previousStoppHint: Boolean = false
) {
    /**
     * Prüft, ob dieser Zug ein Zug war, der den Spieler gewechselt hat
     */
    fun endsTurn(): Boolean = wasEndsTurn
}

// ========== Historien-Verwaltung (aus Game.kt ausgelagert) ==========

/**
 * Macht den letzten Eintrag der Zug-Historie rückgängig (auch den
 * spielentscheidenden Zug; seit Issue #14 auch tapHand-Aktionen wie
 * Aufdecken, Ablage-Wenden und Passen).
 * @return true, wenn der Zug erfolgreich rückgängig gemacht wurde
 */
internal fun Game.undoLastMove(): Boolean {
    if (moveHistory.isEmpty()) return false

    val lastMove = moveHistory.removeAt(moveHistory.lastIndex)

    // Sicherheitsprüfung: Die Karte(n) muss/müssen noch auf dem Ziel-Stapel
    // liegen. Passen verschiebt keine Karten; beim Aufdecken/Wenden muss
    // die betroffene Karte noch oben auf der Hand liegen.
    val stillOnTarget = when (lastMove.kind) {
        MoveKind.PASS -> true
        MoveKind.REVEAL_HAND ->
            lastMove.to.cards.lastOrNull() === lastMove.card
        MoveKind.REVEAL_RESERVE ->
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
        MoveKind.REVEAL_RESERVE -> {
            // Manuell umgedrehte 13er-Karte wieder in den Zustand vor dem
            // Umdrehen zurücksetzen (Issue #42)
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

    // Hausregel autoRevealReserveTop = false: Wurde die verdeckte Top-Karte des
    // 13er-Stapels genommen (und dabei in move() aufgedeckt), stellt undo()
    // den verdeckten Zustand wieder her.
    if (lastMove.takenWasFaceUp != null) lastMove.card?.faceUp = lastMove.takenWasFaceUp

    // Stelle den Face-Up-Status der freigelegten Reserve-Karte wieder her
    if (lastMove.from.type == PileType.RESERVE && lastMove.fromWasFaceUp != null) {
        lastMove.from.cards.getOrNull(lastMove.from.cards.lastIndex - 1)
            ?.faceUp = lastMove.fromWasFaceUp
    }

    return true
}

/**
 * Schreibt die Zug-Historie in [dest]: Die Stapel werden über ihren Index in
 * [allPiles] referenziert, [MoveHistory.kind] direkt nach der Karte – die
 * Schreibreihenfolge muss exakt der Lesereihenfolge in [readMoveHistory]
 * entsprechen (Issue #20).
 */
internal fun writeMoveHistory(
    dest: Parcel,
    history: List<MoveHistory>,
    allPiles: List<Pile>,
    flags: Int
) {
    dest.writeInt(history.size)
    for (m in history) {
        dest.writeInt(allPiles.indexOf(m.from))
        dest.writeInt(allPiles.indexOf(m.to))
        dest.writeTypedObject(m.card, flags)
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
        dest.writeInt(when (m.takenWasFaceUp) { null -> -1; false -> 0; true -> 1 })
    }
}

/**
 * Liest eine mit [writeMoveHistory] geschriebene Zug-Historie und biegt sie
 * auf die Stapel von [allPiles] um, sodass Rückgängig auch nach dem
 * Wiederherstellen funktioniert. Unvollständige oder ungültige Einträge
 * werden wie bisher übersprungen.
 */
internal fun readMoveHistory(src: Parcel, allPiles: List<Pile>): MutableList<MoveHistory> {
    val history = mutableListOf<MoveHistory>()
    repeat(src.readInt()) {
        val from = allPiles.getOrNull(src.readInt()) ?: return@repeat
        val to = allPiles.getOrNull(src.readInt()) ?: return@repeat
        val card = src.readTypedObject(Card.CREATOR)
        val kind = MoveKind.values().getOrNull(src.readInt()) ?: MoveKind.MOVE
        // Nur Passen (Issue #14) ist ein Eintrag ohne Karte
        if (card == null && kind != MoveKind.PASS) return@repeat
        history.add(MoveHistory(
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
            previousStoppHint = src.readInt() == 1,
            takenWasFaceUp = src.readInt().let { v -> if (v < 0) null else v == 1 }
        ))
    }
    return history
}

/**
 * Überführt die Zug-Historie eines anderen Spiels auf die Stapel dieses
 * Spiels (restoreFrom): Die Einträge werden über ihre Position in der
 * Quell-Stapelliste ([fromPiles]) den eigenen Stapeln ([toPiles])
 * zugeordnet; nicht auflösbare Einträge entfallen.
 */
internal fun remapMoveHistory(
    history: List<MoveHistory>,
    fromPiles: List<Pile>,
    toPiles: List<Pile>
): List<MoveHistory> = history.mapNotNull { m ->
    val from = toPiles.getOrNull(fromPiles.indexOf(m.from)) ?: return@mapNotNull null
    val to = toPiles.getOrNull(fromPiles.indexOf(m.to)) ?: return@mapNotNull null
    m.copy(from = from, to = to)
}
