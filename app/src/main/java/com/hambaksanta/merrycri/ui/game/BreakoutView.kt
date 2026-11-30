// ui/game/BreakoutView.kt
package com.hambaksanta.merrycri.ui.game

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import androidx.core.content.ContextCompat
import com.hambaksanta.merrycri.R
import kotlin.math.abs
import kotlin.random.Random

/** 선물 벽돌깨기 결과를 전달받는 콜백. 담당: C */
interface BreakoutListener {
    fun onScoreChanged(score: Int)
    fun onLivesChanged(lives: Int)
    fun onTimeChanged(secondsLeft: Int)
    fun onBrickHit(golden: Boolean, scoreGained: Int)
    fun onLifeLost()
    fun onGameOver(finalScore: Int)
    /** 보드를 다 깨서 다음 레벨(새 벽돌 배치 패턴)로 넘어갈 때 호출. */
    fun onLevelUp(level: Int)
    /** 연속으로 벽돌을 깰 때의 콤보 배율(x1~x3)이 바뀔 때마다 호출. */
    fun onComboChanged(multiplier: Int)
    /** 남은 시간이 점수 부스터 구간(마지막 10초)에 들어가거나 나올 때 호출. */
    fun onTimeBoostChanged(active: Boolean)
}

/**
 * 크리스마스 테마 벽돌깨기(선물 상자 깨기) 게임 뷰.
 * 60초 제한시간 · 목숨 3개 · 일반 상자 10점 · 황금 상자 30점.
 * 공 2개가 가운데 쪽으로 좁게 퍼지며 동시에 움직이고, 둘 중 하나라도 바닥에 떨어지면
 * 그 즉시 목숨이 깎이고 공 2개로 다시 시작한다. 모든 벽돌을 깨면 보너스 점수와 함께
 * 새 보드가 생성되고 공 속도가 올라간다.
 */
