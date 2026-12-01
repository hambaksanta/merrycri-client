// ui/tree/FlipCountdownView.kt
package com.hambaksanta.merrycri.ui.tree

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.SystemClock
import android.util.AttributeSet
import android.util.TypedValue
import android.view.View
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import com.hambaksanta.merrycri.R
import java.time.Duration
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

/**
 * 트리 탭 맨 위: 크리스마스(12/25 0시, 한국 시간)까지 남은 일·시·분·초를 넘김 시계(플립 카드)로 보여준다. 담당: A
 * - 숫자 카드: 엽서 종이색 + 가운데 접힌 선, 숫자는 우표 빨강 (앱 톤)
 * - 숫자가 바뀌면 위쪽 반이 아래로 접히고 새 숫자의 아래쪽 반이 펼쳐진다 (실제 넘김 시계처럼)
 * - 맨 위 '크리스마스까지', 날짜 카드 앞에 'D-' 카드 → 한눈에 D-day로 읽히게
 * - 카드 위 작은 글자: DAYS · HOURS · MIN · SEC (엽서 꾸밈 글꼴). 밤하늘에서는 흰 글자 → [setOnDark]
 * 크리스마스가 지나면 00으로 멈춘다. 기기에서 애니메이션을 끄면 넘기지 않고 바로 바뀐다.
 */
