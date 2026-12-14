package com.example.airhockey

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.media.ToneGenerator
import android.view.KeyEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

enum class Screen { INTRO, MENU, SETTINGS, GAME, PAUSE }

private const val LW = 1920f
private const val LH = 1080f
private const val INTRO_TIME = 4.5f
private const val SKIP_AFTER = 0.5f
private const val DEAD = 0.15f
private const val NAV = 0.6f
private val GOLD = Color.rgb(255, 213, 79)

private fun wrap(v: Int, n: Int) = ((v % n) + n) % n

/** تحويل إحداثيات اللوح المنطقية إلى إحداثيات الشاشة. */
private class Layout(val left: Float, val top: Float, val s: Float, val vertical: Boolean) {
    fun px(x: Float, y: Float): Float = if (vertical) left + y * s else left + x * s
    fun py(x: Float, y: Float): Float = if (vertical) top + x * s else top + y * s
    fun rect(x0: Float, y0: Float, x1: Float, y1: Float): RectF {
        val ax = px(x0, y0)
        val bx = px(x1, y1)
        val ay = py(x0, y0)
        val cy = py(x1, y1)
        return RectF(min(ax, bx), min(ay, cy), max(ax, bx), max(ay, cy))
    }
}

class AirHockeyView(context: Context, private val onExit: () -> Unit) :
    SurfaceView(context), SurfaceHolder.Callback, Runnable {

    private val lock = Any()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val logoPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val logoRect = RectF()
    private val hudRect = RectF()
    private val sfx = SoundBank()

    private var screen = Screen.INTRO
    private var introT = 0f
    private var uiTime = 0f
    private var matchMode = Mode.VS_AI
    private var engine = Engine(Mode.VS_AI, AI_LEVELS[1], 7, 300f)
    private var secondConnected = false

    private val keyVec = Array(2) { FloatArray(2) }
    private val stickVec = Array(2) { FloatArray(2) }
    private val heldKeys = Array(2) { HashSet<Int>() }
    private val latchX = IntArray(2)
    private val latchY = IntArray(2)

    private val mainMenu = Menu(
        listOf(
            MenuItem({ "اللعب ضد الذكاء الاصطناعي" }, { startMatch(Mode.VS_AI) }),
            MenuItem({ "اللعب مع الأصدقاء" }, { startMatch(Mode.VS_FRIEND) }),
            MenuItem({ "الإعدادات" }, { screen = Screen.SETTINGS }),
            MenuItem({ "خروج" }, { onExit() })
        )
    )

    private val settingsMenu = Menu(
        listOf(
            opt("لون اللوح", { Themes.tables[Settings.table].name }) { d ->
                Settings.table = wrap(Settings.table + d, Themes.tables.size)
                Settings.save()
            },
            opt("لون القرص", { Themes.pucks[Settings.puck].name }) { d ->
                Settings.puck = wrap(Settings.puck + d, Themes.pucks.size)
                Settings.save()
            },
            opt("لون المضرب الأول", { Themes.paddles[Settings.paddle1].name }) { d ->
                Settings.paddle1 = wrap(Settings.paddle1 + d, Themes.paddles.size)
                Settings.save()
            },
            opt("لون المضرب الثاني", { Themes.paddles[Settings.paddle2].name }) { d ->
                Settings.paddle2 = wrap(Settings.paddle2 + d, Themes.paddles.size)
                Settings.save()
            },
            opt("صعوبة الذكاء", { Themes.aiNames[Settings.ai] }) { d ->
                Settings.ai = wrap(Settings.ai + d, Themes.aiNames.size)
                Settings.save()
            },
            opt("اتجاه اللوح", { if (Settings.vertical) "عمودي" else "أفقي" }) { _ ->
                Settings.vertical = !Settings.vertical
                Settings.save()
            },
            opt("الأهداف للفوز", { "${Themes.winOptions[Settings.winIdx]}" }) { d ->
                Settings.winIdx = wrap(Settings.winIdx + d, Themes.winOptions.size)
                Settings.save()
            },
            opt("مدة المباراة", { Themes.matchLabels[Settings.timeIdx] }) { d ->
                Settings.timeIdx = wrap(Settings.timeIdx + d, Themes.matchMinutes.size)
                Settings.save()
            },
            MenuItem({ "رجوع" }, { screen = Screen.MENU })
        )
    )

    private val pauseMenu = Menu(
        listOf(
            MenuItem({ "متابعة اللعب" }, { screen = Screen.GAME }),
            MenuItem({ "إعادة المباراة" }, { startMatch(matchMode) }),
            MenuItem({ "القائمة الرئيسية" }, { screen = Screen.MENU })
        )
    )

    @Volatile private var running = false
    private var thread: Thread? = null

    init {
        holder.addCallback(this)
    }

    private fun opt(label: String, value: () -> String, change: (Int) -> Unit): MenuItem =
        MenuItem({ "$label:   ‹ ${value()} ›" }, { change(1) }, change)

    // ---------- دورة الحياة ----------

    override fun surfaceCreated(holder: SurfaceHolder) {
        running = true
        thread = Thread(this).also { it.start() }
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {}

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        running = false
        thread?.join()
        thread = null
        sfx.release()
    }

    override fun run() {
        var last = System.nanoTime()
        while (running) {
            val now = System.nanoTime()
            val dt = min(0.05f, (now - last) / 1_000_000_000f)
            last = now
            synchronized(lock) { update(dt) }
            draw()
            val spent = (System.nanoTime() - now) / 1_000_000
            if (spent < 16) Thread.sleep(16 - spent)
        }
    }

    // ---------- المدخلات (تُستدعى من MainActivity) ----------

    fun onKey(keyCode: Int, down: Boolean, player: Int) {
        synchronized(lock) {
            val p = player.coerceIn(0, 1)
            if (p == 1) secondConnected = true
            if (isDir(keyCode)) {
                if (down) heldKeys[p].add(keyCode) else heldKeys[p].remove(keyCode)
                val h = heldKeys[p]
                keyVec[p][0] = ((if (h.contains(KeyEvent.KEYCODE_DPAD_RIGHT)) 1 else 0) -
                        (if (h.contains(KeyEvent.KEYCODE_DPAD_LEFT)) 1 else 0)).toFloat()
                keyVec[p][1] = ((if (h.contains(KeyEvent.KEYCODE_DPAD_DOWN)) 1 else 0) -
                        (if (h.contains(KeyEvent.KEYCODE_DPAD_UP)) 1 else 0)).toFloat()
            }
            if (down) handleDown(keyCode)
        }
    }

    fun setStick(player: Int, x: Float, y: Float) {
        synchronized(lock) {
            val p = player.coerceIn(0, 1)
            if (p == 1) secondConnected = true
            stickVec[p][0] = if (abs(x) < DEAD) 0f else x
            stickVec[p][1] = if (abs(y) < DEAD) 0f else y

            val vy = when {
                y < -NAV -> -1
                y > NAV -> 1
                else -> 0
            }
            if (vy != 0 && vy != latchY[p]) {
                handleDown(if (vy < 0) KeyEvent.KEYCODE_DPAD_UP else KeyEvent.KEYCODE_DPAD_DOWN)
            }
            latchY[p] = vy

            val vx = when {
                x < -NAV -> -1
                x > NAV -> 1
                else -> 0
            }
            if (vx != 0 && vx != latchX[p]) {
                handleDown(if (vx < 0) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT)
            }
            latchX[p] = vx
        }
    }

    private fun isDir(k: Int) = k in KeyEvent.KEYCODE_DPAD_UP..KeyEvent.KEYCODE_DPAD_RIGHT
    private fun isBack(k: Int) = k == KeyEvent.KEYCODE_BACK || k == KeyEvent.KEYCODE_BUTTON_B
    private fun isOk(k: Int) =
        k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER || k == KeyEvent.KEYCODE_BUTTON_A

    private fun handleDown(k: Int) {
        when (screen) {
            Screen.INTRO -> {
                if (introT >= SKIP_AFTER) screen = Screen.MENU
            }
            Screen.MENU -> menuKey(mainMenu, k)
            Screen.SETTINGS -> {
                if (isBack(k)) screen = Screen.MENU else menuKey(settingsMenu, k)
            }
            Screen.PAUSE -> {
                if (isBack(k)) screen = Screen.GAME else menuKey(pauseMenu, k)
            }
            Screen.GAME -> gameKey(k)
        }
    }

    private fun menuKey(m: Menu, k: Int) {
        when (k) {
            KeyEvent.KEYCODE_DPAD_UP -> m.move(-1)
            KeyEvent.KEYCODE_DPAD_DOWN -> m.move(1)
            KeyEvent.KEYCODE_DPAD_LEFT -> m.change(-1)
            KeyEvent.KEYCODE_DPAD_RIGHT -> m.change(1)
            else -> if (isOk(k)) m.activate()
        }
    }

    private fun gameKey(k: Int) {
        if (engine.over) {
            if (isOk(k)) {
                startMatch(matchMode)
            } else if (isBack(k)) {
                screen = Screen.MENU
            }
            return
        }
        if (isBack(k) || k == KeyEvent.KEYCODE_BUTTON_START || k == KeyEvent.KEYCODE_MENU) {
            pauseMenu.sel = 0
            screen = Screen.PAUSE
        }
    }

    private fun startMatch(mode: Mode) {
        matchMode = mode
        engine = Engine(
            mode,
            AI_LEVELS[Settings.ai],
            Themes.winOptions[Settings.winIdx],
            Themes.matchMinutes[Settings.timeIdx] * 60f
        )
        screen = Screen.GAME
    }

    // ---------- المنطق (يعمل داخل lock) ----------

    private fun update(dt: Float) {
        uiTime += dt
        when (screen) {
            Screen.INTRO -> {
                introT += dt
                if (introT >= INTRO_TIME) screen = Screen.MENU
            }
            Screen.GAME -> {
                val e = engine
                if (!e.started && (matchMode == Mode.VS_AI || secondConnected)) e.begin()
                val vertical = Settings.vertical
                for (i in 0..1) {
                    if (i == 1 && matchMode == Mode.VS_AI) continue
                    val sx = (keyVec[i][0] + stickVec[i][0]).coerceIn(-1f, 1f)
                    val sy = (keyVec[i][1] + stickVec[i][1]).coerceIn(-1f, 1f)
                    if (vertical) e.setInput(i, sy, sx) else e.setInput(i, sx, sy)
                }
                e.update(dt)
                for (s in e.sounds) sfx.play(s)
                e.sounds.clear()
            }
            else -> {}
        }
    }

    // ---------- الرسم ----------

    private fun draw() {
        val c = holder.lockCanvas() ?: return
        try {
            synchronized(lock) { render(c) }
        } finally {
            holder.unlockCanvasAndPost(c)
        }
    }

    private fun render(c: Canvas) {
        c.drawColor(Color.BLACK)
        val k = min(c.width / LW, c.height / LH)
        c.save()
        c.translate((c.width - LW * k) / 2f, (c.height - LH * k) / 2f)
        c.scale(k, k)
        when (screen) {
            Screen.INTRO -> drawIntro(c)
            Screen.MENU -> {
                drawBackground(c)
                drawModernLogo(c, LW / 2, 235f, 0.95f, 1f, uiTime)
                mainMenu.draw(c, LW / 2, 515f, 96f)
            }
            Screen.SETTINGS -> {
                drawBackground(c)
                text(c, "الإعدادات", LW / 2, 170f, 90f, Color.WHITE)
                settingsMenu.draw(c, 600f, 260f, 84f)
                drawPreview(c)
            }
            Screen.GAME -> drawGame(c)
            Screen.PAUSE -> {
                drawGame(c)
                dim(c, 170)
                text(c, "متوقفة مؤقتاً", LW / 2, 360f, 96f, Color.WHITE)
                pauseMenu.draw(c, LW / 2, 470f, 100f)
            }
        }
        c.restore()
    }

    private fun drawBackground(c: Canvas) {
        c.drawColor(Color.rgb(8, 13, 26))
        paint.style = Paint.Style.FILL
        paint.color = Color.argb(18, 0, 229, 255)
        c.drawCircle(240f, 920f, 520f, paint)
        paint.color = Color.argb(16, 255, 46, 99)
        c.drawCircle(1680f, 160f, 520f, paint)
    }

    private fun dim(c: Canvas, alpha: Int) {
        paint.style = Paint.Style.FILL
        paint.color = Color.argb(alpha, 0, 0, 0)
        c.drawRect(0f, 0f, LW, LH, paint)
    }

    private fun text(c: Canvas, s: String, x: Float, y: Float, size: Float, color: Int, bold: Boolean = true) {
        paint.style = Paint.Style.FILL
        paint.color = color
        paint.textSize = size
        paint.textAlign = Paint.Align.CENTER
        paint.typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        c.drawText(s, x, y, paint)
    }

    /** رسم نص متمركز عمودياً حول cy مع تحديد المحاذاة الأفقية. */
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
        paint.style = Paint.Style.FILL
        paint.color = color
        paint.textSize = size
        paint.textAlign = align
        paint.typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        val baseline = cy - (paint.ascent() + paint.descent()) / 2f
        c.drawText(s, x, baseline, paint)
    }

    /** رسم الشعار العصري المتوهج (الأيقونة + النص النيون). */
    private fun drawModernLogo(c: Canvas, cx: Float, cy: Float, scale: Float, alpha: Float, t: Float, showPuck: Boolean = true) {
        val a = alpha.coerceIn(0f, 1f)
        if (a <= 0f) return
        val pulse = 0.85f + 0.15f * sin(t * 3.2f)

        c.save()
        c.translate(cx, cy)
        c.scale(scale, scale)

        val ex = -250f
        val ey = 0f

        logoPaint.style = Paint.Style.FILL
        logoPaint.color = Color.argb((28 * a * pulse).toInt(), 0, 229, 255)
        c.drawCircle(ex - 25f, ey + 20f, 135f, logoPaint)
        logoPaint.color = Color.argb((24 * a * pulse).toInt(), 255, 46, 99)
        c.drawCircle(ex + 30f, ey - 20f, 135f, logoPaint)

        logoRect.set(ex - 104f, ey - 104f, ex + 104f, ey + 104f)
        logoPaint.style = Paint.Style.STROKE
        logoPaint.strokeCap = Paint.Cap.ROUND
        logoPaint.strokeWidth = 22f
        logoPaint.color = Color.argb((45 * a * pulse).toInt(), 0, 229, 255)
        c.drawArc(logoRect, 0f, 360f, false, logoPaint)

        logoPaint.strokeWidth = 11f
        logoPaint.color = Color.argb((255 * a).toInt(), 0, 229, 255)
        c.drawArc(logoRect, 68f, 176f, false, logoPaint)

        logoPaint.color = Color.argb((255 * a).toInt(), 255, 46, 99)
        c.drawArc(logoRect, 248f, 176f, false, logoPaint)

        if (showPuck) {
            logoPaint.strokeWidth = 36f
            logoPaint.color = Color.argb((65 * a).toInt(), 0, 229, 255)
            c.drawLine(ex - 98f, ey + 74f, ex - 36f, ey + 18f, logoPaint)

            logoPaint.strokeWidth = 14f
            logoPaint.color = Color.argb((160 * a).toInt(), 0, 229, 255)
            c.drawLine(ex - 84f, ey + 86f, ex - 32f, ey + 36f, logoPaint)
            c.drawLine(ex - 102f, ey + 52f, ex - 52f, ey + 4f, logoPaint)

            val px = ex - 36f
            val py = ey + 20f
            logoPaint.style = Paint.Style.FILL
            logoPaint.color = Color.argb((70 * a).toInt(), 0, 229, 255)
            c.drawCircle(px, py, 44f, logoPaint)
            logoPaint.color = Color.argb((255 * a).toInt(), 11, 19, 43)
            c.drawCircle(px, py, 34f, logoPaint)
            logoPaint.style = Paint.Style.STROKE
            logoPaint.strokeWidth = 9f
            logoPaint.color = Color.argb((255 * a).toInt(), 0, 229, 255)
            c.drawCircle(px, py, 34f, logoPaint)
            logoPaint.style = Paint.Style.FILL
            logoPaint.color = Color.argb((255 * a).toInt(), 0, 229, 255)
            c.drawCircle(px, py, 13f, logoPaint)
        }

        val mx = ex + 36f
        val my = ey - 42f
        logoPaint.style = Paint.Style.FILL
        logoPaint.color = Color.argb((70 * a).toInt(), 255, 46, 99)
        c.drawCircle(mx, my, 60f, logoPaint)
        logoPaint.color = Color.argb((255 * a).toInt(), 255, 46, 99)
        c.drawCircle(mx, my, 47f, logoPaint)
        logoPaint.color = Color.argb((255 * a).toInt(), 128, 15, 47)
        c.drawCircle(mx, my, 31f, logoPaint)
        logoPaint.color = Color.argb((255 * a).toInt(), 255, 255, 255)
        c.drawCircle(mx, my, 16f, logoPaint)

        logoPaint.style = Paint.Style.STROKE
        logoPaint.strokeCap = Paint.Cap.ROUND
        logoPaint.strokeWidth = 8f
        logoPaint.color = Color.argb((255 * a).toInt(), 255, 213, 79)
        c.drawLine(ex - 18f, ey - 26f, ex - 38f, ey - 46f, logoPaint)
        c.drawLine(ex + 12f, ey + 8f, ex + 32f, ey + 28f, logoPaint)

        val tx = -95f
        logoPaint.style = Paint.Style.FILL
        logoPaint.textAlign = Paint.Align.LEFT
        logoPaint.typeface = Typeface.DEFAULT_BOLD

        logoPaint.letterSpacing = 0.08f
        logoPaint.textSize = 118f
        logoPaint.color = Color.argb((55 * a * pulse).toInt(), 0, 229, 255)
        c.drawText("AIR", tx + 4f, -8f, logoPaint)
        logoPaint.color = Color.argb((255 * a).toInt(), 255, 255, 255)
        c.drawText("AIR", tx, -12f, logoPaint)

        logoPaint.letterSpacing = 0.14f
        logoPaint.textSize = 78f
        logoPaint.color = Color.argb((60 * a * pulse).toInt(), 0, 229, 255)
        c.drawText("HOCKEY", tx + 3f, 72f, logoPaint)
        logoPaint.color = Color.argb((255 * a).toInt(), 0, 229, 255)
        c.drawText("HOCKEY", tx, 68f, logoPaint)
        logoPaint.letterSpacing = 0f

        logoPaint.style = Paint.Style.STROKE
        logoPaint.strokeWidth = 9f
        logoPaint.color = Color.argb((255 * a).toInt(), 255, 46, 99)
        c.drawLine(tx, 96f, tx + 320f, 96f, logoPaint)
        logoPaint.color = Color.argb((255 * a).toInt(), 255, 213, 79)
        c.drawLine(tx + 348f, 96f, tx + 392f, 96f, logoPaint)

        c.restore()
    }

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

            for (i in 1..5) {
                paint.style = Paint.Style.FILL
                paint.color = Color.argb(75 - i * 12, 0, 229, 255)
                c.drawCircle(x - i * 52f * (1f - e * 0.7f), y + i * 24f * (1f - e * 0.7f), r * (1f - i * 0.1f), paint)
            }
            drawDisc(c, x, y, r, Color.rgb(0, 229, 255))
        } else {
            val a = ((introT - 1.9f) / 0.9f).coerceIn(0f, 1f)
            drawModernLogo(c, logoCx, logoCy, logoScale, a, introT, showPuck = true)

            if (introT < 2.5f) {
                val flash = 1f - (introT - 1.9f) / 0.6f
                paint.style = Paint.Style.FILL
                paint.color = Color.argb((flash * 120).toInt(), 0, 229, 255)
                c.drawCircle(targetX, targetY, 180f * (1.3f - flash * 0.5f), paint)
            }

            text(c, "GOOGLE TV EDITION", LW / 2, 690f, 38f,
                Color.argb((a * 210).toInt(), 200, 225, 255), false)
        }

        if (introT > SKIP_AFTER) {
            val blink = 0.5f + 0.5f * sin(introT * 4f)
            text(c, "اضغط أي زر للمتابعة", LW / 2, 980f, 34f,
                Color.argb((blink * 200).toInt(), 255, 255, 255), false)
        }
    }

    private fun gameLayout(): Layout =
        if (Settings.vertical) Layout(708f, 180f, 0.84f, true)
        else Layout(260f, 180f, 1.4f, false)

    private fun drawGame(c: Canvas) {
        drawBackground(c)
        val e = engine
        val flash = if (e.goalFlash > 0f) e.flashSide else -1
        drawBoard(c, gameLayout(), listOf(e.paddles[0], e.paddles[1], e.puck), flash)
        drawHud(c)

        if (!e.started && matchMode == Mode.VS_FRIEND && !secondConnected) {
            text(c, "بانتظار اللاعب الثاني: وصّل يد تحكم ثانية", LW / 2, 620f, 46f, Color.WHITE)
        }
        if (e.started && !e.over && e.serveTimer > 0f) {
            text(c, "${ceil(e.serveTimer).toInt()}", LW / 2, 672f, 200f, Color.argb(200, 255, 255, 255))
        }
        if (e.over) drawResult(c)
    }

    private fun drawBoard(c: Canvas, L: Layout, bodies: List<Body>, flash: Int) {
        val board = L.rect(0f, 0f, W, H)
        paint.style = Paint.Style.FILL
        paint.color = Themes.tables[Settings.table].color
        c.drawRoundRect(board, 24f, 24f, paint)

        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 5f
        paint.color = Color.argb(200, 255, 255, 255)
        c.drawRoundRect(board, 24f, 24f, paint)
        c.drawLine(L.px(W / 2, 0f), L.py(W / 2, 0f), L.px(W / 2, H), L.py(W / 2, H), paint)
        c.drawCircle(L.px(W / 2, H / 2), L.py(W / 2, H / 2), 110f * L.s, paint)

        for (side in 0..1) {
            val r = if (side == 0) L.rect(-18f, GOAL_TOP, 0f, GOAL_BOTTOM)
            else L.rect(W, GOAL_TOP, W + 18f, GOAL_BOTTOM)
            paint.style = Paint.Style.FILL
            if (flash == side) {
                paint.color = Color.argb(110, 255, 214, 0)
                c.drawRect(RectF(r).also { it.inset(-14f, -14f) }, paint)
                paint.color = Color.argb(255, 255, 214, 0)
            } else {
                paint.color = Color.argb(255, 15, 15, 20)
            }
            c.drawRect(r, paint)
        }

        val colors = listOf(
            Themes.paddles[Settings.paddle1].color,
            Themes.paddles[Settings.paddle2].color,
            Themes.pucks[Settings.puck].color
        )
        for (i in bodies.indices) {
            val b = bodies[i]
            drawDisc(c, L.px(b.x, b.y), L.py(b.x, b.y), b.r * L.s, colors[i])
        }
    }

    private fun drawDisc(c: Canvas, cx: Float, cy: Float, r: Float, color: Int) {
        paint.style = Paint.Style.FILL
        paint.color = Color.argb(90, 0, 0, 0)
        c.drawCircle(cx + r * 0.12f, cy + r * 0.18f, r, paint)
        paint.color = color
        c.drawCircle(cx, cy, r, paint)
        paint.color = Color.argb(90, 255, 255, 255)
        c.drawCircle(cx - r * 0.2f, cy - r * 0.25f, r * 0.45f, paint)
    }

    private fun sideName(i: Int): String = if (matchMode == Mode.VS_AI) {
        if (i == 0) "أنت" else "الذكاء الاصطناعي"
    } else {
        "اللاعب ${i + 1}"
    }

    private fun drawHud(c: Canvas) {
        val e = engine
        val cy = 92f

        // كبسولة التوقيت في المنتصف
        hudRect.set(830f, 44f, 1090f, 140f)
        paint.style = Paint.Style.FILL
        paint.color = Color.argb(150, 16, 24, 44)
        c.drawRoundRect(hudRect, 22f, 22f, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2.5f
        paint.color = Color.argb(95, 0, 229, 255)
        c.drawRoundRect(hudRect, 22f, 22f, paint)

        if (e.overtime) {
            textAligned(c, "الوقت الإضافي", LW / 2, cy, 38f, GOLD)
        } else {
            val total = ceil(e.timeLeft.coerceAtLeast(0f)).toInt()
            val clock = "${total / 60}:${(total % 60).toString().padStart(2, '0')}"
            textAligned(c, clock, LW / 2, cy, 72f, Color.WHITE)
        }

        // النتيجة على يمين ويسار التوقيت، واسم كل لاعب بجانب عدد أهدافه على نفس الخط
        val nameColor = Color.argb(235, 255, 255, 255)
        textAligned(c, "${e.score[0]}", 755f, cy, 86f, Themes.paddles[Settings.paddle1].color)
        textAligned(c, sideName(0), 680f, cy, 44f, nameColor, Paint.Align.RIGHT)

        textAligned(c, "${e.score[1]}", 1165f, cy, 86f, Themes.paddles[Settings.paddle2].color)
        textAligned(c, sideName(1), 1240f, cy, 44f, nameColor, Paint.Align.LEFT)
    }

    private fun drawPreview(c: Canvas) {
        val L = if (Settings.vertical) Layout(1240f, 240f, 0.6f, true)
        else Layout(1120f, 360f, 0.6f, false)
        text(c, "معاينة", 1420f, 200f, 44f, Color.WHITE)
        drawBoard(
            c, L,
            listOf(Body(120f, H / 2, PADDLE_R), Body(W - 120f, H / 2, PADDLE_R), Body(W / 2 - 60f, H / 2, PUCK_R)),
            -1
        )
    }

    private fun drawResult(c: Canvas) {
        dim(c, 170)
        val e = engine
        text(c, "انتهت المباراة", LW / 2, 420f, 120f, Color.WHITE)
        text(c, "الفائز: ${sideName(e.winner)}", LW / 2, 530f, 70f, GOLD)
        text(c, "${e.score[0]} - ${e.score[1]}", LW / 2, 630f, 90f, Color.WHITE)
        text(c, "OK: مباراة جديدة   •   BACK: القائمة الرئيسية", LW / 2, 740f, 38f,
            Color.argb(190, 255, 255, 255), false)
    }
}

