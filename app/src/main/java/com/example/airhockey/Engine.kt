package com.example.airhockey

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt
import kotlin.random.Random

// ---------- أبعاد اللوح ----------

const val W = 1000f
const val H = 600f

const val GOAL_TOP = H * 0.32f
const val GOAL_BOTTOM = H * 0.68f

// ---------- السرعات والفيزياء ----------

// سقف سرعة القرص، وليس سرعة ثابتة طوال المباراة.
const val MAX_SPEED = 2000f

// سرعة مضارب اللاعبين.
const val PADDLE_SPEED = 900f

// معامل الارتداد والاحتكاك دون تغيير.
const val BOUNCE = 0.9f
const val FRICTION = 0.12f

// سرعة إطلاق القرص عند البداية وبعد الهدف.
const val SERVE_SPEED = 500f

// ---------- التوقيت ----------

const val SERVE_DELAY = 1.5f
const val GOAL_FLASH_TIME = 0.8f
const val END_SOUND_DELAY = 1.8f

enum class Mode {
    VS_AI,
    VS_FRIEND
}

enum class Sfx {
    START,
    END,
    HIT,
    WALL,
    GOAL,
    WIN
}

class AiLevel(
    val speed: Float,
    val reaction: Float,
    val error: Float
)

// زيادة سرعة الذكاء الاصطناعي مع إبقاء زمن الاستجابة والخطأ.
val AI_LEVELS = listOf(
    AiLevel(420f, 0.40f, 90f),  // سهل
    AiLevel(620f, 0.20f, 35f),  // متوسط
    AiLevel(870f, 0.06f, 5f)    // صعب
)

class Body(
    var x: Float,
    var y: Float,
    val r: Float
) {
    var vx = 0f
    var vy = 0f
}

/**
 * منطق اللعبة: الفيزياء والذكاء الاصطناعي والنقاط والتوقيت.
 *
 * اللاعب 0 يدافع عن المرمى الأيسر عند x = 0.
 * اللاعب 1 يدافع عن المرمى الأيمن عند x = W.
 *
 * endWithDraw:
 * إذا انتهى الوقت متعادلاً، تنتهي المباراة بالتعادل
 * عندما تكون القيمة true، وإلا تدخل وقتاً إضافياً.
 *
 * المحرك يرسل أحداث الصوت فقط.
 * تشغيل الأصوات الفعلية يتم داخل AirHockeyView.kt.
 */
