// core/audio/AudioManager.kt
package com.hambaksanta.merrycri.core.audio

import android.annotation.SuppressLint
import android.animation.ValueAnimator
import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer

/** 효과음 목록. res/raw 에 같은 이름의 파일(예: sfx_bell.ogg)을 넣으면 자동으로 쓰인다. */
enum class Sfx(val rawName: String) {
    SNOW_STEP("sfx_snow_step"), BELL("sfx_bell"), PAPER("sfx_paper"), RIBBON("sfx_ribbon"),
    SIP("sfx_sip"), CRUNCH("sfx_crunch"), THUD("sfx_thud"), WHOOSH("sfx_whoosh"),
    CRACKLE("sfx_crackle"), WIND("sfx_wind"), BUTTON("sfx_button"),
    CHIME("sfx_chime"), HANGER("sfx_hanger"), SNAP("sfx_snap"), CHEW("sfx_chew"),
    STORM_BELLS("sfx_storm_bells"), // [A] 첫 화면 눈보라: 썰매 방울을 찰랑찰랑 흔드는 소리 (찰랑! 찰랑! 두 번, 약 1초)
}

/** 팀 약속 인터페이스. 담당: B */
interface AudioManager {
    fun playSfx(sfx: Sfx)
    /** 라운지 입장 시 0.4 */
    fun duck(volume: Float)
    fun unduck()
    /** 설정 화면에서 고른 배경음악 기준 크기(0~1)를 지금 바로 적용한다. duck/unduck과 달리 일시적이지 않음 */
    fun setBgmVolume(volume: Float)
    fun pause()
    fun resume()
    fun setBgmEnabled(enabled: Boolean)
    /** [A] 설정 화면 '효과음 켜기'. 끄면 효과음·벽난로 소리가 나지 않는다 */
    fun setSfxEnabled(enabled: Boolean)
    /** [A] 설정 화면 '효과음 크기'(0~1) */
    fun setSfxVolume(volume: Float)
}

/**
 * BGM: res/raw/bgm_01 ~ bgm_07 을 셔플 + 전체 반복. 파일이 없으면 조용히 넘어간다.
 * 효과음: SoundPool.
 */
class MerryAudioManager(context: Context) : AudioManager {
    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val player = ExoPlayer.Builder(appContext).build()
    private val soundPool = SoundPool.Builder()
        .setMaxStreams(6)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
        )
        .build()
    private val sfxIds = mutableMapOf<Sfx, Int>()
    private var bgmEnabled = true
    // [A] 설정 화면에서 고른 크기. duck/unduck은 이 크기를 기준으로 줄였다 되돌린다
    private var bgmVolume = 1f
    private var duckFactor = 1f
    private var sfxEnabled = true
    private var sfxVolume = 1f
    private var volumeAnimator: ValueAnimator? = null
    private var crackleRequested = false
    private var crackleStreamId = 0

    init {
        val items = (1..8)
            .mapNotNull { rawId("bgm_%02d".format(it)) }
            .map { MediaItem.fromUri(Uri.parse("android.resource://${appContext.packageName}/$it")) }
        if (items.isNotEmpty()) {
            player.setMediaItems(items)
            player.shuffleModeEnabled = true
            player.repeatMode = Player.REPEAT_MODE_ALL
            player.prepare()
        }
        soundPool.setOnLoadCompleteListener { _, sampleId, status ->
            if (status == 0 && crackleRequested && sfxIds[Sfx.CRACKLE] == sampleId) {
                startCrackleLoop()
            }
        }
        Sfx.entries.forEach { s -> rawId(s.rawName)?.let { sfxIds[s] = soundPool.load(appContext, it, 1) } }
    }

    @SuppressLint("DiscouragedApi")
    private fun rawId(name: String): Int? =
        appContext.resources.getIdentifier(name, "raw", appContext.packageName).takeIf { it != 0 }

    override fun playSfx(sfx: Sfx) {
        mainHandler.post {
            if (!sfxEnabled || sfxVolume <= 0f) return@post
            sfxIds[sfx]?.let { soundPool.play(it, sfxVolume, sfxVolume, 1, 0, 1f) }
        }
    }

    override fun duck(volume: Float) {
        mainHandler.post {
            duckFactor = volume.coerceIn(0f, 1f)
            fadeBgmTo(bgmVolume * duckFactor)
            crackleRequested = true
            startCrackleLoop()
        }
    }

    override fun unduck() {
        mainHandler.post {
            duckFactor = 1f
            fadeBgmTo(bgmVolume)
            crackleRequested = false
            stopCrackleLoop()
        }
    }

    override fun setBgmVolume(volume: Float) {
        mainHandler.post {
            bgmVolume = volume.coerceIn(0f, 1f)
            volumeAnimator?.cancel()
            player.volume = bgmVolume * duckFactor
        }
    }

    override fun setSfxEnabled(enabled: Boolean) {
        mainHandler.post {
            sfxEnabled = enabled
            if (enabled) startCrackleLoop() else stopCrackleLoop()
        }
    }

    override fun setSfxVolume(volume: Float) {
        mainHandler.post {
            sfxVolume = volume.coerceIn(0f, 1f)
            if (crackleStreamId != 0) {
                soundPool.setVolume(crackleStreamId, CRACKLE_VOLUME * sfxVolume, CRACKLE_VOLUME * sfxVolume)
            }
        }
    }

    override fun pause() {
        mainHandler.post {
            player.pause()
            soundPool.autoPause()
        }
    }

    override fun resume() {
        mainHandler.post {
            soundPool.autoResume()
            if (bgmEnabled && player.mediaItemCount > 0) player.play()
        }
    }

    override fun setBgmEnabled(enabled: Boolean) {
        bgmEnabled = enabled
        mainHandler.post {
            if (enabled && player.mediaItemCount > 0) player.play() else player.pause()
        }
    }

    private fun fadeBgmTo(targetVolume: Float) {
        volumeAnimator?.cancel()
        volumeAnimator = ValueAnimator.ofFloat(player.volume, targetVolume).apply {
            duration = BGM_FADE_MS
            addUpdateListener { player.volume = it.animatedValue as Float }
            start()
        }
    }

    private fun startCrackleLoop() {
        if (!crackleRequested || !sfxEnabled || crackleStreamId != 0) return
        val sampleId = sfxIds[Sfx.CRACKLE] ?: return
        crackleStreamId = soundPool.play(
            sampleId,
            CRACKLE_VOLUME * sfxVolume,
            CRACKLE_VOLUME * sfxVolume,
            CRACKLE_PRIORITY,
            CRACKLE_LOOP_FOREVER,
            NORMAL_RATE,
        )
    }

    private fun stopCrackleLoop() {
        if (crackleStreamId != 0) soundPool.stop(crackleStreamId)
        crackleStreamId = 0
    }

    private companion object {
        const val BGM_FADE_MS = 500L
        const val CRACKLE_VOLUME = 0.7f
        const val CRACKLE_PRIORITY = 1
        const val CRACKLE_LOOP_FOREVER = -1
        const val NORMAL_RATE = 1f
    }
}