/**
 * الأصوات: صفارات وهتاف مولَّدة برمجياً (بدون ملفات صوتية)،
 * وأصوات ارتطام خفيفة عبر ToneGenerator.
 */
private class SoundBank {
    private val rate = 22050
    private val tone: ToneGenerator? = try {
        ToneGenerator(AudioManager.STREAM_MUSIC, 80)
    } catch (e: Exception) {
        null
    }
    private val startWhistle: AudioTrack? = track(whistle(0.9f))
    private val endWhistle: AudioTrack? = track(
        concat(whistle(0.5f), silence(0.12f), whistle(0.5f), silence(0.12f), whistle(1.2f))
    )
    private val cheer: AudioTrack? = track(crowd(2.8f))

    fun play(s: Sfx) {
        when (s) {
            Sfx.START -> playTrack(startWhistle)
            Sfx.END -> playTrack(endWhistle)
            Sfx.GOAL -> playTrack(cheer)
            Sfx.HIT -> tone?.startTone(ToneGenerator.TONE_PROP_BEEP, 60)
            Sfx.WALL -> tone?.startTone(ToneGenerator.TONE_PROP_ACK, 40)
        }
    }

    fun release() {
        listOf(startWhistle, endWhistle, cheer).forEach {
            try {
                it?.release()
            } catch (e: Exception) {
            }
        }
        tone?.release()
    }

