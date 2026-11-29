// ui/tree/WeatherView.kt
package com.hambaksanta.merrycri.ui.tree

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.os.SystemClock
import android.util.AttributeSet
import android.view.View
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

/**
 * 하늘 위에 겹쳐 그리는 날씨 효과. 담당: A
 * - 내리는 눈: 단계마다 양이 다르다 (Lv1이 가장 많이, 춥게)
 * - 반짝이는 별: Lv4(저녁)·Lv5(밤)만
 * - 눈보라: setStorm(0~1)로 세기를 정한다. 비스듬히 휘몰아치는 큰 눈송이 (첫 화면에서 장면을 바꿀 때)
 * 좌표는 그림 기준(320 x 380)으로 계산하고 뷰 크기에 맞춰 늘린다. 기기에서 애니메이션을 끄면 멈춘 한 장면만 그린다.
 */
class WeatherView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    private class Flake(val x: Float, val y: Float, val r: Float, val speed: Float, val amp: Float, val freq: Float, val phase: Float, val alpha: Int)
    private class Gust(val x: Float, val y: Float, val r: Float, val fall: Float, val wind: Float, val wobble: Float, val phase: Float, val alpha: Int)
    private class Twinkle(val x: Float, val y: Float, val period: Float, val phase: Float, val sparkle: Boolean)

    private val snowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt() }
    private val starPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFFFFF.toInt()
        strokeCap = Paint.Cap.ROUND
    }

    private var flakes: List<Flake> = emptyList()
    private var twinkles: List<Twinkle> = emptyList()
    private val gusts: List<Gust> by lazy {
        val rnd = Random(2512)
        List(STORM_COUNT) {
            Gust(
                x = rnd.nextFloat() * ART_W, y = rnd.nextFloat() * ART_H,
                r = 1.2f + rnd.nextFloat() * 2.6f, fall = 110f + rnd.nextFloat() * 150f,
                wind = 150f + rnd.nextFloat() * 120f, wobble = 4f + rnd.nextFloat() * 10f,
                phase = rnd.nextFloat() * TWO_PI, alpha = 150 + rnd.nextInt(105),
            )
        }
    }
    private var storm = 0f
    private var startTime = SystemClock.uptimeMillis()
    private var running = false

    /** 트리 단계(1~5)에 맞춰 눈 양과 별을 정한다. */
    fun setStage(stage: Int) {
        val rnd = Random(97 + stage)
        val count = SNOW_COUNT.getOrElse(stage - 1) { 40 }
        flakes = List(count) {
            Flake(
                x = rnd.nextFloat() * ART_W, y = rnd.nextFloat() * ART_H,
                r = 0.8f + rnd.nextFloat() * 1.6f, speed = 14f + rnd.nextFloat() * 26f,
                amp = 6f + rnd.nextFloat() * 8f, freq = 0.3f + rnd.nextFloat() * 0.5f,
                phase = rnd.nextFloat() * TWO_PI, alpha = (140 + rnd.nextInt(115)),
            )
        }
        twinkles = if (stage >= 4) {
            val maxY = if (stage >= 5) 200f else 150f
            List(14) {
                Twinkle(8f + rnd.nextFloat() * 304f, 6f + rnd.nextFloat() * maxY, 1.5f + rnd.nextFloat() * 1.5f, rnd.nextFloat() * TWO_PI, rnd.nextFloat() < 0.3f)
            }
        } else {
            emptyList()
        }
        invalidate()
    }

    /** 눈보라 세기 0(없음)~1(앞이 안 보일 만큼). 매 프레임 바꿔도 된다. */
    fun setStorm(level: Float) {
        val v = level.coerceIn(0f, 1f)
        if (v == storm) return
        storm = v
        invalidate()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        running = ValueAnimator.areAnimatorsEnabled()
        startTime = SystemClock.uptimeMillis()
        if (running) postInvalidateOnAnimation()
    }

    override fun onDetachedFromWindow() {
        running = false
        super.onDetachedFromWindow()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        val shouldRun = isAttachedToWindow && isShown && ValueAnimator.areAnimatorsEnabled()
        if (shouldRun && !running) {
            running = true
            postInvalidateOnAnimation()
        } else if (!shouldRun) {
            running = false
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width == 0 || height == 0) return
        val t = if (running) (SystemClock.uptimeMillis() - startTime) / 1000f else 1.2f
        val sx = width / ART_W
        val sy = height / ART_H

        for (k in twinkles) {
            val a = 0.2f + 0.8f * (0.5f + 0.5f * sin(TWO_PI * t / k.period + k.phase))
            starPaint.alpha = (a * 255).toInt()
            starPaint.style = Paint.Style.FILL
            canvas.drawCircle(k.x * sx, k.y * sy, 1.3f * sx, starPaint)
            if (k.sparkle) {
                val arm = 4f * a * sx
                starPaint.strokeWidth = 0.8f * sx
                canvas.drawLine(k.x * sx - arm, k.y * sy, k.x * sx + arm, k.y * sy, starPaint)
                canvas.drawLine(k.x * sx, k.y * sy - arm, k.x * sx, k.y * sy + arm, starPaint)
            }
        }
        for (f in flakes) {
            val y = (f.y + f.speed * t) % (ART_H + 10f) - 5f
            val x = ((f.x + f.amp * sin(TWO_PI * f.freq * t + f.phase)) % ART_W + ART_W) % ART_W
            snowPaint.alpha = f.alpha
            canvas.drawCircle(x * sx, y * sy, f.r * sx, snowPaint)
        }
        if (storm > 0f) {
            // 세기가 약할 때는 일부만, 셀수록 많이·진하게 (오른쪽 위 → 왼쪽 아래로 휘몰아침)
            val shown = (gusts.size * (0.35f + 0.65f * storm)).toInt()
            for (i in 0 until shown) {
                val g = gusts[i]
                val y = ((g.y + g.fall * t) % (ART_H + 20f) + ART_H + 20f) % (ART_H + 20f) - 10f
                val x = ((g.x - g.wind * t + g.wobble * sin(TWO_PI * 0.8f * t + g.phase)) % ART_W + ART_W) % ART_W
                snowPaint.alpha = (g.alpha * storm).toInt()
                canvas.drawCircle(x * sx, y * sy, g.r * sx, snowPaint)
            }
        }
        if (running) postInvalidateOnAnimation()
    }

    private companion object {
        const val ART_W = 320f
        const val ART_H = 380f
        const val TWO_PI = (2 * PI).toFloat()
        val SNOW_COUNT = intArrayOf(70, 35, 30, 40, 45)
        const val STORM_COUNT = 260
    }
}
