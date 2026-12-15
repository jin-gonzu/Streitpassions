package com.example.streitpatience

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF

/**
 * Lädt die PNG-Kartengrafiken (CardStyle.CLASSIC) als Bitmap – von allen
 * Layout-Views nutzbar, die den klassischen Stil rendern. Zusätzlich der
 * gemeinsame Schatten-Helper des MODERN-Stils (Styling-Paket), damit beide
 * Render-Pfade (BaseGameView und GameViewRenderer) identisch zeichnen.
 */
class CardArt(private val context: Context) {

    companion object {
        /** Alpha des weichen, versetzten Schattens hinter MODERN-Karten
         *  (Styling-Paket, Punkt 8). */
        const val MODERN_SHADOW_ALPHA = 70
    }

    /**
     * Weicher, versetzter Schatten hinter einer Karte (MODERN-Stil,
     * Styling-Paket Punkt 8): um 2u/3v versetzt, Alpha 70 – VOR der Karte
     * zeichnen. Von BaseGameView und GameViewRenderer gemeinsam genutzt.
     */
    fun drawCardShadow(canvas: Canvas, paint: Paint, rect: RectF, u: Float) {
        paint.style = Paint.Style.FILL
        paint.color = Color.argb(MODERN_SHADOW_ALPHA, 0, 0, 0)
        canvas.drawRoundRect(
            RectF(
                rect.left + 2f * u, rect.top + 3f * u,
                rect.right + 2f * u, rect.bottom + 3f * u
            ),
            CARD_RADIUS * u, CARD_RADIUS * u, paint
        )
    }

    private val bitmapCache = mutableMapOf<String, Bitmap>()

    /**
     * Statische Zuordnung der Karten-Ressourcen-Namen zu Drawable-IDs – statt
     * resources.getIdentifier (Reflection, Lint DiscouragedApi, Issue #16).
     */
    private val cardDrawableIds: Map<String, Int> = mapOf(
        "back_black" to R.drawable.back_black,
        "back_red" to R.drawable.back_red,
        "card_1_hearts" to R.drawable.card_1_hearts,
        "card_1_diamonds" to R.drawable.card_1_diamonds,
        "card_1_clubs" to R.drawable.card_1_clubs,
        "card_1_spades" to R.drawable.card_1_spades,
        "card_2_hearts" to R.drawable.card_2_hearts,
        "card_2_diamonds" to R.drawable.card_2_diamonds,
        "card_2_clubs" to R.drawable.card_2_clubs,
        "card_2_spades" to R.drawable.card_2_spades,
        "card_3_hearts" to R.drawable.card_3_hearts,
        "card_3_diamonds" to R.drawable.card_3_diamonds,
        "card_3_clubs" to R.drawable.card_3_clubs,
        "card_3_spades" to R.drawable.card_3_spades,
        "card_4_hearts" to R.drawable.card_4_hearts,
        "card_4_diamonds" to R.drawable.card_4_diamonds,
        "card_4_clubs" to R.drawable.card_4_clubs,
        "card_4_spades" to R.drawable.card_4_spades,
        "card_5_hearts" to R.drawable.card_5_hearts,
        "card_5_diamonds" to R.drawable.card_5_diamonds,
        "card_5_clubs" to R.drawable.card_5_clubs,
        "card_5_spades" to R.drawable.card_5_spades,
        "card_6_hearts" to R.drawable.card_6_hearts,
        "card_6_diamonds" to R.drawable.card_6_diamonds,
        "card_6_clubs" to R.drawable.card_6_clubs,
        "card_6_spades" to R.drawable.card_6_spades,
        "card_7_hearts" to R.drawable.card_7_hearts,
        "card_7_diamonds" to R.drawable.card_7_diamonds,
        "card_7_clubs" to R.drawable.card_7_clubs,
        "card_7_spades" to R.drawable.card_7_spades,
        "card_8_hearts" to R.drawable.card_8_hearts,
        "card_8_diamonds" to R.drawable.card_8_diamonds,
        "card_8_clubs" to R.drawable.card_8_clubs,
        "card_8_spades" to R.drawable.card_8_spades,
        "card_9_hearts" to R.drawable.card_9_hearts,
        "card_9_diamonds" to R.drawable.card_9_diamonds,
        "card_9_clubs" to R.drawable.card_9_clubs,
        "card_9_spades" to R.drawable.card_9_spades,
        "card_10_hearts" to R.drawable.card_10_hearts,
        "card_10_diamonds" to R.drawable.card_10_diamonds,
        "card_10_clubs" to R.drawable.card_10_clubs,
        "card_10_spades" to R.drawable.card_10_spades,
        "card_11_hearts" to R.drawable.card_11_hearts,
        "card_11_diamonds" to R.drawable.card_11_diamonds,
        "card_11_clubs" to R.drawable.card_11_clubs,
        "card_11_spades" to R.drawable.card_11_spades,
        "card_12_hearts" to R.drawable.card_12_hearts,
        "card_12_diamonds" to R.drawable.card_12_diamonds,
        "card_12_clubs" to R.drawable.card_12_clubs,
        "card_12_spades" to R.drawable.card_12_spades,
        "card_13_hearts" to R.drawable.card_13_hearts,
        "card_13_diamonds" to R.drawable.card_13_diamonds,
        "card_13_clubs" to R.drawable.card_13_clubs,
        "card_13_spades" to R.drawable.card_13_spades,
    )

