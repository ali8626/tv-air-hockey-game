package com.example.airhockey

import android.content.Context
import android.graphics.*
import android.view.KeyEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import kotlin.math.*
import kotlin.random.Random

class AirHockeyView(context: Context) : SurfaceView(context), SurfaceHolder.Callback {

    companion object {
        const val W = 1000f            // عرض الطاولة (إحداثيات منطقية)
        const val H = 600f             // ارتفاع الطاولة
        const val WIN_SCORE = 7        // عدد النقاط للفوز
        const val MAX_PUCK_SPEED = 1500f
        const val PADDLE_SPEED = 700f
        const val AI_SPEED = 500f
    }

    private class Body(var x: Float, var y: Float, val r: Float) {
        var vx = 0f
        var vy = 0f
    }

    private val goalTop = H * 0.32f
    private val goalBottom = H * 0.68f

    private val puck = Body(W / 2, H / 2, 22f)
    private val p1 = Body(W * 0.2f, H / 2, 45f)   // اللاعب الأيسر
    private val p2 = Body(W * 0.8f, H / 2, 45f)   // اللاعب الأيمن (AI أو لاعب ثانٍ)

    // مدخلات التحكم
    private val keys = HashSet<Int>()
    private val keyInput = FloatArray(2)          // الريموت (لاعب 1)
    private val pad = Array(2) { FloatArray(2) }  // عصا يد التحكم لكل لاعب
    var aiEnabled = true
        private set

    private var score1 = 0
    private var score2 = 0
    private var serveTimer = 0f
    private var winner = 0
    private var winnerTimer = 0f

