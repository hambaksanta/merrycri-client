// ui/tree/SpeechBubbleDrawable.kt
package com.hambaksanta.merrycri.ui.tree

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.Drawable

/**
 * 트리 옆 말풍선 바탕. 담당: A
 * 둥근 흰 카드 + 왼쪽 아래로 살짝 휘어 내려가는 꼬리(트리를 가리킴). 테두리 없이 아래로 은은한 그림자 한 겹.
 * 꼬리 높이([tail])만큼 아래가 비므로, 글을 넣는 뷰는 아래 여백을 그만큼 더 둔다.
 * [tailLeft]가 true면 꼬리를 왼쪽 옆에 단다 (친구 카드의 1등 점수 말풍선: 옆 이름을 가리킴).
 *   그때는 왼쪽이 꼬리 폭만큼 비므로 글을 넣는 뷰는 왼쪽 여백을 그만큼 더 둔다. 모서리는 알약처럼 둥글게.
 */
class SpeechBubbleDrawable(
    fillColor: Int,
    private val density: Float,
    private val tailLeft: Boolean = false,
) : Drawable() {
    private val tail = 10f * density
    private val radius = 18f * density
    private val sideTail = 7f * density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = fillColor }
    private val shadow = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x1F2B1E14 }
    private val path = Path()
    private val box = RectF()

    override fun onBoundsChange(bounds: Rect) {
        super.onBoundsChange(bounds)
        if (tailLeft) {
            buildLeftTail(bounds)
            return
        }
        val left = bounds.left.toFloat()
        val top = bounds.top.toFloat()
        val right = bounds.right.toFloat()
        val bottom = bounds.bottom - tail - 2f * density // 그림자 자리
        box.set(left, top, right, bottom)
        path.reset()
        path.addRoundRect(box, radius, radius, Path.Direction.CW)
        // 꼬리: 왼쪽에서 조금 들어온 곳에서 시작해 왼쪽 아래로 부드럽게 빠진다
        val start = left + radius + 4f * density
        val width = 16f * density
        val tip = start - 9f * density
        val tailPath = Path().apply {
            moveTo(start, bottom - 1f)
            lineTo(start + width, bottom - 1f)
            quadTo(start + width * 0.35f, bottom + tail * 0.55f, tip, bottom + tail)
            quadTo(start + width * 0.1f, bottom + tail * 0.45f, start, bottom - 1f)
            close()
        }
        path.op(tailPath, Path.Op.UNION)
    }

    /** 옆 꼬리: 알약 모양 몸통 왼쪽 가운데보다 조금 위에서 왼쪽 위로 살짝 휘어 나간다 */
    private fun buildLeftTail(bounds: Rect) {
        val left = bounds.left.toFloat()
        val bodyLeft = left + sideTail
        val bottom = bounds.bottom - 2f * density // 그림자 자리
        box.set(bodyLeft, bounds.top.toFloat(), bounds.right.toFloat(), bottom)
        val r = minOf(radius, box.height() / 2f)
        path.reset()
        path.addRoundRect(box, r, r, Path.Direction.CW)
        val cy = box.centerY()
        val half = 5f * density
        val inner = bodyLeft + 3f * density
        val tipY = maxOf(box.top + density, cy - half * 1.9f)
        val tailPath = Path().apply {
            moveTo(inner, cy - half)
            quadTo(bodyLeft - sideTail * 0.3f, cy - half * 1.1f, left, tipY)
            quadTo(bodyLeft - sideTail * 0.15f, cy + half * 0.1f, inner, cy + half)
            close()
        }
        path.op(tailPath, Path.Op.UNION)
    }

    override fun draw(canvas: Canvas) {
        canvas.save()
        canvas.translate(0f, 2f * density)
        canvas.drawPath(path, shadow)
        canvas.restore()
        canvas.drawPath(path, fill)
    }

    override fun setAlpha(alpha: Int) {
        fill.alpha = alpha
        shadow.alpha = alpha * 0x1F / 255
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        fill.colorFilter = colorFilter
        invalidateSelf()
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
