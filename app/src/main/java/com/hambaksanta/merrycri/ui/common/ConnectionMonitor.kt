// ui/common/ConnectionMonitor.kt
package com.hambaksanta.merrycri.ui.common

import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import com.hambaksanta.merrycri.R
import com.hambaksanta.merrycri.data.FirebaseRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/**
 * 서버 연결이 끊겼을 때 알려 주는 팝업. 담당: A
 * - 연결이 [GRACE_MS] 넘게 끊겨 있으면 '인터넷 연결이 불안정해요' 팝업 ([다시 시도] / [확인])
 *   (잠깐 끊겼다 바로 붙는 건 무시. 앱을 켠 직후 연결 중일 때도 같은 시간만큼 기다린다)
 * - 다시 연결되면 팝업을 닫고 '다시 연결됐어요' 안내. 끊긴 동안 쓴 내용은 Firebase가 연결되면 이어서 보낸다
 * - 화면이 앞에 있을 때만 지켜본다 (STARTED)
 */
class ConnectionMonitor(
    private val activity: AppCompatActivity,
    private val repository: FirebaseRepository,
) {
    private var dialog: AlertDialog? = null
    private var pending: Job? = null
    private var shownOnce = false

    fun start() {
        if (!repository.isAvailable) return
        activity.lifecycleScope.launch {
            activity.repeatOnLifecycle(Lifecycle.State.STARTED) {
                repository.observeConnected().distinctUntilChanged().collect { connected ->
                    pending?.cancel()
                    if (connected) {
                        onConnected()
                    } else {
                        pending = launch {
                            delay(GRACE_MS)
                            showDisconnected()
                        }
                    }
                }
            }
        }
    }

    private fun showDisconnected() {
        if (dialog?.isShowing == true || activity.isFinishing) return
        shownOnce = true
        dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.connection_lost_title)
            .setMessage(R.string.connection_lost_message)
            .setCancelable(true)
            .setNegativeButton(R.string.connection_lost_ok, null)
            .setPositiveButton(R.string.connection_lost_retry) { _, _ ->
                repository.reconnect()
                // 다시 시도해도 계속 끊겨 있으면 잠시 뒤 다시 알린다
                pending?.cancel()
                pending = activity.lifecycleScope.launch {
                    delay(RETRY_CHECK_MS)
                    showDisconnected()
                }
            }
            .setOnDismissListener { dialog = null }
            .show()
    }

    private fun onConnected() {
        pending?.cancel()
        val wasShowing = dialog?.isShowing == true
        dialog?.dismiss()
        dialog = null
        if (wasShowing || shownOnce) {
            shownOnce = false
            activity.findViewById<android.view.View>(android.R.id.content)?.let { root ->
                Snackbar.make(root, R.string.connection_back, Snackbar.LENGTH_SHORT).show()
            }
        }
    }

    private companion object {
        const val GRACE_MS = 4000L
        const val RETRY_CHECK_MS = 6000L
    }
}
