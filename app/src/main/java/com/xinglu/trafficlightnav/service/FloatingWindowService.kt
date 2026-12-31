package com.xinglu.trafficlightnav.service

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.xinglu.trafficlightnav.CountdownManager
import com.xinglu.trafficlightnav.R
import com.xinglu.trafficlightnav.data.SharedLightState
import com.xinglu.trafficlightnav.model.LightStatus

/**
 * 悬浮窗前台服务：在全屏应用（车机桌面 / 导航）之上常驻显示
 * 当前灯色圆点 + 倒计时 + 前方路口距离。支持拖动换位。
 *
 * 需要用户授予"显示在其他应用上层"权限（Settings.canDrawOverlays）。
 * 数据来源为 [SharedLightState]，由 MainActivity / ProbeLampPoller 写入。
 */
class FloatingWindowService : Service(), CountdownManager.Listener {

    private val handler = Handler(Looper.getMainLooper())
    private var windowManager: WindowManager? = null
    private var floatView: View? = null
    private var stateListener: ((SharedLightState.LightInfo?) -> Unit)? = null

    private var lastStatus: LightStatus = LightStatus.UNKNOWN
    private var lastDistanceMeters: Int = -1

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        startForegroundWithNotification()
        showOverlay()
        observeState()
        CountdownManager.getInstance().addListener(this)
    }

    override fun onDestroy() {
        CountdownManager.getInstance().removeListener(this)
        stateListener?.let { SharedLightState.removeListener(it) }
        removeOverlay()
        super.onDestroy()
    }

    // ===== 悬浮窗 =====

    private fun canDraw(): Boolean = Settings.canDrawOverlays(this)

    @SuppressLint("InflateParams", "ClickableViewAccessibility")
    private fun showOverlay() {
        if (!canDraw()) {
            stopSelf()
            return
        }
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager

        floatView = LayoutInflater.from(this).inflate(R.layout.view_float_window, null, false)

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            else
                @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 40
            y = 120
        }

        // 拖动换位
        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0
        floatView?.setOnTouchListener { v, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    startX = params.x
                    startY = params.y
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    params.x = startX + (event.rawX - downX).toInt()
                    params.y = startY + (event.rawY - downY).toInt()
                    windowManager?.updateViewLayout(v, params)
                    true
                }
                else -> false
            }
        }

        try {
            windowManager?.addView(floatView, params)
        } catch (e: Exception) {
            stopSelf()
        }
    }

    private fun removeOverlay() {
        try {
            floatView?.let { windowManager?.removeView(it) }
        } catch (_: Exception) {
        }
        floatView = null
    }

    // ===== 数据订阅 =====

    private fun observeState() {
        val listener: (SharedLightState.LightInfo?) -> Unit = { info -> render(info) }
        stateListener = listener
        SharedLightState.addListener(listener)
    }

    private fun render(info: SharedLightState.LightInfo?) {
        handler.post {
            val view = floatView ?: return@post
            val dot = view.findViewById<View>(R.id.floatLightDot)
            val countdown = view.findViewById<TextView>(R.id.floatCountdown)
            val distance = view.findViewById<TextView>(R.id.floatDistance)

            val status = info?.status ?: LightStatus.UNKNOWN
            val color = when (status) {
                LightStatus.RED -> ContextCompat.getColor(this, R.color.light_red)
                LightStatus.YELLOW -> ContextCompat.getColor(this, R.color.light_yellow)
                LightStatus.GREEN -> ContextCompat.getColor(this, R.color.light_green)
                LightStatus.UNKNOWN -> ContextCompat.getColor(this, R.color.light_off)
            }
            dot.background?.setTint(color)

            val remaining = CountdownManager.getInstance().getRemainingSeconds()
            countdown.text = when {
                status == LightStatus.UNKNOWN -> "--"
                remaining > 0 -> String.format("%02d", remaining)
                else -> "00"
            }

            val dist = info?.distanceMeters ?: -1
            if (dist > 0) {
                distance.text = if (dist >= 1000) String.format("%.1fkm", dist / 1000f) else "${dist}m"
                distance.visibility = View.VISIBLE
            } else {
                distance.visibility = View.GONE
            }

            lastStatus = status
            lastDistanceMeters = dist
        }
    }

    // ===== 倒计时联动 =====

    override fun onTick(secondsRemaining: Int) {
        render(SharedLightState.get())
        handler.post {
            com.xinglu.trafficlightnav.voice.VoiceAnnouncer
                .onCountdownTick(lastStatus, secondsRemaining)
        }
    }

    override fun onFinished() {
        render(SharedLightState.get())
    }

    // ===== 前台通知 =====

    private fun startForegroundWithNotification() {
        val channelId = "float_window_service"
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                channelId, "红绿灯悬浮窗", NotificationManager.IMPORTANCE_LOW
            )
            manager.createNotificationChannel(channel)
        }
        val notification: Notification =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                Notification.Builder(this, channelId)
                    .setContentTitle(getString(R.string.app_name))
                    .setContentText("悬浮窗运行中")
                    .setSmallIcon(android.R.drawable.ic_dialog_info)
                    .build()
            } else {
                @Suppress("DEPRECATION")
                Notification.Builder(this)
                    .setContentTitle(getString(R.string.app_name))
                    .setContentText("悬浮窗运行中")
                    .setSmallIcon(android.R.drawable.ic_dialog_info)
                    .build()
            }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIFY_ID, notification, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFY_ID, notification)
        }
    }

    companion object {
        private const val NOTIFY_ID = 1001

        fun start(context: Context) {
            val intent = Intent(context, FloatingWindowService::class.java)
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, FloatingWindowService::class.java))
        }
    }
}