    fun suitToSymbol(suit: Suit): String = when (suit) {
        Suit.HERZ -> "hearts"
        Suit.KARO -> "diamonds"
        Suit.KREUZ -> "clubs"
        Suit.PIK -> "spades"
    }

    /** Ressourcen-Schlüssel der Karte (Vorderseite) bzw. Rückseite nach Besitzer. */
    fun resourceKey(card: Card): String =
        if (card.faceUp) "card_${card.rank}_${suitToSymbol(card.suit)}"
        else "back_${if (card.owner == 0) "red" else "black"}"

    fun backResourceKey(owner: Int): String = "back_${if (owner == 0) "red" else "black"}"

    /** Bitmap zur Karte in Zielgröße [w] x [h]; bei fehlender Ressource eine leere Bitmap.
     *  Der Cache-Schlüssel enthält Breite UND Höhe (Issue #27): Die Layouts
     *  mischen Kartenformate (z. B. Block-Karten hochkant, Häuser-Karten im
     *  Senkrecht-Layout quer), gleiche Breite darf keine falsch skalierte
     *  Bitmap aus dem Cache liefern. */
    fun bitmap(resourceKey: String, w: Float, h: Float): Bitmap {
        val key = "${resourceKey}_${w.toInt()}x${h.toInt()}"
        bitmapCache[key]?.let { return it }
        val empty = Bitmap.createBitmap(
            w.toInt().coerceAtLeast(1), h.toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888
        )
        val resourceId = cardDrawableIds[resourceKey] ?: 0
        if (resourceId == 0) return empty.also { bitmapCache[key] = it }
        // inMutable bewusst weggelassen (Issue #27): Die Bitmaps werden nur
        // gezeichnet, nie pixelweise verändert – mutable Bitmaps bräuchten
        // nur zusätzlichen Speicher.
        val options = BitmapFactory.Options().apply {
            inScaled = true
        }
        val source = BitmapFactory.decodeResource(context.resources, resourceId, options)
            ?: return empty.also { bitmapCache[key] = it }
        val scaled = Bitmap.createScaledBitmap(source, w.toInt(), h.toInt(), true)
        bitmapCache[key] = scaled
        return scaled
    }

    fun bitmap(card: Card, w: Float, h: Float): Bitmap = bitmap(resourceKey(card), w, h)

    fun clearCache() = bitmapCache.clear()
}
