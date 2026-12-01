// ui/tree/TreeSceneView.kt
package com.hambaksanta.merrycri.ui.tree

import android.animation.Animator
import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.text.TextUtils
import android.util.AttributeSet
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.ImageView.ScaleType
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.hambaksanta.merrycri.R
import kotlin.random.Random

/**
 * 내 트리 / 친구 트리 화면의 트리 장면. 그림 비율 320:380을 유지한다. 담당: A
 *
 * 겹치는 순서: 하늘 → 오로라 → 날씨(눈·별) → [흔들리는 묶음: 트리 → 전구 A/B → 별 → 편지 장식] → 땅 위 소품 → 우체통
 * 움직임: 트리 흔들림, 전구 번갈아 깜빡임, 별 반짝임, 장식 살랑임, 오로라 물결, 눈 내림, 별 반짝임.
 * 기기에서 애니메이션을 끄면 모두 멈춘 장면으로 보여준다.
 *
 * 사용 예)
 *   binding.treeScene.setStage(TreeArt.stageOf(letterCount))
 *   binding.treeScene.setOrnaments(ornaments.map { it.type }) { index -> 편지 열기(index) }
 *   binding.treeScene.setMailboxFull(안 읽은 편지가 있는지)
 */
class TreeSceneView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : FrameLayout(context, attrs) {

    private val sky = layer()
    private val aurora = AuroraView(context)
    private val weather = WeatherView(context)
    private val sway = FrameLayout(context).apply { clipChildren = false }
    private val tree = layer()
    private val lightsA = layer()
    private val lightsB = layer()
    private val star = layer()
    private val ornamentLayer = FrameLayout(context).apply { clipChildren = false }
    /** '내가 쓴 장식' 둘레에 두는 은은한 불빛. ornamentLayer 바로 밑에 겹쳐서 장식 뒤에 보이게 한다. 담당: C */
    private val glowLayer = FrameLayout(context).apply { clipChildren = false }
    /** 장식 아래 작게 쓴 사람 닉네임. ornamentLayer 위에 겹쳐서 장식 위로 보이게 한다. 담당: C */
    private val nicknameLayer = FrameLayout(context).apply { clipChildren = false }
    /** 오늘 달린 장식 위의 '새 편지' 뱃지. 담당: C */
    private val newBadgeLayer = FrameLayout(context).apply { clipChildren = false }
    private val props = layer()
    private val mailbox = layer()
    /** 우체통 자리에만 놓는 투명한 터치 영역 (우체통 그림은 장면 전체 크기라 그 자체로는 누를 곳을 정할 수 없다) */
    private val mailboxHit = View(context).apply {
        isClickable = false
        contentDescription = context.getString(R.string.tree_cd_mailbox)
    }

    private var stage = 1
    private var backgroundVisible = true
    private var mailboxFull = false
    private var ornamentTypes: List<String> = emptyList()
    private var onOrnamentClick: ((Int) -> Unit)? = null
    /** 장식 길게 누르면(시연용). 담당: C */
    private var onOrnamentLongClick: ((Int) -> Unit)? = null
    /** 이 장식 둘레에 불빛을 둘지(장식 인덱스와 같은 순서, 예: 내가 쓴 편지만 true). 담당: C */
    private var ornamentHighlighted: List<Boolean> = emptyList()
    /** 장식 모양을 그대로 따라 그린 글로우 비트맵 캐시 (type+size별로 한 번만 만든다). 담당: C */
    private val outlineGlowCache = mutableMapOf<String, Bitmap>()
    /** [A] 장식 순서 → 그 장식의 불빛. 장식이 살랑일 때 불빛도 같은 각도로 따라 돈다 */
    private val glowByOrnament = mutableMapOf<Int, View>()
    /** 이 장식을 쓴 사람의 닉네임(장식과 같은 순서). 빈 문자열이면 라벨을 안 그린다. 담당: C */
    private var ornamentNicknames: List<String> = emptyList()
    /** 오늘 달린 장식인지(장식과 같은 순서). true면 위에 '새 편지' 뱃지. 담당: C */
    private var ornamentNew: List<Boolean> = emptyList()
    private val animators = mutableListOf<Animator>()

