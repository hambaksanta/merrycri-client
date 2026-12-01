// ui/letter/WriteFragment.kt
package com.hambaksanta.merrycri.ui.letter

import android.graphics.Color
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RenderEffect
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Build
import android.os.Bundle
import android.text.Editable
import android.view.animation.AccelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.view.inputmethod.InputMethodManager
import android.text.TextWatcher
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Toast
import androidx.activity.addCallback
import androidx.core.content.ContextCompat
import androidx.core.content.getSystemService
import androidx.core.content.res.ResourcesCompat
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePadding
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import com.hambaksanta.merrycri.MerryCriApp
import com.hambaksanta.merrycri.R
import com.hambaksanta.merrycri.core.audio.Sfx
import com.hambaksanta.merrycri.data.AlreadySentTodayException
import com.hambaksanta.merrycri.data.room.SentLetterStore
import com.hambaksanta.merrycri.databinding.FragmentLetterWriteBinding
import com.hambaksanta.merrycri.ui.common.TabTop
import com.hambaksanta.merrycri.ui.tree.Postcard
import com.hambaksanta.merrycri.ui.tree.PostcardPanelDrawable
import com.hambaksanta.merrycri.ui.tree.StampDrawable
import com.hambaksanta.merrycri.ui.tree.TreeArt
import java.text.SimpleDateFormat
import java.util.Date
import java.util.TimeZone
import kotlinx.coroutines.flow.first
import com.google.firebase.database.FirebaseDatabase
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine

/**
 * 롤링페이퍼 편지 작성 화면. 담당: C
 * [A] 실제 엽서를 쓰듯이 세 단계, 스크롤 없이 한 화면에:
 *     1) 장식 고르기(받을 친구 · 엽서 앞면 미리보기) → 2) 엽서 색 고르기
 *     → [다음]을 누르면 엽서가 빙글 돌아 → 3) 편지 쓰기(글씨체, 엽서 뒷면 줄 그은 칸에 직접 쓰기) → [편지 남기기]
 *     가운데 엽서는 남는 높이에 맞춰 크기가 정해진다 (폰·태블릿 모두 한 화면)
 */
class WriteFragment : Fragment() {
    // FirebaseRepository.FRIEND_CODE_LENGTH는 private이라 직접 참조 못 해서 값만 맞춰 둔다.
    private val friendCodeLength = 6
    private var _binding: FragmentLetterWriteBinding? = null
    private val binding get() = requireNotNull(_binding)
    private val app get() = requireActivity().application as MerryCriApp

    private var selectedOrnamentType: String? = null
    private var selectedOrnamentView: ImageView? = null

    // [A] 엽서 꾸미기: 글씨체, 엽서(null이면 고른 장식에 어울리는 엽서)
    private var selectedFont = Postcard.FONT_YOUNGLONG
    private var selectedPostcard: String? = null
    private val postcardItems = mutableListOf<Pair<String, View>>()

    // [A] 두 단계 엽서 쓰기
    private var step = 1
    private var flipping = false
    private var recipientNickname: String? = null
    private var recipientCodeForNickname: String? = null
    private var prefilled = false

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        _binding = FragmentLetterWriteBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        applyPrefilledRecipient()

        binding.backButton.setOnClickListener { findNavController().popBackStack() }
        binding.dailyHintText.text = dailyHintText()

