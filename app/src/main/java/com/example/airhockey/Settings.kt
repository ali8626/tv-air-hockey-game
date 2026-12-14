package com.example.airhockey

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Color

/** لون جاهز يختاره اللاعب */
class Theme(val name: String, val color: Int)

object Themes {
    val tables = listOf(
        Theme("أزرق", Color.parseColor("#0F3D6E")),
        Theme("أخضر", Color.parseColor("#1B5E20")),
        Theme("بنفسجي", Color.parseColor("#4A148C")),
        Theme("أحمر داكن", Color.parseColor("#7F0000")),
        Theme("رمادي", Color.parseColor("#37474F")),
        Theme("خشبي", Color.parseColor("#6D4C41"))
    )

    val pucks = listOf(
        Theme("أسود", Color.parseColor("#1A1A1A")),
        Theme("أبيض", Color.parseColor("#F5F5F5")),
        Theme("ذهبي", Color.parseColor("#FFD54F")),
        Theme("أخضر نيون", Color.parseColor("#00E676")),
        Theme("وردي", Color.parseColor("#FF4081"))
    )

    val paddles = listOf(
        Theme("أحمر", Color.parseColor("#FF5252")),
        Theme("أزرق", Color.parseColor("#40C4FF")),
        Theme("برتقالي", Color.parseColor("#FF9100")),
        Theme("أصفر", Color.parseColor("#FFEA00")),
        Theme("أبيض", Color.parseColor("#FFFFFF")),
        Theme("بنفسجي", Color.parseColor("#B388FF"))
    )

    val aiNames = listOf("سهل", "متوسط", "صعب")
    val winOptions = listOf(3, 5, 7, 10)
}

/** إعدادات محفوظة في الجهاز */
object Settings {
    private const val PREFS = "air_hockey_settings"
    private var prefs: SharedPreferences? = null

    fun init(context: Context) {
        prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    }

    private fun readInt(key: String, def: Int): Int = prefs?.getInt(key, def) ?: def
    private fun writeInt(key: String, value: Int) { prefs?.edit()?.putInt(key, value)?.apply() }
    private fun readBool(key: String, def: Boolean): Boolean = prefs?.getBoolean(key, def) ?: def
    private fun writeBool(key: String, value: Boolean) { prefs?.edit()?.putBoolean(key, value)?.apply() }

    var tableIndex: Int
        get() = readInt("table", 0)
        set(v) = writeInt("table", v)

    var puckIndex: Int
        get() = readInt("puck", 0)
        set(v) = writeInt("puck", v)

    var paddle1Index: Int
        get() = readInt("paddle1", 0)
        set(v) = writeInt("paddle1", v)

    var paddle2Index: Int
        get() = readInt("paddle2", 1)
        set(v) = writeInt("paddle2", v)

    var aiLevel: Int
        get() = readInt("ai", 1)
        set(v) = writeInt("ai", v)

    var winScore: Int
        get() = readInt("win", 7)
        set(v) = writeInt("win", v)

    /** false = أفقي (الافتراضي)، true = عمودي */
    var vertical: Boolean
        get() = readBool("vertical", false)
        set(v) = writeBool("vertical", v)
}