    init {
        clipChildren = false
        listOf<View>(sky, aurora, weather).forEach { addView(it, matchParent()) }
        listOf<View>(tree, lightsA, lightsB, star, glowLayer, ornamentLayer, nicknameLayer, newBadgeLayer).forEach { sway.addView(it, matchParent()) }
        addView(sway, matchParent())
        addView(props, matchParent())
        addView(mailbox, matchParent())
        addView(mailboxHit, LayoutParams(0, 0))
        setStage(1)
    }

    /** 트리 단계(1~5)에 맞춰 그림을 바꾼다. 장식 자리도 단계에 따라 바뀐다. */
    fun setStage(stage: Int) {
        this.stage = stage.coerceIn(1, 5)
        sky.setImageResource(TreeArt.skyRes(this.stage))
        tree.setImageResource(TreeArt.treeRes(this.stage))
        props.setOptional(TreeArt.propsRes(this.stage))
        mailbox.setImageResource(TreeArt.mailboxRes(this.stage, mailboxFull))
        aurora.visibility = if (backgroundVisible && TreeArt.hasAurora(this.stage)) View.VISIBLE else View.GONE
        star.setOptional(TreeArt.starRes(this.stage))
        val lights = TreeArt.lightsRes(this.stage)
        lightsA.setOptional(lights?.first)
        lightsB.setOptional(lights?.second)
        weather.setStage(this.stage)
        placeOrnaments()
        placeMailboxHit()
        restartAnimations()
    }

    /** false면 하늘·오로라·날씨를 숨기고 트리·소품만 보여준다 (첫 화면처럼 하늘을 따로 깔 때). */
    fun setBackgroundVisible(visible: Boolean) {
        val v = if (visible) View.VISIBLE else View.GONE
        sky.visibility = v
        weather.visibility = v
        aurora.visibility = if (visible && TreeArt.hasAurora(stage)) View.VISIBLE else View.GONE
        backgroundVisible = visible
        restartAnimations()
    }

    /** 우체통 상태: false = 비어 있음(문 닫힘), true = 편지 가득(문 열림·깃발 올림). 예) 아직 안 읽은 새 편지가 있으면 true */
    fun setMailboxFull(full: Boolean) {
        mailboxFull = full
        mailbox.setImageResource(TreeArt.mailboxRes(stage, full))
    }

    /**
     * 편지 장식 type 목록(받은 순서). 누르면 [onClick]에 몇 번째 장식인지 알려준다.
     * [onLongClick]: 장식을 길게 누르면(시연용, 잠금 우회). 담당: C
     * [highlighted]: 이 장식 둘레에 불빛을 둘지(장식과 같은 순서). 예: 친구 트리에서 내가 쓴 장식만 true. 담당: C
     * [nicknames]: 장식 아래 작게 보여줄 쓴 사람 닉네임(장식과 같은 순서). 빈 문자열이면 생략. 담당: C
     * [isNew]: 오늘 달린 장식인지(장식과 같은 순서). true면 위에 '새 편지' 뱃지. 담당: C
     */
    fun setOrnaments(
        types: List<String>,
        onClick: ((Int) -> Unit)? = null,
        onLongClick: ((Int) -> Unit)? = null,
        highlighted: List<Boolean> = emptyList(),
        nicknames: List<String> = emptyList(),
        isNew: List<Boolean> = emptyList(),
    ) {
        ornamentTypes = types
        onOrnamentClick = onClick
        onOrnamentLongClick = onLongClick
        ornamentHighlighted = highlighted
        ornamentNicknames = nicknames
        ornamentNew = isNew
        placeOrnaments()
        restartAnimations()
    }

    /** [A] 첫 시작 튜토리얼에서 우체통 자리를 비추려고 쓴다 (우체통을 누르는 투명한 영역) */
    fun mailboxTarget(): View = mailboxHit

    /** 우체통을 누르면 [onClick]. null이면 우체통은 눌리지 않는다. */
    fun setOnMailboxClick(onClick: (() -> Unit)?) {
        mailboxHit.setOnClickListener(onClick?.let { click -> View.OnClickListener { click() } })
        mailboxHit.isClickable = onClick != null
    }

