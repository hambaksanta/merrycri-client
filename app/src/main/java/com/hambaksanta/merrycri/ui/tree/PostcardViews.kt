// ui/tree/PostcardViews.kt
package com.hambaksanta.merrycri.ui.tree

import android.content.Context
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.util.AttributeSet
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.core.content.ContextCompat
import com.hambaksanta.merrycri.R
import androidx.appcompat.widget.AppCompatTextView
import kotlin.random.Random

/*
 * 받은 편지를 우표 모양 엽서로 그리는 작은 도구들. 담당: A
 * - StampDrawable: 가장자리가 반원으로 톡톡 뚫린 우표 종이 (뚫린 곳으로 뒤 바탕이 보임)
 * - PostcardPanelDrawable: 앞면 그림판 (세이지·안개·복숭아색 + 눈송이 점)
 * - PostcardLayout: 앞면·뒷면을 겹쳐 두고, 둘 중 더 긴 쪽에 맞춰 엽서 높이를 정함 (앞면은 최소 4:5)
 * - LinedTextView: 편지지처럼 줄이 그어진 글상자 (뒷면 편지 내용)
 * - MiniPostcardView: 편지 쓰기의 '엽서 고르기'에 쓰는 작은 엽서 앞면 (엽서 색 + 고른 장식)
 */

/** 가장자리를 반원으로 뚫은 우표 종이. [holeRadius]·[step]은 px */
class StampDrawable(
    color: Int,
    private val holeRadius: Float,
    private val step: Float,
) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
    private val path = Path()

    override fun onBoundsChange(bounds: Rect) {
        super.onBoundsChange(bounds)
        path.reset()
        if (bounds.isEmpty) return
        val paper = Path().apply { addRect(RectF(bounds), Path.Direction.CW) }
        val holes = Path()
        val l = bounds.left.toFloat(); val t = bounds.top.toFloat()
        val r = bounds.right.toFloat(); val b = bounds.bottom.toFloat()
        // 가로·세로 변마다 같은 간격으로 뚫되, 네 모서리에도 구멍이 오게 한다
        // (모서리를 남기면 엽서끼리 붙었을 때 하얀 종이 귀퉁이가 튀어나와 보인다)
        fun along(start: Float, end: Float, place: (Float) -> Unit) {
            val length = end - start
            if (length <= 0f) return
            val n = (length / step).toInt().coerceAtLeast(1)
            val gap = length / n
            for (i in 0..n) place(start + i * gap)
        }
        along(l, r) { x -> holes.addCircle(x, t, holeRadius, Path.Direction.CW); holes.addCircle(x, b, holeRadius, Path.Direction.CW) }
        along(t, b) { y -> holes.addCircle(l, y, holeRadius, Path.Direction.CW); holes.addCircle(r, y, holeRadius, Path.Direction.CW) }
        path.op(paper, holes, Path.Op.DIFFERENCE)
    }

    override fun draw(canvas: Canvas) = canvas.drawPath(path, paint)
    override fun setAlpha(alpha: Int) { paint.alpha = alpha }
    override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter }
    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

/** 앞면 그림판: 바탕색 + 흩날리는 눈송이 점 ([seed]마다 자리가 다름) */
class PostcardPanelDrawable(
    color: Int,
    private val seed: Int,
    private val density: Float,
) : Drawable() {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = 0x80FFFFFF.toInt() } // [A] 반투명 흰 눈
    private val rect = RectF()

    override fun draw(canvas: Canvas) {
        rect.set(bounds)
        canvas.drawRoundRect(rect, 3 * density, 3 * density, fill)
        val rnd = Random(seed)
        repeat(DOTS) {
            val x = rect.left + rnd.nextFloat() * rect.width()
            val y = rect.top + rnd.nextFloat() * rect.height()
            canvas.drawCircle(x, y, (1f + rnd.nextFloat() * 1.2f) * density, dot)
        }
    }

    override fun setAlpha(alpha: Int) { fill.alpha = alpha }
    override fun setColorFilter(colorFilter: ColorFilter?) { fill.colorFilter = colorFilter }
    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    private companion object {
        const val DOTS = 18 // [A] 눈 점은 작게·적게 (많으면 먼지처럼 보여서)
    }
}