        binding.postcard.letterInput.addTextChangedListener(
            object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit

                override fun afterTextChanged(text: Editable?) {
                    binding.letterErrorText.isVisible = false
                    binding.saveButton.isEnabled = !text.isNullOrBlank()
                    binding.postcard.textCounter.text = getString(R.string.letter_write_counter, text?.length ?: 0, MAX_LETTER_LENGTH)
                }
            },
        )
        binding.postcard.textCounter.text = getString(R.string.letter_write_counter, 0, MAX_LETTER_LENGTH)
        binding.recipientInput.addTextChangedListener(
            object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
                override fun afterTextChanged(text: Editable?) {
                    binding.recipientInputLayout.error = null
                }
            },
        )
        setupCard()
        binding.nextButton.setOnClickListener { goNext() }
        binding.prevButton.setOnClickListener { showStep(step - 1, animate = true) }
        // 뒤로 가기 = 앞 단계로 (1단계에서는 원래대로 화면을 나감)
        requireActivity().onBackPressedDispatcher.addCallback(viewLifecycleOwner) {
            if (step > 1) {
                showStep(step - 1, animate = true)
            } else {
                isEnabled = false
                requireActivity().onBackPressedDispatcher.onBackPressed()
            }
        }
        // 가운데 엽서는 남는 칸 크기가 바뀔 때마다(단계·키보드) 그 안에 맞춘다. 장식 칸은 화면 폭에 맞춘다
        binding.layoutCard.addOnLayoutChangeListener { _, l, t, r, b, ol, ot, or_, ob ->
            if (r - l != or_ - ol || b - t != ob - ot) binding.layoutCard.post { fitCard() }
        }
        binding.ornamentPicker.addOnLayoutChangeListener { _, l, _, r, _, ol, _, or_, _ ->
            if (r - l != or_ - ol) binding.ornamentPicker.post { fitOrnamentPicker() }
        }
        applyImeInsets()

        listOf(
            binding.ornamentBauble to "bauble",
            binding.ornamentStar to "star",
            binding.ornamentCane to "cane",
            binding.ornamentSnow to "snow",
            binding.ornamentGift to "gift",
            binding.ornamentBell to "bell",
        ).forEach { (ornamentView, ornamentType) ->
            ornamentView.setOnClickListener { selectOrnament(ornamentView, ornamentType) }
        }

        setupFontPicker()
        setupPostcardPicker()
        showStep(1, animate = false)

        binding.saveButton.setOnClickListener { submitLetter() }
    }

    // ---------------------------------------------------------------- [A] 단계별 엽서 쓰기

    /** 가운데 엽서: 우표 종이 바탕, 내 닉네임·날짜 (크기는 [fitCard]) */
    private fun setupCard() = with(binding.postcard) {
        val density = resources.displayMetrics.density
        val paper = ContextCompat.getColor(requireContext(), R.color.postcard_paper)
        cardWrite.background = StampDrawable(paper, 5.5f * density, 15f * density)
        cardWrite.cameraDistance = 9000 * density
        layoutMiniStamp.background =
            StampDrawable(ContextCompat.getColor(requireContext(), R.color.postcard_butter), 3f * density, 8f * density)
        letterInput.setLineColor(ContextCompat.getColor(requireContext(), R.color.postcard_line))
        textDate.text = SimpleDateFormat("yyyy.MM.dd", Locale.KOREA)
            .apply { timeZone = TimeZone.getTimeZone("Asia/Seoul") }
            .format(Date())
        viewLifecycleOwner.lifecycleScope.launch {
            val me = runCatching { app.settings.nickname.first() }.getOrNull().orEmpty()
            _binding?.postcard?.let {
                it.textSender.text = me
                // [C] 손글씨 폰트(두준두준체/영롱체)는 XML의 maxWidth+ellipsize로는
                // "..."이 안 붙고 그냥 잘려버리는 경우가 있어서, 폰트/레이아웃에 기대지
                // 않고 글자 수 기준으로 직접 "..." 처리한다.
                it.textFrom.text = ellipsizeNickname(me)
            }
        }
        refreshFront()
    }

    /**
     * 엽서를 남는 칸 안에 맞춘다. 엽서 높이 = 위아래 테두리 + 안쪽 폭 × 5/4 이므로, 칸 높이로 폭을 거꾸로 구한다.
     * 폭은 화면 폭과 340dp를 넘지 않게. 장식 그림·위 꾸밈 글도 엽서 폭에 비례
     */
    private fun fitCard() {
        val b = _binding ?: return
        val box = b.layoutCard
        if (box.width == 0 || box.height == 0) return
        val density = resources.displayMetrics.density
        val border = 2 * 14 * density // PostcardLayout padding
        val byHeight = (box.height - border) * 4f / 5f + border
        val width = minOf(box.width.toFloat(), byHeight, 340 * density).toInt().coerceAtLeast((160 * density).toInt())
        val card = b.postcard.cardWrite
        if (card.layoutParams.width != width) {
            card.updateLayoutParams<ViewGroup.LayoutParams> { this.width = width }
        }
        val inner = width - border
        // [A] 장식은 엽서 폭의 55% (그림자 자리까지 칸은 72%)
        val ornament = (inner * 0.55f).toInt()
        b.postcard.layoutOrnament.updateLayoutParams<ViewGroup.LayoutParams> {
            this.width = (inner * 0.72f).toInt()
            height = (inner * 0.72f).toInt()
        }
        listOf(b.postcard.imageOrnament, b.postcard.imageOrnamentShadow).forEach {
            it.updateLayoutParams<ViewGroup.LayoutParams> {
                this.width = ornament
                height = ornament
            }
        }
        // 위 꾸밈 글(DEC. 25 · MERRY CHRISTMAS)은 엽서 폭의 약 4% (자간이 넓어서 작게)
        val deco = inner * 0.04f / resources.displayMetrics.scaledDensityCompat()
        b.postcard.textPrice.textSize = deco
        b.postcard.textPlace.textSize = deco
    }

    private fun android.util.DisplayMetrics.scaledDensityCompat(): Float =
        android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP, 1f, this)

    /** [A] 동그란 장식 칸 6개를 한 줄에: 칸은 최대 48dp, 남는 폭은 칸 사이에 고르게 */
    private fun fitOrnamentPicker() {
        val b = _binding ?: return
        val row = b.ornamentPicker
        if (row.width == 0) return
        val density = resources.displayMetrics.density
        val size = minOf((row.width - 5 * (4 * density).toInt()) / 6, (48 * density).toInt())
        val gap = (row.width - size * 6) / 5
        for (i in 0 until row.childCount) {
            row.getChildAt(i).updateLayoutParams<LinearLayout.LayoutParams> {
                width = size
                height = size
                marginStart = if (i == 0) 0 else gap
            }
        }
    }

    /**
     * 키보드가 올라오면 그만큼 아래를 비워, 가운데 엽서가 줄어들며 쓰는 칸이 키보드 위에 보이게 한다
     * (안드로이드 15부터는 화면이 저절로 줄어들지 않으므로 직접)
     * [A] 하단 탭이 없는 화면이라 키보드가 없을 때도 아래 내비게이션 바(제스처 줄·버튼 줄)만큼 비운다.
     *     화면이 처음 뜰 때는 아직 자리를 잡기 전이거나 하단 탭이 숨겨지기 전이라 계산이 틀어져
     *     [다음]·[이전]이 내비게이션 바 밑에 깔렸다 → 자리를 잡은 뒤, 그리고 화면 아래 끝이 바뀔 때마다 다시 계산한다
     */
    private fun applyImeInsets() {
        val root = binding.rootWrite
        val basePadding = root.paddingBottom
        val baseTop = root.paddingTop
        var lastInsets: androidx.core.view.WindowInsetsCompat? = null
        fun fitBottom(view: View) {
            val insets = lastInsets ?: return
            if (!view.isLaidOut) return
            val ime = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.ime()).bottom
            val nav = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.navigationBars()).bottom
            // 이 화면 아래쪽부터 창 아래까지 이미 비어 있는 만큼은 빼고 (하단 탭이 보이는 동안 등)
            val location = IntArray(2).also { view.getLocationInWindow(it) }
            val below = (view.rootView.height - (location[1] + view.height)).coerceAtLeast(0)
            val bottom = basePadding + (maxOf(ime, nav) - below).coerceAtLeast(0)
            if (view.paddingBottom != bottom) view.updatePadding(bottom = bottom)
        }
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            lastInsets = insets
            // [A] 위: 상태 표시줄 아래에서 시작 (안드로이드 15부터는 화면이 상태 표시줄 뒤까지 그려짐)
            view.updatePadding(top = baseTop + TabTop.statusBar(insets))
            fitBottom(view)
            insets
        }
        // 자리를 처음 잡았을 때, 하단 탭이 사라져 화면이 아래로 늘어났을 때 다시 맞춘다 (배치 중에는 바꾸지 않게 다음 차례에)
        root.addOnLayoutChangeListener { v, _, top, _, bottom, _, oldTop, _, oldBottom ->
            if (top != oldTop || bottom != oldBottom) v.post { if (_binding != null) fitBottom(v) }
        }
    }

    /** 엽서 앞면: 고른 엽서 색 + 고른 장식(아래로 은은한 그림자) · 안 골랐으면 '장식을 골라 주세요'만. 뒷면 작은 우표도 같은 색 */
    private fun refreshFront() {
        val b = _binding ?: return
        val style = selectedPostcard ?: Postcard.defaultStyleFor(selectedOrnamentType)
        val density = resources.displayMetrics.density
        val color = ContextCompat.getColor(requireContext(), Postcard.colorRes(style))
        b.postcard.faceFront.background = PostcardPanelDrawable(color, style.hashCode(), density)
        b.postcard.layoutMiniStamp.background = StampDrawable(color, 3f * density, 8f * density)
        val type = selectedOrnamentType
        val res = TreeArt.ornamentRes(type ?: "bauble")
        b.postcard.imageOrnament.setImageResource(res)
        b.postcard.imageOrnament.visibility = if (type == null) View.INVISIBLE else View.VISIBLE
        b.postcard.textPickHint.isVisible = type == null
        b.postcard.imageMiniOrnament.setImageResource(res)
        // [A] 그림자: 같은 그림을 진한 갈색으로 칠해 아래로 살짝 내리고 흐리게 (흐림은 안드로이드 12부터. 그 전에는 그림자 없음)
        val shadow = b.postcard.imageOrnamentShadow
        if (type != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            shadow.setImageResource(res)
            shadow.colorFilter = PorterDuffColorFilter(SHADOW_COLOR, PorterDuff.Mode.SRC_IN)
            shadow.translationY = 6f * density
            shadow.setRenderEffect(RenderEffect.createBlurEffect(7f * density, 7f * density, Shader.TileMode.DECAL))
            shadow.isVisible = true
        } else {
            shadow.isVisible = false
        }
    }

    /** [다음]: 1단계(받을 친구·장식 확인) → 2단계(엽서 색) → 3단계(엽서가 빙글 돌아 편지 쓰기) */
    private fun goNext() {
        when (step) {
            1 -> {
                val friendCode = binding.recipientInput.text?.toString().orEmpty().trim()
                var ok = true
                if (friendCode.isBlank()) {
                    binding.recipientInputLayout.error = getString(R.string.letter_write_error_recipient_blank)
                    ok = false
                } else if (friendCode.length != friendCodeLength) {
                    binding.recipientInputLayout.error = getString(R.string.letter_write_error_recipient_invalid)
                    ok = false
                }
                if (selectedOrnamentType == null) {
                    binding.ornamentErrorText.isVisible = true
                    ok = false
                }
                if (!ok) return
                loadRecipientNickname(friendCode)
                showStep(2, animate = true)
            }
            2 -> showStep(3, animate = true)
        }
    }

    /** 뒷면 'Dear. ○○'에 받을 친구 닉네임 (못 찾으면 '친구') */
    private fun loadRecipientNickname(friendCode: String) {
        val code = friendCode.uppercase(Locale.ROOT)
        binding.postcard.textTo.text = recipientNickname?.takeIf { recipientCodeForNickname == code }
            ?: getString(R.string.letter_write_dear_default)
        if (recipientCodeForNickname == code && recipientNickname != null) return
        viewLifecycleOwner.lifecycleScope.launch {
            val nickname = runCatching {
                resolveRecipientUid(code)?.let { uid -> app.repository.getUser(uid)?.nickname }
            }.getOrNull()
            if (nickname.isNullOrBlank()) return@launch
            recipientNickname = nickname
            recipientCodeForNickname = code
            _binding?.let {
                it.postcard.textTo.text = nickname
                if (step == 1 && prefilled) it.textStepHint.text = getString(R.string.letter_write_step1_hint_to, nickname)
            }
        }
    }

    /**
     * 단계 바꾸기. 2단계 ↔ 3단계는 엽서가 옆으로 90° 돌아 얇아졌을 때 면을 바꾸고 반대쪽에서 돌아 나온다 (받은 엽서와 같은 빙글).
     * 1 ↔ 2단계는 엽서 앞면 그대로, 아래 고르는 칸만 바뀐다
     */
    private fun showStep(target: Int, animate: Boolean) {
        val b = _binding ?: return
        if (flipping || target !in 1..STEPS) return
        val from = step
        step = target
        b.textStep.text = getString(R.string.letter_write_step_caption, target, STEPS)
        showProgress(target)
        b.textStepTitle.setText(STEP_TITLES[target - 1])
        b.textStepHint.text = when {
            target == 1 && prefilled && recipientNickname != null ->
                getString(R.string.letter_write_step1_hint_to, recipientNickname)
            else -> getString(STEP_HINTS[target - 1])
        }
        b.letterErrorText.isVisible = false
        if (target != 3) hideKeyboard()

        fun applyControls() {
            val back = step == 3
            b.postcard.faceFront.visibility = if (back) View.INVISIBLE else View.VISIBLE
            b.postcard.faceBack.visibility = if (back) View.VISIBLE else View.INVISIBLE
            b.dailyHintText.isVisible = step == 1
            b.textStepHint.isVisible = step == 2 // [A] [다음] 위 회색 안내: 1단계 '하루 한 통', 2단계 앞면 색 안내, 3단계 없음
            b.recipientInputLayout.isVisible = step == 1 && !prefilled
            b.layoutStep1.isVisible = step == 1
            b.postcardPicker.isVisible = step == 2
            b.layoutFont.isVisible = step == 3
            b.prevButton.isVisible = step > 1
            b.nextButton.isVisible = step < STEPS
            b.saveButton.isVisible = step == STEPS
        }
        val flip = animate && ((from == 2 && target == 3) || (from == 3 && target == 2))
        if (!flip) {
            applyControls()
            return
        }
        flipping = true
        app.audio.playSfx(Sfx.PAPER)
        val card = b.postcard.cardWrite
        val dir = if (target == 3) 1f else -1f
        card.animate().rotationY(90f * dir).setDuration(FLIP_HALF_MS).setInterpolator(AccelerateInterpolator())
            .withEndAction {
                applyControls()
                card.rotationY = -90f * dir
                card.animate().rotationY(0f).setDuration(FLIP_HALF_MS + 80).setInterpolator(DecelerateInterpolator())
                    .withEndAction {
                        flipping = false
                        if (step == 3) _binding?.postcard?.letterInput?.requestFocus()
                    }
                    .start()
            }
            .start()
    }

    /** [A] 오른쪽 위 점 3개: 지금 단계는 길쭉한 초록, 지난 단계는 초록 점, 남은 단계는 옅은 점 */
    private fun showProgress(current: Int) {
        val b = _binding ?: return
        val density = resources.displayMetrics.density
        val pine = ContextCompat.getColor(requireContext(), R.color.pine)
        val line = ContextCompat.getColor(requireContext(), R.color.line)
        listOf(b.progressDot1, b.progressDot2, b.progressDot3).forEachIndexed { index, dot ->
            val n = index + 1
            dot.background = GradientDrawable().apply {
                cornerRadius = 4f * density
                setColor(if (n <= current) pine else line)
            }
            dot.updateLayoutParams<ViewGroup.LayoutParams> { width = ((if (n == current) 22 else 8) * density).toInt() }
        }
        b.layoutProgress.contentDescription = getString(R.string.letter_write_step_progress, current, STEPS)
    }

    private fun hideKeyboard() {
        val view = activity?.currentFocus ?: return
        requireContext().getSystemService<InputMethodManager>()?.hideSoftInputFromWindow(view.windowToken, 0)
        view.clearFocus()
    }

    /** [C] 엽서 뒷면 From. 닉네임: 손글씨 폰트에서 ellipsize가 믿을 수 없어서 글자 수로 직접 자른다 */
    private fun ellipsizeNickname(name: String, maxChars: Int = 6): String =
        if (name.length > maxChars) name.take(maxChars) + "..." else name

    // ---------------------------------------------------------------- [A] 글씨체 · 엽서

    /** 글씨체: 고르면 편지 칸 글씨가 바로 그 글씨체로 바뀐다 */
    private fun setupFontPicker() {
        val choices = listOf(binding.fontYounglong to Postcard.FONT_YOUNGLONG, binding.fontDujun to Postcard.FONT_DUJUN)
        fun select(font: String) {
            selectedFont = font
            choices.forEach { (view, value) -> view.isSelected = value == font }
            val face = ResourcesCompat.getFont(requireContext(), Postcard.fontRes(font))
            // 엽서 뒷면 글씨(편지·Dear·From)가 바로 그 글씨체로
            listOf(
                binding.postcard.letterInput,
                binding.postcard.textDearLabel,
                binding.postcard.textTo,
                binding.postcard.textFromLabel,
                binding.postcard.textFrom,
            ).forEach { it.typeface = face }
        }
        choices.forEach { (view, value) -> view.setOnClickListener { select(value) } }
        select(selectedFont)
    }

    /**
     * [A] 엽서 색 5가지: 그림 없는 동그란 색 점을 한 줄로. 고른 색은 초록 고리(사이에 바탕색 틈) + 오른쪽 위 체크
     */
    private fun setupPostcardPicker() {
        val density = resources.displayMetrics.density
        val cellSize = (50 * density).toInt()
        val gap = (14 * density).toInt()
        Postcard.STYLES.forEachIndexed { index, style ->
            val cell = View(requireContext()).apply {
                background = swatchDrawable(ContextCompat.getColor(requireContext(), Postcard.colorRes(style)), density)
                foreground = ContextCompat.getDrawable(requireContext(), R.drawable.fg_pick_check)
                isClickable = true
                isFocusable = true
                contentDescription = getString(postcardNameRes(style))
                setOnClickListener {
                    selectedPostcard = style
                    refreshPostcards()
                    refreshFront()
                }
            }
            binding.postcardPicker.addView(
                cell,
                LinearLayout.LayoutParams(cellSize, cellSize).apply { if (index > 0) marginStart = gap },
            )
            postcardItems += style to cell
        }
        refreshPostcards()
    }

    /** 색 점 하나: 고르면 [초록 원 · 바탕색 틈 · 색 원], 아니면 [아주 옅은 테두리의 색 원] */
    private fun swatchDrawable(color: Int, density: Float): StateListDrawable {
        fun oval(fill: Int, strokeColor: Int = Color.TRANSPARENT) = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(fill)
            if (strokeColor != Color.TRANSPARENT) setStroke(density.toInt().coerceAtLeast(1), strokeColor)
        }
        val ring = (2 * density).toInt()
        val inset = (5 * density).toInt()
        val selected = LayerDrawable(
            arrayOf<Drawable>(
                oval(ContextCompat.getColor(requireContext(), R.color.pine)),
                oval(ContextCompat.getColor(requireContext(), R.color.cream)),
                oval(color),
            ),
        ).apply {
            setLayerInset(1, ring, ring, ring, ring)
            setLayerInset(2, inset, inset, inset, inset)
        }
        val normal = LayerDrawable(arrayOf<Drawable>(oval(color, SWATCH_EDGE))).apply {
            setLayerInset(0, inset, inset, inset, inset)
        }
        return StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_selected), selected)
            addState(intArrayOf(), normal)
        }
    }

    /** 고른 엽서(안 골랐으면 장식에 어울리는 엽서)를 표시한다 */
    private fun refreshPostcards() {
        val current = selectedPostcard ?: Postcard.defaultStyleFor(selectedOrnamentType)
        postcardItems.forEach { (style, cell) -> cell.isSelected = style == current }
    }

    private fun postcardNameRes(style: String): Int = when (style) {
        "mint" -> R.string.postcard_style_mint
        "butter" -> R.string.postcard_style_butter
        "coral" -> R.string.postcard_style_coral
        "pink" -> R.string.postcard_style_pink
        else -> R.string.postcard_style_sky
    }

    /** 친구 목록에서 특정 친구에게 바로 쓰기로 들어온 경우, 받는 사람 코드를 미리 채우고 수정 못 하게 잠근다. */
    private fun applyPrefilledRecipient() {
        val code = arguments?.getString(ARG_RECIPIENT_CODE)?.takeIf { it.isNotBlank() } ?: return
        binding.recipientInput.setText(code)
        binding.recipientInput.isEnabled = false
        prefilled = true // [A] 받을 친구가 정해져 있으면 코드 칸은 숨기고, 위 안내에 'To. 친구'로
        loadRecipientNickname(code)
    }

    /** 편지는 하루 한 통이라는 안내 + 크리스마스까지 며칠 남았는지(한국 시간 기준). 담당: C */
    private fun dailyHintText(): String {
        val today = LocalDate.now(ZoneId.of("Asia/Seoul"))
        val daysLeft = ChronoUnit.DAYS.between(today, LocalDate.of(today.year, 12, 25))
        return if (daysLeft > 0) {
            getString(R.string.letter_write_daily_hint_format, daysLeft.toInt())
        } else {
            getString(R.string.letter_write_daily_hint_today)
        }
    }

    private fun selectOrnament(view: ImageView, ornamentType: String) {
        selectedOrnamentView?.isSelected = false
        view.isSelected = true
        selectedOrnamentView = view
        selectedOrnamentType = ornamentType
        binding.ornamentErrorText.isVisible = false
        refreshPostcards() // [A] 엽서에 고른 장식을 그린다
        refreshFront()
    }

    private fun submitLetter() {
        val content = binding.postcard.letterInput.text?.toString().orEmpty()
        val friendCode = binding.recipientInput.text?.toString().orEmpty().trim()
        val ornamentType = selectedOrnamentType

        binding.letterErrorText.isVisible = false
        binding.recipientInputLayout.error = null

        var hasError = false
        if (content.isBlank()) {
            showLetterError(R.string.letter_write_error_blank)
            hasError = true
        }
        if (friendCode.isBlank()) {
            binding.recipientInputLayout.error = getString(R.string.letter_write_error_recipient_blank)
            hasError = true
        } else if (friendCode.length != friendCodeLength) {
            binding.recipientInputLayout.error = getString(R.string.letter_write_error_recipient_invalid)
            hasError = true
        }
        if (ornamentType == null) {
            binding.ornamentErrorText.isVisible = true
            hasError = true
        }
        // 받을 친구·장식 문제는 1단계에서 고치도록 엽서를 다시 돌려 앞면으로
        if (binding.recipientInputLayout.error != null || ornamentType == null) showStep(1, animate = false)
        if (hasError) return
        val confirmedOrnamentType = checkNotNull(ornamentType)

        binding.saveButton.isEnabled = false
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                app.repository.sendLetter(
                    friendCode,
                    content,
                    confirmedOrnamentType,
                    font = selectedFont,
                    postcard = selectedPostcard ?: Postcard.defaultStyleFor(confirmedOrnamentType),
                )
                cacheSentLetterLocally(friendCode, content, confirmedOrnamentType)
                app.audio.playSfx(Sfx.BELL)
                Toast.makeText(requireContext(), R.string.letter_write_success, Toast.LENGTH_SHORT).show()
                findNavController().popBackStack()
            } catch (e: AlreadySentTodayException) {
                Toast.makeText(
                    requireContext(),
                    R.string.letter_write_error_already_sent_today,
                    Toast.LENGTH_LONG,
                ).show()
            } catch (e: NoSuchElementException) {
                prefilled = false
                showStep(1, animate = false)
                binding.recipientInputLayout.error = getString(R.string.letter_write_error_recipient_not_found)
            } catch (e: IllegalArgumentException) {
                // 친구코드 길이·본문 길이·장식 종류는 위에서 이미 검증했으므로,
                // 여기 남는 IllegalArgumentException은 자기 자신에게 보내는 경우뿐이다.
                prefilled = false
                showStep(1, animate = false)
                binding.recipientInputLayout.error = getString(R.string.letter_write_error_self)
            } catch (e: Exception) {
                showLetterError(R.string.letter_write_error_generic)
            } finally {
                _binding?.let { it.saveButton.isEnabled = !it.postcard.letterInput.text.isNullOrBlank() }
            }
        }
    }

    private fun showLetterError(message: Int) {
        binding.letterErrorText.setText(message)
        binding.letterErrorText.isVisible = true
    }

    /**
     * 보내고 나면 내가 쓴 편지를 다시 읽을 방법이 없다(서버 규칙상 편지는 받는 사람만 읽을 수 있음).
     * 그래서 보낼 때 내 폰에만 한 부 남겨 둔다(친구 트리의 '내가 쓴 장식'을 누르면 보여줌). 담당: C
     * 저장이 실패해도(이 기기만의 부가 기능이라) 편지 전송 자체는 이미 끝난 뒤이므로 조용히 넘어간다.
     */
    private suspend fun cacheSentLetterLocally(friendCode: String, content: String, ornamentType: String) {
        runCatching {
            val code = friendCode.trim().uppercase(Locale.ROOT)
            val recipientUid = resolveRecipientUid(code)
            if (recipientUid == null) {
                Log.w(TAG, "로컬 사본 저장 건너뜀: friendCodes/$code 에서 uid를 못 찾음")
                return
            }
            SentLetterStore.save(requireContext(), recipientUid, content.trim(), ornamentType, selectedFont)
            Log.d(TAG, "로컬 사본 저장함: recipientUid=$recipientUid")
        }.onFailure { error -> Log.w(TAG, "로컬 사본 저장 실패", error) }
    }

    /** friendCodes/{code} → uid. sendLetter()가 내부적으로 하는 조회와 같은 경로(누구나 읽을 수 있음)를 그대로 쓴다. */
    private suspend fun resolveRecipientUid(code: String): String? = suspendCancellableCoroutine { cont ->
        FirebaseDatabase.getInstance().reference.child("friendCodes").child(code).get()
            .addOnSuccessListener { cont.resume(it.getValue(String::class.java)) }
            .addOnFailureListener { cont.resumeWithException(it) }
    }

    override fun onDestroyView() {
        postcardItems.clear()
        _binding = null
        super.onDestroyView()
    }

    companion object {
        const val ARG_RECIPIENT_CODE = "recipient_code"
        private const val TAG = "WriteFragment"
        private const val MAX_LETTER_LENGTH = 300
        private const val FLIP_HALF_MS = 190L
        private const val STEPS = 3
        private const val SHADOW_COLOR = 0x384A3322 // 장식 그림자: 진한 갈색 22%
        private const val SWATCH_EDGE = 0x144A3322 // 색 점 테두리: 진한 갈색 8%
        private val STEP_TITLES = intArrayOf(
            R.string.letter_write_step1_title,
            R.string.letter_write_step2_title,
            R.string.letter_write_step3_title,
        )
        private val STEP_HINTS = intArrayOf(
            R.string.letter_write_step1_hint,
            R.string.letter_write_step2_hint,
            R.string.letter_write_step3_hint,
        )
    }
}
