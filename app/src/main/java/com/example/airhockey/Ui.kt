package com.example.airhockey

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface

/** عنصر في القائمة. نصه قد يتغير (مثل قيمة الصعوبة) */
class MenuItem(
    val text: () -> String,
    val onSelect: () -> Unit,
    val onChange: ((Int) -> Unit)? = null
)

/** قائمة بسيطة قابلة للتنقل بالريموت أو يد التحكم */
class Menu(private val items: List<MenuItem>) {

    var selected = 0

    fun move(delta: Int) {
        selected = (selected + delta + items.size) % items.size
    }

    fun activate() {
        items[selected].onSelect()
    }

    fun change(delta: Int) {
        items[selected].onChange?.invoke(delta)
    }

    private val boxPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(70, 255, 255, 255)
    }
    private val selPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FFB300")
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 50f
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT_BOLD
    }

    fun draw(c: Canvas, cx: Float, top: Float, spacing: Float) {
        items.forEachIndexed { i, item ->
            val sel = i == selected
            val y = top + i * spacing
            c.drawRoundRect(
                RectF(cx - 400f, y - 42f, cx + 400f, y + 42f),
                42f, 42f,
                if (sel) selPaint else boxPaint
            )
            textPaint.color = if (sel) Color.parseColor("#0A1A2F") else Color.WHITE
            c.drawText(item.text(), cx, y + 17f, textPaint)
        }
    }
}
