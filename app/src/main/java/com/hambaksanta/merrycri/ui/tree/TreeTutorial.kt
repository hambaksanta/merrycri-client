// ui/tree/TreeTutorial.kt
package com.hambaksanta.merrycri.ui.tree

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.button.MaterialButton
import com.hambaksanta.merrycri.R
import kotlin.math.max
import kotlin.math.min

/**
 * 첫 시작 튜토리얼 (트리 탭 위에 덮는 안내). 담당: A
 * 화면을 어둡게 덮고, 설명할 곳(시계·트리·화살표·우체통·종·트로피·친구 탭)만 둥글게 비추며 한 줄씩 설명한다.
 * [다음]이나 아무 곳이나 누르면 다음, [건너뛰기]로 끝. 한 번 보면 다시 안 뜬다 (설정 > 튜토리얼 다시 보기로 다시 볼 수 있음)
 */
object TreeTutorial {
    private const val PREFS = "tree_tutorial"
    private const val KEY_DONE = "done_v1"

    fun isDone(context: Context): Boolean = prefs(context).getBoolean(KEY_DONE, false)

    fun markDone(context: Context) = prefs(context).edit().putBoolean(KEY_DONE, true).apply()

    /** 설정 화면 '튜토리얼 다시 보기' */
    fun reset(context: Context) = prefs(context).edit().putBoolean(KEY_DONE, false).apply()

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** 안내 한 장. [target]이 없거나 안 보이면 그 장은 건너뛴다 */
    class Step(val target: () -> View?, val title: String, val body: String)

    /** 화면 맨 위(액티비티 전체)에 안내를 덮는다. 끝나면 [onFinish] */
    fun show(activity: Activity, steps: List<Step>, onFinish: () -> Unit): Overlay? {
        val shown = steps.filter { step -> step.target()?.let { it.isShown && it.width > 0 } == true }
        if (shown.isEmpty()) return null
        val root = activity.window.decorView as? ViewGroup ?: return null
        val overlay = Overlay(activity, shown, onFinish)
        root.addView(overlay, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        ViewCompat.requestApplyInsets(overlay)
        overlay.alpha = 0f
        overlay.animate().alpha(1f).setDuration(220).start()
        return overlay
    }

    @SuppressLint("ViewConstructor")
    class Overlay(
        context: Context,
        private val steps: List<Step>,
        private val onFinish: () -> Unit,
    ) : FrameLayout(context) {
        private val density = resources.displayMetrics.density
        private val dim = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xC814213D.toInt() }
        private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2.5f * density
            color = 0xE6FFFFFF.toInt()
        }
        private val path = Path().apply { fillType = Path.FillType.EVEN_ODD }
        private val hole = RectF()
        private var index = 0
        private var finished = false
        private var safeTop = 0
        private var safeBottom = 0

        private val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(18), dp(20), dp(14))
            background = GradientDrawable().apply {
                cornerRadius = 22f * density
                setColor(ContextCompat.getColor(context, R.color.cream))
            }
            elevation = 6f * density
            isClickable = true // 카드 안을 눌러도 넘어가지 않게 (버튼으로)
        }
        private val title = text(19f, R.color.ink, bold = true)
        private val body = text(15f, R.color.ink_muted, bold = false).apply {
            setLineSpacing(3f * density, 1f)
        }
        private val counter = text(13f, R.color.ink_muted, bold = false)
        private val skip = text(15f, R.color.ink_muted, bold = false).apply {
            setText(R.string.tutorial_skip)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            setOnClickListener { finish() }
        }
        private val next = MaterialButton(context).apply {
            minHeight = dp(44)
            minimumHeight = dp(44)
            insetTop = 0
            insetBottom = 0
            setOnClickListener { advance() }
        }

        init {
            setWillNotDraw(false)
            isClickable = true
            isFocusable = true
            card.addView(title)
            card.addView(body, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(6)
            })
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            row.addView(counter, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(skip)
            row.addView(next, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                marginStart = dp(4)
            })
            card.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(14)
            })
            addView(card, LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            ViewCompat.setOnApplyWindowInsetsListener(this) { _, insets ->
                val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
                safeTop = bars.top
                safeBottom = bars.bottom
                requestLayout()
                insets
            }
            bindStep()
        }

        private fun text(sp: Float, color: Int, bold: Boolean) = TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
            setTextColor(ContextCompat.getColor(context, color))
            typeface = ResourcesCompat.getFont(context, R.font.memoment_kkukkukk)
            if (bold) paint.isFakeBoldText = true
        }

        private fun dp(v: Int) = (v * density).toInt()

        private fun bindStep() {
            val step = steps[index]
            title.text = step.title
            body.text = step.body
            counter.text = context.getString(R.string.tutorial_counter, index + 1, steps.size)
            next.setText(if (index == steps.lastIndex) R.string.tutorial_done else R.string.tutorial_next)
            skip.visibility = if (index == steps.lastIndex) View.GONE else View.VISIBLE
            requestLayout()
            invalidate()
        }

        private fun advance() {
            if (index >= steps.lastIndex) {
                finish()
                return
            }
            index++
            bindStep()
        }

        fun finish() {
            if (finished) return
            finished = true
            animate().alpha(0f).setDuration(180).withEndAction {
                (parent as? ViewGroup)?.removeView(this)
                onFinish()
            }.start()
        }

        /** 비출 자리 (이 덮개 기준 좌표, 여백 포함) */
        private fun updateHole(): Boolean {
            val target = steps[index].target() ?: return false
            if (target.width == 0) return false
            val mine = IntArray(2).also { getLocationInWindow(it) }
            val loc = IntArray(2).also { target.getLocationInWindow(it) }
            val pad = 10f * density
            val left = loc[0] - mine[0] - pad
            val top = loc[1] - mine[1] - pad
            hole.set(left, top, left + target.width * target.scaleX + 2 * pad, top + target.height * target.scaleY + 2 * pad)
            return true
        }

        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            super.onLayout(changed, l, t, r, b)
            if (!updateHole()) hole.setEmpty()
            // 카드: 비춘 곳이 화면 위쪽이면 그 아래, 아래쪽이면 그 위. 가로는 가운데
            val w = card.measuredWidth
            val h = card.measuredHeight
            val margin = dp(20)
            val x = (width - w) / 2
            val below = hole.isEmpty || hole.centerY() < height / 2f
            var y = if (below) (hole.bottom + dp(16)).toInt() else (hole.top - dp(16) - h).toInt()
            y = y.coerceIn(safeTop + margin, max(safeTop + margin, height - safeBottom - margin - h))
            card.layout(x, y, x + w, y + h)
        }

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val width = MeasureSpec.getSize(widthMeasureSpec)
            val cardW = min(width - dp(48), dp(380))
            card.layoutParams.width = cardW
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        }

        override fun dispatchDraw(canvas: Canvas) {
            path.reset()
            path.addRect(0f, 0f, width.toFloat(), height.toFloat(), Path.Direction.CW)
            if (!hole.isEmpty) {
                val r = min(hole.width(), hole.height()) / 2f
                path.addRoundRect(hole, r, r, Path.Direction.CW)
            }
            canvas.drawPath(path, dim)
            if (!hole.isEmpty) {
                val r = min(hole.width(), hole.height()) / 2f
                canvas.drawRoundRect(hole, r, r, ring)
            }
            super.dispatchDraw(canvas)
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(event: MotionEvent): Boolean {
            // 카드 바깥 아무 곳이나 누르면 다음
            if (event.action == MotionEvent.ACTION_UP) advance()
            return true
        }
    }
}
