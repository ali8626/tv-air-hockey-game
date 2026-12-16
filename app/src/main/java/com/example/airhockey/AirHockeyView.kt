package com.example.airhockey

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF"English Language"
import android.graphics.Shader
import android.graphics.Typeface
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.media.ToneGenerator
import android.os.Build
import android.speech.tts.TextToSpeech
import android.util.Log
import android.view.KeyEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

enum class Screen {
    INTRO,
    LANGUAGE,
    MENU,
    SETTINGS,
    GAME,
    PAUSE
}

private enum class UiLanguage {
    ARABIC,
    ENGLISH
}

// ---------- أبعاد الواجهة ----------

private const val LW = 1920f
private const val LH = 1080f

private const val INTRO_TIME = 4.5f
private const val SKIP_AFTER = 0.5f

private const val DEAD = 0.15f
private const val NAV = 0.6f

private const val FRAME_NS = 16_666_667L
private const val USE_HARDWARE_CANVAS = true

// صور المضارب والقرص.
private const val SPRITE_SIZE = 256
private const val SPRITE_CENTER = 128f
private const val SPRITE_RADIUS = 96f

// خلفية شريط النتيجة.
private const val HUD_X = 160f
private const val HUD_WIDTH = 1600
private const val HUD_HEIGHT = 160

private val GOLD = Color.rgb(255, 213, 79)
private val CYAN = Color.rgb(0, 229, 255)
private val RED = Color.rgb(255, 82, 112)

/*
 * أسماء الألوان الشائعة.
 * اللون غير الموجود في القاموس يُعرض برمزه بدلاً من تخمين اسمه.
 */
private val EN_COLOR_NAMES = mapOf(
    "أبيض" to "White",
    "ابيض" to "White",
    "أسود" to "Black",
    "اسود" to "Black",
    "أحمر" to "Red",
    "احمر" to "Red",
    "أزرق" to "Blue",
    "ازرق" to "Blue",
    "أخضر" to "Green",
    "اخضر" to "Green",
    "أصفر" to "Yellow",
    "اصفر" to "Yellow",
    "برتقالي" to "Orange",
    "بنفسجي" to "Purple",
    "وردي" to "Pink",
    "زهري" to "Pink",
    "ذهبي" to "Gold",
    "فضي" to "Silver",
    "رمادي" to "Gray",
    "بني" to "Brown",
    "سماوي" to "Cyan",
    "فيروزي" to "Turquoise",
    "كحلي" to "Navy",
    "أزرق فاتح" to "Light blue",
    "أزرق داكن" to "Dark blue",
    "أزرق غامق" to "Dark blue",
    "أخضر فاتح" to "Light green",
    "أخضر داكن" to "Dark green",
    "أخضر غامق" to "Dark green",
    "رمادي فاتح" to "Light gray",
    "رمادي داكن" to "Dark gray",
    "رمادي غامق" to "Dark gray",
    "أحمر داكن" to "Dark red",
    "أحمر غامق" to "Dark red",
    "أزرق نيون" to "Neon blue",
    "أزرق نيوني" to "Neon blue",
    "أخضر نيون" to "Neon green",
    "أخضر نيوني" to "Neon green",
    "وردي نيون" to "Neon pink"
)

private fun wrap(v: Int, n: Int): Int =
    ((v % n) + n) % n

private fun shade(c: Int, f: Float): Int {
    val r = (Color.red(c) * f).coerceIn(0f, 255f).toInt()
    val g = (Color.green(c) * f).coerceIn(0f, 255f).toInt()
    val b = (Color.blue(c) * f).coerceIn(0f, 255f).toInt()

    return Color.argb(Color.alpha(c), r, g, b)
}

private fun withAlpha(c: Int, a: Float): Int =
    Color.argb(
        (a.coerceIn(0f, 1f) * 255).toInt(),
        Color.red(c),
        Color.green(c),
        Color.blue(c)
    )

/** تحويل إحداثيات اللوح إلى إحداثيات الشاشة. */
private class Layout(
    val left: Float,
    val top: Float,
    val s: Float,
    val vertical: Boolean
) {
    fun px(x: Float, y: Float): Float =
        if (vertical) left + y * s else left + x * s

    fun py(x: Float, y: Float): Float =
        if (vertical) top + x * s else top + y * s

    private fun rect(
        x0: Float,
        y0: Float,
        x1: Float,
        y1: Float
    ): RectF {
        val ax = px(x0, y0)
        val bx = px(x1, y1)
        val ay = py(x0, y0)
        val by = py(x1, y1)

        return RectF(
            min(ax, bx),
            min(ay, by),
            max(ax, bx),
            max(ay, by)
        )
    }

    val shadow = rect(-34f, -18f, W + 34f, H + 42f)
    val rim = rect(-28f, -28f, W + 28f, H + 28f)
    val board = rect(0f, 0f, W, H)

    val goals = arrayOf(
        rect(-18f, GOAL_TOP, 0f, GOAL_BOTTOM),
        rect(W, GOAL_TOP, W + 18f, GOAL_BOTTOM)
    )

    val goalGlows = arrayOf(
        RectF(goals[0]).apply { inset(-14f, -14f) },
        RectF(goals[1]).apply { inset(-14f, -14f) }
    )

    val centerX = px(W / 2, H / 2)
    val centerY = py(W / 2, H / 2)
}

private class PieceCache(val mallet: Boolean) {
    var color = 0
    var bitmap: Bitmap? = null
}

