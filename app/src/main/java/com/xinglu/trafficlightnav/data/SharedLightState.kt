package com.xinglu.trafficlightnav.data

import com.xinglu.trafficlightnav.model.LightStatus
import java.util.concurrent.CopyOnWriteArrayList

/**
 * 全局灯态总线：主界面 / 悬浮窗服务 / 语音播报共享同一份最新灯态。
 *
 * 数据来源可以是 dynamic_lamp_search（linkid 轮询）或 probe_lamp（GPS 轨迹探灯），
 * 由写入方通过 [source] 标注。
 */
object SharedLightState {

    enum class Source { PROBE, LINKID, MOCK }

    data class LightInfo(
        val status: LightStatus,
        val countdownSeconds: Int,
        val distanceMeters: Int = -1,
        val roadFlowDirection: String? = null,
        val linkId: String? = null,
        val source: Source = Source.MOCK
    )

    @Volatile
    private var current: LightInfo? = null

    private val listeners = CopyOnWriteArrayList<(LightInfo?) -> Unit>()

    fun update(info: LightInfo) {
        current = info
        notifyListeners()
    }

    fun clear() {
        current = null
        notifyListeners()
    }

    fun get(): LightInfo? = current

    fun addListener(listener: (LightInfo?) -> Unit) {
        listeners.add(listener)
        listener(current)
    }

    fun removeListener(listener: (LightInfo?) -> Unit) {
        listeners.remove(listener)
    }

    private fun notifyListeners() {
        val snapshot = current
        for (l in listeners) l(snapshot)
    }
}
