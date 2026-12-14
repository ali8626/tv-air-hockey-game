package com.example.airhockey

import android.content.Context
import android.graphics.*
import android.media.AudioManager
import android.media.ToneGenerator
import android.view.KeyEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import kotlin.math.*

enum class Screen { INTRO, MENU, SETTINGS, GAME, PAUSE }

class AirHockeyView(context: Context, private val onExit: () -> Unit) :
    SurfaceView(context), SurfaceHolder.Callback {

    companion object {
        // مساحة رسم منطقية بدقة 1080p تُكبّر وتُصغّر لتناسب أي شاشة
        private const val VW = 1920f
        private const val VH = 1080f
        private const val INTRO_TIME = 4.5f

        private val DIR_KEYS = setOf(
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN
        )
        private val CONFIRM_KEYS = setOf(
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_BUTTON_A
        )
        private val PAUSE_KEYS = setOf(KeyEvent.KEYCODE_BUTTON_START, KeyEvent.KEYCODE_MENU)
    }

    private val lock = Any()
    private val engine = Engine()
    private var screen = Screen.INTRO

    // ----- المدخلات -----
    private val keyDown = Array(2) { HashSet<Int>() }
    private val stick = Array(2) { FloatArray(2) }
    private val latch = BooleanArray(4)
    private var secondPadSeen = false

    // ----- المقدمة -----
    private var introT = 0f
    private val introPuck = Body(0.06f, 0.55f, 0f).apply { vx = 1.1f; vy = -0.45f }
    private val trail = ArrayList<FloatArray>()

    // ----- الاتجاه العمودي للوح -----
    private val rotation = Matrix().apply {
        setValues(floatArrayOf(0f, 1f, 0f, -1f, 0f, Engine.W, 0f, 0f, 1f))
    }

    // ----- أجسام المعاينة في الإعدادات -----
    private val previewPuck = Body(Engine.W / 2, Engine.H / 2, 22f)
    private val previewP1 = Body(Engine.W * 0.2f, Engine.H / 2, 45f)
    private val previewP2 = Body(Engine.W * 0.8f, Engine.H / 2, 45f)

    // ----- القوائم -----
    private val mainMenu = Menu(listOf(
        MenuItem({ "اللعب ضد الذكاء الاصطناعي" }, { startGame(Mode.VS_AI) }),
        MenuItem({ "اللعب مع الأصدقاء" }, { startGame(Mode.VS_FRIEND) }),
        MenuItem({ "الإعدادات" }, { openScreen(Screen.SETTINGS) }),
        MenuItem({ "خروج" }, { onExit() })
    ))

    private val settingsMenu = Menu(listOf(
        option("لون اللوح", { Themes.tables[Settings.tableIndex].name }) {
            Settings.tableIndex = cyc(Settings.tableIndex, Themes.tables.size, it)
        },
        option("لون القرص", { Themes.pucks[Settings.puckIndex].name }) {
            Settings.puckIndex = cyc(Settings.puckIndex, Themes.pucks.size, it)
        },
        option("لون المضرب الأول", { Themes.paddles[Settings.paddle1Index].name }) {
            Settings.paddle1Index = cyc(Settings.paddle1Index, Themes.paddles.size, it)
        },
        option("لون المضرب الثاني", { Themes.paddles[Settings.paddle2Index].name }) {
            Settings.paddle2Index = cyc(Settings.paddle2Index, Themes.paddles.size, it)
        },
        option("صعوبة الذكاء", { Themes.aiNames[Settings.aiLevel] }) {
            Settings.aiLevel = cyc(Settings.aiLevel, Themes.aiNames.size, it)
        },
        option("اتجاه اللوح", { if (Settings.vertical) "عمودي" else "أفقي" }) {
            Settings.vertical = !Settings.vertical
        },
        option("الأهداف للفوز", { Settings.winScore.toString() }) {
            val idx = Themes.winOptions.indexOf(Settings.winScore)
            Settings.winScore = Themes.winOptions[cyc(idx, Themes.winOptions.size, it)]
        },
        MenuItem({ "رجوع" }, { openScreen(Screen.MENU) })
    ))

    private val pauseMenu = Menu(listOf(
        MenuItem({ "متابعة اللعب" }, { screen = Screen.GAME }),
        MenuItem({ "إعادة المباراة" }, { startGame(engine.mode) }),
        MenuItem({ "القائمة الرئيسية" }, { openScreen(Screen.MENU) })
    ))

    // ----- الصوت -----
    private val tone: ToneGenerator? = try {
        ToneGenerator(AudioManager.STREAM_MUSIC, 70)
    } catch (e: Exception) {
        null
    }

    // ----- الألوان والخطوط -----
    private val bgPaint = Paint().apply {
        shader = LinearGradient(
            0f, 0f, 0f, VH,
            Color.parseColor("#0A1A2F"), Color.parseColor("#02060C"),
            Shader.TileMode.CLAMP
        )
    }
    private val tablePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val borderPaint = strokePaint(8f, Color.WHITE)
    private val linePaint = strokePaint(4f, Color.argb(160, 255, 255, 255))
    private val goalPaint = strokePaint(14f, Color.parseColor("#FFD54F"))
    private val flashPaint = fillPaint(Color.parseColor("#FFD54F"))
    private val puckPaint = fillPaint(Color.BLACK)
    private val rimPaint = strokePaint(4f, Color.WHITE)
    private val shadowPaint = fillPaint(Color.argb(90, 0, 0, 0))
    private val p1Paint = fillPaint(Color.WHITE)
    private val p2Paint = fillPaint(Color.WHITE)
    private val capPaint = fillPaint(Color.argb(120, 255, 255, 255))
    private val trailPaint = fillPaint(Color.WHITE)
    private val overlayPaint = fillPaint(Color.argb(170, 0, 0, 0))
    private val titlePaint = textPaint(150f)
    private val subPaint = textPaint(46f, false)
    private val headerPaint = textPaint(90f)
    private val scorePaint = textPaint(110f)
    private val countPaint = textPaint(220f)
    private val bigPaint = textPaint(110f)
    private val smallPaint = textPaint(48f, false)
    private val hintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(200, 255, 255, 255)
        textSize = 40f
    }
    private val tableRect = RectF(0f, 0f, Engine.W, Engine.H)

    // ----- حلقة اللعب -----
    @Volatile private var running = false
    private var loopThread: Thread? = null

    init {
        holder.addCallback(this)
        engine.onEvent = { sound(it) }
        titlePaint.setShadowLayer(30f, 0f, 0f, Color.parseColor("#40C4FF"))
    }

    // ---------- أدوات إنشاء ----------

    private fun fillPaint(c: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = c }

    private fun strokePaint(w: Float, c: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = w
        color = c
    }

    private fun textPaint(size: Float, bold: Boolean = true) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = size
        textAlign = Paint.Align.CENTER
        if (bold) typeface = Typeface.DEFAULT_BOLD
    }

    private fun option(name: String, value: () -> String, change: (Int) -> Unit) =
        MenuItem({ "$name:   ‹ ${value()} ›" }, { change(1) }, change)

    private fun cyc(v: Int, n: Int, d: Int) = ((v + d) % n + n) % n

    // ---------- دورة الحياة ----------

    fun resume() {
        if (running) return
        running = true
        loopThread = Thread {
            var last = System.nanoTime()
            while (running) {
                val now = System.nanoTime()
                val dt = ((now - last) / 1_000_000_000f).coerceIn(0.001f, 0.033f)
                last = now
                tick(dt)
                draw()
                try {
                    Thread.sleep(8)
                } catch (e: InterruptedException) {
                    break
                }
            }
        }.also { it.start() }
    }

    fun pause() {
        synchronized(lock) {
            if (screen == Screen.GAME) openScreen(Screen.PAUSE)
        }
        running = false
        try {
            loopThread?.join()
        } catch (e: InterruptedException) {
        }
        loopThread = null
    }

    fun release() {
        tone?.release()
    }

    override fun surfaceCreated(holder: SurfaceHolder) {}
    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {}
    override fun surfaceDestroyed(holder: SurfaceHolder) {}

    // ---------- المدخلات ----------

    fun onKey(keyCode: Int, down: Boolean, player: Int): Boolean =
        synchronized(lock) { handleKey(keyCode, down, player) }

    fun setStick(player: Int, x: Float, y: Float) {
        synchronized(lock) {
            if (player == 1) secondPadSeen = true
            stick[player][0] = deadzone(x)
            stick[player][1] = deadzone(y)

            if (screen == Screen.GAME || screen == Screen.INTRO) return

            // التنقل في القوائم بالعصا مع منع التكرار السريع
            val up = y < -0.6f
            val down = y > 0.6f
            val left = x < -0.6f
            val right = x > 0.6f
            if (up && !latch[0]) menuMove(-1)
            if (down && !latch[1]) menuMove(1)
            if (left && !latch[2]) menuChange(-1)
            if (right && !latch[3]) menuChange(1)
            latch[0] = up; latch[1] = down; latch[2] = left; latch[3] = right
        }
    }

    private fun deadzone(v: Float) = if (abs(v) < 0.15f) 0f else v

    private fun handleKey(keyCode: Int, down: Boolean, player: Int): Boolean {
        val isDir = keyCode in DIR_KEYS
        val isBack = keyCode == KeyEvent.KEYCODE_BACK || keyCode == KeyEvent.KEYCODE_BUTTON_B
        val isConfirm = keyCode in CONFIRM_KEYS
        val isPause = keyCode in PAUSE_KEYS

        if (isDir) {
            if (down) keyDown[player].add(keyCode) else keyDown[player].remove(keyCode)
        }
        if (down && player == 1) secondPadSeen = true

        // من القائمة الرئيسية يخرج زر الرجوع من التطبيق
        if (keyCode == KeyEvent.KEYCODE_BACK && screen == Screen.MENU) return false

        // نستهلك حدث الرفع للأزرار التي نتعامل معها
        if (!down) return isDir || isBack || isConfirm || isPause

        return when (screen) {
            Screen.INTRO -> {
                if (introT > 0.5f) openScreen(Screen.MENU)
                true
            }
            Screen.GAME -> when {
                isBack || isPause -> { openScreen(Screen.PAUSE); true }
                isConfirm -> { if (engine.winner != 0) startGame(engine.mode); true }
                else -> isDir
            }
            else -> menuKey(keyCode, isConfirm, isBack || isPause)
        }
    }

    private fun menuKey(keyCode: Int, isConfirm: Boolean, isBack: Boolean): Boolean {
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> menuMove(-1)
            KeyEvent.KEYCODE_DPAD_DOWN -> menuMove(1)
            KeyEvent.KEYCODE_DPAD_LEFT -> menuChange(-1)
            KeyEvent.KEYCODE_DPAD_RIGHT -> menuChange(1)
            else -> {
                if (isConfirm) menuActivate()
                else if (isBack) handleBack()
                else return false
            }
        }
        return true
    }

    private fun handleBack() {
        when (screen) {
            Screen.GAME -> openScreen(Screen.PAUSE)
            Screen.PAUSE -> screen = Screen.GAME
            Screen.SETTINGS -> openScreen(Screen.MENU)
            else -> {}
        }
    }

    private fun currentMenu(): Menu? = when (screen) {
        Screen.MENU -> mainMenu
        Screen.SETTINGS -> settingsMenu
        Screen.PAUSE -> pauseMenu
        else -> null
    }

    private fun menuMove(d: Int) {
        currentMenu()?.move(d)
        sound("click")
    }

    private fun menuChange(d: Int) {
        currentMenu()?.change(d)
    }

    private fun menuActivate() {
        currentMenu()?.activate()
    }

    private fun openScreen(next: Screen) {
        screen = next
        currentMenu()?.selected = 0
    }

    private fun startGame(mode: Mode) {
        engine.aiLevel = Settings.aiLevel
        engine.winScore = Settings.winScore
        engine.start(mode)
        screen = Screen.GAME
    }

    // ---------- الصوت ----------

    private fun sound(kind: String) {
        val t = tone ?: return
        when (kind) {
            "hit" -> t.startTone(ToneGenerator.TONE_PROP_BEEP, 60)
            "goal" -> t.startTone(ToneGenerator.TONE_PROP_ACK, 350)
            "win" -> t.startTone(ToneGenerator.TONE_PROP_PROMPT, 800)
            "click" -> t.startTone(ToneGenerator.TONE_PROP_BEEP2, 40)
        }
    }

    // ---------- التحديث ----------

    private fun tick(dt: Float) {
        synchronized(lock) {
            when (screen) {
                Screen.INTRO -> updateIntro(dt)
                Screen.GAME -> {
                    updateDirections()
                    engine.update(dt)
                }
                else -> {}
            }
        }
    }

    private fun updateIntro(dt: Float) {
        introT += dt
        val p = introPuck
        p.x += p.vx * dt
        p.y += p.vy * dt

        val damp = exp(-0.35f * dt)
        p.vx *= damp
        p.vy *= damp

        if (p.x < 0.05f || p.x > 0.95f) {
            p.x = p.x.coerceIn(0.05f, 0.95f)
            p.vx = -p.vx * 0.9f
        }
        if (p.y < 0.1f || p.y > 0.9f) {
            p.y = p.y.coerceIn(0.1f, 0.9f)
            p.vy = -p.vy * 0.9f
        }

        trail.add(floatArrayOf(p.x, p.y))
        if (trail.size > 18) trail.removeAt(0)

        if (introT >= INTRO_TIME) openScreen(Screen.MENU)
    }

    /** تحويل اتجاه الإدخال إلى اتجاه منطقة اللعب (مع مراعاة الوضع العمودي) */
    private fun updateDirections() {
        val vertical = Settings.vertical
        for (i in 0..1) {
            var sx = stick[i][0]
            var sy = stick[i][1]
            if (KeyEvent.KEYCODE_DPAD_LEFT in keyDown[i]) sx -= 1f
            if (KeyEvent.KEYCODE_DPAD_RIGHT in keyDown[i]) sx += 1f
            if (KeyEvent.KEYCODE_DPAD_UP in keyDown[i]) sy -= 1f
            if (KeyEvent.KEYCODE_DPAD_DOWN in keyDown[i]) sy += 1f
            sx = sx.coerceIn(-1f, 1f)
            sy = sy.coerceIn(-1f, 1f)

            if (vertical) {
                engine.dir[i][0] = -sy
                engine.dir[i][1] = sx
            } else {
                engine.dir[i][0] = sx
                engine.dir[i][1] = sy
            }
        }
    }

    // ---------- الرسم ----------

    private fun draw() {
        if (width == 0 || height == 0 || !holder.surface.isValid) return
        val c = holder.lockCanvas() ?: return
        try {
            c.drawColor(Color.BLACK)
            val s = min(width / VW, height / VH)
            c.save()
            c.translate((width - VW * s) / 2f, (height - VH * s) / 2f)
            c.scale(s, s)
            synchronized(lock) {
                c.drawRect(0f, 0f, VW, VH, bgPaint)
                drawScreen(c)
            }
            c.restore()
        } finally {
            holder.unlockCanvasAndPost(c)
        }
    }

    private fun drawScreen(c: Canvas) {
        when (screen) {
            Screen.INTRO -> drawIntro(c)
            Screen.MENU -> {
                drawTitle(c, 260f)
                mainMenu.draw(c, VW / 2, 470f, 130f)
            }
            Screen.SETTINGS -> {
                c.drawText("الإعدادات", VW / 2, 150f, headerPaint)
                settingsMenu.draw(c, 680f, 240f, 100f)
                drawPreview(c)
            }
            Screen.GAME -> drawGame(c)
            Screen.PAUSE -> {
                drawGame(c)
                c.drawRect(0f, 0f, VW, VH, overlayPaint)
                c.drawText("متوقف مؤقتاً", VW / 2, 330f, headerPaint)
                pauseMenu.draw(c, VW / 2, 470f, 130f)
            }
        }
    }

    private fun drawTitle(c: Canvas, y: Float) {
        titlePaint.alpha = 255
        c.drawText("AIR HOCKEY", VW / 2, y, titlePaint)
        c.drawText("Google TV Edition", VW / 2, y + 70f, subPaint)
    }

    private fun drawIntro(c: Canvas) {
        puckPaint.color = Themes.pucks[Settings.puckIndex].color
        applyRim()

        trail.forEachIndexed { i, pos ->
            val a = (i + 1f) / trail.size
            trailPaint.alpha = (a * 80).toInt()
            c.drawCircle(pos[0] * VW, pos[1] * VH, 36f * a, trailPaint)
        }

        val x = introPuck.x * VW
        val y = introPuck.y * VH
        c.drawCircle(x + 6f, y + 10f, 36f, shadowPaint)
        c.drawCircle(x, y, 36f, puckPaint)
        c.drawCircle(x, y, 36f, rimPaint)

        val fade = ((introT - 2.5f) / 1.2f).coerceIn(0f, 1f)
        if (fade > 0f) {
            titlePaint.alpha = (fade * 255).toInt()
            c.drawText("AIR HOCKEY", VW / 2, 300f, titlePaint)
            titlePaint.alpha = 255
        }
        if (introT > 0.5f) {
            c.drawText("اضغط أي زر للتخطي", VW / 2, VH - 80f, smallPaint)
        }
    }

    /** معاينة حية للوح والقرص والمضاربين في الإعدادات */
    private fun drawPreview(c: Canvas) {
        val vertical = Settings.vertical
        boardTransform(c, 1420f, 540f, 0.6f, vertical) {
            drawTable(c, Themes.tables[Settings.tableIndex].color, 0f, false)
            drawBodies(c, previewPuck, previewP1, previewP2)
        }
        c.drawText("معاينة", 1420f, 960f, smallPaint)
    }

    private fun drawGame(c: Canvas) {
        val vertical = Settings.vertical
        boardTransform(c, VW / 2, VH / 2, boardScale(vertical), vertical) {
            drawTable(c, Themes.tables[Settings.tableIndex].color, engine.goalFlash, engine.goalRight)
            drawBodies(c, engine.puck, engine.p1, engine.p2)
        }
        drawHud(c)
    }

    /** يحسب مقياس اللوح ليملأ الشاشة مع ترك مساحة للنقاط */
    private fun boardScale(vertical: Boolean): Float {
        val tw = if (vertical) Engine.H else Engine.W
        val th = if (vertical) Engine.W else Engine.H
        return min(VW * 0.92f / tw, VH * 0.80f / th)
    }

    /**
     * يرسم داخل تحويل اللوح. في الوضع العمودي تُدار الإحداثيات 90 درجة
     * بحيث يكون مرمى اللاعب الأول في أسفل الشاشة.
     */
    private fun boardTransform(c: Canvas, cx: Float, cy: Float, s: Float, vertical: Boolean, block: () -> Unit) {
        val tw = if (vertical) Engine.H else Engine.W
        val th = if (vertical) Engine.W else Engine.H
        c.save()
        c.translate(cx - tw * s / 2f, cy - th * s / 2f)
        c.scale(s, s)
        if (vertical) c.concat(rotation)
        block()
        c.restore()
    }

    private fun drawTable(c: Canvas, color: Int, flash: Float, flashRight: Boolean) {
        tablePaint.color = color
        c.drawRoundRect(tableRect, 30f, 30f, tablePaint)
        c.drawRoundRect(tableRect, 30f, 30f, borderPaint)
        c.drawLine(Engine.W / 2, 0f, Engine.W / 2, Engine.H, linePaint)
        c.drawCircle(Engine.W / 2, Engine.H / 2, 80f, linePaint)
        c.drawLine(0f, Engine.GOAL_TOP, 0f, Engine.GOAL_BOTTOM, goalPaint)
        c.drawLine(Engine.W, Engine.GOAL_TOP, Engine.W, Engine.GOAL_BOTTOM, goalPaint)

        if (flash > 0f) {
            flashPaint.alpha = (flash / 0.8f * 200f).toInt().coerceIn(0, 255)
            val x = if (flashRight) Engine.W else 0f
            c.drawRect(x - 18f, Engine.GOAL_TOP, x + 18f, Engine.GOAL_BOTTOM, flashPaint)
        }
    }

    private fun applyRim() {
        val pc = puckPaint.color
        val lum = 0.299 * Color.red(pc) + 0.587 * Color.green(pc) + 0.114 * Color.blue(pc)
        rimPaint.color = if (lum > 150) Color.DKGRAY else Color.WHITE
    }

    private fun drawBodies(c: Canvas, puck: Body, a: Body, b: Body) {
        puckPaint.color = Themes.pucks[Settings.puckIndex].color
        applyRim()
        p1Paint.color = Themes.paddles[Settings.paddle1Index].color
        p2Paint.color = Themes.paddles[Settings.paddle2Index].color

        drawPaddle(c, a, p1Paint)
        drawPaddle(c, b, p2Paint)

        c.drawCircle(puck.x + 4f, puck.y + 6f, puck.r, shadowPaint)
        c.drawCircle(puck.x, puck.y, puck.r, puckPaint)
        c.drawCircle(puck.x, puck.y, puck.r, rimPaint)
    }

    private fun drawPaddle(c: Canvas, p: Body, paint: Paint) {
        c.drawCircle(p.x + 4f, p.y + 6f, p.r, shadowPaint)
        c.drawCircle(p.x, p.y, p.r, paint)
        c.drawCircle(p.x, p.y, p.r * 0.45f, capPaint)
    }

    private fun drawHud(c: Canvas) {
        val v = Settings.vertical

        // النقاط: في الوضع الأفقي يساراً ويميناً، وفي العمودي أسفل وأعلى
        scorePaint.color = Themes.paddles[Settings.paddle1Index].color
        c.drawText(engine.score1.toString(), if (v) VW / 2 else VW * 0.3f, if (v) 1045f else 95f, scorePaint)
        scorePaint.color = Themes.paddles[Settings.paddle2Index].color
        c.drawText(engine.score2.toString(), if (v) VW / 2 else VW * 0.7f, 95f, scorePaint)

        // عد تنازلي قبل الإرسال
        if (engine.winner == 0 && engine.serveTimer > 0f) {
            countPaint.alpha = 150
            c.drawText(ceil(engine.serveTimer).toInt().toString(), VW / 2, VH / 2 + 70f, countPaint)
        }

        // انتظار اللاعب الثاني في وضع الأصدقاء
        if (engine.mode == Mode.VS_FRIEND && !secondPadSeen) {
            c.drawText("بانتظار اللاعب الثاني: وصّل يد تحكم ثانية", 40f, VH - 40f, hintPaint)
        }

        // شاشة الفوز
        if (engine.winner != 0) {
            c.drawRect(0f, 0f, VW, VH, overlayPaint)
            val name = if (engine.winner == 1) {
                if (engine.mode == Mode.VS_AI) "فزت!" else "فاز اللاعب 1"
            } else {
                if (engine.mode == Mode.VS_AI) "فاز الذكاء الاصطناعي" else "فاز اللاعب 2"
            }
            c.drawText(name, VW / 2, VH / 2 - 10f, bigPaint)
            c.drawText("OK: مباراة جديدة     رجوع: القائمة", VW / 2, VH / 2 + 80f, smallPaint)
        }
    }
}