class AirHockeyView(
    context: Context,
    private val onExit: () -> Unit
) : SurfaceView(context), SurfaceHolder.Callback, Runnable {

    private val lock = Any()

    // ---------- اللغة ----------

    /*
     * حفظ اللغة مستقل عن Settings.kt،
     * لذلك لا يحتاج هذا التحديث إلى تعديل ملف الإعدادات.
     */
    private val languagePreferences =
        context.applicationContext.getSharedPreferences(
            "air_hockey_language",
            Context.MODE_PRIVATE
        )

    private var language =
        if (languagePreferences.getString("language", "ar") == "en") {
            UiLanguage.ENGLISH
        } else {
            UiLanguage.ARABIC
        }

    private var languageBackScreen = Screen.INTRO

    // ---------- أدوات الرسم ----------

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val logoPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    private val bitmapPaint = Paint(
        Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG
    ).apply {
        isDither = true
    }

    private val logoRect = RectF()
    private val arcRect = RectF()
    private val pieceDest = RectF()
    private val sceneDest = RectF(0f, 0f, LW, LH)

    private val hudDest = RectF(
        HUD_X,
        0f,
        HUD_X + HUD_WIDTH,
        HUD_HEIGHT.toFloat()
    )

    // ---------- تخطيطات ثابتة ----------

    private val horizontalGame = Layout(260f, 180f, 1.4f, false)
    private val verticalGame = Layout(708f, 180f, 0.84f, true)

    private val horizontalPreview = Layout(1120f, 360f, 0.6f, false)
    private val verticalPreview = Layout(1240f, 240f, 0.6f, true)

    // ---------- الصور المحفوظة ----------

    private var sceneBitmap: Bitmap? = null
    private var sceneTableColor = 0
    private var sceneVertical = false

    private val paddle1Cache = PieceCache(mallet = true)
    private val paddle2Cache = PieceCache(mallet = true)
    private val puckCache = PieceCache(mallet = false)

    private var hudBitmap: Bitmap? = null
    private var hudColor0 = 0
    private var hudColor1 = 0

    // ---------- حالة اللعبة ----------

    private var screen = Screen.INTRO
    private var introT = 0f
    private var uiTime = 0f
    private var goalBanner = 0f

    private var matchMode = Mode.VS_AI

    private var engine = Engine(
        Mode.VS_AI,
        AI_LEVELS[1],
        7,
        300f,
        false,
        22f,
        45f
    )

    private var secondConnected = false

    // ---------- تأكيد الخروج ----------

    private var exitDialogVisible = false
    private var exitYesSelected = false
    private var exitRequested = false

    private val exitPanel = RectF(480f, 300f, 1440f, 790f)
    private val exitShadow = RectF(494f, 316f, 1454f, 806f)

    private val exitNoButton = RectF(580f, 565f, 920f, 670f)
    private val exitYesButton = RectF(1000f, 565f, 1340f, 670f)

    private val exitPanelGradient = LinearGradient(
        480f,
        300f,
        1440f,
        790f,
        Color.rgb(27, 43, 68),
        Color.rgb(9, 16, 30),
        Shader.TileMode.CLAMP
    )

    // ---------- المدخلات ----------

    private val keyVec = Array(2) { FloatArray(2) }
    private val stickVec = Array(2) { FloatArray(2) }
    private val heldKeys = Array(2) { HashSet<Int>() }

    // منع تكرار إجراءات BACK وOK عند الضغط المطوّل.
    private val actionKeys = Array(2) { HashSet<Int>() }

    private val latchX = IntArray(2)
    private val latchY = IntArray(2)

    private val pendingSounds = ArrayList<Sfx>(8)

    // ---------- نصوص محفوظة ----------

    private var clockSeconds = -1
    private var clockText = "0:00"

    private var score0Value = -1
    private var score1Value = -1
    private var score0Text = "0"
    private var score1Text = "0"

    private var countdownValue = -1
    private var countdownText = ""

    private var requestedSurfaceWidth = 0
    private var requestedSurfaceHeight = 0
    private var canvasErrorLogged = false

    // ---------- قائمة اللغة ----------

    private val languageMenu = Menu(
        listOf(
            MenuItem(
                { "اللغة العربية" },
                { chooseLanguage(UiLanguage.ARABIC) }
            ),
            MenuItem(
                { "English — اللغة الإنجليزية" },
                { chooseLanguage(UiLanguage.ENGLISH) }
            )
        )
    )

    // ---------- القائمة الرئيسية ----------

    private val mainMenu = Menu(
        listOf(
            MenuItem(
                {
                    tr(
                        "اللعب ضد الذكاء الاصطناعي",
                        "Play against AI"
                    )
                },
                { startMatch(Mode.VS_AI) }
            ),

            MenuItem(
                { tr("اللعب مع الأصدقاء", "Play with friends") },
                { startMatch(Mode.VS_FRIEND) }
            ),

            MenuItem(
                { tr("الإعدادات", "Settings") },
                { screen = Screen.SETTINGS }
            ),

            MenuItem(
                { "اللغة / Language" },
                { openLanguageSelection(Screen.MENU) }
            ),

            MenuItem(
                { tr("خروج", "Exit") },
                { showExitConfirmation() }
            )
        )
    )

    // ---------- الإعدادات ----------

    private val settingsMenu = Menu(
        listOf(
            opt(
                { tr("لون اللوح", "Table color") },
                {
                    colorLabel(
                        Themes.tables[Settings.table].name,
                        Themes.tables[Settings.table].color
                    )
                }
            ) { d ->
                Settings.table = wrap(
                    Settings.table + d,
                    Themes.tables.size
                )
                Settings.save()
            },

            opt(
                { tr("لون القرص", "Puck color") },
                {
                    colorLabel(
                        Themes.pucks[Settings.puck].name,
                        Themes.pucks[Settings.puck].color
                    )
                }
            ) { d ->
                Settings.puck = wrap(
                    Settings.puck + d,
                    Themes.pucks.size
                )
                Settings.save()
            },

            opt(
                { tr("لون المضرب الأول", "Player 1 color") },
                {
                    colorLabel(
                        Themes.paddles[Settings.paddle1].name,
                        Themes.paddles[Settings.paddle1].color
                    )
                }
            ) { d ->
                Settings.paddle1 = wrap(
                    Settings.paddle1 + d,
                    Themes.paddles.size
                )
                Settings.save()
            },

            opt(
                { tr("لون المضرب الثاني", "Player 2 color") },
                {
                    colorLabel(
                        Themes.paddles[Settings.paddle2].name,
                        Themes.paddles[Settings.paddle2].color
                    )
                }
            ) { d ->
                Settings.paddle2 = wrap(
                    Settings.paddle2 + d,
                    Themes.paddles.size
                )
                Settings.save()
            },

            opt(
                { tr("حجم القرص", "Puck size") },
                {
                    sizeLabel(
                        Settings.puckSize,
                        Themes.puckRadii[Settings.puckSize]
                    )
                }
            ) { d ->
                Settings.puckSize = wrap(
                    Settings.puckSize + d,
                    Themes.sizeNames.size
                )
                Settings.save()
            },

            opt(
                { tr("حجم المضرب", "Paddle size") },
                {
                    sizeLabel(
                        Settings.paddleSize,
                        Themes.paddleRadii[Settings.paddleSize]
                    )
                }
            ) { d ->
                Settings.paddleSize = wrap(
                    Settings.paddleSize + d,
                    Themes.sizeNames.size
                )
                Settings.save()
            },

            opt(
                { tr("صعوبة الذكاء", "AI difficulty") },
                { difficultyLabel() }
            ) { d ->
                Settings.ai = wrap(
                    Settings.ai + d,
                    Themes.aiNames.size
                )
                Settings.save()
            },

            opt(
                { tr("اتجاه اللوح", "Table orientation") },
                {
                    if (Settings.vertical) {
                        tr("عمودي", "Vertical")
                    } else {
                        tr("أفقي", "Horizontal")
                    }
                }
            ) { _ ->
                Settings.vertical = !Settings.vertical
                Settings.save()
            },

            opt(
                { tr("الأهداف للفوز", "Goals to win") },
                { "${Themes.winOptions[Settings.winIdx]}" }
            ) { d ->
                Settings.winIdx = wrap(
                    Settings.winIdx + d,
                    Themes.winOptions.size
                )
                Settings.save()
            },

            opt(
                { tr("مدة المباراة", "Match duration") },
                { matchDurationLabel() }
            ) { d ->
                Settings.timeIdx = wrap(
                    Settings.timeIdx + d,
                    Themes.matchMinutes.size
                )
                Settings.save()
            },

            opt(
                { tr("نهاية الوقت", "Tie at time limit") },
                { endRuleLabel() }
            ) { d ->
                Settings.endRule = wrap(
                    Settings.endRule + d,
                    Themes.endNames.size
                )
                Settings.save()
            },

            MenuItem(
                { tr("رجوع", "Back") },
                { returnToMainMenu() }
            )
        )
    )

    // ---------- الإيقاف المؤقت ----------

    private val pauseMenu = Menu(
        listOf(
            MenuItem(
                { tr("متابعة اللعب", "Resume") },
                { resumeGame() }
            ),
            MenuItem(
                { tr("إعادة المباراة", "Restart match") },
                { startMatch(matchMode) }
            ),
            MenuItem(
                { tr("القائمة الرئيسية", "Main menu") },
                { returnToMainMenu() }
            )
        )
    )

    @Volatile
    private var running = false

    private var thread: Thread? = null

    init {
        holder.addCallback(this)
    }

    // ---------- ترجمة النصوص ----------

    private fun tr(arabic: String, english: String): String =
        if (language == UiLanguage.ARABIC) arabic else english

    private fun opt(
        label: () -> String,
        value: () -> String,
        change: (Int) -> Unit
    ): MenuItem =
        MenuItem(
            { "${label()}:   ‹ ${value()} ›" },
            { change(1) },
            change
        )

    private fun colorLabel(arabicName: String, color: Int): String {
        if (language == UiLanguage.ARABIC) {
            return arabicName
        }

        return EN_COLOR_NAMES[arabicName.trim()]
            ?: String.format(
                Locale.US,
                "Color #%06X",
                color and 0x00FFFFFF
            )
    }

    private fun numberLabel(value: Float): String {
        val integer = value.toInt()

        return if (integer.toFloat() == value) {
            integer.toString()
        } else {
            value.toString()
        }
    }

    private fun sizeLabel(index: Int, radius: Float): String {
        val arabicName = Themes.sizeNames[index]

        if (language == UiLanguage.ARABIC) {
            return arabicName
        }

        return when (arabicName.trim()) {
            "صغير", "صغيرة" -> "Small"
            "متوسط", "متوسطة" -> "Medium"
            "كبير", "كبيرة" -> "Large"

            "صغير جدا", "صغير جداً", "صغير جدًا" -> "Very small"
            "كبير جدا", "كبير جداً", "كبير جدًا" -> "Very large"

            else -> "Radius ${numberLabel(radius)}"
        }
    }

    private fun difficultyLabel(): String {
        if (language == UiLanguage.ARABIC) {
            return Themes.aiNames[Settings.ai]
        }

        return when (Settings.ai) {
            0 -> "Easy"
            1 -> "Medium"
            2 -> "Hard"
            else -> "Level ${Settings.ai + 1}"
        }
    }

    private fun matchDurationLabel(): String {
        if (language == UiLanguage.ARABIC) {
            return Themes.matchLabels[Settings.timeIdx]
        }

        val minutes = Themes.matchMinutes[Settings.timeIdx].toFloat()
        return "${numberLabel(minutes)} min"
    }

    private fun endRuleLabel(): String {
        if (language == UiLanguage.ARABIC) {
            return Themes.endNames[Settings.endRule]
        }

        // يتوافق مع endWithDraw في Engine.
        return if (Settings.endRule == 1) {
            "Draw"
        } else {
            "Overtime"
        }
    }

    private fun openLanguageSelection(backScreen: Screen) {
        languageBackScreen = backScreen

        languageMenu.sel =
            if (language == UiLanguage.ARABIC) 0 else 1

        clearInputs()
        screen = Screen.LANGUAGE
    }

    private fun chooseLanguage(selected: UiLanguage) {
        language = selected

        languagePreferences.edit()
            .putString(
                "language",
                if (selected == UiLanguage.ARABIC) "ar" else "en"
            )
            .apply()

        resetHudText()
        clearInputs()

        mainMenu.sel = 0
        screen = Screen.MENU
    }

    private fun closeLanguageSelection() {
        clearInputs()
        screen = languageBackScreen
    }

    // ---------- دورة الحياة ----------

    override fun onSizeChanged(
        w: Int,
        h: Int,
        oldw: Int,
        oldh: Int
    ) {
        super.onSizeChanged(w, h, oldw, oldh)

        if (w <= 0 || h <= 0) return

        val factor = min(
            1f,
            min(LW / w.toFloat(), LH / h.toFloat())
        )

        val renderWidth = max(1, (w * factor).toInt())
        val renderHeight = max(1, (h * factor).toInt())

        if (
            renderWidth != requestedSurfaceWidth ||
            renderHeight != requestedSurfaceHeight
        ) {
            requestedSurfaceWidth = renderWidth
            requestedSurfaceHeight = renderHeight

            holder.setFixedSize(renderWidth, renderHeight)
        }
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        if (running) return

        canvasErrorLogged = false
        running = true

        thread = Thread(this, "AirHockeyLoop").also {
            it.start()
        }
    }

    override fun surfaceChanged(
        holder: SurfaceHolder,
        format: Int,
        width: Int,
        height: Int
    ) {
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        running = false

        val worker = thread
        var interrupted = false

        if (worker != null && worker !== Thread.currentThread()) {
            while (worker.isAlive) {
                try {
                    worker.join()
                } catch (_: InterruptedException) {
                    interrupted = true
                }
            }
        }

        thread = null

        synchronized(lock) {
            clearGraphicsCaches()
            clearInputs(resetActionKeys = true)
        }

        if (interrupted) {
            Thread.currentThread().interrupt()
        }
    }

    override fun run() {
        var soundBank: SoundBank? = null

        try {
            val audio = SoundBank(context.applicationContext)
            soundBank = audio

            var last = System.nanoTime()

            while (running) {
                val frameStart = System.nanoTime()

                val dt = min(
                    0.05f,
                    (frameStart - last) / 1_000_000_000f
                )

                last = frameStart
                pendingSounds.clear()

                synchronized(lock) {
                    update(dt)
                }

                for (i in pendingSounds.indices) {
                    audio.play(pendingSounds[i])
                }
                pendingSounds.clear()

                draw()

                val remaining =
                    FRAME_NS - (System.nanoTime() - frameStart)

                if (remaining > 0L) {
                    Thread.sleep(
                        remaining / 1_000_000L,
                        (remaining % 1_000_000L).toInt()
                    )
                }
            }
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        } finally {
            soundBank?.release()
            running = false
        }
    }

    private fun clearGraphicsCaches() {
        sceneBitmap = null
        hudBitmap = null

        paddle1Cache.bitmap = null
        paddle2Cache.bitmap = null
        puckCache.bitmap = null
    }

    private fun resetHudText() {
        clockSeconds = -1
        score0Value = -1
        score1Value = -1
        countdownValue = -1
    }

    private fun clearInputs(resetActionKeys: Boolean = false) {
        for (i in 0..1) {
            heldKeys[i].clear()

            keyVec[i][0] = 0f
            keyVec[i][1] = 0f

            stickVec[i][0] = 0f
            stickVec[i][1] = 0f

            latchX[i] = 0
            latchY[i] = 0

            engine.setInput(i, 0f, 0f)

            if (resetActionKeys) {
                actionKeys[i].clear()
            }
        }
    }

    // ---------- استقبال الأزرار ----------

    fun onKey(keyCode: Int, down: Boolean, player: Int) {
        synchronized(lock) {
            val p = player.coerceIn(0, 1)

            if (p == 1) {
                secondConnected = true
            }

            if (isDir(keyCode)) {
                if (down) {
                    heldKeys[p].add(keyCode)
                } else {
                    heldKeys[p].remove(keyCode)
                }

                val h = heldKeys[p]

                keyVec[p][0] = (
                    (if (h.contains(KeyEvent.KEYCODE_DPAD_RIGHT)) 1 else 0) -
                        (if (h.contains(KeyEvent.KEYCODE_DPAD_LEFT)) 1 else 0)
                    ).toFloat()

                keyVec[p][1] = (
                    (if (h.contains(KeyEvent.KEYCODE_DPAD_DOWN)) 1 else 0) -
                        (if (h.contains(KeyEvent.KEYCODE_DPAD_UP)) 1 else 0)
                    ).toFloat()

                if (down) {
                    handleDown(keyCode)
                }
            } else {
                if (down) {
                    if (actionKeys[p].add(keyCode)) {
                        handleDown(keyCode)
                    }
                } else {
                    actionKeys[p].remove(keyCode)
                }
            }

            // إصلاح استنتاج نوع آخر تعبير داخل synchronized.
            Unit
        }
    }

    fun setStick(player: Int, x: Float, y: Float) {
        synchronized(lock) {
            val p = player.coerceIn(0, 1)

            if (p == 1) {
                secondConnected = true
            }

            stickVec[p][0] = if (abs(x) < DEAD) 0f else x
            stickVec[p][1] = if (abs(y) < DEAD) 0f else y

            val vy = when {
                y < -NAV -> -1
                y > NAV -> 1
                else -> 0
            }

            if (vy != 0 && vy != latchY[p]) {
                handleDown(
                    if (vy < 0) {
                        KeyEvent.KEYCODE_DPAD_UP
                    } else {
                        KeyEvent.KEYCODE_DPAD_DOWN
                    }
                )
            }
            latchY[p] = vy

            val vx = when {
                x < -NAV -> -1
                x > NAV -> 1
                else -> 0
            }

            if (vx != 0 && vx != latchX[p]) {
                handleDown(
                    if (vx < 0) {
                        KeyEvent.KEYCODE_DPAD_LEFT
                    } else {
                        KeyEvent.KEYCODE_DPAD_RIGHT
                    }
                )
            }
            latchX[p] = vx
        }
    }

    private fun isDir(k: Int): Boolean =
        k in KeyEvent.KEYCODE_DPAD_UP..KeyEvent.KEYCODE_DPAD_RIGHT

    private fun isBack(k: Int): Boolean =
        k == KeyEvent.KEYCODE_BACK ||
            k == KeyEvent.KEYCODE_BUTTON_B

    private fun isOk(k: Int): Boolean =
        k == KeyEvent.KEYCODE_DPAD_CENTER ||
            k == KeyEvent.KEYCODE_ENTER ||
            k == KeyEvent.KEYCODE_BUTTON_A

    private fun handleDown(k: Int) {
        if (exitDialogVisible) {
            exitDialogKey(k)
            return
        }

        when (screen) {
            Screen.INTRO -> {
                if (
                    isBack(k) ||
                    (isOk(k) && introT >= SKIP_AFTER)
                ) {
                    openLanguageSelection(Screen.INTRO)
                }
            }

            Screen.LANGUAGE -> {
                if (isBack(k)) {
                    closeLanguageSelection()
                } else {
                    menuKey(languageMenu, k)
                }
            }

            Screen.MENU -> {
                if (isBack(k)) {
                    showExitConfirmation()
                } else {
                    menuKey(mainMenu, k)
                }
            }

            Screen.SETTINGS -> {
                if (isBack(k)) {
                    returnToMainMenu()
                } else {
                    menuKey(settingsMenu, k)
                }
            }

            Screen.GAME -> {
                gameKey(k)
            }

            Screen.PAUSE -> {
                if (isBack(k)) {
                    resumeGame()
                } else {
                    menuKey(pauseMenu, k)
                }
            }
        }
    }

    private fun menuKey(m: Menu, k: Int) {
        when (k) {
            KeyEvent.KEYCODE_DPAD_UP -> m.move(-1)
            KeyEvent.KEYCODE_DPAD_DOWN -> m.move(1)
            KeyEvent.KEYCODE_DPAD_LEFT -> m.change(-1)
            KeyEvent.KEYCODE_DPAD_RIGHT -> m.change(1)

            else -> {
                if (isOk(k)) {
                    m.activate()
                }
            }
        }
    }

    private fun gameKey(k: Int) {
        if (engine.over) {
            if (isOk(k)) {
                startMatch(matchMode)
            } else if (isBack(k)) {
                returnToMainMenu()
            }
            return
        }

        if (
            isBack(k) ||
            k == KeyEvent.KEYCODE_BUTTON_START ||
            k == KeyEvent.KEYCODE_MENU
        ) {
            pauseGame()
        }
    }

    // ---------- التنقل ----------

    private fun pauseGame() {
        clearInputs()
        pauseMenu.sel = 0
        screen = Screen.PAUSE
    }

    private fun resumeGame() {
        clearInputs()
        screen = Screen.GAME
    }

    private fun returnToMainMenu() {
        clearInputs()

        exitDialogVisible = false
        exitYesSelected = false
        exitRequested = false

        screen = Screen.MENU
    }

    // ---------- تأكيد الخروج ----------

    private fun showExitConfirmation() {
        if (screen != Screen.MENU || exitDialogVisible) return

        exitYesSelected = false
        exitRequested = false
        exitDialogVisible = true

        clearInputs()
    }

    private fun cancelExitConfirmation() {
        if (exitRequested) return

        exitDialogVisible = false
        exitYesSelected = false

        clearInputs()
    }

    private fun exitDialogKey(k: Int) {
        if (exitRequested) return

        when {
            isBack(k) -> {
                cancelExitConfirmation()
            }

            k == KeyEvent.KEYCODE_DPAD_LEFT ||
                k == KeyEvent.KEYCODE_DPAD_UP -> {
                exitYesSelected = false
            }

            k == KeyEvent.KEYCODE_DPAD_RIGHT ||
                k == KeyEvent.KEYCODE_DPAD_DOWN -> {
                exitYesSelected = true
            }

            isOk(k) -> {
                if (exitYesSelected) {
                    exitRequested = true
                    clearInputs()

                    post {
                        onExit()
                    }
                } else {
                    cancelExitConfirmation()
                }
            }
        }
    }

    // ---------- بدء المباراة والمنطق ----------

    private fun startMatch(mode: Mode) {
        matchMode = mode

        engine = Engine(
            mode,
            AI_LEVELS[Settings.ai],
            Themes.winOptions[Settings.winIdx],
            Themes.matchMinutes[Settings.timeIdx] * 60f,
            Settings.endRule == 1,
            Themes.puckRadii[Settings.puckSize],
            Themes.paddleRadii[Settings.paddleSize]
        )

        clearInputs()
        resetHudText()

        goalBanner = 0f

        exitDialogVisible = false
        exitYesSelected = false
        exitRequested = false

        screen = Screen.GAME
    }

    private fun update(dt: Float) {
        uiTime += dt

        if (exitDialogVisible) return

        if (goalBanner > 0f) {
            goalBanner = (goalBanner - dt).coerceAtLeast(0f)
        }

        when (screen) {
            Screen.INTRO -> {
                /*
                 * تنتهي حركة المقدمة، لكن نبقى في الشاشة
                 * حتى يضغط المستخدم OK للمتابعة إلى اللغة.
                 */
                introT = min(INTRO_TIME, introT + dt)
            }

            Screen.GAME -> {
                val e = engine

                if (
                    !e.started &&
                    (matchMode == Mode.VS_AI || secondConnected)
                ) {
                    e.begin()
                }

                for (i in 0..1) {
                    if (i == 1 && matchMode == Mode.VS_AI) {
                        continue
                    }

                    val sx = (
                        keyVec[i][0] + stickVec[i][0]
                        ).coerceIn(-1f, 1f)

                    val sy = (
                        keyVec[i][1] + stickVec[i][1]
                        ).coerceIn(-1f, 1f)

                    if (Settings.vertical) {
                        e.setInput(i, sy, sx)
                    } else {
                        e.setInput(i, sx, sy)
                    }
                }

                e.update(dt)

                for (i in e.sounds.indices) {
                    val sound = e.sounds[i]
                    pendingSounds.add(sound)

                    if (sound == Sfx.GOAL) {
                        goalBanner = 1.6f
                    }
                }

                e.sounds.clear()
            }

            else -> {}
        }
    }

    // ---------- الرسم ----------

    private fun acquireCanvas(): Canvas? {
        if (!running || !holder.surface.isValid) return null

        return try {
            if (
                USE_HARDWARE_CANVAS &&
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
            ) {
                holder.lockHardwareCanvas()
            } else {
                holder.lockCanvas()
            }
        } catch (e: RuntimeException) {
            if (running && !canvasErrorLogged) {
                canvasErrorLogged = true

                Log.w(
                    "AirHockeyRender",
                    "Unable to acquire drawing surface",
                    e
                )
            }

            null
        }
    }

    private fun draw() {
        val c = acquireCanvas() ?: return

        try {
            synchronized(lock) {
                render(c)
            }
        } finally {
            holder.unlockCanvasAndPost(c)
        }
    }

    private fun render(c: Canvas) {
        c.drawColor(Color.BLACK)

        val k = min(c.width / LW, c.height / LH)
        val save = c.save()

        c.translate(
            (c.width - LW * k) / 2f,
            (c.height - LH * k) / 2f
        )
        c.scale(k, k)
        c.clipRect(0f, 0f, LW, LH)

        when (screen) {
            Screen.INTRO -> {
                drawIntro(c)
            }

            Screen.LANGUAGE -> {
                drawLanguageSelection(c)
            }

            Screen.MENU -> {
                drawBackground(c)
                drawModernLogo(c, LW / 2, 235f, 0.95f, 1f, uiTime)
                mainMenu.draw(c, LW / 2, 500f, 90f)
            }

            Screen.SETTINGS -> {
                drawBackground(c)

                text(
                    c,
                    tr("الإعدادات", "Settings"),
                    LW / 2,
                    120f,
                    80f,
                    Color.WHITE
                )

                settingsMenu.draw(c, 600f, 205f, 66f)
                drawPreview(c)
            }

            Screen.GAME -> {
                drawGame(c)
            }

            Screen.PAUSE -> {
                drawGame(c)
                dim(c, 170)

                text(
                    c,
                    tr("متوقفة مؤقتاً", "Paused"),
                    LW / 2,
                    360f,
                    96f,
                    Color.WHITE
                )

                pauseMenu.draw(c, LW / 2, 470f, 100f)
            }
        }

        if (exitDialogVisible) {
            drawExitDialog(c)
        }

        c.restoreToCount(save)
    }

    // ---------- أدوات الرسم والنص ----------

    private fun drawBackground(c: Canvas) {
        paint.shader = null
        paint.style = Paint.Style.FILL

        paint.color = Color.rgb(8, 13, 26)
        c.drawRect(0f, 0f, LW, LH, paint)

        paint.color = Color.argb(18, 0, 229, 255)
        c.drawCircle(240f, 920f, 520f, paint)

        paint.color = Color.argb(16, 255, 46, 99)
        c.drawCircle(1680f, 160f, 520f, paint)
    }

    private fun dim(c: Canvas, alpha: Int) {
        paint.shader = null
        paint.style = Paint.Style.FILL
        paint.color = Color.argb(alpha, 0, 0, 0)

        c.drawRect(0f, 0f, LW, LH, paint)
    }

    private fun text(
        c: Canvas,
        s: String,
        x: Float,
        y: Float,
        size: Float,
        color: Int,
        bold: Boolean = true
    ) {
        paint.shader = null
        paint.style = Paint.Style.FILL
        paint.color = color
        paint.textSize = size
        paint.textAlign = Paint.Align.CENTER

        paint.typeface = if (bold) {
            Typeface.DEFAULT_BOLD
        } else {
            Typeface.DEFAULT
        }

        c.drawText(s, x, y, paint)
    }

    private fun textAligned(
        c: Canvas,
        s: String,
        x: Float,
        cy: Float,
        size: Float,
        color: Int,
        align: Paint.Align = Paint.Align.CENTER,
        bold: Boolean = true
    ) {
        paint.shader = null
        paint.style = Paint.Style.FILL
        paint.color = color
        paint.textSize = size
        paint.textAlign = align

        paint.typeface = if (bold) {
            Typeface.DEFAULT_BOLD
        } else {
            Typeface.DEFAULT
        }

        val baseline = cy - (paint.ascent() + paint.descent()) / 2f
        c.drawText(s, x, baseline, paint)
    }

    // ---------- شاشة اختيار اللغة ----------

    private fun drawLanguageSelection(c: Canvas) {
        drawBackground(c)

        text(
            c,
            "اختر اللغة",
            LW / 2,
            300f,
            78f,
            Color.WHITE
        )

        text(
            c,
            "Choose your language",
            LW / 2,
            375f,
            46f,
            Color.rgb(190, 215, 240),
            false
        )

        // العربية أولاً، والإنجليزية أسفلها.
        languageMenu.draw(c, LW / 2, 540f, 125f)

        text(
            c,
            "استخدم الأعلى والأسفل للاختيار ثم اضغط OK",
            LW / 2,
            870f,
            34f,
            Color.rgb(175, 195, 220),
            false
        )

        text(
            c,
            "Use UP / DOWN to select, then press OK",
            LW / 2,
            925f,
            32f,
            Color.rgb(175, 195, 220),
            false
        )
    }

    // ---------- نافذة الخروج ----------

    private fun drawExitDialog(c: Canvas) {
        dim(c, 190)

        paint.shader = null
        paint.style = Paint.Style.FILL
        paint.color = Color.argb(120, 0, 0, 0)
        c.drawRoundRect(exitShadow, 36f, 36f, paint)

        paint.color = Color.WHITE
        paint.shader = exitPanelGradient
        c.drawRoundRect(exitPanel, 36f, 36f, paint)
        paint.shader = null

        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 3f
        paint.color = Color.argb(150, 0, 229, 255)
        c.drawRoundRect(exitPanel, 36f, 36f, paint)

        paint.style = Paint.Style.FILL
        paint.color = GOLD

        c.drawRoundRect(
            890f, 335f, 1030f, 342f,
            3.5f, 3.5f, paint
        )

        textAligned(
            c,
            tr("هل تريد الخروج؟", "Exit the game?"),
            LW / 2,
            420f,
            68f,
            Color.WHITE
        )

        textAligned(
            c,
            tr(
                "اختر نعم لإغلاق اللعبة أو لا للبقاء",
                "Choose Yes to exit or No to stay"
            ),
            LW / 2,
            495f,
            34f,
            Color.rgb(195, 210, 232),
            bold = false
        )

        drawExitButton(
            c,
            exitNoButton,
            tr("لا", "No"),
            selected = !exitYesSelected,
            accent = CYAN
        )

        drawExitButton(
            c,
            exitYesButton,
            tr("نعم", "Yes"),
            selected = exitYesSelected,
            accent = RED
        )

        textAligned(
            c,
            tr(
                "يمين / يسار للاختيار   •   OK للتأكيد   •   BACK للرجوع",
                "Left / Right: Select   •   OK: Confirm   •   BACK: Cancel"
            ),
            LW / 2,
            735f,
            27f,
            Color.rgb(165, 183, 208),
            bold = false
        )
    }

    private fun drawExitButton(
        c: Canvas,
        rect: RectF,
        label: String,
        selected: Boolean,
        accent: Int
    ) {
        paint.shader = null
        paint.style = Paint.Style.FILL

        paint.color = if (selected) {
            accent
        } else {
            Color.rgb(30, 44, 64)
        }

        c.drawRoundRect(rect, 22f, 22f, paint)

        paint.style = Paint.Style.STROKE
        paint.strokeWidth = if (selected) 4f else 2f

        paint.color = if (selected) {
            Color.WHITE
        } else {
            Color.argb(95, 190, 210, 235)
        }

        c.drawRoundRect(rect, 22f, 22f, paint)

        textAligned(
            c,
            label,
            rect.centerX(),
            rect.centerY(),
            54f,
            if (selected) Color.rgb(8, 15, 28) else Color.WHITE
        )
    }

    // ---------- خلفية المباراة المحفوظة ----------

    private fun gameLayout(): Layout =
        if (Settings.vertical) verticalGame else horizontalGame

    private fun getGameScene(layout: Layout): Bitmap {
        val tableColor = Themes.tables[Settings.table].color
        val cached = sceneBitmap

        if (
            cached != null &&
            sceneTableColor == tableColor &&
            sceneVertical == layout.vertical
        ) {
            return cached
        }

        val bmp = Bitmap.createBitmap(
            LW.toInt(),
            LH.toInt(),
            Bitmap.Config.ARGB_8888
        )
        bmp.density = Bitmap.DENSITY_NONE

        val offscreen = Canvas(bmp)

        drawWoodFloor(offscreen)
        drawBoardBase(offscreen, layout, tableColor)

        sceneBitmap = bmp
        sceneTableColor = tableColor
        sceneVertical = layout.vertical

        return bmp
    }

    private fun drawWoodFloor(c: Canvas) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val rnd = Random(11)

        val tones = intArrayOf(
            Color.rgb(176, 122, 70),
            Color.rgb(188, 134, 82),
            Color.rgb(166, 111, 60),
            Color.rgb(182, 128, 76),
            Color.rgb(170, 116, 64)
        )

        val plankH = 54f
        val plankW = 260f

        var row = 0
        var y = 0f

        while (y < LH) {
            var x = -((row * 97) % 260).toFloat()

            while (x < LW) {
                p.style = Paint.Style.FILL
                p.color = tones[rnd.nextInt(tones.size)]
                c.drawRect(x, y, x + plankW, y + plankH, p)

                p.style = Paint.Style.STROKE
                p.strokeWidth = 2f
                p.color = Color.argb(50, 70, 40, 18)

                repeat(3) {
                    val gy =
                        y + 10f + rnd.nextFloat() * (plankH - 20f)

                    c.drawLine(
                        x + 14f,
                        gy,
                        x + plankW - 14f,
                        gy + (rnd.nextFloat() - 0.5f) * 3f,
                        p
                    )
                }

                p.strokeWidth = 3f
                p.color = Color.argb(210, 74, 46, 24)
                c.drawRect(x, y, x + plankW, y + plankH, p)

                x += plankW
            }

            y += plankH
            row++
        }

        p.style = Paint.Style.FILL
        p.color = Color.WHITE

        p.shader = RadialGradient(
            LW / 2,
            -120f,
            1400f,
            intArrayOf(
                Color.argb(95, 255, 246, 220),
                Color.argb(0, 255, 246, 220)
            ),
            null,
            Shader.TileMode.CLAMP
        )
        c.drawRect(0f, 0f, LW, LH, p)

        p.shader = RadialGradient(
            LW / 2,
            LH / 2,
            1250f,
            intArrayOf(
                Color.argb(0, 0, 0, 0),
                Color.argb(180, 0, 0, 0)
            ),
            floatArrayOf(0.4f, 1f),
            Shader.TileMode.CLAMP
        )
        c.drawRect(0f, 0f, LW, LH, p)

        p.shader = null
    }

    private fun drawBoardBase(c: Canvas, l: Layout, table: Int) {
        paint.shader = null
        paint.style = Paint.Style.FILL

        paint.color = Color.argb(120, 0, 0, 0)
        c.drawRoundRect(l.shadow, 44f, 44f, paint)

        paint.color = shade(table, 0.55f)
        c.drawRoundRect(l.rim, 36f, 36f, paint)

        paint.color = table
        c.drawRoundRect(l.board, 22f, 22f, paint)

        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 4f
        paint.color = Color.argb(170, 255, 255, 255)

        c.drawRoundRect(l.board, 22f, 22f, paint)

        c.drawLine(
            l.px(W / 2, 0f),
            l.py(W / 2, 0f),
            l.px(W / 2, H),
            l.py(W / 2, H),
            paint
        )

        c.drawCircle(
            l.centerX,
            l.centerY,
            110f * l.s,
            paint
        )

        paint.style = Paint.Style.FILL

        c.drawCircle(
            l.centerX,
            l.centerY,
            7f * l.s,
            paint
        )

        paint.color = Color.rgb(15, 15, 20)
        c.drawRect(l.goals[0], paint)
        c.drawRect(l.goals[1], paint)
    }

    private fun drawGoalFlash(c: Canvas, l: Layout, side: Int) {
        if (side !in 0..1) return

        paint.shader = null
        paint.style = Paint.Style.FILL

        paint.color = Color.argb(110, 255, 214, 0)
        c.drawRect(l.goalGlows[side], paint)

        paint.color = Color.rgb(255, 214, 0)
        c.drawRect(l.goals[side], paint)
    }

    // ---------- شريط الأسماء والنتيجة والتوقيت ----------

    private fun getHudBackground(): Bitmap {
        val color0 = Themes.paddles[Settings.paddle1].color
        val color1 = Themes.paddles[Settings.paddle2].color
        val cached = hudBitmap

        if (
            cached != null &&
            hudColor0 == color0 &&
            hudColor1 == color1
        ) {
            return cached
        }

        val bmp = Bitmap.createBitmap(
            HUD_WIDTH,
            HUD_HEIGHT,
            Bitmap.Config.ARGB_8888
        )
        bmp.density = Bitmap.DENSITY_NONE

        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)

        c.translate(-HUD_X, 0f)

        val panel = RectF(180f, 24f, 1740f, 140f)
        val shadow = RectF(186f, 34f, 1746f, 150f)
        val clockPanel = RectF(830f, 24f, 1090f, 140f)

        p.color = Color.argb(115, 0, 0, 0)
        c.drawRoundRect(shadow, 30f, 30f, p)

        p.color = Color.WHITE
        p.shader = LinearGradient(
            0f,
            panel.top,
            0f,
            panel.bottom,
            Color.rgb(28, 43, 66),
            Color.rgb(9, 17, 31),
            Shader.TileMode.CLAMP
        )
        c.drawRoundRect(panel, 30f, 30f, p)

        val clip = Path().apply {
            addRoundRect(panel, 30f, 30f, Path.Direction.CW)
        }

        val save = c.save()
        c.clipPath(clip)

        p.shader = LinearGradient(
            panel.left,
            0f,
            830f,
            0f,
            withAlpha(color0, 0.40f),
            withAlpha(color0, 0f),
            Shader.TileMode.CLAMP
        )
        c.drawRect(180f, 24f, 830f, 140f, p)

        p.shader = LinearGradient(
            1090f,
            0f,
            panel.right,
            0f,
            withAlpha(color1, 0f),
            withAlpha(color1, 0.40f),
            Shader.TileMode.CLAMP
        )
        c.drawRect(1090f, 24f, 1740f, 140f, p)

        c.restoreToCount(save)
        p.shader = null

        p.color = Color.argb(85, 0, 0, 0)

        c.drawRoundRect(
            700f, 40f, 810f, 124f,
            18f, 18f, p
        )
        c.drawRoundRect(
            1110f, 40f, 1220f, 124f,
            18f, 18f, p
        )

        p.color = Color.WHITE
        p.shader = LinearGradient(
            0f,
            24f,
            0f,
            140f,
            Color.rgb(32, 49, 75),
            Color.rgb(12, 22, 39),
            Shader.TileMode.CLAMP
        )
        c.drawRoundRect(clockPanel, 22f, 22f, p)
        p.shader = null

        p.style = Paint.Style.STROKE
        p.strokeWidth = 2f
        p.color = Color.argb(100, 190, 220, 255)

        c.drawLine(830f, 46f, 830f, 118f, p)
        c.drawLine(1090f, 46f, 1090f, 118f, p)

        p.color = Color.argb(110, 205, 226, 255)
        c.drawRoundRect(panel, 30f, 30f, p)

        p.strokeWidth = 3f
        p.strokeCap = Paint.Cap.ROUND

        p.color = withAlpha(color0, 0.85f)
        c.drawLine(270f, 128f, 675f, 128f, p)

        p.color = withAlpha(color1, 0.85f)
        c.drawLine(1245f, 128f, 1650f, 128f, p)

        p.style = Paint.Style.FILL

        p.color = withAlpha(color0, 0.22f)
        c.drawCircle(232f, 82f, 23f, p)
        p.color = color0
        c.drawCircle(232f, 82f, 12f, p)

        p.color = withAlpha(color1, 0.22f)
        c.drawCircle(1688f, 82f, 23f, p)
        p.color = color1
        c.drawCircle(1688f, 82f, 12f, p)

        p.color = GOLD
        c.drawRoundRect(
            920f, 25f, 1000f, 29f,
            2f, 2f, p
        )

        hudBitmap = bmp
        hudColor0 = color0
        hudColor1 = color1

        return bmp
    }

    // ---------- صور المضارب والقرص ----------

    private fun pieceBitmap(cache: PieceCache, color: Int): Bitmap {
        val cached = cache.bitmap

        if (cached != null && cache.color == color) {
            return cached
        }

        val bmp = Bitmap.createBitmap(
            SPRITE_SIZE,
            SPRITE_SIZE,
            Bitmap.Config.ARGB_8888
        )
        bmp.density = Bitmap.DENSITY_NONE

        val offscreen = Canvas(bmp)

        if (cache.mallet) {
            paintMallet(
                offscreen,
                SPRITE_CENTER,
                SPRITE_CENTER,
                SPRITE_RADIUS,
                color
            )
        } else {
            paintPuck(
                offscreen,
                SPRITE_CENTER,
                SPRITE_CENTER,
                SPRITE_RADIUS,
                color
            )
        }

        cache.bitmap = bmp
        cache.color = color

        return bmp
    }

    private fun drawPiece(
        c: Canvas,
        cache: PieceCache,
        cx: Float,
        cy: Float,
        r: Float,
        color: Int
    ) {
        if (r <= 0f) return

        val bmp = pieceBitmap(cache, color)
        val halfSize = SPRITE_CENTER * (r / SPRITE_RADIUS)

        pieceDest.set(
            cx - halfSize,
            cy - halfSize,
            cx + halfSize,
            cy + halfSize
        )

        c.drawBitmap(bmp, null, pieceDest, bitmapPaint)
    }

    private fun paintPuck(
        c: Canvas,
        cx: Float,
        cy: Float,
        r: Float,
        base: Int
    ) {
        paint.shader = null
        paint.style = Paint.Style.FILL

        paint.color = Color.argb(110, 0, 0, 0)
        c.drawCircle(
            cx + r * 0.14f,
            cy + r * 0.22f,
            r * 1.02f,
            paint
        )

        paint.color = shade(base, 0.45f)
        c.drawCircle(cx, cy + r * 0.14f, r, paint)

        paint.color = Color.WHITE
        paint.shader = RadialGradient(
            cx - r * 0.3f,
            cy - r * 0.35f,
            r * 1.5f,
            intArrayOf(
                shade(base, 1.3f),
                base,
                shade(base, 0.78f)
            ),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP
        )
        c.drawCircle(cx, cy, r, paint)
        paint.shader = null

        paint.style = Paint.Style.STROKE
        paint.strokeWidth = max(1.5f, r * 0.09f)
        paint.color = shade(base, 0.7f)
        c.drawCircle(cx, cy, r * 0.86f, paint)

        paint.style = Paint.Style.FILL
        paint.color = shade(base, 1.12f)
        c.drawCircle(cx, cy, r * 0.36f, paint)

        paint.style = Paint.Style.STROKE
        paint.strokeWidth = max(1f, r * 0.05f)
        paint.color = shade(base, 0.72f)
        c.drawCircle(cx, cy, r * 0.36f, paint)

        paint.strokeWidth = max(2f, r * 0.1f)
        paint.color = Color.argb(120, 255, 255, 255)

        arcRect.set(
            cx - r * 0.8f,
            cy - r * 0.8f,
            cx + r * 0.8f,
            cy + r * 0.8f
        )
        c.drawArc(arcRect, 200f, 55f, false, paint)

        paint.style = Paint.Style.FILL
    }

    private fun paintMallet(
        c: Canvas,
        cx: Float,
        cy: Float,
        r: Float,
        base: Int
    ) {
        paint.shader = null
        paint.style = Paint.Style.FILL

        paint.color = Color.argb(130, 0, 0, 0)
        c.drawCircle(
            cx + r * 0.1f,
            cy + r * 0.18f,
            r * 1.04f,
            paint
        )

        paint.color = Color.WHITE
        paint.shader = RadialGradient(
            cx - r * 0.25f,
            cy - r * 0.3f,
            r * 1.5f,
            intArrayOf(
                shade(base, 1.25f),
                base,
                shade(base, 0.7f)
            ),
            floatArrayOf(0f, 0.6f, 1f),
            Shader.TileMode.CLAMP
        )
        c.drawCircle(cx, cy, r, paint)

        paint.shader = RadialGradient(
            cx,
            cy,
            r * 0.8f,
            intArrayOf(
                shade(base, 0.85f),
                shade(base, 0.55f)
            ),
            null,
            Shader.TileMode.CLAMP
        )
        c.drawCircle(cx, cy, r * 0.8f, paint)

        paint.shader = RadialGradient(
            cx - r * 0.18f,
            cy - r * 0.22f,
            r * 0.5f,
            intArrayOf(
                shade(base, 1.4f),
                base,
                shade(base, 0.55f)
            ),
            floatArrayOf(0f, 0.6f, 1f),
            Shader.TileMode.CLAMP
        )
        c.drawCircle(cx, cy, r * 0.42f, paint)
        paint.shader = null

        paint.color = Color.argb(150, 255, 255, 255)
        c.drawCircle(
            cx - r * 0.16f,
            cy - r * 0.2f,
            r * 0.1f,
            paint
        )

        paint.style = Paint.Style.STROKE
        paint.strokeWidth = max(1f, r * 0.03f)
        paint.color = shade(base, 0.5f)
        c.drawCircle(cx, cy, r * 0.42f, paint)

        paint.strokeWidth = max(1.5f, r * 0.07f)
        paint.color = Color.argb(200, 20, 90, 40)
        c.drawCircle(cx, cy, r * 0.98f, paint)

        paint.style = Paint.Style.FILL
    }

    // ---------- الشعار ----------

    private fun drawModernLogo(
        c: Canvas,
        cx: Float,
        cy: Float,
        scale: Float,
        alpha: Float,
        t: Float,
        showPuck: Boolean = true
    ) {
        val a = alpha.coerceIn(0f, 1f)
        if (a <= 0f) return

        val pulse = 0.85f + 0.15f * sin(t * 3.2f)

        c.save()
        c.translate(cx, cy)
        c.scale(scale, scale)

        val ex = -250f
        val ey = 0f

        logoPaint.style = Paint.Style.FILL
        logoPaint.color = Color.argb(
            (28 * a * pulse).toInt(), 0, 229, 255
        )
        c.drawCircle(ex - 25f, ey + 20f, 135f, logoPaint)

        logoPaint.color = Color.argb(
            (24 * a * pulse).toInt(), 255, 46, 99
        )
        c.drawCircle(ex + 30f, ey - 20f, 135f, logoPaint)

        logoRect.set(
            ex - 104f,
            ey - 104f,
            ex + 104f,
            ey + 104f
        )

        logoPaint.style = Paint.Style.STROKE
        logoPaint.strokeCap = Paint.Cap.ROUND
        logoPaint.strokeWidth = 22f
        logoPaint.color = Color.argb(
            (45 * a * pulse).toInt(), 0, 229, 255
        )
        c.drawArc(logoRect, 0f, 360f, false, logoPaint)

        logoPaint.strokeWidth = 11f
        logoPaint.color = Color.argb(
            (255 * a).toInt(), 0, 229, 255
        )
        c.drawArc(logoRect, 68f, 176f, false, logoPaint)

        logoPaint.color = Color.argb(
            (255 * a).toInt(), 255, 46, 99
        )
        c.drawArc(logoRect, 248f, 176f, false, logoPaint)

        if (showPuck) {
            logoPaint.strokeWidth = 36f
            logoPaint.color = Color.argb(
                (65 * a).toInt(), 0, 229, 255
            )
            c.drawLine(
                ex - 98f, ey + 74f,
                ex - 36f, ey + 18f,
                logoPaint
            )

            logoPaint.strokeWidth = 14f
            logoPaint.color = Color.argb(
                (160 * a).toInt(), 0, 229, 255
            )
            c.drawLine(
                ex - 84f, ey + 86f,
                ex - 32f, ey + 36f,
                logoPaint
            )
            c.drawLine(
                ex - 102f, ey + 52f,
                ex - 52f, ey + 4f,
                logoPaint
            )

            val px = ex - 36f
            val py = ey + 20f

            logoPaint.style = Paint.Style.FILL
            logoPaint.color = Color.argb(
                (70 * a).toInt(), 0, 229, 255
            )
            c.drawCircle(px, py, 44f, logoPaint)

            logoPaint.color = Color.argb(
                (255 * a).toInt(), 11, 19, 43
            )
            c.drawCircle(px, py, 34f, logoPaint)

            logoPaint.style = Paint.Style.STROKE
            logoPaint.strokeWidth = 9f
            logoPaint.color = Color.argb(
                (255 * a).toInt(), 0, 229, 255
            )
            c.drawCircle(px, py, 34f, logoPaint)

            logoPaint.style = Paint.Style.FILL
            logoPaint.color = Color.argb(
                (255 * a).toInt(), 0, 229, 255
            )
            c.drawCircle(px, py, 13f, logoPaint)
        }

        val mx = ex + 36f
        val my = ey - 42f

        logoPaint.style = Paint.Style.FILL
        logoPaint.color = Color.argb(
            (70 * a).toInt(), 255, 46, 99
        )
        c.drawCircle(mx, my, 60f, logoPaint)

        logoPaint.color = Color.argb(
            (255 * a).toInt(), 255, 46, 99
        )
        c.drawCircle(mx, my, 47f, logoPaint)

        logoPaint.color = Color.argb(
            (255 * a).toInt(), 128, 15, 47
        )
        c.drawCircle(mx, my, 31f, logoPaint)

        logoPaint.color = Color.argb(
            (255 * a).toInt(), 255, 255, 255
        )
        c.drawCircle(mx, my, 16f, logoPaint)

        logoPaint.style = Paint.Style.STROKE
        logoPaint.strokeCap = Paint.Cap.ROUND
        logoPaint.strokeWidth = 8f
        logoPaint.color = Color.argb(
            (255 * a).toInt(), 255, 213, 79
        )
        c.drawLine(
            ex - 18f, ey - 26f,
            ex - 38f, ey - 46f,
            logoPaint
        )
        c.drawLine(
            ex + 12f, ey + 8f,
            ex + 32f, ey + 28f,
            logoPaint
        )

        val tx = -95f

        logoPaint.style = Paint.Style.FILL
        logoPaint.textAlign = Paint.Align.LEFT
        logoPaint.typeface = Typeface.DEFAULT_BOLD

        logoPaint.letterSpacing = 0.08f
        logoPaint.textSize = 118f
        logoPaint.color = Color.argb(
            (55 * a * pulse).toInt(), 0, 229, 255
        )
        c.drawText("AIR", tx + 4f, -8f, logoPaint)

        logoPaint.color = Color.argb(
            (255 * a).toInt(), 255, 255, 255
        )
        c.drawText("AIR", tx, -12f, logoPaint)

        logoPaint.letterSpacing = 0.14f
        logoPaint.textSize = 78f
        logoPaint.color = Color.argb(
            (60 * a * pulse).toInt(), 0, 229, 255
        )
        c.drawText("HOCKEY", tx + 3f, 72f, logoPaint)

        logoPaint.color = Color.argb(
            (255 * a).toInt(), 0, 229, 255
        )
        c.drawText("HOCKEY", tx, 68f, logoPaint)

        logoPaint.letterSpacing = 0f

        logoPaint.style = Paint.Style.STROKE
        logoPaint.strokeWidth = 9f
        logoPaint.color = Color.argb(
            (255 * a).toInt(), 255, 46, 99
        )
        c.drawLine(tx, 96f, tx + 320f, 96f, logoPaint)

        logoPaint.color = Color.argb(
            (255 * a).toInt(), 255, 213, 79
        )
        c.drawLine(tx + 348f, 96f, tx + 392f, 96f, logoPaint)

        c.restore()
    }

    // ---------- المقدمة ----------

    private fun drawIntro(c: Canvas) {
        drawBackground(c)

        val logoCx = LW / 2
        val logoCy = 440f
        val logoScale = 1.18f

        val targetX = logoCx + (-250f - 36f) * logoScale
        val targetY = logoCy + 20f * logoScale

        val p = (introT / 1.9f).coerceIn(0f, 1f)
        val e = 1f - (1f - p) * (1f - p) * (1f - p)

        if (introT < 1.9f) {
            val x = -150f + (targetX + 150f) * e
            val y = 940f + (targetY - 940f) * e
            val r = 72f + (34f * logoScale - 72f) * e

            paint.shader = null
            paint.style = Paint.Style.FILL

            for (i in 1..5) {
                paint.color = Color.argb(75 - i * 12, 0, 229, 255)

                c.drawCircle(
                    x - i * 52f * (1f - e * 0.7f),
                    y + i * 24f * (1f - e * 0.7f),
                    r * (1f - i * 0.1f),
                    paint
                )
            }

            drawPiece(
                c,
                puckCache,
                x,
                y,
                r,
                Color.rgb(0, 229, 255)
            )
        } else {
            val a = ((introT - 1.9f) / 0.9f).coerceIn(0f, 1f)

            drawModernLogo(
                c,
                logoCx,
                logoCy,
                logoScale,
                a,
                uiTime,
                showPuck = true
            )

            if (introT < 2.5f) {
                val flash = 1f - (introT - 1.9f) / 0.6f

                paint.shader = null
                paint.style = Paint.Style.FILL
                paint.color = Color.argb(
                    (flash * 120).toInt(), 0, 229, 255
                )

                c.drawCircle(
                    targetX,
                    targetY,
                    180f * (1.3f - flash * 0.5f),
                    paint
                )
            }

            text(
                c,
                "GOOGLE TV EDITION",
                LW / 2,
                690f,
                38f,
                Color.argb((a * 210).toInt(), 200, 225, 255),
                false
            )
        }

        if (introT >= SKIP_AFTER) {
            val blink = 0.75f + 0.25f * sin(uiTime * 4f)
            val color = Color.argb(
                (blink * 230).toInt(),
                255,
                255,
                255
            )

            // اللغتان ظاهرتان قبل الاختيار.
            text(
                c,
                "اضغط OK للمتابعة",
                LW / 2,
                930f,
                36f,
                color,
                false
            )

            text(
                c,
                "Press OK to continue",
                LW / 2,
                985f,
                32f,
                color,
                false
            )
        }
    }

    // ---------- المباراة ----------

    private fun drawGame(c: Canvas) {
        val e = engine
        val l = gameLayout()

        c.drawBitmap(getGameScene(l), null, sceneDest, bitmapPaint)

        if (e.goalFlash > 0f) {
            drawGoalFlash(c, l, e.flashSide)
        }

        val p0 = e.paddles[0]
        val p1 = e.paddles[1]
        val puck = e.puck

        drawPiece(
            c,
            paddle1Cache,
            l.px(p0.x, p0.y),
            l.py(p0.x, p0.y),
            p0.r * l.s,
            Themes.paddles[Settings.paddle1].color
        )

        drawPiece(
            c,
            paddle2Cache,
            l.px(p1.x, p1.y),
            l.py(p1.x, p1.y),
            p1.r * l.s,
            Themes.paddles[Settings.paddle2].color
        )

        drawPiece(
            c,
            puckCache,
            l.px(puck.x, puck.y),
            l.py(puck.x, puck.y),
            puck.r * l.s,
            Themes.pucks[Settings.puck].color
        )

        drawHud(c)

        if (goalBanner > 0f && !e.over) {
            drawGoalBanner(c)
        }

        if (
            !e.started &&
            matchMode == Mode.VS_FRIEND &&
            !secondConnected
        ) {
            text(
                c,
                tr(
                    "بانتظار اللاعب الثاني: وصّل يد تحكم ثانية",
                    "Waiting for player 2: connect a second controller"
                ),
                LW / 2,
                620f,
                46f,
                Color.WHITE
            )
        }

        if (e.started && !e.over && e.serveTimer > 0f) {
            val count = ceil(e.serveTimer).toInt()

            if (count != countdownValue) {
                countdownValue = count
                countdownText = count.toString()
            }

            text(
                c,
                countdownText,
                LW / 2,
                672f,
                200f,
                Color.argb(200, 255, 255, 255)
            )
        }

        if (e.over) {
            drawResult(c)
        }
    }

    private fun drawGoalBanner(c: Canvas) {
        val t = 1.6f - goalBanner

        val s = if (t < 0.2f) {
            1.6f - 0.6f * (t / 0.2f)
        } else {
            1f
        }

        val a = (goalBanner / 0.4f).coerceIn(0f, 1f)

        c.save()
        c.translate(LW / 2, 330f)
        c.scale(s, s)

        textAligned(
            c,
            "GOAL!",
            7f,
            7f,
            210f,
            Color.argb((a * 200).toInt(), 0, 0, 0)
        )

        textAligned(
            c,
            "GOAL!",
            0f,
            0f,
            210f,
            withAlpha(GOLD, a)
        )

        c.restore()
    }

    private fun sideName(i: Int): String {
        return if (matchMode == Mode.VS_AI) {
            if (i == 0) {
                tr("أنت", "You")
            } else {
                tr("الذكاء الاصطناعي", "AI")
            }
        } else {
            if (i == 0) {
                tr("اللاعب 1", "Player 1")
            } else {
                tr("اللاعب 2", "Player 2")
            }
        }
    }

    private fun drawHud(c: Canvas) {
        val e = engine
        val cy = 82f

        c.drawBitmap(
            getHudBackground(),
            null,
            hudDest,
            bitmapPaint
        )

        if (e.overtime) {
            textAligned(
                c,
                tr("الوقت الإضافي", "Overtime"),
                LW / 2,
                cy,
                36f,
                GOLD
            )
        } else {
            val total = ceil(e.timeLeft.coerceAtLeast(0f)).toInt()

            if (total != clockSeconds) {
                clockSeconds = total
                clockText =
                    "${total / 60}:${(total % 60).toString().padStart(2, '0')}"
            }

            textAligned(
                c,
                clockText,
                LW / 2,
                cy,
                70f,
                Color.WHITE
            )
        }

        if (score0Value != e.score[0]) {
            score0Value = e.score[0]
            score0Text = score0Value.toString()
        }

        if (score1Value != e.score[1]) {
            score1Value = e.score[1]
            score1Text = score1Value.toString()
        }

        textAligned(
            c,
            sideName(0),
            475f,
            cy,
            46f,
            Color.WHITE
        )

        textAligned(
            c,
            score0Text,
            755f,
            cy,
            76f,
            Color.WHITE
        )

        textAligned(
            c,
            score1Text,
            1165f,
            cy,
            76f,
            Color.WHITE
        )

        textAligned(
            c,
            sideName(1),
            1445f,
            cy,
            44f,
            Color.WHITE
        )
    }

    private fun drawPreview(c: Canvas) {
        val l = if (Settings.vertical) {
            verticalPreview
        } else {
            horizontalPreview
        }

        text(
            c,
            tr("معاينة", "Preview"),
            1420f,
            200f,
            44f,
            Color.WHITE
        )

        drawBoardBase(c, l, Themes.tables[Settings.table].color)

        val paddleRadius = Themes.paddleRadii[Settings.paddleSize] * l.s
        val puckRadius = Themes.puckRadii[Settings.puckSize] * l.s

        drawPiece(
            c,
            paddle1Cache,
            l.px(120f, H / 2),
            l.py(120f, H / 2),
            paddleRadius,
            Themes.paddles[Settings.paddle1].color
        )

        drawPiece(
            c,
            paddle2Cache,
            l.px(W - 120f, H / 2),
            l.py(W - 120f, H / 2),
            paddleRadius,
            Themes.paddles[Settings.paddle2].color
        )

        drawPiece(
            c,
            puckCache,
            l.px(W / 2 - 60f, H / 2),
            l.py(W / 2 - 60f, H / 2),
            puckRadius,
            Themes.pucks[Settings.puck].color
        )
    }

    private fun drawResult(c: Canvas) {
        dim(c, 150)

        val e = engine

        val title = if (e.winner < 0) {
            tr("تعادل", "Draw")
        } else {
            tr("الفائز: ", "Winner: ") + sideName(e.winner)
        }

        text(
            c,
            tr("انتهت المباراة", "Match over"),
            LW / 2,
            400f,
            120f,
            Color.WHITE
        )

        text(c, title, LW / 2, 520f, 74f, GOLD)

        text(
            c,
            "${e.score[0]} - ${e.score[1]}",
            LW / 2,
            630f,
            96f,
            Color.WHITE
        )

        text(
            c,
            tr(
                "OK: مباراة جديدة   •   BACK: القائمة الرئيسية",
                "OK: New match   •   BACK: Main menu"
            ),
            LW / 2,
            740f,
            38f,
            Color.argb(190, 255, 255, 255),
            false
        )
    }
}

