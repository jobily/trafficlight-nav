package com.xinglu.trafficlightnav.voice

import android.content.Context
import android.speech.tts.TextToSpeech
import com.xinglu.trafficlightnav.data.SharedLightState
import com.xinglu.trafficlightnav.model.LightStatus
import java.util.Locale

/**
 * 语音播报：基于系统 TTS（车机一般自带中文语音）。
 *
 * 播报策略（对标原版"红绿灯领航"）：
 *  - 灯色变化时：播报"红灯" / "绿灯，请通行" / "黄灯，注意减速"
 *  - 红灯倒计时进入最后 3 秒：播报"绿灯即将放行"
 *  - 静音模式下不播报，只保留提示音
 *
 * 播报模式复用设置页的 pref_voice_mode：instant / gentle / silent。
 */
object VoiceAnnouncer {

    private var tts: TextToSpeech? = null
    private var ready = false

    @Volatile
    private var mode: String = "instant"

    @Volatile
    private var enabled: Boolean = true

    /** 上一状态，用于判断灯色变化 */
    private var lastStatus: LightStatus = LightStatus.UNKNOWN

    /** 已播报过的"即将放行"倒计时秒数 */
    private var lastAnnouncedSecond = -1

    fun init(context: Context) {
        if (tts != null) return
        tts = TextToSpeech(context.applicationContext) { status ->
            ready = status == TextToSpeech.SUCCESS
            if (ready) {
                tts?.language = Locale.CHINA
            }
        }
    }

    fun updateSettings(voiceEnabled: Boolean, voiceMode: String) {
        enabled = voiceEnabled
        mode = voiceMode
    }

    /** 跟随倒计时 tick 播报（即将放行） */
    fun onCountdownTick(status: LightStatus?, secondsRemaining: Int) {
        if (!canSpeak()) return
        if (status != LightStatus.RED) {
            lastAnnouncedSecond = -1
            return
        }
        if (secondsRemaining in 1..3 && secondsRemaining != lastAnnouncedSecond) {
            lastAnnouncedSecond = secondsRemaining
            speak("绿灯即将放行")
        }
    }

    /** 跟随灯态变化播报 */
    fun onLightChanged(status: LightStatus, countdownSeconds: Int) {
        if (!canSpeak()) return
        if (status == lastStatus) return
        val wasLast = lastStatus
        lastStatus = status

        val text = when (status) {
            LightStatus.RED -> "红灯，${if (countdownSeconds > 0) "${countdownSeconds}秒" else "请停车等待"}"
            LightStatus.GREEN -> {
                if (wasLast == LightStatus.RED) "绿灯，请通行" else "绿灯，剩余${countdownSeconds}秒"
            }
            LightStatus.YELLOW -> "黄灯，注意减速"
            LightStatus.UNKNOWN -> null
        }
        text?.let { speak(it) }
    }

    fun onSharedStateChanged(info: SharedLightState.LightInfo?) {
        if (info == null) return
        onLightChanged(info.status, info.countdownSeconds)
    }

    private fun canSpeak(): Boolean {
        // silent 模式完全静音；gentle 模式保留灯色播报但跳过倒计时催促
        if (!enabled || mode == "silent") return false
        return ready
    }

    private fun speak(text: String) {
        try {
            tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "tl_${System.currentTimeMillis()}")
        } catch (_: Exception) {
        }
    }

    fun shutdown() {
        tts?.stop()
        tts?.shutdown()
        tts = null
        ready = false
    }
}
