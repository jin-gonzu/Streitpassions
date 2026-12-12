package com.example.streitpatience

/**
 * Anzeige-Modus der vergrößerten Handkarte (Issue #1):
 * Die oberste aufgedeckte Handkarte des Spielers am Zug wird größer dargestellt
 * und bleibt dabei greif- und spielbar.
 */
enum class HandCardZoomMode { AUTO, TAP }

/**
 * Reine Logik für die vergrößerte Darstellung der Handkarte (Issue #1).
 * Beide Layouts (GameView, ZonesGameView) nutzen dieselbe Regel.
 */
object HandCardZoom {

    /** Vergrößerungsfaktor der Handkarte relativ zur normalen Kartengröße. */
    const val SCALE = 1.6f

    /**
     * True, wenn die Handkarte vergrößert angezeigt werden soll.
     * [topFaceUp]: die oberste Handkarte ist aufgedeckt (Pflichtbedingung).
     * [tapZoomed]: im Modus [HandCardZoomMode.TAP] hat der Spieler die
     * Vergrößerung per Tipp eingeschaltet.
     */
    fun showEnlarged(mode: HandCardZoomMode, tapZoomed: Boolean, topFaceUp: Boolean): Boolean =
        topFaceUp && (mode == HandCardZoomMode.AUTO || tapZoomed)
}