/**
 * الأصوات تُولّد مرة عند إنشاء SoundBank.
 * الهدف: صوت شباك دون نطق Goal.
 * الفوز: الهتاف والتعليق كما في النسخة السابقة.
 */
private class SoundBank(ctx: Context) {

    private val rate = 22050

    @Volatile
    private var released = false

    @Volatile
    private var ttsReady = false

    private val tone: ToneGenerator? = try {
        ToneGenerator(AudioManager.STREAM_MUSIC, 80)
    } catch (_: Exception) {
        null
    }

    private val startWhistle: AudioTrack? =
        track(whistle(0.9f))

    private val endWhistle: AudioTrack? = track(
        concat(
            whistle(0.5f),
            silence(0.12f),
            whistle(0.5f),
            silence(0.12f),
            whistle(1.2f)
        )
    )

    private val netShake: AudioTrack? =
        track(netShakeSound(0.45f))

    private val cheer: AudioTrack? =
        track(crowd(2.8f))

    private val tts: TextToSpeech? = try {
        TextToSpeech(ctx.applicationContext) { status ->
            ttsReady =
                !released && status == TextToSpeech.SUCCESS
        }
    } catch (_: Exception) {
        null
    }

    fun play(s: Sfx) {
        if (released) return

        when (s) {
            Sfx.START -> playTrack(startWhistle)
            Sfx.END -> playTrack(endWhistle)
            Sfx.GOAL -> playTrack(netShake)

            Sfx.WIN -> {
                playTrack(cheer)
                say("Victory!")
            }

            Sfx.HIT -> {
                playTone(ToneGenerator.TONE_PROP_BEEP, 60)
            }

            Sfx.WALL -> {
                playTone(ToneGenerator.TONE_PROP_ACK, 40)
            }
        }
    }

