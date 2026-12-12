package com.example.streitpatience

/**
 * Details zu einem gerufenen "Stopp!": wer geklopft hat, welcher Ablegezug
 * des Säumigen rückgängig gemacht wurde und welcher Pflichtzug (Ass-Stapel)
 * übersehen wurde. Dient dem Fehler-Dialog nach dem Ruf.
 */
data class StoppInfo(
    val offender: Int,
    val caller: Int,
    val playedCard: Card?,
    val playedFrom: Pile?,
    val playedTo: Pile?,
    val missedCard: Card?,
    val missedFrom: Pile?,
    val missedTo: Pile?,
)
