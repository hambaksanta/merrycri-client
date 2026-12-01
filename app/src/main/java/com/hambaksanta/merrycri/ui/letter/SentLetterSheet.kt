// ui/letter/SentLetterSheet.kt
package com.hambaksanta.merrycri.ui.letter

import android.content.Context
import com.hambaksanta.merrycri.data.model.Letter
import com.hambaksanta.merrycri.data.room.SentLetter
import com.hambaksanta.merrycri.ui.tree.PostcardDialog

/**
 * 친구 트리에서 '내가 쓴 장식'(불빛 표시)을 누르면 뜬다. 서버에는 다시 물어볼 수 없어서
 * (letters 보안 규칙상 받는 사람만 읽을 수 있음) 보낼 때 내 폰에 남겨 둔 사본([SentLetter])을 그대로 보여준다.
 * 담당: C
 * [A] 내 트리의 받은 편지 팝업(PostcardDialog)과 같은 모양으로 통일: 화면 가운데 우표 엽서 한 장,
 *     누르면 빙글 돌아 뒷면(Dear. 친구 · 내가 쓴 내용 · From. 나). 엽서 색은 사본에 없어서 장식에 어울리는 색
 */
class SentLetterSheet(
    context: Context,
    recipientNickname: String,
    letter: SentLetter,
    myNickname: String,
) {
    private val dialog = PostcardDialog(
        context,
        Letter(
            id = "sent-${letter.recipientUid}",
            senderNickname = myNickname,
            content = letter.content,
            ornamentType = letter.ornamentType,
            createdAt = letter.createdAt,
            opened = true, // '새 편지' 표시·읽음 처리 없음
            font = letter.font,
        ),
        recipientNickname,
    ) { }

    fun show() = dialog.show()
}