    private fun playTone(type: Int, durationMs: Int) {
        if (released) return

        try {
            tone?.startTone(type, durationMs)
        } catch (_: Exception) {
        }
    }

    private fun say(text: String) {
        if (!ttsReady || released) return

        val speaker = tts ?: return

        try {
            speaker.setLanguage(Locale.US)
            speaker.setPitch(1.2f)
            speaker.setSpeechRate(1.1f)

            speaker.speak(
                text,
                TextToSpeech.QUEUE_FLUSH,
                null,
                "commentary"
            )
        } catch (_: Exception) {
        }
    }

    private fun playTrack(audio: AudioTrack?) {
        if (audio == null || released) return

        try {
            if (audio.state != AudioTrack.STATE_INITIALIZED) {
                return
            }

            audio.stop()
            audio.setPlaybackHeadPosition(0)
            audio.play()
        } catch (e: Exception) {
            Log.w(
                "AirHockeySound",
                "Unable to play sound",
                e
            )
        }
    }

    @Suppress("DEPRECATION")
    private fun track(data: FloatArray): AudioTrack? {
        var audio: AudioTrack? = null

        return try {
            val pcm = ShortArray(data.size) { i ->
                (
                    data[i].coerceIn(-1f, 1f) * 32767f
                ).toInt().toShort()
            }

            val t = AudioTrack(
                AudioManager.STREAM_MUSIC,
                rate,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                pcm.size * 2,
                AudioTrack.MODE_STATIC
            )

            audio = t

            // STATE_NO_STATIC_DATA طبيعية قبل تحميل البيانات.
            if (t.state == AudioTrack.STATE_UNINITIALIZED) {
                Log.w(
                    "AirHockeySound",
                    "AudioTrack initialization failed"
                )

                t.release()
                null
            } else {
                val written = t.write(pcm, 0, pcm.size)

                if (
                    written == pcm.size &&
                    t.state == AudioTrack.STATE_INITIALIZED
                ) {
                    t
                } else {
                    Log.w(
                        "AirHockeySound",
                        "Incomplete audio data"
                    )

                    t.release()
                    null
                }
            }
        } catch (e: Exception) {
            try {
                audio?.release()
            } catch (_: Exception) {
            }

            Log.w(
                "AirHockeySound",
                "Unable to prepare sound",
                e
            )

            null
        }
    }

