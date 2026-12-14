package com.example.airhockey

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sqrt
import kotlin.random.Random

/** جسم دائري: قرص أو مضرب */
class Body(var x: Float, var y: Float, val r: Float) {
    var vx = 0f
    var vy = 0f
}

enum class Mode { VS_AI, VS_FRIEND }

/** إعدادات كل مستوى صعوبة للذكاء الاصطناعي */
class AiLevel(val speed: Float, val reaction: Float, val error: Float)

/** منطق اللعبة: الفيزياء والذكاء الاصطناعي والنقاط (بدون رسم) */
class Engine {

    companion object {
        const val W = 1000f                 // عرض الطاولة المنطقي
        const val H = 600f                  // ارتفاع الطاولة المنطقي
        const val GOAL_TOP = H * 0.32f
        const val GOAL_BOTTOM = H * 0.68f
        private const val MAX_SPEED = 1500f
        private const val PADDLE_SPEED = 700f
        private const val BOUNCE = 0.9f

        val AI_LEVELS = arrayOf(
            AiLevel(speed = 330f, reaction = 0.40f, error = 90f),  // سهل: رد فعل بطيء وأخطاء كبيرة
            AiLevel(speed = 480f, reaction = 0.20f, error = 35f),  // متوسط
            AiLevel(speed = 680f, reaction = 0.06f, error = 5f)    // صعب: سريع ودقيق
        )
    }

    val puck = Body(W / 2, H / 2, 22f)
    val p1 = Body(W * 0.2f, H / 2, 45f)     // اللاعب الأول (الأيسر منطقياً)
    val p2 = Body(W * 0.8f, H / 2, 45f)     // اللاعب الثاني أو الذكاء الاصطناعي

    /** اتجاه كل لاعب بإحداثيات الطاولة المنطقية (-1..1) يحدده الـ View */
    val dir = Array(2) { FloatArray(2) }

    var mode = Mode.VS_AI
    var aiLevel = 1
    var winScore = 7

    var score1 = 0
    var score2 = 0
    var serveTimer = 0f
    var winner = 0
    var goalFlash = 0f
    var goalRight = false

    /** أحداث الصوت: "hit" و "goal" و "win" */
    var onEvent: ((String) -> Unit)? = null

    private var aiTargetX = W * 0.8f
    private var aiTargetY = H / 2
    private var aiThink = 0f

    fun start(newMode: Mode) {
        mode = newMode
        score1 = 0
        score2 = 0
        winner = 0
        goalFlash = 0f
        p1.x = W * 0.2f; p1.y = H / 2; p1.vx = 0f; p1.vy = 0f
        p2.x = W * 0.8f; p2.y = H / 2; p2.vx = 0f; p2.vy = 0f
        aiThink = 0f
        resetPuck(Random.nextBoolean())
    }

    fun update(dt: Float) {
        if (goalFlash > 0f) goalFlash -= dt
        if (winner != 0) return

        movePaddle(p1, 0, dir[0][0] * PADDLE_SPEED * dt, dir[0][1] * PADDLE_SPEED * dt, dt)

        if (mode == Mode.VS_AI) {
            updateAi(dt)
        } else {
            movePaddle(p2, 1, dir[1][0] * PADDLE_SPEED * dt, dir[1][1] * PADDLE_SPEED * dt, dt)
        }

        if (serveTimer > 0f) {
            serveTimer -= dt
        } else {
            updatePuck(dt)
        }
    }

    // ---------- الذكاء الاصطناعي ----------

    private fun updateAi(dt: Float) {
        val lv = AI_LEVELS[aiLevel]
        aiThink -= dt
        if (aiThink <= 0f) {
            aiThink = lv.reaction
            val (tx, ty) = aiTarget()
            aiTargetX = tx + (Random.nextFloat() * 2f - 1f) * lv.error
            aiTargetY = ty + (Random.nextFloat() * 2f - 1f) * lv.error
        }
        val maxStep = lv.speed * dt
        movePaddle(
            p2, 1,
            (aiTargetX - p2.x).coerceIn(-maxStep, maxStep),
            (aiTargetY - p2.y).coerceIn(-maxStep, maxStep),
            dt
        )
    }

    private fun aiTarget(): Pair<Float, Float> {
        val defendX = W * 0.82f
        val movingToAi = puck.vx > 0f
        return when {
            // القرص في ملعب الذكاء وليس قادماً نحوه: نهاجم
            puck.x > W * 0.55f && !movingToAi -> Pair(min(puck.x + 20f, W - p2.r), puck.y)
            // القرص قادم نحو المرمى: نتوقع مكان وصوله
            movingToAi -> Pair(defendX, predictY(defendX))
            // القرص بعيد: نتمركز أمام المرمى
            else -> Pair(defendX, H / 2 + (puck.y - H / 2) * 0.4f)
        }
    }

