package com.example.airhockey

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Color

class Theme(
    val name: String,
    val color: Int
)

private fun theme(name: String, hex: String): Theme =
    Theme(name, Color.parseColor(hex))

object Themes {

    /*
     * الألوان الجديدة تُضاف في نهاية القوائم.
     * لا نغيّر ترتيب الألوان القديمة حتى تبقى فهارسها المحفوظة صحيحة.
     */
    private val extraColors = listOf(
        theme("عنابي", "#800020"),
        theme("زيتوني", "#808000"),
        theme("بترولي", "#005F73"),
        theme("نحاسي", "#B87333"),
        theme("كحلي", "#1A237E"),
        theme("بنفسجي داكن", "#6A1B9A"),
        theme("بيج", "#D7CCC8"),
        theme("مرجاني", "#FF7F50"),
        theme("زمردي", "#00A86B")
    )

    // ---------- ألوان اللوح ----------

    val tables = listOf(
        theme("أزرق", "#0F3D6E"),
        theme("أخضر", "#1B5E20"),
        theme("بنفسجي", "#4A148C"),
        theme("أحمر داكن", "#7F0000"),
        theme("رمادي", "#37474F"),
        theme("خشبي", "#6D4C41"),
        theme("وردي", "#C2185B")
    ) + extraColors

    // ---------- ألوان القرص ----------

    val pucks = listOf(
        theme("أسود", "#1A1A1A"),       // الفهرس 0
        theme("وردي", "#FF5CA8"),      // الفهرس 1
        theme("أبيض", "#FFFFFF"),      // الفهرس 2: الافتراضي
        theme("ذهبي", "#FFD54F"),
        theme("أخضر نيون", "#00E676"),
        theme("سماوي نيون", "#00E5FF")
    ) + extraColors

    // ---------- ألوان المضارب ----------

    val paddles = listOf(
        theme("أحمر", "#FF5252"),
        theme("أزرق", "#40C4FF"),
        theme("برتقالي", "#FF9100"),
        theme("أصفر", "#FFEA00"),
        theme("أبيض", "#FFFFFF"),
        theme("بنفسجي", "#B388FF"),
        theme("وردي", "#FF5CA8"),
        theme("أخضر", "#00C853")
    ) + extraColors

    // ---------- خيارات المباراة ----------

    val aiNames = listOf(
        "سهل",
        "متوسط",
        "صعب"
    )

    val winOptions = listOf(3, 5, 7, 10)

    val matchMinutes = listOf(5, 10, 15)

    val matchLabels = listOf(
        "5 دقائق",
        "10 دقائق",
        "15 دقيقة"
    )

    val sizeNames = listOf(
        "صغير",
        "عادي",
        "كبير",
        "كبير جداً"
    )

    val paddleRadii = listOf(
        38f,
        45f,
        54f,
        62f
    )

    val puckRadii = listOf(
        17f,
        22f,
        27f,
        32f
    )

    val endNames = listOf(
        "وقت إضافي",
        "تعادل"
    )
}

object Settings {

    private const val PREFS = "air_hockey_settings"

    // القيم الافتراضية الجديدة.
    private const val DEFAULT_AI = 0
    private const val DEFAULT_PUCK = 2

    /*
     * علامة لتطبيق السهل والأبيض مرة واحدة فقط.
     * لا نغيّر اسم هذا المفتاح في التحديثات اللاحقة
     * إلا إذا أردنا إعادة تطبيق هذه القيم مجدداً.
     */
    private const val EASY_WHITE_APPLIED =
        "easy_white_defaults_v1_applied"

    private var prefs: SharedPreferences? = null

    // ---------- الإعدادات الحالية ----------

    var table = 0

    // الأبيض موجود في الفهرس 2.
    var puck = DEFAULT_PUCK

    var paddle1 = 0
    var paddle2 = 1

    // 0 سهل، 1 متوسط، 2 صعب.
    var ai = DEFAULT_AI

    // الافتراضي: 7 أهداف.
    var winIdx = 2

    // الافتراضي: 5 دقائق.
    var timeIdx = 0

    var vertical = false

    // الحجم الافتراضي: عادي.
    var puckSize = 1
    var paddleSize = 1

    // 0 وقت إضافي، 1 تعادل.
    var endRule = 0

    // ---------- تحميل الإعدادات ----------

    fun init(ctx: Context) {
        val p = ctx.applicationContext.getSharedPreferences(
            PREFS,
            Context.MODE_PRIVATE
        )

        prefs = p

        /*
         * تطبيق الإعدادين المطلوبين مرة واحدة على النسخة المثبتة.
         * بقية الإعدادات المحفوظة لا تتغير.
         *
         * apply يحدّث القيم في الذاكرة مباشرة،
         * ثم يحفظها على التخزين بشكل غير متزامن.
         */
        if (!p.getBoolean(EASY_WHITE_APPLIED, false)) {
            p.edit()
                .putInt("ai", DEFAULT_AI)
                .putInt("puck", DEFAULT_PUCK)
                .putBoolean(EASY_WHITE_APPLIED, true)
                .apply()
        }

        table = p.getInt("table", 0)
            .coerceIn(0, Themes.tables.lastIndex)

        puck = p.getInt("puck", DEFAULT_PUCK)
            .coerceIn(0, Themes.pucks.lastIndex)

        paddle1 = p.getInt("paddle1", 0)
            .coerceIn(0, Themes.paddles.lastIndex)

        paddle2 = p.getInt("paddle2", 1)
            .coerceIn(0, Themes.paddles.lastIndex)

        ai = p.getInt("ai", DEFAULT_AI)
            .coerceIn(0, Themes.aiNames.lastIndex)

        winIdx = p.getInt("winIdx", 2)
            .coerceIn(0, Themes.winOptions.lastIndex)

        timeIdx = p.getInt("timeIdx", 0)
            .coerceIn(0, Themes.matchMinutes.lastIndex)

        vertical = p.getBoolean("vertical", false)

        puckSize = p.getInt("puckSize", 1)
            .coerceIn(0, Themes.sizeNames.lastIndex)

        paddleSize = p.getInt("paddleSize", 1)
            .coerceIn(0, Themes.sizeNames.lastIndex)

        endRule = p.getInt("endRule", 0)
            .coerceIn(0, Themes.endNames.lastIndex)
    }

    // ---------- حفظ اختيارات اللاعب ----------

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
