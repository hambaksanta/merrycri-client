// ui/letter/WriteFragment.kt
package com.hambaksanta.merrycri.ui.letter

import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Toast
import androidx.core.content.res.ResourcesCompat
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
import com.google.firebase.database.FirebaseDatabase
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine

/** 롤링페이퍼 편지 작성 화면. 담당: C */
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

        binding.letterInput.addTextChangedListener(
            object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit

                override fun afterTextChanged(text: Editable?) {
                    binding.letterInputLayout.error = null
                    binding.saveButton.isEnabled = !text.isNullOrBlank()
                }
            },
        )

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

        binding.saveButton.setOnClickListener { submitLetter() }
    }

    // ---------------------------------------------------------------- [A] 글씨체 · 엽서

    /** 글씨체: 고르면 편지 칸 글씨가 바로 그 글씨체로 바뀐다 */
    private fun setupFontPicker() {
        val choices = listOf(binding.fontYounglong to Postcard.FONT_YOUNGLONG, binding.fontDujun to Postcard.FONT_DUJUN)
        fun select(font: String) {
            selectedFont = font
            choices.forEach { (view, value) -> view.isSelected = value == font }
            binding.letterInput.typeface = ResourcesCompat.getFont(requireContext(), Postcard.fontRes(font))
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
    }

    private fun submitLetter() {
        val content = binding.letterInput.text?.toString().orEmpty()
        val friendCode = binding.recipientInput.text?.toString().orEmpty().trim()
        val ornamentType = selectedOrnamentType

        binding.letterInputLayout.error = null
        binding.recipientInputLayout.error = null

        var hasError = false
        if (content.isBlank()) {
            binding.letterInputLayout.error = getString(R.string.letter_write_error_blank)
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
                binding.recipientInputLayout.error = getString(R.string.letter_write_error_recipient_not_found)
            } catch (e: IllegalArgumentException) {
                // 친구코드 길이·본문 길이·장식 종류는 위에서 이미 검증했으므로,
                // 여기 남는 IllegalArgumentException은 자기 자신에게 보내는 경우뿐이다.
                binding.recipientInputLayout.error = getString(R.string.letter_write_error_self)
            } catch (e: Exception) {
                binding.letterInputLayout.error = getString(R.string.letter_write_error_generic)
            } finally {
                binding.saveButton.isEnabled = !binding.letterInput.text.isNullOrBlank()
            }
        }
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
    }
}
