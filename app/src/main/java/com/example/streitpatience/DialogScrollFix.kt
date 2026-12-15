package com.example.streitpatience

import android.app.Dialog
import android.view.ViewTreeObserver
import android.widget.ScrollView

/**
 * Fix für Issue #43: Karten-Dialoge (Hausregeln, Onboarding, Exit-Confirm)
 * waren auf kleinen Screens / bei großer Systemschrift am unteren Rand
 * abgeschnitten, weil der ScrollView mit `wrap_content` auf die volle
 * Inhaltshöhe wuchs und die Button-Zeile außerhalb des Fensters lag.
 *
 * [apply] wird nach `dialog.show()` aufgerufen und deckelt per
 * ViewTreeObserver nach dem ersten Layout:
 *
 * - den ScrollView ([scrollViewId]) auf max. 55 % der Bildschirmhöhe,
 *   damit die Regelliste innerhalb des ScrollView scrollt und Kopf +
 *   Buttons sichtbar bleiben;
 * - das Dialogfenster auf max. 85 % der Bildschirmhöhe (Schutz für
 *   Dialoge ohne ScrollView, z. B. Exit-Confirm bei extremer
 *   Schriftskalierung).
 *
 * Auf großen Screens, wo der Inhalt die Grenzen nicht erreicht, wird
 * nichts verändert (kein leerer Streifen).
 */
internal object DialogScrollFix {

    private const val MAX_SCROLL_FRACTION = 0.55f
    private const val MAX_DIALOG_FRACTION = 0.85f
    private const val DIALOG_WIDTH_FRACTION = 0.92f

    /**
     * Wendet die Höhenbegrenzung auf [dialog] an. [scrollViewId] ist die
     * optionale Id des ScrollViews im Dialog-Layout, das gedeckelt werden
     * soll (0/null = keiner).
     */
    fun apply(dialog: Dialog, scrollViewId: Int = 0) {
        val window = dialog.window ?: return
        val decor = window.decorView
        val metrics = dialog.context.resources.displayMetrics
        val maxScrollHeight = (metrics.heightPixels * MAX_SCROLL_FRACTION).toInt()
        val maxDialogHeight = (metrics.heightPixels * MAX_DIALOG_FRACTION).toInt()

        decor.viewTreeObserver.addOnGlobalLayoutListener(object : ViewTreeObserver.OnGlobalLayoutListener {
            override fun onGlobalLayout() {
                decor.viewTreeObserver.removeOnGlobalLayoutListener(this)

                if (scrollViewId != 0) {
                    val scroll = dialog.findViewById<ScrollView>(scrollViewId)
                    if (scroll != null && scroll.height > maxScrollHeight) {
                        scroll.layoutParams = scroll.layoutParams.apply { height = maxScrollHeight }
                        scroll.requestLayout()
                    }
                }

                if (decor.height > maxDialogHeight) {
                    val width = (metrics.widthPixels * DIALOG_WIDTH_FRACTION).toInt()
                    window.setLayout(width, maxDialogHeight)
                }
            }
        })
    }
}