/** 앞면·뒷면(자식 둘, 둘 다 높이 match_parent)을 겹쳐 둔다. 높이 = max(앞면 4:5, 뒷면 내용) */
class PostcardLayout @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : FrameLayout(context, attrs) {
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val inner = MeasureSpec.getSize(widthMeasureSpec) - paddingLeft - paddingRight
        val minFace = inner * 5 / 4
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            if (child.minimumHeight != minFace) child.minimumHeight = minFace // 같을 때 또 넣으면 레이아웃이 끝없이 다시 돎
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }
}

/** 편지지 줄을 긋는 글상자. 글이 없는 아래쪽까지 같은 간격으로 줄을 채운다 */
class LinedTextView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : AppCompatTextView(context, attrs) {
    private val linePaint = Paint().apply {
        style = Paint.Style.STROKE
        strokeWidth = resources.displayMetrics.density
    }

    fun setLineColor(color: Int) {
        linePaint.color = color
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val layout = layout
        if (layout != null && lineHeight > 0) {
            val gapBelow = 5 * resources.displayMetrics.density
            var y = totalPaddingTop + layout.getLineBaseline(0) + gapBelow
            val bottom = height - paddingBottom
            while (y <= bottom) {
                canvas.drawLine(paddingLeft.toFloat(), y, (width - paddingRight).toFloat(), y, linePaint)
                y += lineHeight
            }
        }
        super.onDraw(canvas)
    }
}

/**
 * [A] 편지 쓰기 화면의 엽서 뒷면 입력칸: [LinedTextView]처럼 줄 그은 종이에 직접 쓴다.
 * 줄은 칸 높이 끝까지 그려서, 아직 안 쓴 줄도 보인다.
 */
class LinedEditText @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : androidx.appcompat.widget.AppCompatEditText(context, attrs) {
    private val linePaint = Paint().apply {
        style = Paint.Style.STROKE
        strokeWidth = resources.displayMetrics.density
    }

    fun setLineColor(color: Int) {
        linePaint.color = color
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        if (lineHeight > 0) {
            val gapBelow = 5 * resources.displayMetrics.density
            val firstBaseline = layout?.takeIf { it.lineCount > 0 }?.getLineBaseline(0)?.toFloat()
                ?: (paint.fontMetrics.let { -it.ascent })
            var y = totalPaddingTop + firstBaseline + gapBelow
            // 스크롤해도 줄이 글자와 같이 움직이게 (칸보다 길게 쓰면 안에서 스크롤)
            val bottom = scrollY + height - paddingBottom
            while (y <= bottom) {
                canvas.drawLine(paddingLeft.toFloat(), y, (width - paddingRight).toFloat(), y, linePaint)
                y += lineHeight
            }
        }
        super.onDraw(canvas)
    }
}

/** 작은 엽서 앞면: 우표 종이 + 엽서 색 그림판 + 장식 하나 */
class MiniPostcardView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : FrameLayout(context, attrs) {
    private val density = resources.displayMetrics.density
    private val panel = ImageView(context).apply {
        scaleType = ImageView.ScaleType.FIT_CENTER
        val p = (9 * density).toInt()
        setPadding(p, p, p, p)
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    init {
        background = StampDrawable(ContextCompat.getColor(context, R.color.postcard_paper), 3f * density, 9f * density)
        val p = (5 * density).toInt()
        setPadding(p, p, p, p)
        addView(panel, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    fun bind(style: String, ornamentType: String?) {
        panel.background = PostcardPanelDrawable(ContextCompat.getColor(context, Postcard.colorRes(style)), style.hashCode(), density)
        panel.setImageResource(TreeArt.ornamentRes(ornamentType ?: "bauble"))
        panel.imageAlpha = if (ornamentType == null) 110 else 255 // 장식을 아직 안 골랐으면 흐리게
    }
}
