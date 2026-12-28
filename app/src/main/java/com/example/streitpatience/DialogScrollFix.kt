package com.example.streitpatience

import android.app.Dialog
import android.view.View
import android.view.ViewTreeObserver
import android.widget.ScrollView

/**
 * Fix für Issue #43: Karten-Dialoge (Hausregeln, Onboarding, Exit-Confirm)
 * waren auf kleinen Screens / bei großer Systemschrift am unteren Rand
 * abgeschnitten, weil der ScrollView mit `wrap_content` auf die volle
 * Inhaltshöhe wuchs und die Button-Zeile außerhalb des Fensters lag.
 *
 * [apply] wird nach `dialog.show()` aufgerufen und deckelt per
 * ViewTreeObserver bei jedem Layout (nicht nur beim ersten, damit auch
 * späteres Aufklappen von Inhalten oder die Tastatur abgefangen wird):
 *
 * - den ScrollView ([scrollViewId]) auf max. 55 % der Bildschirmhöhe,
 *   damit die Regelliste innerhalb des ScrollView scrollt und Kopf +
 *   Buttons sichtbar bleiben;
 * - das Dialogfenster auf max. 85 % der Bildschirmhöhe (Schutz für
 *   Dialoge ohne ScrollView, z. B. Exit-Confirm bei extremer
 *   Schriftskalierung).
 *
 * Eingriffe erfolgen nur bei Überschreitung UND geändertem Zielwert,
 * damit kein requestLayout/setLayout-Loop entsteht. Es wird nur
 * gedeckelt, nie wieder vergrößert (kein `wrap_content`-Restore, um
 * Oszillation zu vermeiden). Auf großen Screens, wo der Inhalt die
 * Grenzen nicht erreicht, wird nichts verändert (kein leerer Streifen).
 *
 * Der Listener bleibt für die Lebensdauer des Decor-Views registriert
 * und wird beim Detach (Dialog schließen) über einen
 * [View.OnAttachStateChangeListener] wieder entfernt.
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

        val listener = ViewTreeObserver.OnGlobalLayoutListener {
            val maxScrollHeight = (metrics.heightPixels * MAX_SCROLL_FRACTION).toInt()
            val maxDialogHeight = (metrics.heightPixels * MAX_DIALOG_FRACTION).toInt()

            if (scrollViewId != 0) {
                val scroll = dialog.findViewById<ScrollView>(scrollViewId)
                val params = scroll?.layoutParams
                if (scroll != null && params != null &&
                    scroll.height > maxScrollHeight && params.height != maxScrollHeight
                ) {
                    params.height = maxScrollHeight
                    scroll.layoutParams = params
                }
            }

            if (decor.height > maxDialogHeight) {
                val width = (metrics.widthPixels * DIALOG_WIDTH_FRACTION).toInt()
                if (window.attributes.width != width || window.attributes.height != maxDialogHeight) {
                    window.setLayout(width, maxDialogHeight)
                }
            }
        }

        decor.viewTreeObserver.addOnGlobalLayoutListener(listener)
        decor.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = Unit

            override fun onViewDetachedFromWindow(v: View) {
                decor.removeOnAttachStateChangeListener(this)
                val observer = decor.viewTreeObserver
                if (observer.isAlive) {
                    observer.removeOnGlobalLayoutListener(listener)
                }
            }
        })
    }
}
