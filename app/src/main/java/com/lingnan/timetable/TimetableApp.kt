package com.lingnan.timetable

import android.app.Application
import com.lingnan.timetable.reminder.ReminderScheduler

class TimetableApp : Application() {
    lateinit var repository: AppRepository
        private set
    lateinit var updateManager: UpdateDownloadManager
        private set

    override fun onCreate() {
        super.onCreate()
        repository = AppRepository(this)
        updateManager = UpdateDownloadManager(this)
        ReminderScheduler.ensureChannel(this)
    }
}
