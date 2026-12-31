package com.xinglu.trafficlightnav.service

import android.content.Context
import android.provider.Settings
import android.util.Log
import com.xinglu.trafficlightnav.BuildConfig
import com.xinglu.trafficlightnav.api.RetrofitClient
import com.xinglu.trafficlightnav.api.ProbeLampResponse
import com.xinglu.trafficlightnav.data.SharedLightState
import com.xinglu.trafficlightnav.location.LocationProvider
import com.xinglu.trafficlightnav.model.LightStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicLong

/**
 * 轨迹探灯轮询器：持续获取 GPS 定位，调用百度 probe_lamp 接口，
 * 查询"车辆正前方 2km 内第一个有灯路口"的实时灯态与倒计时。
 *
 * 这是对标"红绿灯领航"原版的核心数据链路：
 *   GPS 定位点 -> probe_lamp -> 前方路口灯态 -> CountdownManager 读秒
 *
 * 与 [TrafficLightPoller]（按固定 linkid 轮询）互补：
 * 实车驾驶场景优先使用本探灯模式，linkid 模式用于固定路口测试。
 */
class ProbeLampPoller(
    private val context: Context,
    private val minIntervalMs: Long = 3000
) {

    data class ProbeLight(
        val status: LightStatus,
        val countdownSeconds: Int,
        val distanceMeters: Int,
        val linkId: String?,
        val roadFlowDirection: String?,
        val confidence: Double?
    )

    interface Listener {
        fun onProbeLight(light: ProbeLight)
        fun onProbeError(statusCode: Int, message: String?)
    }

    private val tag = "ProbeLampPoller"
    private var listener: Listener? = null
    private var pollJob: Job? = null
    private val lastProbeAt = AtomicLong(0)

    private val locationProvider = LocationProvider(context)

    // 设备唯一标识（probe_lamp 必填，用于服务端区分设备轨迹）
    private val entityName: String by lazy {
        Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)
            ?: "tl_car_device"
    }

    /** 探灯开关（可在设置里关掉，节省流量） */
    @Volatile
    var enabled = true

    fun setListener(listener: Listener) {
        this.listener = listener
    }

    fun start() {
        stop()
        pollJob = CoroutineScope(Dispatchers.Main).launch {
            locationProvider.locationFlow().filterNotNull().collect { location ->
                if (!enabled) return@collect
                val now = System.currentTimeMillis()
                if (now - lastProbeAt.get() < minIntervalMs) return@collect
                lastProbeAt.set(now)
                probeOnce(location.longitude, location.latitude, location)
            }
        }
    }

    fun stop() {
        pollJob?.cancel()
        pollJob = null
    }

    private suspend fun probeOnce(lng: Double, lat: Double, location: android.location.Location) {
        try {
            val ak = BuildConfig.BAIDU_AK
            if (ak.isBlank() || ak == "PLACEHOLDER_AK") {
                listener?.onProbeError(-1, "未配置百度地图 AK")
                return
            }
            val response = withContext(Dispatchers.IO) {
                RetrofitClient.getApi().probeLamp(
                    entityName = entityName,
                    lng = lng,
                    lat = lat,
                    locTime = System.currentTimeMillis() / 1000,
                    speed = location.speed * 3.6, // m/s -> km/h
                    direction = location.bearing.takeIf { it >= 0 }?.toInt(),
                    coordType = "wgs84",
                    firstCrossing = 1,
                    ak = ak
                ).execute()
            }

            val body = response.body()
            if (!response.isSuccessful || body == null || body.status != 0) {
                listener?.onProbeError(body?.status ?: response.code(), body?.message)
                return
            }

            // 取第一个"有灯态数据"的结果
            val crossings = body.result.orEmpty()
            val bestLamp = crossings.firstOrNull { !it.lamps.isNullOrEmpty() }?.lamps?.firstOrNull()
                ?: run {
                    // 前方路口没有挖掘到灯态数据
                    listener?.onProbeError(0, "前方路口无灯态数据")
                    return
                }

            val distance = crossings.firstOrNull()?.crossing?.distance ?: -1

            val status = lampStatusToEnum(bestLamp.lampStatus1)
            val countdown = bestLamp.countDown1?.let { if (it == 10000) 0 else it } ?: 0

            SharedLightState.update(
                SharedLightState.LightInfo(
                    status = status,
                    countdownSeconds = countdown,
                    distanceMeters = distance,
                    roadFlowDirection = bestLamp.roadFlowDirection,
                    linkId = bestLamp.linkid,
                    source = SharedLightState.Source.PROBE
                )
            )
            listener?.onProbeLight(
                ProbeLight(
                    status = status,
                    countdownSeconds = countdown,
                    distanceMeters = distance,
                    linkId = bestLamp.linkid,
                    roadFlowDirection = bestLamp.roadFlowDirection,
                    confidence = bestLamp.confidence
                )
            )
        } catch (e: Exception) {
            Log.w(tag, "probeLamp failed: ${e.message}")
            listener?.onProbeError(-2, e.message)
        }
    }

    private fun lampStatusToEnum(code: Int?): LightStatus = when (code) {
        21 -> LightStatus.RED
        22 -> LightStatus.YELLOW
        23 -> LightStatus.GREEN
        24 -> LightStatus.YELLOW // 黄闪按黄灯处理
        else -> LightStatus.UNKNOWN
    }
}