    private fun placeMailboxHit() {
        if (width == 0) return
        val sceneW = width.toFloat()
        val sceneH = height.toFloat()
        val x = MAILBOX_X[stage]
        val ground = MAILBOX_GROUND[stage]
        val left = (x - 16f) / ART_W * sceneW
        val top = (ground - 100f) / ART_H * sceneH
        val lp = mailboxHit.layoutParams as LayoutParams
        lp.width = ((x + 58f) / ART_W * sceneW - left).toInt()
        lp.height = ((ground + 4f) / ART_H * sceneH - top).toInt()
        mailboxHit.layoutParams = lp
        mailboxHit.translationX = left
        mailboxHit.translationY = top
    }

    /**
     * 달려 있는 장식을 하나씩 톡톡 나타나게 한다 (첫 화면 마지막 장면용).
     * 장식은 setOrnaments() 로 먼저 놓여 있어야 한다.
     */
    fun revealOrnaments(staggerMs: Long) {
        for (i in 0 until ornamentLayer.childCount) {
            val v = ornamentLayer.getChildAt(i)
            v.scaleX = 0f
            v.scaleY = 0f
            v.animate().scaleX(1f).scaleY(1f)
                .setStartDelay(i * staggerMs).setDuration(260L)
                .setInterpolator(OvershootInterpolator(2.2f)).start()
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        // 너비 기준으로 320:380 비율 유지 (높이를 정해 두면 그 높이를 따른다)
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.EXACTLY) {
            MeasureSpec.getSize(heightMeasureSpec)
        } else {
            (w * ART_H / ART_W).toInt()
        }
        super.onMeasure(
            MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY),
        )
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        sway.pivotX = w / 2f
        sway.pivotY = h * TreeArt.TREE_BASE_Y
        star.pivotX = w * TreeArt.STAR_CENTER.x
        star.pivotY = h * TreeArt.STAR_CENTER.y
        // 레이아웃 도중에 자식 뷰를 추가하면 크기가 0으로 잡힐 수 있어서 다음 프레임에 배치한다
        post {
            placeOrnaments()
            placeMailboxHit()
            restartAnimations()
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        restartAnimations()
    }

    override fun onDetachedFromWindow() {
        stopAnimations()
        super.onDetachedFromWindow()
    }

