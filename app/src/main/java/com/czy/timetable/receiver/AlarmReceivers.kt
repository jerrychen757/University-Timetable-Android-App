package com.czy.timetable.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.czy.timetable.AlarmManagerHelper
import com.czy.timetable.NotificationHelper

private const val TAG = "PreClassReminder"

private val RESCHEDULE_ACTIONS = setOf(
    Intent.ACTION_BOOT_COMPLETED,
    Intent.ACTION_MY_PACKAGE_REPLACED,
    Intent.ACTION_TIME_CHANGED,
    Intent.ACTION_TIMEZONE_CHANGED,
    "android.intent.action.QUICKBOOT_POWERON",
    "com.htc.intent.action.QUICKBOOT_POWERON"
)

/** Re-registers every pre-class alarm after boot, update, or a clock / zone change. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action
        if (action !in RESCHEDULE_ACTIONS) return
        Log.i(TAG, "reschedule after $action")
        val pendingResult = goAsync()
        AlarmManagerHelper.enqueueSync(context, pendingResult)
    }
}

/** Fires one reminder, then registers the next week's occurrence. */
class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val courseName = intent?.getStringExtra("COURSE_NAME") ?: "課程"
        val location = intent?.getStringExtra("COURSE_LOCATION") ?: ""
        val mode = intent?.getIntExtra("REMINDER_MODE", 0) ?: 0
        val courseId = intent?.getIntExtra("COURSE_ID", 0) ?: 0
        try {
            NotificationHelper(context).sendClassAlarm(
                courseName = courseName,
                location = location,
                mode = mode,
                notificationId = if (courseId != 0) courseId else courseName.hashCode()
            )
        } catch (t: Throwable) {
            Log.e(TAG, "notification failed", t)
        }
        val pendingResult = goAsync()
        AlarmManagerHelper.enqueueSync(context, pendingResult)
    }
}