class BreakoutView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    var listener: BreakoutListener? = null

    // ===== 게임 상수 =====
    private val totalMillis = GAME_DURATION_MS
    private val maxLives = 3
    private val rows = 13
    private val cols = 7
    private val goldenChance = 0.12
    private val baseSpeedPxPerSec = 860f
    private val speedStepUp = 1.12f
    private val maxSpeedSteps = 3
    private val clearBonusScore = 50
    private val normalBrickScore = 10
    private val goldenBrickScore = 30
    /** 남은 시간이 이 초 이하면 점수 부스터가 켜진다. */
    private val timeBoostThresholdSec = 10
    private val timeBoostMultiplier = 2
    private val ballCount = 2
    private val brickAreaTopRatio = 0.07f
    private val brickAreaBottomRatio = 0.62f
    private val maxComboMultiplier = 3
    private val patternCount = 3

    // ===== 상태 =====
    private var score = 0
    private var lives = maxLives
    private var remainingMillis = totalMillis
    private var speedSteps = 0
    private var level = 1
    private var combo = 0
    private var timeBoostActive = false
    private var running = false
    private var started = false
    private var gameOver = false

    private data class Brick(val rect: RectF, val golden: Boolean, var alive: Boolean = true)

    private data class Ball(var x: Float = 0f, var y: Float = 0f, var dx: Float = 0f, var dy: Float = 0f)

    private var bricks: MutableList<Brick> = mutableListOf()
    private val paddleRect = RectF()
    private var paddleWidth = 0f
    private var paddleHeight = 0f

    private var balls: MutableList<Ball> = mutableListOf()
    private var ballRadius = 0f

    private var lastSecondReported = -1
    private var lastFrameTime = 0L

    // ===== Paint =====
    private val paddlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.white)
    }
    private val paddleStripePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.berry)
    }
    private val ballPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.white)
        style = Paint.Style.STROKE
        strokeWidth = 5f
        strokeCap = Paint.Cap.ROUND
    }
    private val ballCorePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.white)
    }
    private val brickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.pine)
    }
    private val brickAltPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.berry)
    }
    private val brickGoldenPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.gold)
    }
    private val brickRibbonPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.gold)
        strokeWidth = 3f
    }
    private val brickRibbonGoldenPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.night)
        strokeWidth = 3f
    }

    private val handler = Handler(Looper.getMainLooper())
    private val frameRunnable = object : Runnable {
        override fun run() {
            if (!running) return
            val now = SystemClock.elapsedRealtime()
            val dt = if (lastFrameTime == 0L) FRAME_DELAY_MS else (now - lastFrameTime)
            lastFrameTime = now
            update(dt.coerceAtMost(48L))
            invalidate()
            handler.postDelayed(this, FRAME_DELAY_MS)
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w <= 0 || h <= 0) return
        paddleWidth = w * 0.26f
        paddleHeight = h * 0.025f
        ballRadius = w * 0.018f
        resetPaddleAndBalls(w, h)
        if (bricks.isEmpty()) generateBricks(w)
    }

    private fun resetPaddleAndBalls(w: Int = width, h: Int = height) {
        val paddleY = h * 0.92f
        val paddleCenterX = (w / 2f).coerceIn(paddleWidth / 2f, w - paddleWidth / 2f)
        paddleRect.set(
            paddleCenterX - paddleWidth / 2f,
            paddleY,
            paddleCenterX + paddleWidth / 2f,
            paddleY + paddleHeight,
        )
        val speed = baseSpeedPxPerSec * speedMultiplier()
        val newBalls = mutableListOf<Ball>()
        for (i in 0 until ballCount) {
            // 패들 위에서 서로 다른 각도로 출발하되, 가운데를 보도록 좁게 퍼지게 함
            val spread = (i - (ballCount - 1) / 2f) * 0.15f
            val startX = (paddleRect.centerX() + spread * paddleWidth * 0.3f)
                .coerceIn(ballRadius, w - ballRadius)
            newBalls.add(
                Ball(
                    x = startX,
                    y = paddleRect.top - ballRadius - 4f,
                    dx = speed * (spread.coerceIn(-1f, 1f)).let { if (it == 0f) (if (Random.nextBoolean()) 0.15f else -0.15f) else it },
                    dy = -speed,
                ),
            )
        }
        // dx/dy가 speed를 넘지 않도록 정규화
        for (ball in newBalls) {
            val mag = kotlin.math.hypot(ball.dx.toDouble(), ball.dy.toDouble()).toFloat()
            if (mag > 0f) {
                val scale = speed / mag
                ball.dx *= scale
                ball.dy *= scale
            }
        }
        balls = newBalls
    }

    private fun speedMultiplier(): Float {
        var m = 1f
        repeat(speedSteps) { m *= speedStepUp }
        return m
    }

    private fun rescaleBallsToCurrentSpeed() {
        val speed = baseSpeedPxPerSec * speedMultiplier()
        for (ball in balls) {
            val mag = kotlin.math.hypot(ball.dx.toDouble(), ball.dy.toDouble()).toFloat()
            if (mag > 0f) {
                val scale = speed / mag
                ball.dx *= scale
                ball.dy *= scale
            }
        }
    }

    private fun generateBricks(w: Int) {
        val marginX = w * 0.035f
        val top = height * brickAreaTopRatio
        val bottom = height * brickAreaBottomRatio
        val gapX = w * 0.012f
        val gapY = height * 0.009f
        val brickW = (w - marginX * 2 - gapX * (cols - 1)) / cols
        val brickH = (bottom - top - gapY * (rows - 1)) / rows
        val pattern = (level - 1) % patternCount
        val newBricks = mutableListOf<Brick>()
        for (row in 0 until rows) {
            for (col in 0 until cols) {
                if (!isCellFilled(row, col, pattern)) continue
                val left = marginX + col * (brickW + gapX)
                val t = top + row * (brickH + gapY)
                val rect = RectF(left, t, left + brickW, t + brickH)
                val golden = Random.nextDouble() < goldenChance
                newBricks.add(Brick(rect, golden))
            }
        }
        bricks = newBricks
    }

    /**
     * 레벨(=깬 보드 수)에 따라 벽돌 배치 모양을 바꿔서 매번 같은 네모 그리드가 반복되지 않게 한다.
     * 0: 꽉 찬 네모 그리드 한가운데에 작은 반짝이(별) 모양만 벽돌 없이 비워 둠,
     * 1: 가운데가 넓은 트리(다이아몬드) 모양, 2: 체크무늬(구멍 뚫린 패턴). 3개를 순환.
     */
    private fun isCellFilled(row: Int, col: Int, pattern: Int): Boolean = when (pattern) {
        0 -> !isCenterSparkleCell(row, col)
        1 -> {
            val midRow = (rows - 1) / 2f
            val maxDist = midRow.coerceAtLeast(1f)
            val dist = abs(row - midRow)
            val remove = ((dist / maxDist) * (cols / 2f)).toInt()
            col >= remove && col < cols - remove
        }
        else -> (row + col) % 2 == 0
    }

    /** 그리드 한가운데 5x5 자리에 작은 반짝이(별) 모양을 그려서 그 자리만 벽돌을 비운다. */
    private fun isCenterSparkleCell(row: Int, col: Int): Boolean {
        val pattern = listOf(
            "..#..",
            ".#.#.",
            "#.#.#",
            ".#.#.",
            "..#..",
        )
        val r0 = (rows - pattern.size) / 2
        val c0 = (cols - pattern[0].length) / 2
        val lr = row - r0
        val lc = col - c0
        if (lr < 0 || lr >= pattern.size || lc < 0 || lc >= pattern[0].length) return false
        return pattern[lr][lc] == '#'
    }

    /** 처음 탭하면 호출. */
    fun start() {
        if (started) return
        started = true
        gameOver = false
        running = true
        lastFrameTime = 0L
        listener?.onScoreChanged(score)
        listener?.onLivesChanged(lives)
        listener?.onTimeChanged((remainingMillis / 1000).toInt())
        handler.post(frameRunnable)
    }

    fun pauseGame() {
        running = false
        handler.removeCallbacks(frameRunnable)
    }

    fun resumeGame() {
        if (started && !gameOver) {
            running = true
            lastFrameTime = 0L
            handler.post(frameRunnable)
        }
    }

    fun restart() {
        handler.removeCallbacks(frameRunnable)
        score = 0
        lives = maxLives
        remainingMillis = totalMillis
        speedSteps = 0
        level = 1
        combo = 0
        timeBoostActive = false
        started = false
        gameOver = false
        running = false
        lastSecondReported = -1
        if (width > 0) {
            generateBricks(width)
            resetPaddleAndBalls()
        }
        invalidate()
    }

    private fun update(dtMs: Long) {
        remainingMillis -= dtMs
        if (remainingMillis <= 0) {
            remainingMillis = 0
            endGame()
            return
        }
        val secLeft = (remainingMillis / 1000).toInt()
        if (secLeft != lastSecondReported) {
            lastSecondReported = secLeft
            listener?.onTimeChanged(secLeft)
        }
        // secLeft는 남은 밀리초를 1000으로 나눠 버린 값이라, 마지막 1초(999ms~0ms) 구간은
        // secLeft == 0으로 찍힌다. 여기서 1..timeBoostThresholdSec만 넣으면 끝나기 직전
        // 그 마지막 1초 동안 깜빡임이 먼저 꺼져버려서, 0도 포함해 게임이 끝날 때까지 깜빡이게 한다.
        val boosted = secLeft in 0..timeBoostThresholdSec
        if (boosted != timeBoostActive) {
            timeBoostActive = boosted
            listener?.onTimeBoostChanged(timeBoostActive)
        }

        val dtSec = dtMs / 1000f
        val fallenBalls = mutableListOf<Ball>()

        for (ball in balls) {
            ball.x += ball.dx * dtSec
            ball.y += ball.dy * dtSec

            // 좌우 벽
            if (ball.x - ballRadius < 0) {
                ball.x = ballRadius
                ball.dx = abs(ball.dx)
            } else if (ball.x + ballRadius > width) {
                ball.x = width - ballRadius
                ball.dx = -abs(ball.dx)
            }
            // 위쪽 벽
            if (ball.y - ballRadius < 0) {
                ball.y = ballRadius
                ball.dy = abs(ball.dy)
            }

            // 패들
            if (ball.dy > 0 &&
                ball.y + ballRadius >= paddleRect.top &&
                ball.y - ballRadius <= paddleRect.bottom &&
                ball.x >= paddleRect.left &&
                ball.x <= paddleRect.right
            ) {
                ball.y = paddleRect.top - ballRadius
                val hitOffset = (ball.x - paddleRect.centerX()) / (paddleWidth / 2f)
                val speed = kotlin.math.hypot(ball.dx.toDouble(), ball.dy.toDouble()).toFloat()
                val clampedOffset = hitOffset.coerceIn(-1f, 1f)
                ball.dx = speed * clampedOffset * 0.9f
                ball.dy = -kotlin.math.sqrt((speed * speed - ball.dx * ball.dx).coerceAtLeast(1f))
            }

            // 바닥으로 떨어짐 -> 하나라도 떨어지면 아래에서 바로 목숨을 깎는다
            if (ball.y - ballRadius > height) {
                fallenBalls.add(ball)
                continue
            }

            // 벽돌 충돌 (가장 먼저 겹치는 하나만 처리)
            for (brick in bricks) {
                if (!brick.alive) continue
                val expanded = RectF(
                    brick.rect.left - ballRadius,
                    brick.rect.top - ballRadius,
                    brick.rect.right + ballRadius,
                    brick.rect.bottom + ballRadius,
                )
                if (expanded.contains(ball.x, ball.y)) {
                    brick.alive = false
                    combo += 1
                    val multiplier = combo.coerceAtMost(maxComboMultiplier)
                    listener?.onComboChanged(multiplier)
                    val base = if (brick.golden) goldenBrickScore else normalBrickScore
                    val boost = if (timeBoostActive) timeBoostMultiplier else 1
                    val gained = base * multiplier * boost
                    score += gained
                    listener?.onScoreChanged(score)
                    listener?.onBrickHit(brick.golden, gained)
                    val hitFromSide = ball.x < brick.rect.left || ball.x > brick.rect.right
                    if (hitFromSide) ball.dx = -ball.dx else ball.dy = -ball.dy
                    break
                }
            }
        }

        // 공이 하나라도 바닥에 떨어지면 남은 공과 상관없이 바로 목숨이 깎이고 공 2개로 다시 시작한다
        if (fallenBalls.isNotEmpty()) {
            lives -= 1
            listener?.onLivesChanged(lives)
            listener?.onLifeLost()
            if (combo != 0) {
                combo = 0
                listener?.onComboChanged(0)
            }
            if (lives <= 0) {
                endGame()
                return
            }
            resetPaddleAndBalls()
            return
        }

        if (bricks.none { it.alive }) {
            score += clearBonusScore
            listener?.onScoreChanged(score)
            if (speedSteps < maxSpeedSteps) speedSteps += 1
            level += 1
            listener?.onLevelUp(level)
            generateBricks(width)
            rescaleBallsToCurrentSpeed()
        }
    }

    private fun endGame() {
        running = false
        gameOver = true
        handler.removeCallbacks(frameRunnable)
        if (timeBoostActive) {
            timeBoostActive = false
            listener?.onTimeBoostChanged(false)
        }
        listener?.onGameOver(score)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.action) {
            MotionEvent.ACTION_DOWN -> {
                if (!started) {
                    start()
                    return true
                }
            }
            MotionEvent.ACTION_MOVE -> {
                val half = paddleWidth / 2f
                val centerX = event.x.coerceIn(half, width - half)
                paddleRect.set(centerX - half, paddleRect.top, centerX + half, paddleRect.bottom)
            }
        }
        return true
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        for (brick in bricks) {
            if (!brick.alive) continue
            val base = when {
                brick.golden -> brickGoldenPaint
                bricks.indexOf(brick) % 2 == 0 -> brickPaint
                else -> brickAltPaint
            }
            canvas.drawRoundRect(brick.rect, 10f, 10f, base)
            val ribbon = if (brick.golden) brickRibbonGoldenPaint else brickRibbonPaint
            val cx = brick.rect.centerX()
            canvas.drawLine(cx, brick.rect.top, cx, brick.rect.bottom, ribbon)
            canvas.drawLine(brick.rect.left, brick.rect.centerY(), brick.rect.right, brick.rect.centerY(), ribbon)
        }

        canvas.drawRoundRect(paddleRect, paddleHeight / 2f, paddleHeight / 2f, paddlePaint)
        val stripeW = paddleWidth / 7f
        var sx = paddleRect.left
        var draw = false
        while (sx < paddleRect.right) {
            if (draw) {
                canvas.drawRect(
                    sx, paddleRect.top,
                    (sx + stripeW).coerceAtMost(paddleRect.right), paddleRect.bottom,
                    paddleStripePaint,
                )
            }
            sx += stripeW
            draw = !draw
        }

        for (ball in balls) {
            canvas.drawCircle(ball.x, ball.y, ballRadius * 0.4f, ballCorePaint)
            val arm = ballRadius
            canvas.drawLine(ball.x - arm, ball.y, ball.x + arm, ball.y, ballPaint)
            canvas.drawLine(ball.x, ball.y - arm, ball.x, ball.y + arm, ballPaint)
            canvas.drawLine(ball.x - arm * 0.7f, ball.y - arm * 0.7f, ball.x + arm * 0.7f, ball.y + arm * 0.7f, ballPaint)
            canvas.drawLine(ball.x - arm * 0.7f, ball.y + arm * 0.7f, ball.x + arm * 0.7f, ball.y - arm * 0.7f, ballPaint)
        }
    }

    override fun onDetachedFromWindow() {
        handler.removeCallbacks(frameRunnable)
        super.onDetachedFromWindow()
    }

    companion object {
        private const val GAME_DURATION_MS = 60_000L
        private const val FRAME_DELAY_MS = 16L
    }
}
