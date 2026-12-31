package com.xinglu.trafficlightnav.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.util.Log
import com.xinglu.trafficlightnav.service.FloatingWindowService

/**
 * 车机自启动接收器：
 *  - 系统开机（BOOT_COMPLETED / QUICKBOOT_POWERON / USER_PRESENT）
 *  - 车辆上电（比亚迪 DiLink ACC_ON / POWER_ON / IGNITION_ON / WAKEUP / BOOT_COMPLETED 等，
 *    与原版"红绿灯领航"适配的车机广播一致，兼容其他车厂的常见上电广播）
 *
 * 收到广播后拉起悬浮窗前台服务。可在设置中关闭（pref_autostart）。
 */
class AutoStartReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        Log.i(TAG, "autostart action: $action")

        val prefs: SharedPreferences =
            context.getSharedPreferences("app_settings", Context.MODE_PRIVATE)
        if (!prefs.getBoolean("pref_autostart", true)) return

        try {
            FloatingWindowService.start(context)
        } catch (e: Exception) {
            // 部分 ROM 限制后台启动前台服务，失败时仅记录
            Log.w(TAG, "start floating service failed: ${e.message}")
        }
    }

    companion object {
        private const val TAG = "AutoStartReceiver"
    }
}