class FlipCountdownView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    private val density = resources.displayMetrics.density
    private val paperPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ContextCompat.getColor(context, R.color.postcard_paper) }
    private val shadePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x14000000 }
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x26000000 }
    private val foldPaint = Paint().apply {
        color = 0x2E4A3322
        strokeWidth = max(1f, density)
    }
    private val digitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.berry)
        textAlign = Paint.Align.CENTER
        typeface = ResourcesCompat.getFont(context, R.font.memoment_kkukkukk) ?: Typeface.DEFAULT_BOLD
        isFakeBoldText = true
    }
    private val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = ResourcesCompat.getFont(context, R.font.memoment_kkukkukk) ?: Typeface.DEFAULT_BOLD
        isFakeBoldText = true
        textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 17f, resources.displayMetrics)
    }
    private val title = context.getString(R.string.tree_countdown_title)
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = ResourcesCompat.getFont(context, R.font.ef_jejudoldam)
        textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 10.5f, resources.displayMetrics)
    }

    /** 지금 보이는 8자리와, 넘기는 중인 자리의 이전 숫자·시작 시각 */
    private val shown = CharArray(DIGITS) { '0' }
    private val previous = CharArray(DIGITS) { '0' }
    private val flipStart = LongArray(DIGITS)
    private val animate = ValueAnimator.areAnimatorsEnabled()
    private var target: ZonedDateTime = christmas()
    private var running = false

    // 크기 (onSizeChanged)
    private var cardW = 0f
    private var cardH = 0f
    private var innerGap = 0f
    private var groupGap = 0f
    private var labelH = 0f
    private var titleH = 0f
    private var prefixW = 0f
    private var startX = 0f
    private val rect = RectF()

    init {
        setOnDark(false)
        contentDescription = context.getString(R.string.tree_countdown_cd)
        update(initial = true)
    }

    /** 밤하늘(Lv4·5)에서는 위 작은 글자를 흰색으로 */
    fun setOnDark(dark: Boolean) {
        labelPaint.color = if (dark) 0xFFFFFFFF.toInt() else ContextCompat.getColor(context, R.color.ink)
        titlePaint.color = labelPaint.color
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        // 'D-' 카드 + 숫자 카드 8장 + 간격이 폭의 [FILL]만 쓰게 (양옆에 숨 쉴 틈), 카드는 최대 32dp
        val w = cardWidthFor(width)
        val h = titleHeight(w) + labelRowHeight(w) + w * 1.38f
        setMeasuredDimension(width, resolveSize(h.toInt(), heightMeasureSpec))
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        cardW = cardWidthFor(w)
        cardH = cardW * 1.38f
        innerGap = cardW * 0.12f
        groupGap = cardW * 0.45f
        prefixW = cardW * PREFIX_UNITS
        // 글자 크기도 카드 크기에 비례 (폰·태블릿이 같은 비율로 보이게)
        titlePaint.textSize = titleSize(cardW)
        labelPaint.textSize = labelSize(cardW)
        titleH = titleHeight(cardW)
        labelH = h - cardH // 제목 + 작은 글자 줄
        digitPaint.textSize = cardH * 0.74f
        val total = prefixW + cardW * PREFIX_GAP_UNITS + 8 * cardW + 4 * innerGap + 3 * groupGap
        startX = (w - total) / 2f
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        running = true
        tick()
    }

    override fun onDetachedFromWindow() {
        running = false
        removeCallbacks(ticker)
        super.onDetachedFromWindow()
    }

    private val ticker = Runnable { tick() }

    private fun tick() {
        if (!running) return
        update(initial = false)
        // 다음 초가 바뀌는 순간에 맞춰 다시
        val now = System.currentTimeMillis()
        postDelayed(ticker, 1000 - now % 1000 + 5)
    }

    private fun update(initial: Boolean) {
        val left = Duration.between(ZonedDateTime.now(ZONE), target).let { if (it.isNegative) Duration.ZERO else it }
        val total = left.seconds
        val days = min(99L, total / 86_400)
        val text = String.format(Locale.ROOT, "%02d%02d%02d%02d", days, total % 86_400 / 3_600, total % 3_600 / 60, total % 60)
        val now = SystemClock.uptimeMillis()
        for (i in 0 until DIGITS) {
            val c = text[i]
            if (c != shown[i]) {
                previous[i] = if (initial) c else shown[i]
                shown[i] = c
                flipStart[i] = if (initial || !animate) 0L else now
            }
        }
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (cardW <= 0f) return
        val now = SystemClock.uptimeMillis()
        var flipping = false
        val top = labelH
        // 맨 위 '크리스마스까지'
        canvas.drawText(title, width / 2f, titlePaint.textSize * 0.92f, titlePaint)
        // 'D-' 카드 (넘기지 않음)
        drawPrefix(canvas, startX, top)
        var x = startX + prefixW + cardW * PREFIX_GAP_UNITS
        for (g in 0 until 4) {
            // 묶음 위 작은 글자
            val groupW = 2 * cardW + innerGap
            canvas.drawText(LABELS[g], x + groupW / 2f, labelH - 5 * density, labelPaint)
            for (k in 0 until 2) {
                val i = g * 2 + k
                val t = if (flipStart[i] == 0L) 1f else ((now - flipStart[i]).toFloat() / FLIP_MS).coerceIn(0f, 1f)
                if (t < 1f) flipping = true
                drawCard(canvas, x, top, shown[i], previous[i], t)
                x += cardW + if (k == 0) innerGap else 0f
            }
            x += groupGap
        }
        if (flipping) postInvalidateOnAnimation()
    }

    private fun cardWidthFor(width: Int): Float = min(MAX_CARD_DP * density, width * FILL / UNITS)

    /** '크리스마스까지' 글자 크기: 카드 폭의 0.8 (태블릿 약 26dp) */
    private fun titleSize(card: Float): Float = max(14 * density, card * 0.8f)

    /** DAYS·HOURS… 작은 글자 크기 */
    private fun labelSize(card: Float): Float = max(9 * density, card * 0.34f)

    private fun titleHeight(card: Float): Float = titleSize(card) + card * 0.45f

    private fun labelRowHeight(card: Float): Float = labelSize(card) + card * 0.2f + 4 * density

    /** 날짜 카드 앞의 'D-' (숫자 카드와 같은 종이 카드, 조금 넓게) */
    private fun drawPrefix(canvas: Canvas, left: Float, top: Float) {
        val r = cardW * 0.16f
        rect.set(left, top + density, left + prefixW, top + cardH + density)
        canvas.drawRoundRect(rect, r, r, shadowPaint)
        rect.set(left, top, left + prefixW, top + cardH)
        canvas.drawRoundRect(rect, r, r, paperPaint)
        val baseline = top + cardH / 2f + digitPaint.textSize * 0.36f
        canvas.drawText(PREFIX, left + prefixW / 2f, baseline, digitPaint)
    }

    /** 숫자 카드 한 장. [t] 0→1 동안 이전 숫자 [old]에서 새 숫자 [new]로 넘긴다 */
    private fun drawCard(canvas: Canvas, left: Float, top: Float, new: Char, old: Char, t: Float) {
        val r = cardW * 0.16f
        val mid = top + cardH / 2f
        // 그림자 + 종이
        rect.set(left, top + density, left + cardW, top + cardH + density)
        canvas.drawRoundRect(rect, r, r, shadowPaint)
        rect.set(left, top, left + cardW, top + cardH)
        canvas.drawRoundRect(rect, r, r, paperPaint)

        val cx = left + cardW / 2f
        val baseline = mid + digitPaint.textSize * 0.36f
        if (t >= 1f) {
            canvas.drawText(new.toString(), cx, baseline, digitPaint)
        } else {
            // 뒤에 깔린 것: 위쪽은 새 숫자, 아래쪽은 아직 이전 숫자
            half(canvas, left, top, mid, upper = true) { canvas.drawText(new.toString(), cx, baseline, digitPaint) }
            half(canvas, left, top, mid, upper = false) { canvas.drawText(old.toString(), cx, baseline, digitPaint) }
            // 넘어가는 날개: 앞 절반은 이전 숫자의 위쪽이 접히고, 뒤 절반은 새 숫자의 아래쪽이 펼쳐진다
            val upper = t < 0.5f
            val k = if (upper) 1f - t * 2f else (t - 0.5f) * 2f
            half(canvas, left, top, mid, upper) {
                canvas.scale(1f, max(0.001f, k), cx, mid)
                rect.set(left, top, left + cardW, top + cardH)
                canvas.drawRoundRect(rect, r, r, paperPaint)
                if (upper) canvas.drawRoundRect(rect, r, r, shadePaint)
                canvas.drawText((if (upper) old else new).toString(), cx, baseline, digitPaint)
            }
        }
        canvas.drawLine(left, mid, left + cardW, mid, foldPaint)
    }

    private inline fun half(canvas: Canvas, left: Float, top: Float, mid: Float, upper: Boolean, block: () -> Unit) {
        canvas.save()
        if (upper) canvas.clipRect(left, top, left + cardW, mid) else canvas.clipRect(left, mid, left + cardW, top + cardH)
        block()
        canvas.restore()
    }

    private companion object {
        const val DIGITS = 8
        const val PREFIX = "D-"
        const val MAX_CARD_DP = 32f
        /** 시계가 자기 폭에서 쓰는 비율. 나머지는 양옆 [알림]·[순위] 아이콘과의 틈 */
        const val FILL = 0.9f
        /** 'D-' 카드 폭(숫자 카드 몇 장 분)과 그 뒤 간격 */
        const val PREFIX_UNITS = 1.35f
        const val PREFIX_GAP_UNITS = 0.3f
        /** 한 줄 전체 폭 = 숫자 카드 몇 장 분 */
        const val UNITS = PREFIX_UNITS + PREFIX_GAP_UNITS + 8f + 4 * 0.12f + 3 * 0.45f
        const val FLIP_MS = 420L
        val LABELS = arrayOf("DAYS", "HOURS", "MIN", "SEC")
        val ZONE: ZoneId = ZoneId.of("Asia/Seoul")

        fun christmas(): ZonedDateTime {
            val today = LocalDate.now(ZONE)
            return LocalDate.of(today.year, 12, 25).atStartOfDay(ZONE)
        }
    }
}
