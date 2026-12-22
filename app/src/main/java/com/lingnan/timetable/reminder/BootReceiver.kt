package com.lingnan.timetable.reminder

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.lingnan.timetable.AppRepository

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED ||
            intent.action == Intent.ACTION_MY_PACKAGE_REPLACED
        ) {
            val repo = AppRepository(context.applicationContext)
            if (repo.isLoggedIn() && repo.reminderEnabled()) {
                ReminderScheduler.reschedule(context.applicationContext, repo)
            }
        }
    }
}