    /** مؤثر اصطناعي يحاكي اهتزاز الشباك. */
    private fun netShakeSound(sec: Float): FloatArray {
        val samples = (sec * rate).toInt()
        val random = Random(73)

        var slowNoise = 0f
        var fastNoise = 0f

        return FloatArray(samples) { i ->
            val t = i / rate.toFloat()
            val noise = random.nextFloat() * 2f - 1f

            slowNoise += 0.07f * (noise - slowNoise)
            fastNoise += 0.65f * (noise - fastNoise)

            val rustle = fastNoise - slowNoise

            val attack = min(1f, t / 0.003f)
            val remaining = (1f - t / sec).coerceIn(0f, 1f)
            val envelope = attack * remaining.pow(1.6f)

            val flutter =
                0.65f +
                    0.35f * sin(2 * PI * 32 * t).toFloat()

            val vibration =
                0.07f * sin(2 * PI * 420 * t).toFloat() +
                    0.04f * sin(2 * PI * 680 * t).toFloat()

            val impactFade =
                (1f - t / 0.055f).coerceAtLeast(0f)

            val impact =
                sin(2 * PI * 160 * t).toFloat() *
                    impactFade * impactFade * 0.30f

            (
                rustle * 1.45f * flutter +
                    vibration +
                    impact
            ) * envelope
        }
    }

