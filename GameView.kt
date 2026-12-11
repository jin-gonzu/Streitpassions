package com.example.streitpatience

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.*
import android.view.MotionEvent
import android.view.View
import kotlin.math.min

class GameView(context: Context) : View(context) {
    private val game = Game()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    private var cardW = 0f
    private var cardH = 0f
    private val positions = HashMap<Pile, PointF>()

    private var dragFrom: Pile? = null
    private var touchStart = PointF()
    private var grabOffset = PointF()
    private var dragPos = PointF()

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        cardW = min(w / 8f, h / 11f)
        cardH = cardW * 1.45f
        val left = (w - 8 * cardW) / 2
        val rowH = cardH * 1.1f
        val top = (h - 4 * rowH) / 2
        fun at(column: Float, y: Float) = PointF(left + column * cardW, y)

        for (i in 0..3) {
            val y = top + i * rowH
            positions[game.tableau[i]] = at(2f, y)
            positions[game.tableau[i + 4]] = at(5f, y)
            positions[game.foundations[i]] = at(3f, y)
            positions[game.foundations[i + 4]] = at(4f, y)
        }
        for (p in 0..1) {
            // Spieler Rot unten, Spieler Schwarz oben
            val y = if (p == 0) top + 4 * rowH + cardH * 0.2f else top - cardH * 1.3f
            positions[game.reserves[p]] = at(1.5f, y)
            positions[game.wastes[p]] = at(3.5f, y)
            positions[game.hands[p]] = at(5.5f, y)
        }
    }

    /** Horizontaler Versatz der Karten in den seitlichen Reihen. */
    private fun step(pile: Pile, count: Int): Float {
        if (pile.type != PileType.TABLEAU || count < 2) return 0f
        val direction = if (game.tableau.indexOf(pile) < 4) -1 else 1
        return direction * min(cardW * 0.45f, 2 * cardW / (count - 1))
    }

    private fun topRect(pile: Pile): RectF {
        val pos = positions.getValue(pile)
        val n = pile.cards.size
        val x = pos.x + step(pile, n) * maxOf(n - 1, 0)
        return RectF(x, pos.y, x + cardW, pos.y + cardH)
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(Color.rgb(24, 92, 60))

        for (pile in game.allPiles) {
            val pos = positions.getValue(pile)
            drawSlot(canvas, pos)
            val count = pile.cards.size - if (pile === dragFrom) 1 else 0
            if (count <= 0) continue
            if (pile.type == PileType.TABLEAU) {
                val s = step(pile, pile.cards.size)
                for (i in 0 until count) {
                    drawCard(canvas, pile.cards[i], pos.x + i * s, pos.y, s < 0)
                }
            } else {
                drawCard(canvas, pile.cards[count - 1], pos.x, pos.y)
                if (pile.type == PileType.HAND || pile.type == PileType.RESERVE) {
                    drawText(canvas, "${pile.cards.size}", pos.x + cardW / 2,
                        pos.y + cardH * 0.95f, cardW * 0.28f, Color.GRAY)
                }
            }
        }

        dragFrom?.top?.let { drawCard(canvas, it, dragPos.x, dragPos.y) }

        val status = game.winner?.let { "${name(it)} gewinnt! Tippen für neues Spiel" }
            ?: "${name(game.currentPlayer)} ist am Zug"
        drawText(canvas, status, width / 2f, height - cardW * 0.3f, cardW * 0.4f, Color.WHITE)
    }

    private fun name(player: Int) = if (player == 0) "Rot" else "Schwarz"

    private fun drawSlot(canvas: Canvas, pos: PointF) {
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2f
        paint.color = Color.argb(90, 255, 255, 255)
        canvas.drawRoundRect(pos.x, pos.y, pos.x + cardW, pos.y + cardH, 10f, 10f, paint)
    }

    private fun drawCard(canvas: Canvas, card: Card, x: Float, y: Float, alignRight: Boolean = false) {
        val rect = RectF(x + 2, y, x + cardW - 2, y + cardH)
        paint.style = Paint.Style.FILL
        paint.color = when {
            card.faceUp -> Color.WHITE
            card.owner == 0 -> Color.rgb(165, 32, 40)
            else -> Color.rgb(28, 28, 34)
        }
        canvas.drawRoundRect(rect, 10f, 10f, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2f
        paint.color = if (card.faceUp) Color.DKGRAY else Color.WHITE
        canvas.drawRoundRect(rect, 10f, 10f, paint)

        if (!card.faceUp) return
        val color = if (card.suit.isRed) Color.rgb(200, 20, 30) else Color.BLACK
        val cx = if (alignRight) x + cardW * 0.72f else x + cardW * 0.28f
        drawText(canvas, card.rankText, cx, y + cardH * 0.28f, cardW * 0.4f, color)
        drawText(canvas, card.suit.symbol, cx, y + cardH * 0.58f, cardW * 0.42f, color)
    }

    private fun drawText(canvas: Canvas, text: String, x: Float, y: Float, size: Float, color: Int) {
        paint.style = Paint.Style.FILL
        paint.textAlign = Paint.Align.CENTER
        paint.textSize = size
        paint.color = color
        canvas.drawText(text, x, y, paint)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val x = event.x
        val y = event.y
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                touchStart.set(x, y)
                val pile = game.allPiles.firstOrNull { game.isSource(it) && topRect(it).contains(x, y) }
                if (pile != null) {
                    val rect = topRect(pile)
                    grabOffset.set(x - rect.left, y - rect.top)
                    dragPos.set(rect.left, rect.top)
                    dragFrom = pile
                }
            }
            MotionEvent.ACTION_MOVE -> dragPos.set(x - grabOffset.x, y - grabOffset.y)
            MotionEvent.ACTION_UP -> {
                val from = dragFrom
                if (game.winner != null) {
                    game.newGame()
                } else if (from != null) {
                    // Ziel = Stapel unter der Mitte der gezogenen Karte
                    val cx = dragPos.x + cardW / 2
                    val cy = dragPos.y + cardH / 2
                    game.allPiles
                        .filter { it !== from && topRect(it).contains(cx, cy) }
                        .firstOrNull { game.canMove(from, it) }
                        ?.let { game.move(from, it) }
                } else {
                    val hand = game.hands[game.currentPlayer]
                    val rect = topRect(hand)
                    if (rect.contains(x, y) && rect.contains(touchStart.x, touchStart.y)) {
                        game.tapHand(hand)
                    }
                }
                dragFrom = null
            }
            MotionEvent.ACTION_CANCEL -> dragFrom = null
        }
        invalidate()
        return true
    }
}
