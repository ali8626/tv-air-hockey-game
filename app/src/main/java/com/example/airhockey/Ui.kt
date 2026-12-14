package com.example.airhockey

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface

class MenuItem(
    val text: () -> String,
    val onSelect: () -> Unit,
    val onChange: ((Int) -> Unit)? = null
)

class Menu(val items: List<MenuItem>) {
    var sel = 0

    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 50f
        typeface = Typeface.DEFAULT_BOLD
        textAlign = Paint.Align.CENTER
    }
    private val boxPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val rect = RectF()

    fun move(d: Int) {
        sel = ((sel + d) % items.size + items.size) % items.size
    }

    fun activate() {
        items[sel].onSelect()
    }

    fun change(d: Int) {
        items[sel].onChange?.invoke(d)
    }

    fun draw(c: Canvas, cx: Float, top: Float, spacing: Float) {
        for ((i, item) in items.withIndex()) {
            val y = top + i * spacing
            val focus = i == sel
            if (focus) {
                boxPaint.color = Color.argb(80, 255, 255, 255)
                rect.set(cx - 430f, y - spacing * 0.5f + 6f, cx + 430f, y + spacing * 0.5f - 6f)
                c.drawRoundRect(rect, 22f, 22f, boxPaint)
            }
            textPaint.color = if (focus) Color.WHITE else Color.argb(170, 255, 255, 255)
            c.drawText(item.text(), cx, y + 18f, textPaint)
        }
    }
}
