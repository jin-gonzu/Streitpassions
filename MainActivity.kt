package com.example.streitpatience

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.widget.FrameLayout

class MainActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Hält das Spielfeld frei von Status- und Navigationsleiste
        val root = FrameLayout(this).apply {
            fitsSystemWindows = true
            setBackgroundColor(Color.rgb(24, 92, 60))
            addView(GameView(context))
        }
        setContentView(root)
    }
}
