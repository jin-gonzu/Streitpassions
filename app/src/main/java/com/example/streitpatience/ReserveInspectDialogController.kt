package com.example.streitpatience

import android.app.Activity
import android.app.Dialog
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Issue #84: Zeigt die 13er-Stapel-Inspektion (Reserve) als CardWhite-Dialog
 * (XML-Layout `dialog_reserve_inspect.xml`, Onboarding-Design) statt als
 * Canvas-Overlay – nach dem Muster von [MultiplayerController] /
 * [OnboardingDialogController]: Die Views melden den öffnenden Tap über
 * [BaseGameView.onReserveInspectClick], erzeugt und gezeigt wird der Dialog
 * hier (nicht aus der View heraus).
 *
 * Inhalt (Ist-Zustand siehe [ReserveInspection]): Titel mit Besitzer und
 * Gesamtanzahl, scrollbares Raster aller AUFGEDECKTEN Karten (oberste zuerst,
 * feste Kartenbreite, 4 Spalten, aufgedeckte Gegner-Karten klar als „Gegner“
 * gekennzeichnet), Footer mit „Offen: N Karten“ / „Verdeckt: M Karten“ –
 * verdeckte Karten nur als Anzahl (verdeckte Gegner-Karten kommen regulär
 * nicht vor). Rein lesend: Der Dialog verändert den Spielzustand nie.
 *
 * Veralteter Inhalt: Der Dialog zeigt einen Snapshot zum Öffnungszeitpunkt.
 * MainActivity schließt ihn bei jeder Spielzustands-Änderung über
 * [dismiss] (lokale Züge, KI-Schritte, Remote-Zustände, neues Spiel,
 * Partieende), damit nie veraltete Daten sichtbar bleiben – das frühere
 * Canvas-Overlay las bei jedem Frame live aus dem Spielzustand.
 *
 * TalkBack: Titel, jede Karten-View (z. B. „Herz 8, aufgedeckt“ / „…,
 * Gegner-Karte“), die Anzahlen-Texte und der Schließen-Button sind sprechend
 * beschriftet.
 */
class ReserveInspectDialogController(private val activity: Activity) {

    private var dialog: Dialog? = null

