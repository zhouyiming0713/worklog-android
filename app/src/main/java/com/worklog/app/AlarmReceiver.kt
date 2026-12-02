package com.worklog.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import java.util.Calendar

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val tag = intent.getStringExtra("tag") ?: ""
        val title = intent.getStringExtra("title") ?: "外出记录提醒"
        val body = intent.getStringExtra("body") ?: "该填写记录啦"

        // 月初提醒只在 1 号弹（底层用每天闹钟近似，这里做日期过滤）
        if (tag == "monthly") {
            val day = Calendar.getInstance().get(Calendar.DAY_OF_MONTH)
            if (day != 1) return
            Notifier.scheduleNextMonthly(context)
        }
        Notifier.showNotification(context, title, body, tag)
        // 每日闹钟触发后自动排下一次（setAlarmClock 是一次性的）
        if (tag.startsWith("daily_")) {
            Notifier.scheduleNextDaily(context, tag)
        }
    }
}
