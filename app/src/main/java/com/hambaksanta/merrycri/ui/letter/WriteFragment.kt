// ui/letter/WriteFragment.kt
package com.hambaksanta.merrycri.ui.letter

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
import android.widget.FrameLayout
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
import com.hambaksanta.merrycri.ui.tree.MiniPostcardView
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
    private val postcardItems = mutableListOf<Triple<String, FrameLayout, MiniPostcardView>>()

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
                it.textFrom.text = me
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
        val ornament = (inner * 0.46f).toInt()
        b.postcard.layoutOrnament.updateLayoutParams<ViewGroup.LayoutParams> {
            this.width = (inner * 0.62f).toInt()
            height = (inner * 0.62f).toInt()
        }
        b.postcard.imageOrnament.updateLayoutParams<ViewGroup.LayoutParams> {
            this.width = ornament
            height = ornament
        }
        // 위 꾸밈 글(Dec. 25 · Merry Christmas)은 엽서 폭의 약 5.5%
        val deco = inner * 0.055f / resources.displayMetrics.scaledDensityCompat()
        b.postcard.textPrice.textSize = deco
        b.postcard.textPlace.textSize = deco
    }

    private fun android.util.DisplayMetrics.scaledDensityCompat(): Float =
        android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP, 1f, this)

    /** 장식 6종을 한 줄에: 칸 크기 = (줄 폭 - 사이 간격) / 6, 최대 64dp */
    private fun fitOrnamentPicker() {
        val b = _binding ?: return
        val row = b.ornamentPicker
        if (row.width == 0) return
        val density = resources.displayMetrics.density
        val gap = (8 * density).toInt()
        val size = minOf((row.width - gap * 5) / 6, (64 * density).toInt())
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
     */
    private fun applyImeInsets() {
        val root = binding.rootWrite
        val basePadding = root.paddingBottom
        val baseTop = root.paddingTop
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            // [A] 위: 상태 표시줄 아래에서 시작 (안드로이드 15부터는 화면이 상태 표시줄 뒤까지 그려짐)
            view.updatePadding(top = baseTop + com.hambaksanta.merrycri.ui.common.TabTop.statusBar(insets))
            val ime = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.ime()).bottom
            // 이 화면 아래쪽부터 창 아래까지(하단 탭·시스템 바)는 이미 비어 있으므로 그만큼은 빼고
            val location = IntArray(2).also { view.getLocationInWindow(it) }
            val below = (view.rootView.height - (location[1] + view.height)).coerceAtLeast(0)
            view.updatePadding(bottom = basePadding + (ime - below).coerceAtLeast(0))
            insets
        }
    }

    /** 엽서 앞면: 고른 엽서 색 + 고른 장식 (안 골랐으면 흐린 장식과 '장식을 골라 주세요') */
    private fun refreshFront() {
        val b = _binding ?: return
        val style = selectedPostcard ?: Postcard.defaultStyleFor(selectedOrnamentType)
        val density = resources.displayMetrics.density
        b.postcard.faceFront.background =
            PostcardPanelDrawable(ContextCompat.getColor(requireContext(), Postcard.colorRes(style)), style.hashCode(), density)
        val type = selectedOrnamentType
        // [A] 안 골랐을 때 뒤에 흐린 방울을 깔던 것을 없앴다 (그림자처럼 보여서). 안내 글만
        b.postcard.imageOrnament.setImageResource(TreeArt.ornamentRes(type ?: "bauble"))
        b.postcard.imageOrnament.visibility = if (type == null) View.INVISIBLE else View.VISIBLE
        b.postcard.textPickHint.isVisible = type == null
        b.postcard.imageMiniOrnament.setImageResource(TreeArt.ornamentRes(type ?: "bauble"))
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
        b.textStep.text = getString(R.string.letter_write_step, target, STEPS)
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
            b.textStepHint.isVisible = step != 1 // [A] 1단계는 '하루 한 통' 안내만 (시안대로)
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

    private fun hideKeyboard() {
        val view = activity?.currentFocus ?: return
        requireContext().getSystemService<InputMethodManager>()?.hideSoftInputFromWindow(view.windowToken, 0)
        view.clearFocus()
    }

    // ---------------------------------------------------------------- [A] 글씨체 · 엽서

    /** 글씨체: 고르면 편지 칸 글씨가 바로 그 글씨체로 바뀐다 */
    private fun setupFontPicker() {
        val choices = listOf(binding.fontYounglong to Postcard.FONT_YOUNGLONG, binding.fontDujun to Postcard.FONT_DUJUN)
        fun select(font: String) {
            selectedFont = font
            choices.forEach { (view, value) -> view.isSelected = value == font }
            val face = ResourcesCompat.getFont(requireContext(), Postcard.fontRes(font))
            // 엽서 뒷면 글씨(편지·Dear·From)가 바로 그 글씨체로
            listOf(binding.postcard.letterInput, binding.postcard.textTo, binding.postcard.textFrom).forEach { it.typeface = face }
        }
        choices.forEach { (view, value) -> view.setOnClickListener { select(value) } }
        select(selectedFont)
    }

    /** 엽서 5가지: 작은 엽서 앞면(엽서 색 + 고른 장식)을 한 줄로. 고른 엽서는 장식 칸처럼 테두리로 표시 */
    private fun setupPostcardPicker() {
        val density = resources.displayMetrics.density
        val gap = (8 * density).toInt()
        Postcard.STYLES.forEachIndexed { index, style ->
            val mini = MiniPostcardView(requireContext())
            val cell = FrameLayout(requireContext()).apply {
                setBackgroundResource(R.drawable.bg_ornament_picker)
                val p = (6 * density).toInt()
                setPadding(p, p, p, p)
                isClickable = true
                isFocusable = true
                contentDescription = getString(postcardNameRes(style))
                addView(mini, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
                setOnClickListener {
                    selectedPostcard = style
                    refreshPostcards()
                    refreshFront()
                }
            }
            binding.postcardPicker.addView(
                cell,
                LinearLayout.LayoutParams(0, (78 * density).toInt(), 1f).apply { if (index > 0) marginStart = gap },
            )
            postcardItems += Triple(style, cell, mini)
        }
        refreshPostcards()
    }

    /** 고른 장식을 엽서에 그리고, 고른 엽서(안 골랐으면 장식에 어울리는 엽서)를 표시한다 */
    private fun refreshPostcards() {
        val current = selectedPostcard ?: Postcard.defaultStyleFor(selectedOrnamentType)
        postcardItems.forEach { (style, cell, mini) ->
            mini.bind(style, selectedOrnamentType)
            cell.isSelected = style == current
        }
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
