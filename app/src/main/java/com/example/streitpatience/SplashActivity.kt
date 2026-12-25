package com.example.streitpatience

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.animation.AlphaAnimation
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Splash Screen beim App-Start: Zeigt Logo und App-Namen,
 * leitet nach kurzer Ladezeit zur MainActivity über.
 */
class SplashActivity : Activity() {

    companion object {
        // Kurze, rein visuelle Begrüßung ohne Ladevorgang (Issue #16): Der
        // Splash wartet auf nichts, daher darf er den Nutzer nicht aufhalten.
        private const val SPLASH_DURATION_MS = 500L
        private const val FADE_DURATION_MS = 300L
        private val WRAP = LinearLayout.LayoutParams.WRAP_CONTENT
    }

    private val handler = Handler(Looper.getMainLooper())
    private val goToMain = Runnable {
        if (isFinishing) return@Runnable
        startActivity(Intent(this, MainActivity::class.java))
        overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
        finish()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Join-Link (App Link „Partie teilen“): ohne Splash-Verzögerung an die
        // MainActivity durchreichen – sie öffnet den vorbefüllten Online-Dialog.
        // CLEAR_TOP|SINGLE_TOP verhindert einen zweiten MainActivity-Stack,
        // wenn die App bereits läuft (dann kommt onNewIntent zum Zug).
        val link = intent?.dataString
        if (intent?.action == Intent.ACTION_VIEW && !link.isNullOrEmpty()) {
            startActivity(Intent(this, MainActivity::class.java).apply {
                putExtra(MainActivity.EXTRA_JOIN_LINK, link)
                addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            })
            finish()
            return
        }

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.rgb(24, 92, 60)) // table_color
        }

        // Logo in weißer, abgerundeter Karten-Umrandung
        val logoCard = FrameLayout(this).apply {
            val pad = (16 * resources.displayMetrics.density).toInt()
            setPadding(pad, pad, pad, pad)
            background = createRoundedBackground()
            addView(ImageView(this@SplashActivity).apply {
                setImageResource(R.mipmap.ic_launcher)
                adjustViewBounds = true
            })
        }

        val title = TextView(this).apply {
            setText(R.string.app_name)
            setTextColor(Color.WHITE)
            textSize = 32f
            val pad = (8 * resources.displayMetrics.density).toInt()
            setPadding(0, pad, 0, 0)
            // Sans Serif Bold über Paint, ohne neues Layout
            paint.isFakeBoldText = true
        }

        val tagline = TextView(this).apply {
            setText(R.string.splash_tagline)
            setTextColor(Color.parseColor("#B0FFFFFF"))
            textSize = 14f
        }

        content.addView(logoCard, LinearLayout.LayoutParams(WRAP, WRAP).apply {
            gravity = Gravity.CENTER_HORIZONTAL
        })
        content.addView(title, LinearLayout.LayoutParams(WRAP, WRAP).apply {
            gravity = Gravity.CENTER_HORIZONTAL
        })
        content.addView(tagline, LinearLayout.LayoutParams(WRAP, WRAP).apply {
            gravity = Gravity.CENTER_HORIZONTAL
        })

        setContentView(content)

        // Sanftes Einblenden
        val fade = AlphaAnimation(0f, 1f).apply { duration = FADE_DURATION_MS }
        content.startAnimation(fade)

        handler.postDelayed(goToMain, SPLASH_DURATION_MS)
    }

    private fun createRoundedBackground() =
        android.graphics.drawable.GradientDrawable().apply {
            setColor(Color.WHITE)
            cornerRadius = 24 * resources.displayMetrics.density
        }

    override fun onDestroy() {
        handler.removeCallbacks(goToMain)
        super.onDestroy()
    }
}
