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
 */
class SpeechBubbleDrawable(
    fillColor: Int,
    private val density: Float,
) : Drawable() {
    private val tail = 10f * density
    private val radius = 18f * density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = fillColor }
    private val shadow = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x1F2B1E14 }
    private val path = Path()
    private val box = RectF()

    override fun onBoundsChange(bounds: Rect) {
        super.onBoundsChange(bounds)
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
