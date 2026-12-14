package com.example.airhockey

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Color

class Theme(val name: String, val color: Int)

private fun theme(name: String, hex: String) = Theme(name, Color.parseColor(hex))

object Themes {
    val tables = listOf(
        theme("أزرق", "#0F3D6E"),
        theme("أخضر", "#1B5E20"),
        theme("بنفسجي", "#4A148C"),
        theme("أحمر داكن", "#7F0000"),
        theme("رمادي", "#37474F"),
        theme("خشبي", "#6D4C41"),
        theme("وردي", "#C2185B")
    )
    val pucks = listOf(
        theme("أسود", "#1A1A1A"),
        theme("وردي", "#FF5CA8"),
        theme("أبيض", "#F5F5F5"),
        theme("ذهبي", "#FFD54F"),
        theme("أخضر نيون", "#00E676"),
        theme("سماوي نيون", "#00E5FF")
    )
    val paddles = listOf(
        theme("أحمر", "#FF5252"),
        theme("أزرق", "#40C4FF"),
        theme("برتقالي", "#FF9100"),
        theme("أصفر", "#FFEA00"),
        theme("أبيض", "#FFFFFF"),
        theme("بنفسجي", "#B388FF"),
        theme("وردي", "#FF5CA8"),
        theme("أخضر", "#00C853")
    )
    val aiNames = listOf("سهل", "متوسط", "صعب")
    val winOptions = listOf(3, 5, 7, 10)
    val matchMinutes = listOf(5, 10, 15)
    val matchLabels = listOf("5 دقائق", "10 دقائق", "15 دقيقة")
    val sizeNames = listOf("صغير", "عادي", "كبير", "كبير جداً")
    val paddleRadii = listOf(38f, 45f, 54f, 62f)
    val puckRadii = listOf(17f, 22f, 27f, 32f)
    val endNames = listOf("وقت إضافي", "تعادل")
}

object Settings {
    private const val PREFS = "air_hockey_settings"
    private var prefs: SharedPreferences? = null

    var table = 0
    var puck = 0
    var paddle1 = 0
    var paddle2 = 1
    var ai = 1          // 0 سهل، 1 متوسط، 2 صعب
    var winIdx = 2      // الفهرس في winOptions، الافتراضي 7
    var timeIdx = 0     // الفهرس في matchMinutes، الافتراضي 5 دقائق
    var vertical = false
    var puckSize = 1    // الفهرس في sizeNames، الافتراضي عادي
    var paddleSize = 1  // الفهرس في sizeNames، الافتراضي عادي
    var endRule = 0     // 0 وقت إضافي، 1 تعادل

    fun init(ctx: Context) {
        val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs = p
        table = p.getInt("table", 0).coerceIn(0, Themes.tables.lastIndex)
        puck = p.getInt("puck", 0).coerceIn(0, Themes.pucks.lastIndex)
        paddle1 = p.getInt("paddle1", 0).coerceIn(0, Themes.paddles.lastIndex)
        paddle2 = p.getInt("paddle2", 1).coerceIn(0, Themes.paddles.lastIndex)
        ai = p.getInt("ai", 1).coerceIn(0, Themes.aiNames.lastIndex)
        winIdx = p.getInt("winIdx", 2).coerceIn(0, Themes.winOptions.lastIndex)
        timeIdx = p.getInt("timeIdx", 0).coerceIn(0, Themes.matchMinutes.lastIndex)
        vertical = p.getBoolean("vertical", false)
        puckSize = p.getInt("puckSize", 1).coerceIn(0, Themes.sizeNames.lastIndex)
        paddleSize = p.getInt("paddleSize", 1).coerceIn(0, Themes.sizeNames.lastIndex)
        endRule = p.getInt("endRule", 0).coerceIn(0, Themes.endNames.lastIndex)
    }

    fun save() {
        val e = prefs?.edit() ?: return
        e.putInt("table", table)
        e.putInt("puck", puck)
        e.putInt("paddle1", paddle1)
        e.putInt("paddle2", paddle2)
        e.putInt("ai", ai)
        e.putInt("winIdx", winIdx)
        e.putInt("timeIdx", timeIdx)
        e.putBoolean("vertical", vertical)
        e.putInt("puckSize", puckSize)
        e.putInt("paddleSize", paddleSize)
        e.putInt("endRule", endRule)
        e.apply()
    }
}