    private fun playTrack(t: AudioTrack?) {
        if (t == null) return
        try {
            t.stop()
            t.setPlaybackHeadPosition(0)
            t.play()
        } catch (e: Exception) {
        }
    }

    private fun track(data: FloatArray): AudioTrack? = try {
        val pcm = ShortArray(data.size) { (data[it].coerceIn(-1f, 1f) * 32767f).toInt().toShort() }
        val t = AudioTrack(
            AudioManager.STREAM_MUSIC, rate, AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT, pcm.size * 2, AudioTrack.MODE_STATIC
        )
        t.write(pcm, 0, pcm.size)
        t
    } catch (e: Exception) {
        null
    }

    private fun silence(sec: Float): FloatArray = FloatArray((sec * rate).toInt())

    private fun concat(vararg parts: FloatArray): FloatArray {
        val out = FloatArray(parts.sumOf { it.size })
        var pos = 0
        for (p in parts) {
            p.copyInto(out, pos)
            pos += p.size
        }
        return out
    }

    /** صفارة حكم: تردد 2800Hz مع اهتزاز خفيف. */
    private fun whistle(sec: Float): FloatArray {
        val n = (sec * rate).toInt()
        return FloatArray(n) { i ->
            val t = i / rate.toFloat()
            val env = min(1f, min(t / 0.03f, (sec - t) / 0.06f)).coerceAtLeast(0f)
            val phase = 2 * PI * 2800 * t + 1.5 * sin(2 * PI * 30 * t)
            (sin(phase) * 0.45 * env).toFloat()
        }
    }

    /** هتاف جمهور: ضجيج مفلتر مع تضخيم متموج ثم خفوت. */
    private fun crowd(sec: Float): FloatArray {
        val n = (sec * rate).toInt()
        val rnd = Random(42)
        var lo = 0f
        var hi = 0f
        return FloatArray(n) { i ->
            val t = i / rate.toFloat()
            val noise = rnd.nextFloat() * 2f - 1f
            lo += 0.08f * (noise - lo)
            hi += 0.5f * (noise - hi)
            val swell = 0.7f + 0.3f * sin(2 * PI * 2.4 * t).toFloat()
            val fade = (1f - t / sec).coerceAtLeast(0f).pow(1.5f)
            val attack = min(1f, t / 0.2f)
            (lo * 3.5f + (noise - hi) * 0.35f) * swell * fade * attack * 0.8f
        }
    }
}
