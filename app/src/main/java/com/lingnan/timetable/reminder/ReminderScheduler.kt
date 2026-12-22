package com.lingnan.timetable.reminder

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.lingnan.timetable.AppRepository
import com.lingnan.timetable.core.PeriodTimes
import com.lingnan.timetable.core.Terms
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/** 为未来 30 天的课程安排本地提醒；重新排程时先清理旧闹钟，避免重复通知。 */
object ReminderScheduler {
    const val ACTION_CLASS_REMINDER = "com.lingnan.timetable.action.CLASS_REMINDER"
    const val EXTRA_TITLE = "title"
    const val EXTRA_TEXT = "text"
    const val EXTRA_NOTIFICATION_ID = "notification_id"
    const val CHANNEL_ID = "class_reminders"
    private const val SCHEDULED_IDS = "scheduled_reminder_ids"
    private const val LOOKAHEAD_DAYS = 30
    private const val MAX_EXACT_ALARM_SDK = 31

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "上课提醒",
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = "在上课前提醒你即将开始的课程"
            enableVibration(true)
        }
        manager.createNotificationChannel(channel)
    }

    fun canScheduleExact(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        val alarmManager = context.getSystemService(AlarmManager::class.java) ?: return false
        return alarmManager.canScheduleExactAlarms()
    }

    @Synchronized
    fun cancelAll(context: Context) {
        val alarmManager = context.getSystemService(AlarmManager::class.java)
        val prefs = context.getSharedPreferences(AppRepository.PREFS_NAME, Context.MODE_PRIVATE)
        val ids = prefs.getStringSet(SCHEDULED_IDS, emptySet()).orEmpty()
        if (alarmManager != null) {
            for (raw in ids) {
                val requestCode = raw.toIntOrNull() ?: continue
                val intent = Intent(context, ReminderReceiver::class.java).setAction(ACTION_CLASS_REMINDER)
                val pending = PendingIntent.getBroadcast(
                    context,
                    requestCode,
                    intent,
                    PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
                )
                if (pending != null) {
                    alarmManager.cancel(pending)
                    pending.cancel()
                }
            }
        }
        prefs.edit().remove(SCHEDULED_IDS).apply()
    }

    @Synchronized
    fun reschedule(context: Context, repo: AppRepository) {
        cancelAll(context)
        ensureChannel(context)
        if (!repo.isLoggedIn() || !repo.reminderEnabled()) return
        // 提醒始终依据当前校历学期；选择列表里提前查看下一学期课表不应把下学期课程排进本学期。
        val term = Terms.current()
        val timetable = repo.cachedTimetable(term.year, term.term) ?: return
        if (timetable.courses.isEmpty()) return
        val periods = repo.periodTimes()
        val advance = repo.reminderAdvanceMinutes().coerceIn(0, 180)
        val alarmManager = context.getSystemService(AlarmManager::class.java) ?: return
        val now = LocalDateTime.now()
        val today = now.toLocalDate()
        val zone = ZoneId.systemDefault()
        val scheduled = linkedSetOf<Int>()
        val prefs = context.getSharedPreferences(AppRepository.PREFS_NAME, Context.MODE_PRIVATE)

        for (offset in 0..LOOKAHEAD_DAYS) {
            val date: LocalDate = today.plusDays(offset.toLong())
            val week = repo.weekAt(date)
            if (week < 1) continue
            val courses = timetable.courses.filter {
                it.weekday == date.dayOfWeek.value && (it.weeks.isEmpty() || week in it.weeks)
            }
            for (course in courses) {
                val period = periods.getOrNull(course.periodStart - 1) ?: continue
                val startMinute = PeriodTimes.minutes(period.start) ?: continue
                val startsAt = date.atStartOfDay().plusMinutes(startMinute.toLong())
                val triggerAt = startsAt.minusMinutes(advance.toLong())
                if (!triggerAt.isAfter(now)) continue

                val requestCode = (((date.toEpochDay() * 100 + course.periodStart) * 31) +
                    (course.courseKey.hashCode() and 0xFFFF)).toInt() and 0x7fffffff
                if (!scheduled.add(requestCode)) continue

                val place = course.place.ifBlank { "上课地点待定" }
                val timeText = "${period.start}–${period.end}"
                val title = "${course.name} · 即将上课"
                val text = buildString {
                    append(timeText)
                    append("  ")
                    append(place)
                    if (course.teacher.isNotBlank()) {
                        append("  ")
                        append(course.teacher)
                    }
                    append("\n课程将于 ")
                    append(advance)
                    append(" 分钟后开始")
                    if (course.weeksText.isNotBlank()) {
                        append("（第")
                        append(course.weeksText)
                        if (!course.weeksText.endsWith("周")) append("周")
                        append("）")
                    }
                }
                val intent = Intent(context, ReminderReceiver::class.java)
                    .setAction(ACTION_CLASS_REMINDER)
                    .putExtra(EXTRA_TITLE, title)
                    .putExtra(EXTRA_TEXT, text)
                    .putExtra(EXTRA_NOTIFICATION_ID, 1000 + (requestCode % 900000))
                val pending = PendingIntent.getBroadcast(
                    context,
                    requestCode,
                    intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
                val triggerMillis = triggerAt.atZone(zone).toInstant().toEpochMilli()
                try {
                    if (canScheduleExact(context)) {
                        alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMillis, pending)
                    } else {
                        alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMillis, pending)
                    }
                } catch (_: SecurityException) {
                    try {
                        alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMillis, pending)
                    } catch (_: Exception) {
                        scheduled.remove(requestCode)
                    }
                }
            }
        }
        prefs.edit().putStringSet(SCHEDULED_IDS, scheduled.map { it.toString() }.toSet()).apply()
    }
}