    private fun placeOrnaments() {
        ornamentLayer.removeAllViews()
        glowLayer.removeAllViews()
        glowByOrnament.clear()
        nicknameLayer.removeAllViews()
        newBadgeLayer.removeAllViews()
        val slots = TreeArt.SLOTS[stage].orEmpty()
        if (width == 0 || slots.isEmpty()) return
        // 주의: 아래 apply { } 안에서 width/height를 쓰면 장식 ImageView 자신의 크기(0)가 잡힌다.
        // 그래서 장면 크기를 먼저 꺼내 둔다. (예전엔 이것 때문에 장식이 전부 왼쪽 위 구석에 몰렸음)
        val sceneW = width.toFloat()
        val sceneH = height.toFloat()
        val size = (sceneW * ORNAMENT_SIZE / ART_W).toInt()
        val labelWidth = dp(LABEL_WIDTH_DP).toInt()
        ornamentTypes.forEachIndexed { index, type ->
            val slot = slots[index % slots.size]
            val centerX = slot.x * sceneW
            val centerY = slot.y * sceneH
            if (ornamentHighlighted.getOrNull(index) == true) {
                val glowBitmap = outlineGlowBitmap(type, size)
                val glow = ImageView(context).apply {
                    scaleType = ScaleType.FIT_CENTER
                    setImageBitmap(glowBitmap)
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                    translationX = centerX - glowBitmap.width / 2f
                    translationY = centerY - glowBitmap.height / 2f
                    // [A] 장식과 같은 고리 자리(위쪽)를 기준으로 돈다: 불빛 그림 = 장식 + 둘레 여백
                    val pad = (glowBitmap.width - size) / 2f
                    pivotX = glowBitmap.width / 2f
                    pivotY = pad + size * 0.08f
                }
                glowLayer.addView(glow, LayoutParams(glowBitmap.width, glowBitmap.height))
                glowByOrnament[index] = glow
            }
            val view = ImageView(context).apply {
                setImageResource(TreeArt.ornamentRes(type))
                contentDescription = context.getString(R.string.tree_cd_ornament, index + 1)
                translationX = centerX - size / 2f
                translationY = centerY - size / 2f
                pivotX = size / 2f
                pivotY = size * 0.08f // 고리에 매달린 듯 위쪽 기준으로 살랑
                onOrnamentClick?.let { click -> setOnClickListener { click(index) } }
                onOrnamentLongClick?.let { click -> setOnLongClickListener { click(index); true } }
            }
            ornamentLayer.addView(view, LayoutParams(size, size))
            // 장식 쓴 사람 닉네임: 장식 바로 아래 작게. 담당: C
            val nickname = ornamentNicknames.getOrNull(index)
            if (!nickname.isNullOrBlank()) {
                val label = TextView(context).apply {
                    text = nickname
                    gravity = Gravity.CENTER
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                    setTextColor(Color.WHITE)
                    setShadowLayer(dp(2f), 0f, 0f, Color.BLACK)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, NICKNAME_TEXT_SP)
                    translationX = centerX - labelWidth / 2f
                    translationY = centerY + size / 2f
                }
                nicknameLayer.addView(label, LayoutParams(labelWidth, LayoutParams.WRAP_CONTENT))
            }
            // 오늘 달린 장식: 위에 '새 편지' 뱃지. 담당: C
            if (ornamentNew.getOrNull(index) == true) {
                val badge = TextView(context).apply {
                    text = context.getString(R.string.tree_letter_new)
                    setBackgroundResource(R.drawable.bg_postcard_new)
                    setTextColor(Color.WHITE)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, NEW_BADGE_TEXT_SP)
                    setPadding(dp(6f).toInt(), dp(1f).toInt(), dp(6f).toInt(), dp(1f).toInt())
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                }
                badge.measure(
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
                )
                badge.translationX = centerX - badge.measuredWidth / 2f
                badge.translationY = centerY - size / 2f - badge.measuredHeight - dp(2f)
                newBadgeLayer.addView(badge, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
            }
        }
    }

    private fun restartAnimations() {
        stopAnimations()
        if (!isAttachedToWindow || !ValueAnimator.areAnimatorsEnabled()) return

        // 트리 흔들림: 어린 나무일수록 더 크게
        val angle = if (stage <= 2) 1.6f else 0.8f
        animators += loop(ObjectAnimator.ofFloat(sway, View.ROTATION, -angle, angle), 2000L)

        if (lightsA.visibility == View.VISIBLE) {
            animators += loop(ObjectAnimator.ofFloat(lightsA, View.ALPHA, 1f, 0.35f), 700L)
            animators += loop(ObjectAnimator.ofFloat(lightsB, View.ALPHA, 0.35f, 1f), 700L)
        }
        if (star.visibility == View.VISIBLE) {
            animators += loop(
                ObjectAnimator.ofPropertyValuesHolder(
                    star,
                    PropertyValuesHolder.ofFloat(View.SCALE_X, 0.94f, 1.08f),
                    PropertyValuesHolder.ofFloat(View.SCALE_Y, 0.94f, 1.08f),
                ),
                1000L,
            )
        }
        // 장식 살랑임: 장식마다 박자를 다르게
        val rnd = Random(stage)
        for (i in 0 until ornamentLayer.childCount) {
            val v = ornamentLayer.getChildAt(i)
            val glow = glowByOrnament[i]
            animators += loop(ObjectAnimator.ofFloat(v, View.ROTATION, -5f, 5f), 1300L).apply {
                startDelay = rnd.nextLong(0, 1300)
                // [A] 불빛이 제자리에 박혀 있지 않고 장식과 같이 살랑이게
                if (glow != null) addUpdateListener { glow.rotation = v.rotation }
            }
        }
        // 내가 쓴 장식 불빛: 깜빡임 (A: 더 진하게 — 가장 어두울 때도 70%). 담당: C
        for (i in 0 until glowLayer.childCount) {
            val v = glowLayer.getChildAt(i)
            animators += loop(ObjectAnimator.ofFloat(v, View.ALPHA, 0.7f, 1f), 900L)
        }
        animators.forEach { it.start() }
    }

    private fun stopAnimations() {
        animators.forEach { it.cancel() }
        animators.clear()
        sway.rotation = 0f
        lightsA.alpha = 1f
        lightsB.alpha = 1f
        star.scaleX = 1f
        star.scaleY = 1f
    }

    private fun loop(anim: ValueAnimator, halfPeriod: Long) = anim.apply {
        duration = halfPeriod
        repeatCount = ValueAnimator.INFINITE
        repeatMode = ValueAnimator.REVERSE
        interpolator = AccelerateDecelerateInterpolator()
    }

    private fun layer() = ImageView(context).apply {
        scaleType = ImageView.ScaleType.FIT_XY
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    private fun ImageView.setOptional(res: Int?) {
        if (res == null) {
            setImageDrawable(null)
            visibility = View.GONE
        } else {
            setImageResource(res)
            visibility = View.VISIBLE
        }
    }

    private fun matchParent() = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)

    /** dp -> px. 닉네임 라벨·새 편지 뱃지 크기 계산용. 담당: C */
    private fun dp(value: Float): Float = value * resources.displayMetrics.density

    /**
     * '내가 쓴 장식' 둘레에 두는 불빛을 장식 모양 그대로 윤곽선을 따라 그린다 (얇은 선 + 은은한 바깥 후광).
     * 장식 그림(실제 실루엣)에서 알파만 뽑아 금색으로 칠한 뒤, BlurMaskFilter(OUTER)로 테두리에만 번지게 한다.
     * type+size가 같으면 다시 안 그리고 캐시에서 꺼낸다. 담당: C
     */
    private fun outlineGlowBitmap(type: String, ornamentSize: Int): Bitmap {
        val key = "$type-$ornamentSize"
        outlineGlowCache[key]?.let { return it }
        val outerBlur = ornamentSize * OUTER_BLUR_RATIO
        val innerBlur = ornamentSize * INNER_BLUR_RATIO
        val pad = (outerBlur * 2.5f).toInt().coerceAtLeast(1)
        val canvasSize = ornamentSize + pad * 2
        val silhouette = silhouetteAlpha(type, ornamentSize)
        val result = Bitmap.createBitmap(canvasSize, canvasSize, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(result)
        // [A] 더 진하게: 바깥 후광을 두 번 겹치고(불투명도 90%), 안쪽 선도 두 번 겹쳐 또렷하게
        val outerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = GLOW_COLOR
            alpha = (255 * 0.9f).toInt()
            maskFilter = BlurMaskFilter(outerBlur, BlurMaskFilter.Blur.OUTER)
        }
        val innerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = GLOW_CORE_COLOR
            maskFilter = BlurMaskFilter(innerBlur, BlurMaskFilter.Blur.OUTER)
        }
        repeat(2) { canvas.drawBitmap(silhouette, pad.toFloat(), pad.toFloat(), outerPaint) }
        repeat(2) { canvas.drawBitmap(silhouette, pad.toFloat(), pad.toFloat(), innerPaint) }
        outlineGlowCache[key] = result
        return result
    }

    /** 장식 그림을 그린 뒤 알파 채널만 남긴 실루엣. 글로우 모양의 바탕이 된다. 담당: C */
    private fun silhouetteAlpha(type: String, size: Int): Bitmap {
        val drawable = ContextCompat.getDrawable(context, TreeArt.ornamentRes(type))?.mutate()
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        drawable?.setBounds(0, 0, size, size)
        drawable?.draw(canvas)
        return bitmap.extractAlpha()
    }

    private companion object {
        const val ART_W = 320f
        const val ART_H = 380f
        const val ORNAMENT_SIZE = 26f
        /** 글로우 안쪽 얇은 선의 번짐 정도(장식 크기 대비). 담당: C */
        const val INNER_BLUR_RATIO = 0.10f
        /** 글로우 바깥 후광의 번짐 정도(장식 크기 대비). 담당: C */
        const val OUTER_BLUR_RATIO = 0.36f
        val GLOW_COLOR = Color.parseColor("#FFC24A") // [A] 더 진한 금빛
        /** [A] 장식 바로 둘레 선: 거의 흰 금빛이라 밝게 빛나 보인다 */
        val GLOW_CORE_COLOR = Color.parseColor("#FFE9A8")
        const val NICKNAME_TEXT_SP = 8f
        const val NEW_BADGE_TEXT_SP = 7f
        const val LABEL_WIDTH_DP = 56f
        // 그림 좌표: 단계별 우체통 기둥 x와 땅 높이 (첫 화면 편지가 출발하는 자리와 같음)
        val MAILBOX_X = floatArrayOf(0f, 52f, 50f, 38f, 36f, 34f)
        val MAILBOX_GROUND = floatArrayOf(0f, 332f, 332f, 334f, 334f, 334f)
    }
}
