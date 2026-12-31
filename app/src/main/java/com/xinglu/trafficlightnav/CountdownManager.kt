package com.xinglu.trafficlightnav

import android.os.Handler
import android.os.Looper
import java.util.concurrent.TimeUnit

/**
 * 倒计时管理器：以 1 秒为 tick 递减剩余秒数，并在每 tick 通过回调通知 UI。
 * 支持设定目标秒数、开始、暂停、停止、重置。
 */
class CountdownManager private constructor(
    private val handler: Handler,
    private val intervalMillis: Long = 1000
) {

    interface Listener {
        fun onTick(secondsRemaining: Int)
        fun onFinished()
    }

    private val listeners = java.util.concurrent.CopyOnWriteArrayList<Listener>()
    private var remainingSeconds: Int = 0
    private var targetSeconds: Int = 0
    private var isRunning: Boolean = false
    private var startTimeMillis: Long = 0

    private val runnable: Runnable = object : Runnable {
        override fun run() {
            if (!isRunning) return

            val now = System.currentTimeMillis()
            val elapsed = TimeUnit.MILLISECONDS.toSeconds(now - startTimeMillis)
            var newRemaining = targetSeconds - elapsed.toInt()

            if (newRemaining <= 0) {
                newRemaining = 0
                remainingSeconds = 0
                isRunning = false
                handler.removeCallbacks(this)
                notify { it.onFinished() }
            } else {
                remainingSeconds = newRemaining
                notifyTick(remainingSeconds)
                handler.postDelayed(this, intervalMillis)
            }
        }
    }

    companion object {
        @Volatile private var instance: CountdownManager? = null

        fun getInstance(): CountdownManager {
            return instance ?: synchronized(this) {
                instance ?: CountdownManager(Handler(Looper.getMainLooper())).also { instance = it }
            }
        }
    }

    private constructor() : this(Handler(Looper.getMainLooper()))

    /** 兼容旧接口：替换全部监听器 */
    fun setListener(listener: Listener) {
        listeners.clear()
        listeners.add(listener)
    }

    /** 新增监听器（悬浮窗 / 主界面 / 语音可并存） */
    fun addListener(listener: Listener) {
        listeners.add(listener)
    }

    fun removeListener(listener: Listener) {
        listeners.remove(listener)
    }

    private fun notifyTick(seconds: Int) = notify { it.onTick(seconds) }

    private inline fun notify(block: (Listener) -> Unit) {
        for (l in listeners) block(l)
    }

    /** 设置总时长（秒），不自动开始 */
    fun setDuration(seconds: Int) {
        targetSeconds = seconds.coerceAtLeast(0)
        remainingSeconds = targetSeconds
        isRunning = false
        handler.removeCallbacks(runnable)
        notifyTick(remainingSeconds)
    }

    /** 开始倒计时 */
    fun start() {
        if (remainingSeconds <= 0) return
        isRunning = true
        startTimeMillis = System.currentTimeMillis()
        handler.removeCallbacks(runnable)
        notifyTick(remainingSeconds)
        handler.postDelayed(runnable, intervalMillis)
    }

    /** 暂停倒计时（剩余时间保留） */
    fun pause() {
        isRunning = false
        handler.removeCallbacks(runnable)
    }

    /** 停止并重置到初始时长 */
    fun reset() {
        isRunning = false
        handler.removeCallbacks(runnable)
        remainingSeconds = targetSeconds
        notifyTick(remainingSeconds)
    }

    /** 停止并清零 */
    fun stop() {
        isRunning = false
        handler.removeCallbacks(runnable)
        remainingSeconds = 0
        notifyTick(0)
    }

    fun isRunning(): Boolean = isRunning
    fun getRemainingSeconds(): Int = remainingSeconds
    fun getTargetSeconds(): Int = targetSeconds
}