class Engine(
    val mode: Mode,
    private val ai: AiLevel,
    val winGoals: Int,
    matchSeconds: Float,
    private val endWithDraw: Boolean,
    puckR: Float,
    paddleR: Float
) {
    val puck = Body(W / 2, H / 2, puckR)

    val paddles = arrayOf(
        Body(120f, H / 2, paddleR),
        Body(W - 120f, H / 2, paddleR)
    )

    val score = IntArray(2)

    // اتجاه كل مضرب في إحداثيات اللوح، من -1 إلى 1.
    val input = Array(2) { FloatArray(2) }

    // أحداث صوتية تُقرأ وتُفرغ من واجهة العرض.
    val sounds = ArrayList<Sfx>()

    var timeLeft = matchSeconds
    var started = false
    var over = false
    var overtime = false

    // -1 يعني تعادل.
    var winner = -1

    var serveTimer = 0f
    var goalFlash = 0f

    // جانب المرمى الذي استقبل الهدف.
    var flashSide = -1

    private var serveSide = 0
    private var endIn = -1f

    private var aiTimer = 0f
    private var aiTargetX = W - 120f
    private var aiTargetY = H / 2

    fun begin() {
        if (started) return

        started = true
        sounds.add(Sfx.START)

        resetPuck(Random.nextInt(2))
    }

    fun setInput(i: Int, dx: Float, dy: Float) {
        input[i][0] = dx
        input[i][1] = dy
    }

    fun update(dt: Float) {
        // تأخير صفارة نهاية المباراة.
        if (endIn > 0f) {
            endIn -= dt

            if (endIn <= 0f) {
                endIn = -1f
                sounds.add(Sfx.END)
            }
        }

        if (goalFlash > 0f) {
            goalFlash -= dt
        }

        // تثبيت المضربين خلال وميض الهدف أو بعد انتهاء المباراة.
        val canMovePaddles =
            started && !over && goalFlash <= 0f

        if (canMovePaddles) {
            if (mode == Mode.VS_AI) {
                updateAi(dt)
            }

            movePaddle(0, dt)
            movePaddle(1, dt)
        } else {
            for (p in paddles) {
                p.vx = 0f
                p.vy = 0f
            }
        }

        if (!started || over) return

        // الانتظار قبل إرسال القرص.
        if (serveTimer > 0f) {
            serveTimer -= dt

            if (serveTimer <= 0f) {
                serveTimer = 0f
                launch()
            }

            return
        }

        // توقيت المباراة.
        if (!overtime) {
            timeLeft -= dt

            if (timeLeft <= 0f) {
                timeLeft = 0f

                when {
                    score[0] != score[1] -> {
                        finish(
                            if (score[0] > score[1]) 0 else 1
                        )
                    }

                    endWithDraw -> {
                        finish(-1)
                    }

                    else -> {
                        overtime = true
                    }
                }
            }
        }

        if (over) return

        /*
         * أربع خطوات للفيزياء لتقليل احتمال تفويت
         * اصطدام القرص بالمضرب عند السرعات الأعلى.
         */
        val steps = 4
        val stepDt = dt / steps

        for (step in 0 until steps) {
            if (stepPuck(stepDt)) {
                break
            }
        }
    }

    /** إرجاع اللاعبين إلى موقع البداية الأصلي. */
    private fun resetPaddles() {
        paddles[0].x = 120f
        paddles[0].y = H / 2
        paddles[0].vx = 0f
        paddles[0].vy = 0f

        paddles[1].x = W - 120f
        paddles[1].y = H / 2
        paddles[1].vx = 0f
        paddles[1].vy = 0f

        aiTargetX = W - 120f
        aiTargetY = H / 2
        aiTimer = 0f
    }

    private fun resetPuck(conceding: Int) {
        resetPaddles()

        puck.x = W / 2
        puck.y = H / 2
        puck.vx = 0f
        puck.vy = 0f

        serveSide = conceding
        serveTimer = SERVE_DELAY
    }

    private fun launch() {
        val dir = if (serveSide == 0) -1f else 1f

        puck.vx = dir * SERVE_SPEED
        puck.vy = (Random.nextFloat() * 2f - 1f) * 120f
    }

    private fun movePaddle(i: Int, dt: Float) {
        val p = paddles[i]

        p.vx = input[i][0] * PADDLE_SPEED
        p.vy = input[i][1] * PADDLE_SPEED

        p.x += p.vx * dt
        p.y += p.vy * dt

        val r = p.r

        val minX = if (i == 0) {
            r
        } else {
            W / 2 + r
        }

        val maxX = if (i == 0) {
            W / 2 - r
        } else {
            W - r
        }

        p.x = p.x.coerceIn(minX, maxX)
        p.y = p.y.coerceIn(r, H - r)
    }

    /** يعيد true إذا حدث هدف. */
    private fun stepPuck(dt: Float): Boolean {
        val p = puck
        val r = p.r

        p.x += p.vx * dt
        p.y += p.vy * dt

        // الاحتكاك.
        val damp = max(0f, 1f - FRICTION * dt)

        p.vx *= damp
        p.vy *= damp

        // الاصطدام بالمضربين.
        collide(paddles[0])
        collide(paddles[1])

        // الجدار العلوي.
        if (p.y < r) {
            p.y = r
            p.vy = abs(p.vy) * BOUNCE

            sounds.add(Sfx.WALL)
        }

        // الجدار السفلي.
        if (p.y > H - r) {
            p.y = H - r
            p.vy = -abs(p.vy) * BOUNCE

            sounds.add(Sfx.WALL)
        }

        val inMouth =
            p.y > GOAL_TOP && p.y < GOAL_BOTTOM

        // الجدار الأيسر: يرتد القرص خارج فتحة المرمى فقط.
        if (!inMouth && p.x < r) {
            p.x = r
            p.vx = abs(p.vx) * BOUNCE

            sounds.add(Sfx.WALL)
        }

        // هدف على الجانب الأيسر.
        if (p.x < 0f) {
            goal(1)
            return true
        }

        // الجدار الأيمن: يرتد القرص خارج فتحة المرمى فقط.
        if (!inMouth && p.x > W - r) {
            p.x = W - r
            p.vx = -abs(p.vx) * BOUNCE

            sounds.add(Sfx.WALL)
        }

        // هدف على الجانب الأيمن.
        if (p.x > W) {
            goal(0)
            return true
        }

        // تحديد السرعة القصوى للقرص.
        val sp = sqrt(p.vx * p.vx + p.vy * p.vy)

        if (sp > MAX_SPEED) {
            p.vx *= MAX_SPEED / sp
            p.vy *= MAX_SPEED / sp
        }

        return false
    }

    private fun collide(q: Body) {
        val p = puck

        val dx = p.x - q.x
        val dy = p.y - q.y

        val minD = p.r + q.r
        val d2 = dx * dx + dy * dy

        if (d2 >= minD * minD || d2 < 1e-4f) {
            return
        }

        val d = sqrt(d2)
        val nx = dx / d
        val ny = dy / d

        // إخراج القرص من التداخل مع المضرب.
        p.x = q.x + nx * minD
        p.y = q.y + ny * minD

        val vn =
            (p.vx - q.vx) * nx +
                (p.vy - q.vy) * ny

        if (vn < 0f) {
            val j = -(1f + BOUNCE) * vn

            p.vx += j * nx
            p.vy += j * ny

            sounds.add(Sfx.HIT)
        }
    }

    private fun goal(scorer: Int) {
        score[scorer]++

        // تستقبل الواجهة هذا الحدث لتشغيل صوت الشباك.
        sounds.add(Sfx.GOAL)

        goalFlash = GOAL_FLASH_TIME
        flashSide = 1 - scorer

        if (overtime || score[scorer] >= winGoals) {
            finish(scorer)
            return
        }

        // المستقبِل للهدف يبدأ الإرسال ويعود اللاعبان لمكانهما.
        resetPuck(1 - scorer)
    }

    private fun finish(w: Int) {
        over = true
        winner = w

        endIn = END_SOUND_DELAY

        if (w >= 0) {
            sounds.add(Sfx.WIN)
        }

        resetPaddles()

        puck.x = W / 2
        puck.y = H / 2
        puck.vx = 0f
        puck.vy = 0f
    }

    private fun predictY(targetX: Float): Float {
        val p = puck

        if (p.vx <= 0f) {
            return p.y
        }

        val t = (targetX - p.x) / p.vx
        val lo = p.r
        val span = H - 2 * p.r

        var v =
            (p.y + p.vy * t - lo) % (2 * span)

        if (v < 0f) {
            v += 2 * span
        }

        if (v > span) {
            v = 2 * span - v
        }

        return lo + v
    }

    private fun updateAi(dt: Float) {
        if (serveTimer > 0f) {
            aiTargetX = W - 120f
            aiTargetY = H / 2
        } else {
            aiTimer -= dt

            if (aiTimer <= 0f) {
                aiTimer = ai.reaction

                val err =
                    (Random.nextFloat() * 2f - 1f) * ai.error

                if (puck.vx > 0f) {
                    aiTargetX = W * 0.82f
                    aiTargetY = predictY(aiTargetX) + err
                } else if (puck.x > W * 0.5f) {
                    aiTargetX = min(
                        W - paddles[1].r,
                        puck.x + 25f
                    )
                    aiTargetY = puck.y + err
                } else {
                    aiTargetX = W * 0.78f
                    aiTargetY = H / 2
                }
            }
        }

        val q = paddles[1]

        val dx = aiTargetX - q.x
        val dy = aiTargetY - q.y
        val m = sqrt(dx * dx + dy * dy)

        if (m > 4f) {
            val k =
                min(1f, m / 60f) *
                    (ai.speed / PADDLE_SPEED)

            input[1][0] = dx / m * k
            input[1][1] = dy / m * k
        } else {
            input[1][0] = 0f
            input[1][1] = 0f
        }
    }
}