    /** Öffnet die Inspektion für [pile] (Snapshot zum Öffnungszeitpunkt). */
    fun show(pile: Pile, ownerName: String) {
        dismiss()
        val inspection = pile.reserveInspection()
        val dialog = Dialog(activity)
        dialog.setContentView(R.layout.dialog_reserve_inspect)
        // Abbrechbar wie das frühere Overlay („beliebiger Tap schließt“):
        // Zurück-Taste und Tippen neben den Dialog schließen ihn.
        dialog.setCancelable(true)
        dialog.setCanceledOnTouchOutside(true)
        // Runde Karte: Dialog-Fenster transparent, Ecken macht das Layout
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))

        val title = activity.getString(
            R.string.reserve_inspect_title, ownerName, inspection.totalCount
        )
        val titleView = dialog.findViewById<TextView>(R.id.reserve_inspect_title)
        titleView.text = title
        titleView.contentDescription = title

        buildGrid(dialog, inspection)

        // Footer (PO-Entscheidung #84): nur noch Offen/Verdeckt-Anzahlen –
        // verdeckte Karten grundsätzlich nur als Anzahl, nie mit Identität.
        dialog.findViewById<TextView>(R.id.reserve_inspect_faceup).text =
            activity.getString(R.string.reserve_inspect_faceup_count, inspection.faceUpCards.size)
        dialog.findViewById<TextView>(R.id.reserve_inspect_facedown).text =
            activity.getString(R.string.reserve_inspect_facedown_count, inspection.faceDownCount)

        dialog.findViewById<Button>(R.id.reserve_inspect_close).setOnClickListener {
            dialog.dismiss()
        }
        // Referenz aufräumen, auch wenn der Dialog von außen geschlossen wird
        dialog.setOnDismissListener {
            if (this.dialog === dialog) this.dialog = null
        }

        this.dialog = dialog
        dialog.show()

        // Karte fast über die volle Breite (wie Onboarding-Dialog)
        val width = (activity.resources.displayMetrics.widthPixels * 0.92f).toInt()
        dialog.window?.setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT)
        // Issue #43: Raster-Höhe deckeln, damit Kopf und Button sichtbar bleiben
        DialogScrollFix.apply(dialog, R.id.reserve_inspect_scroll)
    }

    /** Schließt einen ggf. offenen Inspektions-Dialog (bei Zustands-Änderung). */
    fun dismiss() {
        dialog?.dismiss()
        dialog = null
    }

    /** Baut das scrollbare Raster der aufgedeckten Karten (oberste zuerst). */
    private fun buildGrid(dialog: Dialog, inspection: ReserveInspection) {
        val grid = dialog.findViewById<LinearLayout>(R.id.reserve_inspect_grid)
        val rows = inspection.gridRows(GRID_COLUMNS)
        if (rows.isEmpty()) {
            val empty = TextView(activity)
            empty.text = activity.getString(R.string.reserve_inspect_no_faceup)
            empty.contentDescription = empty.text
            empty.setTextColor(activity.getColor(R.color.onboarding_ink_soft))
            empty.textSize = 13f
            empty.gravity = Gravity.CENTER_HORIZONTAL
            val pad = (12 * density).toInt()
            empty.setPadding(pad, pad, pad, pad)
            grid.addView(empty)
            return
        }
        val cardW = (CARD_WIDTH_DP * density).toInt()
        val cardH = (CARD_WIDTH_DP * CARD_ASPECT * density).toInt()
        val gap = (CARD_GAP_DP * density).toInt()
        val rowGap = (ROW_GAP_DP * density).toInt()
        for (row in rows) {
            val rowLayout = LinearLayout(activity)
            rowLayout.orientation = LinearLayout.HORIZONTAL
            rowLayout.gravity = Gravity.CENTER_HORIZONTAL
            rowLayout.layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = rowGap }
            row.forEachIndexed { index, cell ->
                val cellView = buildCell(cell, cardW, cardH)
                if (index > 0) {
                    val params = cellView.layoutParams as LinearLayout.LayoutParams
                    params.marginStart = gap
                }
                rowLayout.addView(cellView)
            }
            grid.addView(rowLayout)
        }
    }

    /** Eine Raster-Zelle: Karten-TextView (+ „Gegner“-Label bei Gegner-Karten). */
    private fun buildCell(cell: ReserveInspectCell, cardW: Int, cardH: Int): LinearLayout {
        val card = cell.card
        val cellLayout = LinearLayout(activity)
        cellLayout.orientation = LinearLayout.VERTICAL
        cellLayout.gravity = Gravity.CENTER_HORIZONTAL
        cellLayout.layoutParams = LinearLayout.LayoutParams(
            cardW, ViewGroup.LayoutParams.WRAP_CONTENT
        )

        val cardView = TextView(activity)
        cardView.layoutParams = LinearLayout.LayoutParams(cardW, cardH)
        cardView.gravity = Gravity.CENTER
        cardView.text = activity.getString(
            R.string.reserve_inspect_card_face, card.rankText, card.suit.symbol
        )
        // Fit: Rang + Suit-Symbol einzeilig und vollständig in der festen
        // Kartenbreite halten. Framework-AutoSize (API 26+, minSdk 26)
        // schrumpft die sp-Schrift passend zum verfügbaren Platz (inkl.
        // System-font_scale), Untergrenze CARD_TEXT_MIN_SP – statt zu
        // ellipsieren oder umzubrechen (maxLines = 1, kein Ellipsize).
        cardView.maxLines = 1
        cardView.setAutoSizeTextTypeUniformWithConfiguration(
            CARD_TEXT_MIN_SP, CARD_TEXT_SP, CARD_TEXT_STEP_SP, TypedValue.COMPLEX_UNIT_SP
        )
        // Kleiner Innenabstand: AutoSize fitted auf die Breite abzüglich Padding
        val cardPad = (CARD_TEXT_PAD_DP * density).toInt()
        cardView.setPadding(cardPad, 0, cardPad, 0)
        cardView.setTextColor(
            activity.getColor(if (card.suit.isRed) R.color.card_text_red else R.color.card_text_black)
        )
        cardView.background = activity.getDrawable(R.drawable.bg_reserve_inspect_card)
        // TalkBack: sprechende Beschriftung statt nur Rang + Suit-Symbol
        cardView.contentDescription = cell.speechLabel()
        cellLayout.addView(cardView)

        if (cell.isOpponent) {
            val label = TextView(activity)
            label.text = activity.getString(R.string.reserve_inspect_opponent)
            label.setTextColor(activity.getColor(R.color.onboarding_terracotta))
            label.textSize = 10f
            label.gravity = Gravity.CENTER_HORIZONTAL
            // Die Gegner-Information steht bereits im contentDescription der
            // Karte – das Label nicht doppelt ansagen.
            label.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            cellLayout.addView(label)
        }
        return cellLayout
    }

    private val density: Float
        get() = activity.resources.displayMetrics.density

    private companion object {
        const val GRID_COLUMNS = 4
        const val CARD_WIDTH_DP = 64
        const val CARD_ASPECT = 1.45f
        const val CARD_GAP_DP = 6
        const val ROW_GAP_DP = 10
        const val CARD_TEXT_SP = 18
        const val CARD_TEXT_MIN_SP = 8
        const val CARD_TEXT_STEP_SP = 1
        const val CARD_TEXT_PAD_DP = 2
    }
}
