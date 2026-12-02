package com.worklog.app

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat

object Notifier {
    const val CHANNEL_ID = "worklog_reminder"
    private const val PREF = "worklog_prefs"
    private const val KEY_REMINDERS = "reminders_json"
    private const val KEY_MONTHLY = "monthly_enabled"

    private data class Reminder(val id: String, val hour: Int, val minute: Int)

    fun createChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val existing = nm.getNotificationChannel(CHANNEL_ID)
            if (existing == null) {
                val ch = NotificationChannel(CHANNEL_ID, "外出记录提醒", NotificationManager.IMPORTANCE_HIGH)
                ch.description = "每日填写提醒与月初导出提醒"
                ch.enableVibration(true)
                nm.createNotificationChannel(ch)
            }
        }
    }

    /** 网页侧调用：存储设置并重新排程。remindersJson 形如 [{"id":"x","hour":12,"minute":0}] */
    fun schedule(context: Context, remindersJson: String, monthly: Boolean) {
        createChannel(context)
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
            .putString(KEY_REMINDERS, remindersJson)
            .putBoolean(KEY_MONTHLY, monthly)
            .apply()

        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        cancelAll(context)

        val reminders = parseReminders(remindersJson)
        for ((index, r) in reminders.withIndex()) {
            val intent = Intent(context, AlarmReceiver::class.java).apply {
                putExtra("title", "填写今日外出记录")
                putExtra("body", "上午和下午去哪了？花 10 秒记一下。")
                putExtra("tag", "daily_${r.id}")
            }
            val pi = PendingIntent.getBroadcast(
                context, 1000 + index, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            setDailyAlarm(am, pi, r.hour, r.minute)
        }

        if (monthly) {
            val intent = Intent(context, AlarmReceiver::class.java).apply {
                putExtra("title", "导出上个月的工作统计")
                putExtra("body", "月初了，打开 App 一键导出上个月记录。")
                putExtra("tag", "monthly")
            }
            val pi = PendingIntent.getBroadcast(
                context, 9999, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            setMonthlyAlarm(am, pi)
        }
    }

    /** 开机后恢复排程 */
    fun rescheduleFromPrefs(context: Context) {
        val prefs = context.getSharedPreferences(PREF, Context.MODE_PRIVATE)
        val json = prefs.getString(KEY_REMINDERS, "[]") ?: "[]"
        val monthly = prefs.getBoolean(KEY_MONTHLY, true)
        schedule(context, json, monthly)
    }

    private fun cancelAll(context: Context) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val prefs = context.getSharedPreferences(PREF, Context.MODE_PRIVATE)
        val json = prefs.getString(KEY_REMINDERS, "[]") ?: "[]"
        val count = maxOf(parseReminders(json).size, 20)
        for (i in 0 until count + 20) {
            val pi = PendingIntent.getBroadcast(
                context, 1000 + i, Intent(context, AlarmReceiver::class.java),
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
            )
            pi?.let { am.cancel(it) }
        }
        val monthlyPi = PendingIntent.getBroadcast(
            context, 9999, Intent(context, AlarmReceiver::class.java),
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )
        monthlyPi?.let { am.cancel(it) }
    }

    /** 是否具备精确闹钟能力（Android 12+ 需要；13+ 声明 USE_EXACT_ALARM 后自动授予） */
    fun hasExactAlarm(ctx: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        return try {
            am.canScheduleExactAlarms()
        } catch (e: Exception) {
            false
        }
    }

    /**
     * 按优先级排一次闹钟：系统级闹钟 -> 精确闹钟 -> 普通闹钟。
     * 三级降级保证「没有精确闹钟权限时也不会崩、也还能响」，只是可能被系统延迟几分钟。
     */
    private fun arm(am: AlarmManager, triggerAt: Long, pi: PendingIntent): Boolean {
        try {
            am.setAlarmClock(AlarmManager.AlarmClockInfo(triggerAt, pi), pi)
            return true
        } catch (e: SecurityException) {
            // 缺精确闹钟权限，往下走降级
        } catch (e: Exception) {
        }
        try {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
            return true
        } catch (e: Exception) {
        }
        return try {
            am.set(AlarmManager.RTC_WAKEUP, triggerAt, pi)
            true
        } catch (e: Exception) {
            false
        }
    }

    private fun setDailyAlarm(am: AlarmManager, pi: PendingIntent, hour: Int, minute: Int) {
        val cal = java.util.Calendar.getInstance().apply {
            set(java.util.Calendar.HOUR_OF_DAY, hour)
            set(java.util.Calendar.MINUTE, minute)
            set(java.util.Calendar.SECOND, 0)
            set(java.util.Calendar.MILLISECOND, 0)
        }
        if (cal.timeInMillis <= System.currentTimeMillis()) {
            cal.add(java.util.Calendar.DAY_OF_YEAR, 1)
        }
        // 系统级精确闹钟：状态栏显示闹钟图标、免 Doze 打盹、定时精确到秒
        arm(am, cal.timeInMillis, pi)
    }

    /** 每日闹钟触发后，排下一次（由 AlarmReceiver 调用） */
    fun scheduleNextDaily(context: Context, tag: String) {
        val prefs = context.getSharedPreferences(PREF, Context.MODE_PRIVATE)
        val json = prefs.getString(KEY_REMINDERS, "[]") ?: "[]"
        val reminders = parseReminders(json)
        val r = reminders.find { tag == "daily_${it.id}" } ?: return
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, AlarmReceiver::class.java).apply {
            putExtra("title", "填写今日外出记录")
            putExtra("body", "上午和下午去哪了？花 10 秒记一下。")
            putExtra("tag", tag)
        }
        val index = reminders.indexOf(r)
        val pi = PendingIntent.getBroadcast(
            context, 1000 + index, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val cal = java.util.Calendar.getInstance().apply {
            set(java.util.Calendar.HOUR_OF_DAY, r.hour)
            set(java.util.Calendar.MINUTE, r.minute)
            set(java.util.Calendar.SECOND, 0)
            set(java.util.Calendar.MILLISECOND, 0)
            add(java.util.Calendar.DAY_OF_YEAR, 1)
        }
        arm(am, cal.timeInMillis, pi)
    }

    private fun setMonthlyAlarm(am: AlarmManager, pi: PendingIntent) {
        val cal = java.util.Calendar.getInstance().apply {
            set(java.util.Calendar.DAY_OF_MONTH, 1)
            set(java.util.Calendar.HOUR_OF_DAY, 9)
            set(java.util.Calendar.MINUTE, 0)
            set(java.util.Calendar.SECOND, 0)
            set(java.util.Calendar.MILLISECOND, 0)
        }
        if (cal.timeInMillis <= System.currentTimeMillis()) {
            cal.add(java.util.Calendar.MONTH, 1)
        }
        // 精确闹钟；AlarmReceiver 每天过滤只在本月 1 号弹
        arm(am, cal.timeInMillis, pi)
    }

    /** 月初提醒触发后，排下个月的 1 号 */
    fun scheduleNextMonthly(context: Context) {
        val prefs = context.getSharedPreferences(PREF, Context.MODE_PRIVATE)
        if (!prefs.getBoolean(KEY_MONTHLY, true)) return
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, AlarmReceiver::class.java).apply {
            putExtra("title", "导出上个月的工作统计")
            putExtra("body", "月初了，打开 App 一键导出上个月记录。")
            putExtra("tag", "monthly")
        }
        val pi = PendingIntent.getBroadcast(
            context, 9999, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val cal = java.util.Calendar.getInstance().apply {
            set(java.util.Calendar.DAY_OF_MONTH, 1)
            set(java.util.Calendar.HOUR_OF_DAY, 9)
            set(java.util.Calendar.MINUTE, 0)
            set(java.util.Calendar.SECOND, 0)
            set(java.util.Calendar.MILLISECOND, 0)
            add(java.util.Calendar.MONTH, 1)
        }
        arm(am, cal.timeInMillis, pi)
    }

    private fun parseReminders(json: String): List<Reminder> {
        val out = mutableListOf<Reminder>()
        try {
            val arr = org.json.JSONArray(json)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                out.add(Reminder(
                    o.optString("id", "r$i"),
                    o.optInt("hour", 12),
                    o.optInt("minute", 0)
                ))
            }
        } catch (e: Exception) {
            // 解析失败就用默认
            out.add(Reminder("12", 12, 0))
            out.add(Reminder("18", 18, 0))
        }
        return out
    }

    fun showNotification(context: Context, title: String, body: String, tag: String) {
        createChannel(context)
        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        } else {
            PendingIntent.FLAG_UPDATE_CURRENT
        }
        val pi = PendingIntent.getActivity(context, tag.hashCode(), openIntent, flags)
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setContentIntent(pi)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)   // 按闹钟类别，锁屏/勿扰表现更接近闹钟
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .build()
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(tag.hashCode(), notification)
    }
}