    // الرسم
    private var scale = 1f
    private var offX = 0f
    private var offY = 0f
    private val tableRect = RectF(0f, 0f, W, H)
    private val bgPaint = Paint().apply { color = Color.parseColor("#05101F") }
    private val tablePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#0F3D6E")
    }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 8f; color = Color.WHITE
    }
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 4f; color = Color.argb(160, 255, 255, 255)
    }
    private val goalPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 14f; color = Color.parseColor("#FFD54F")
    }
    private val puckPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#1A1A1A")
    }
    private val puckRimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 4f; color = Color.WHITE
    }
    private val p1Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#FF5252") }
    private val p2Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#40C4FF") }
    private val capPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(120, 255, 255, 255) }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 90f
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT_BOLD
    }
    private val smallTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 44f
        textAlign = Paint.Align.CENTER
    }

    // حلقة اللعب
    private var running = false
    private var loopThread: Thread? = null

    init {
        holder.addCallback(this)
        resetPuck(towardRight = true)
    }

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
                update(dt)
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
        running = false
        try {
            loopThread?.join()
        } catch (e: InterruptedException) {
        }
        loopThread = null
    }

    override fun surfaceCreated(holder: SurfaceHolder) {}

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        // حساب الحجم والتوسيط لملء الشاشة مع الحفاظ على النسبة
        scale = min(width / W, height / H)
        offX = (width - W * scale) / 2f
        offY = (height - H * scale) / 2f
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {}

    // ---------- واجهة التحكم ----------

    fun setStick(player: Int, x: Float, y: Float) {
        if (player == 1) aiEnabled = false   // لاعب ثانٍ حقيقي = تعطيل الذكاء الاصطناعي
        pad[player][0] = deadzone(x)
        pad[player][1] = deadzone(y)
    }

    fun onKey(keyCode: Int, down: Boolean): Boolean {
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> {
                if (down) keys.add(keyCode) else keys.remove(keyCode)
                keyInput[0] = 0f
                keyInput[1] = 0f
                if (KeyEvent.KEYCODE_DPAD_LEFT in keys) keyInput[0] -= 1f
                if (KeyEvent.KEYCODE_DPAD_RIGHT in keys) keyInput[0] += 1f
                if (KeyEvent.KEYCODE_DPAD_UP in keys) keyInput[1] -= 1f
                if (KeyEvent.KEYCODE_DPAD_DOWN in keys) keyInput[1] += 1f
                return true
            }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_BUTTON_A -> {
                if (down && winner != 0) restartMatch()
                return true
            }
        }
        return false
    }

    private fun deadzone(v: Float) = if (abs(v) < 0.15f) 0f else v

    // ---------- منطق اللعب ----------

    private fun update(dt: Float) {
        if (winner != 0) {
            winnerTimer -= dt
            if (winnerTimer <= 0f) restartMatch()
            return
        }

        // اللاعب الأيسر (ريموت أو يد التحكم الأولى)
        val p1x = (keyInput[0] + pad[0][0]).coerceIn(-1f, 1f)
        val p1y = (keyInput[1] + pad[0][1]).coerceIn(-1f, 1f)
        movePaddle(p1, 0, p1x * PADDLE_SPEED * dt, p1y * PADDLE_SPEED * dt, dt)

        // اللاعب الأيمن: ذكاء اصطناعي أو يد التحكم الثانية
        if (aiEnabled) {
            val tx = if (puck.x > W / 2) puck.x + 10f else W * 0.75f
            val ty = puck.y
            movePaddle(
                p2, 1,
                (tx - p2.x).coerceIn(-AI_SPEED * dt, AI_SPEED * dt),
                (ty - p2.y).coerceIn(-AI_SPEED * dt, AI_SPEED * dt),
                dt
            )
        } else {
            movePaddle(p2, 1, pad[1][0] * PADDLE_SPEED * dt, pad[1][1] * PADDLE_SPEED * dt, dt)
        }

        // فترة الاستعداد قبل الإرسال
        if (serveTimer > 0f) {
            serveTimer -= dt
        } else {
            updatePuck(dt)
        }
    }

    private fun movePaddle(p: Body, side: Int, dx: Float, dy: Float, dt: Float) {
        val ox = p.x
        val oy = p.y
        p.x = if (side == 0) {
            (p.x + dx).coerceIn(p.r, W / 2 - p.r)       // نصف اللاعب الأيسر
        } else {
            (p.x + dx).coerceIn(W / 2 + p.r, W - p.r)   // نصف اللاعب الأيمن
        }
        p.y = (p.y + dy).coerceIn(p.r, H - p.r)
        p.vx = (p.x - ox) / dt
        p.vy = (p.y - oy) / dt
    }

    private fun updatePuck(dt: Float) {
        puck.x += puck.vx * dt
        puck.y += puck.vy * dt

        // احتكاك خفيف (الطاولة الهوائية تقلل السرعة ببطء)
        val damping = exp(-0.15f * dt)
        puck.vx *= damping
        puck.vy *= damping

        val sp = hypot(puck.vx, puck.vy)
        if (sp > MAX_PUCK_SPEED) {
            puck.vx *= MAX_PUCK_SPEED / sp
            puck.vy *= MAX_PUCK_SPEED / sp
        }

        // الجدران العلوية والسفلية
        if (puck.y - puck.r < 0f) {
            puck.y = puck.r
            puck.vy = abs(puck.vy) * 0.9f
        }
        if (puck.y + puck.r > H) {
            puck.y = H - puck.r
            puck.vy = -abs(puck.vy) * 0.9f
        }

        // الأهداف والجدران الجانبية
        val inGoal = puck.y > goalTop && puck.y < goalBottom
        if (puck.x < 0f && inGoal) { onGoal(2); return }
        if (puck.x > W && inGoal) { onGoal(1); return }

        if (puck.x - puck.r < 0f && !inGoal) {
            puck.x = puck.r
            puck.vx = abs(puck.vx) * 0.9f
        }
        if (puck.x + puck.r > W && !inGoal) {
            puck.x = W - puck.r
            puck.vx = -abs(puck.vx) * 0.9f
        }

        // الاصطدام بالمضارب
        collide(puck, p1)
        collide(puck, p2)
    }

    private fun collide(b: Body, p: Body) {
        val dx = b.x - p.x
        val dy = b.y - p.y
        val dist = sqrt(dx * dx + dy * dy)
        val minDist = b.r + p.r
        if (dist >= minDist || dist == 0f) return

        val nx = dx / dist
        val ny = dy / dist

        // فصل الجسمين حتى لا يتداخلا
        b.x += nx * (minDist - dist)
        b.y += ny * (minDist - dist)

        // حساب الارتداد بالنسبة لسرعة المضرب
        val rvx = b.vx - p.vx
        val rvy = b.vy - p.vy
        val vn = rvx * nx + rvy * ny
        if (vn < 0f) {
            val j = -(1f + 0.9f) * vn
            b.vx += j * nx
            b.vy += j * ny
        }
    }

    private fun onGoal(scorer: Int) {
        if (scorer == 1) score1++ else score2++

        // الإرسال يكون نحو الفريق الذي استقبل الهدف
        resetPuck(towardRight = scorer == 1)

        if (score1 >= WIN_SCORE || score2 >= WIN_SCORE) {
            winner = scorer
            winnerTimer = 4f
        }
    }

    private fun resetPuck(towardRight: Boolean) {
        puck.x = W / 2
        puck.y = H / 2
        puck.vx = if (towardRight) 350f else -350f
        puck.vy = Random.nextFloat() * 300f - 150f
        serveTimer = 1.2f
    }

    private fun restartMatch() {
        score1 = 0
        score2 = 0
        winner = 0
        resetPuck(Random.nextBoolean())
    }

    // ---------- الرسم ----------

    private fun draw() {
        if (!holder.surface.isValid) return
        val c = holder.lockCanvas() ?: return
        try {
            c.drawRect(0f, 0f, c.width.toFloat(), c.height.toFloat(), bgPaint)
            c.save()
            c.translate(offX, offY)
            c.scale(scale, scale)

            drawTable(c)
            drawObjects(c)
            drawHud(c)

            c.restore()
        } finally {
            holder.unlockCanvasAndPost(c)
        }
    }

    private fun drawTable(c: Canvas) {
        c.drawRoundRect(tableRect, 30f, 30f, tablePaint)
        c.drawRoundRect(tableRect, 30f, 30f, borderPaint)
        c.drawLine(W / 2, 0f, W / 2, H, linePaint)
        c.drawCircle(W / 2, H / 2, 80f, linePaint)
        c.drawLine(0f, goalTop, 0f, goalBottom, goalPaint)
        c.drawLine(W, goalTop, W, goalBottom, goalPaint)
    }

    private fun drawObjects(c: Canvas) {
        drawPaddle(c, p1, p1Paint)
        drawPaddle(c, p2, p2Paint)
        c.drawCircle(puck.x, puck.y, puck.r, puckPaint)
        c.drawCircle(puck.x, puck.y, puck.r, puckRimPaint)
    }

    private fun drawPaddle(c: Canvas, p: Body, paint: Paint) {
        c.drawCircle(p.x, p.y, p.r, paint)
        c.drawCircle(p.x, p.y, p.r * 0.45f, capPaint)
    }

    private fun drawHud(c: Canvas) {
        c.drawText(score1.toString(), W * 0.25f, 110f, textPaint)
        c.drawText(score2.toString(), W * 0.75f, 110f, textPaint)

        if (winner != 0) {
            val name = if (winner == 1) "اللاعب الأيسر فاز!" else "اللاعب الأيمن فاز!"
            c.drawText(name, W / 2, H / 2 - 20f, textPaint)
            c.drawText("اضغط OK للبدء من جديد", W / 2, H / 2 + 50f, smallTextPaint)
        }
    }
}
