package com.worklog.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED ||
            intent.action == "android.intent.action.LOCKED_BOOT_COMPLETED") {
            try {
                Notifier.rescheduleFromPrefs(context)
            } catch (e: Exception) {
                // 开机未完成媒体时可能失败，忽略，App 启动时会重新排程
            }
        }
    }
}