    /** توقع ارتفاع القرص عند الوصول إلى x المطلوب مع الارتداد من الجدران */
    private fun predictY(targetX: Float): Float {
        if (puck.vx <= 1f) return puck.y
        val t = ((targetX - puck.x) / puck.vx).coerceIn(0f, 2f)
        return reflect(puck.y + puck.vy * t, puck.r, H - puck.r)
    }

    private fun reflect(v: Float, lo: Float, hi: Float): Float {
        val range = hi - lo
        var m = (v - lo) % (2f * range)
        if (m < 0f) m += 2f * range
        return lo + if (m > range) 2f * range - m else m
    }

    // ---------- الحركة والفيزياء ----------

    private fun movePaddle(p: Body, side: Int, dx: Float, dy: Float, dt: Float) {
        val ox = p.x
        val oy = p.y
        p.x = if (side == 0) {
            (p.x + dx).coerceIn(p.r, W / 2 - p.r)
        } else {
            (p.x + dx).coerceIn(W / 2 + p.r, W - p.r)
        }
        p.y = (p.y + dy).coerceIn(p.r, H - p.r)
        p.vx = (p.x - ox) / dt
        p.vy = (p.y - oy) / dt
    }

    private fun updatePuck(dt: Float) {
        puck.x += puck.vx * dt
        puck.y += puck.vy * dt

        // احتكاك خفيف يمثل الطاولة الهوائية
        val damping = exp(-0.15f * dt)
        puck.vx *= damping
        puck.vy *= damping

        val sp = hypot(puck.vx, puck.vy)
        if (sp > MAX_SPEED) {
            puck.vx *= MAX_SPEED / sp
            puck.vy *= MAX_SPEED / sp
        }

        // الجدران العلوية والسفلية
        if (puck.y - puck.r < 0f) {
            puck.y = puck.r
            puck.vy = abs(puck.vy) * BOUNCE
        }
        if (puck.y + puck.r > H) {
            puck.y = H - puck.r
            puck.vy = -abs(puck.vy) * BOUNCE
        }

        // الأهداف
        val inGoal = puck.y > GOAL_TOP && puck.y < GOAL_BOTTOM
        if (puck.x < 0f && inGoal) { onGoal(2); return }
        if (puck.x > W && inGoal) { onGoal(1); return }

        // الجدران الجانبية (خارج الهدف فقط)
        if (puck.x - puck.r < 0f && !inGoal) {
            puck.x = puck.r
            puck.vx = abs(puck.vx) * BOUNCE
        }
        if (puck.x + puck.r > W && !inGoal) {
            puck.x = W - puck.r
            puck.vx = -abs(puck.vx) * BOUNCE
        }

        val hit1 = collide(puck, p1)
        val hit2 = collide(puck, p2)
        if (hit1 || hit2) onEvent?.invoke("hit")
    }

    private fun collide(b: Body, p: Body): Boolean {
        val dx = b.x - p.x
        val dy = b.y - p.y
        val dist = sqrt(dx * dx + dy * dy)
        val minDist = b.r + p.r
        if (dist >= minDist || dist == 0f) return false

        val nx = dx / dist
        val ny = dy / dist

        // فصل الجسمين حتى لا يتداخلا
        b.x += nx * (minDist - dist)
        b.y += ny * (minDist - dist)

        // الارتداد بالنسبة لسرعة المضرب
        val vn = (b.vx - p.vx) * nx + (b.vy - p.vy) * ny
        if (vn < 0f) {
            val j = -(1f + BOUNCE) * vn
            b.vx += j * nx
            b.vy += j * ny
            return true
        }
        return false
    }

    private fun onGoal(scorer: Int) {
        if (scorer == 1) score1++ else score2++
        goalFlash = 0.8f
        goalRight = scorer == 1
        onEvent?.invoke("goal")

        if (score1 >= winScore || score2 >= winScore) {
            winner = scorer
            onEvent?.invoke("win")
        } else {
            // الإرسال يكون نحو الفريق الذي استقبل الهدف
            resetPuck(towardRight = scorer == 1)
        }
    }

    private fun resetPuck(towardRight: Boolean) {
        puck.x = W / 2
        puck.y = H / 2
        puck.vx = if (towardRight) 350f else -350f
        puck.vy = Random.nextFloat() * 300f - 150f
        serveTimer = 1.5f
    }
}
