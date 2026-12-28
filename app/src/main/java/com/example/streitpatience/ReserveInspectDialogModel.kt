package com.example.streitpatience

/**
 * Issue #84: Reine Inhalts-Modellfunktionen für den Reserve-Inspektions-Dialog
 * ([ReserveInspectDialogController], `dialog_reserve_inspect.xml`). Bewusst
 * ohne Android-Abhängigkeiten, damit die Dialog-Inhalte in Unit-Tests prüfbar
 * sind (Muster: [ReserveInspectionTest]). Die Fachlogik liegt in
 * [ReserveInspection].
 */

/** Eine Zelle des Inspektions-Rasters: eine AUFGEDECKTE Karte ohne
 *  zusätzliche Besitzer-Markierung. */
data class ReserveInspectCell(val card: Card)

/**
 * Zeilen-Modell des Dialog-Rasters: alle aufgedeckten Karten (oberste zuerst,
 * wie [ReserveInspection.faceUpCards]) in Zeilen zu je [columns] Zellen.
 * Verdeckte Karten erscheinen hier nie – sie werden nur als Anzahl im
 * Footer gezeigt (Regelfrage-Entscheidung, siehe [ReserveInspection]).
 */
fun ReserveInspection.gridRows(columns: Int): List<List<ReserveInspectCell>> {
    require(columns > 0) { "gridRows: columns muss positiv sein, war $columns" }
    return faceUpCards.chunked(columns).map { row ->
        row.map { card -> ReserveInspectCell(card) }
    }
}

/** Spreadlicher Rang einer Karte für TalkBack (Ass/Bube/Dame/König statt A/B/D/K). */
fun Card.rankSpeech(): String = when (rank) {
    1 -> "Ass"
    11 -> "Bube"
    12 -> "Dame"
    13 -> "König"
    else -> rank.toString()
}

/** Spreadlicher Farbname einer Karte für TalkBack. */
fun Suit.speechName(): String = when (this) {
    Suit.HERZ -> "Herz"
    Suit.KARO -> "Karo"
    Suit.KREUZ -> "Kreuz"
    Suit.PIK -> "Pik"
}

/** TalkBack-Beschriftung einer Raster-Zelle, z. B. „Herz 8, aufgedeckt“.
 *  Bewusst als reine Funktion mit deutschen Texten (wie das ersetzte
 *  Canvas-Overlay) – so in Unit-Tests prüfbar; die sichtbaren Dialog-Texte
 *  liegen in strings.xml. */
fun ReserveInspectCell.speechLabel(): String =
    "${card.suit.speechName()} ${card.rankSpeech()}, aufgedeckt"