    private fun silence(sec: Float): FloatArray =
        FloatArray((sec * rate).toInt())

    private fun concat(vararg parts: FloatArray): FloatArray {
        val result = FloatArray(parts.sumOf { it.size })
        var position = 0

        for (part in parts) {
            part.copyInto(result, position)
            position += part.size
        }

        return result
    }

    private fun whistle(sec: Float): FloatArray {
        val samples = (sec * rate).toInt()

        return FloatArray(samples) { i ->
            val t = i / rate.toFloat()

            val envelope = min(
                1f,
                min(
                    t / 0.03f,
                    (sec - t) / 0.06f
                )
            ).coerceAtLeast(0f)

            val phase =
                2 * PI * 2800 * t +
                    1.5 * sin(2 * PI * 30 * t)

            (sin(phase) * 0.45 * envelope).toFloat()
        }
    }

    private fun crowd(sec: Float): FloatArray {
        val samples = (sec * rate).toInt()
        val random = Random(42)

        var low = 0f
        var high = 0f

        return FloatArray(samples) { i ->
            val t = i / rate.toFloat()
            val noise = random.nextFloat() * 2f - 1f

            low += 0.08f * (noise - low)
            high += 0.5f * (noise - high)

            val swell =
                0.7f +
                    0.3f * sin(2 * PI * 2.4 * t).toFloat()

            val fade =
                (1f - t / sec).coerceAtLeast(0f).pow(1.5f)

            val attack = min(1f, t / 0.2f)

            (
                low * 3.5f +
                    (noise - high) * 0.35f
            ) * swell * fade * attack * 0.8f
        }
    }

    fun release() {
        if (released) return

        released = true
        ttsReady = false

        listOf(
            startWhistle,
            endWhistle,
            netShake,
            cheer
        ).forEach { audio ->
            try {
                audio?.release()
            } catch (_: Exception) {
            }
        }

        try {
            tone?.release()
        } catch (_: Exception) {
        }

        try {
            tts?.stop()
        } catch (_: Exception) {
        }

        try {
            tts?.shutdown()
        } catch (_: Exception) {
        }
    }
}

