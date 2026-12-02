package com.czy.timetable

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.util.Log
import com.czy.timetable.receiver.AlarmReceiver
import com.czy.timetable.reminder.ClassifiedReminders
import com.czy.timetable.reminder.CourseReminderInput
import com.czy.timetable.reminder.PlannedReminder
import com.czy.timetable.reminder.ReminderReliability
import com.czy.timetable.reminder.ReminderSchedule
import com.czy.timetable.reminder.SkippedReminder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class ReminderSyncResult(
    val exactAlarmsAllowed: Boolean,
    val scheduled: List<PlannedReminder>,
    val withheld: List<PlannedReminder>,
    val skipped: List<SkippedReminder>
)

fun Course.toReminderInput(): CourseReminderInput = CourseReminderInput(
    id = id ?: -1,
    name = name,
    dayIndex = dayIndex,
    periodId = periodId,
    advanceMinutes = notificationMinutes,
    shouldNotify = shouldNotify
)

object AlarmManagerHelper {
    private const val TAG = "PreClassReminder"
    private const val PREFS = "pre_class_reminder_alarms"
    private const val KEY_IDS = "scheduled_ids"
    private const val KEY_LEGACY_SWEPT = "legacy_swept"
    private const val SHOW_REQUEST = 0x435A5901

    private val syncMutex = Mutex()
    private val syncScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    suspend fun syncAllAlarms(context: Context): ReminderSyncResult {
        val appContext = context.applicationContext
        // Registration must finish even if the caller (a leaving screen) is cancelled,
        // otherwise cancelAll() can run without the following setAlarmClock().
        return withContext(Dispatchers.IO + NonCancellable) {
            syncMutex.withLock { syncLocked(appContext) }
        }
    }

    fun enqueueSync(context: Context, pendingResult: BroadcastReceiver.PendingResult) {
        val appContext = context.applicationContext
        val wakeLock = acquireWakeLock(appContext)
        syncScope.launch {
            try {
                syncAllAlarms(appContext)
            } catch (t: Throwable) {
                Log.e(TAG, "sync failed", t)
            } finally {
                pendingResult.finish()
                if (wakeLock?.isHeld == true) wakeLock.release()
            }
        }
    }

    fun enqueueSyncFromUi(context: Context) {
        val appContext = context.applicationContext
        syncScope.launch {
            try {
                syncAllAlarms(appContext)
            } catch (t: Throwable) {
                Log.e(TAG, "sync failed", t)
            }
        }
    }

    private suspend fun syncLocked(context: Context): ReminderSyncResult {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val exactAllowed = ReminderReliability.exactAlarmsAllowed(alarmManager)
        val courses = AppDatabase.getDatabase(context).courseDao().getAllCourses().first()
        val settings = SettingsManager(context)
        val globalNotify = settings.globalNotifyFlow.first()
        val ranges = ReminderSchedule.vacationRanges(
            settings.vacationModeEnabledFlow.first(),
            settings.winterVacationStartFlow.first(),
            settings.winterVacationEndFlow.first(),
            settings.summerVacationStartFlow.first(),
            settings.summerVacationEndFlow.first()
        )
        val now = System.currentTimeMillis()
        val classified = if (globalNotify) {
            ReminderSchedule.classify(courses.map { it.toReminderInput() }, now, ranges)
        } else {
            ClassifiedReminders(emptyList(), emptyList())
        }

        cancelRegisteredAlarms(context, alarmManager, courses.mapNotNull { it.id })
        classified.skipped.forEach { skipped ->
            Log.w(TAG, "skip id=${skipped.courseId} ${skipped.name}: ${skipped.reason}")
        }

        if (!globalNotify || !exactAllowed) {
            Log.w(TAG, "scheduled 0 exact=$exactAllowed global=$globalNotify planned=${classified.planned.size}")
            rememberScheduledIds(context, emptyList())
            return ReminderSyncResult(
                exactAlarmsAllowed = exactAllowed,
                scheduled = emptyList(),
                withheld = if (exactAllowed) emptyList() else classified.planned,
                skipped = classified.skipped
            )
        }

        val showIntent = showPendingIntent(context)
        val coursesById = courses.filter { it.id != null }.associateBy { it.id }
        val scheduled = mutableListOf<PlannedReminder>()
        for (planned in classified.planned) {
            val course = coursesById[planned.courseId]
            if (course?.id == null) continue
            try {
                // Exact, user-visible, and allowed to leave Doze. Inexact alarms and
                // setExactAndAllowWhileIdle are the ones Samsung One UI delivers late.
                alarmManager.setAlarmClock(
                    AlarmManager.AlarmClockInfo(planned.triggerAtMillis, showIntent),
                    operationPendingIntent(context, course)
                )
                scheduled += planned
                Log.i(
                    TAG,
                    "setAlarmClock id=${planned.courseId} ${planned.name} ${ReminderSchedule.formatLocal(planned.triggerAtMillis)} class=${planned.classDateIso}"
                )
            } catch (e: SecurityException) {
                Log.e(TAG, "setAlarmClock rejected for id=${planned.courseId}", e)
                rememberScheduledIds(context, scheduled.map { it.courseId })
                return ReminderSyncResult(
                    exactAlarmsAllowed = false,
                    scheduled = scheduled,
                    withheld = classified.planned.filter { it.courseId !in scheduled.map { item -> item.courseId }.toSet() },
                    skipped = classified.skipped
                )
            }
        }
        rememberScheduledIds(context, scheduled.map { it.courseId })
        Log.i(TAG, "scheduled ${scheduled.size} exact alarm(s)")
        return ReminderSyncResult(
            exactAlarmsAllowed = true,
            scheduled = scheduled,
            withheld = emptyList(),
            skipped = classified.skipped
        )
    }

    private fun cancelRegisteredAlarms(context: Context, alarmManager: AlarmManager, courseIds: List<Int>) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            alarmManager.cancelAll()
            return
        }
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val previous = prefs.getStringSet(KEY_IDS, emptySet()).orEmpty().mapNotNull { it.toIntOrNull() }
        val ids = (previous + courseIds).filter { it > 0 }.toSet()
        for (id in ids) {
            alarmManager.cancel(modernPending(context, id))
            alarmManager.cancel(legacyPending(context, id))
        }
        if (!prefs.getBoolean(KEY_LEGACY_SWEPT, false)) {
            val max = (ids.maxOrNull() ?: 0).coerceAtLeast(2048)
            for (id in 1..max) {
                alarmManager.cancel(legacyPending(context, id))
                alarmManager.cancel(modernPending(context, id))
            }
            prefs.edit().putBoolean(KEY_LEGACY_SWEPT, true).apply()
        }
    }

    private fun rememberScheduledIds(context: Context, ids: List<Int>) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return
        val stored = ids.filter { it > 0 }.map { it.toString() }.toSet()
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putStringSet(KEY_IDS, stored)
            .apply()
    }

    private fun operationPendingIntent(context: Context, course: Course): PendingIntent {
        val courseId = course.id ?: 0
        val intent = reminderIntent(context, courseId).apply {
            putExtra("COURSE_ID", courseId)
            putExtra("COURSE_NAME", course.name)
            putExtra("COURSE_LOCATION", course.location)
            putExtra("REMINDER_MODE", course.reminderMode)
        }
        return PendingIntent.getBroadcast(
            context,
            courseId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun modernPending(context: Context, courseId: Int): PendingIntent {
        return PendingIntent.getBroadcast(
            context,
            courseId,
            reminderIntent(context, courseId),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    /** Pre-fix alarms had no action and no data, so requestCode was the only identity. */
    private fun legacyPending(context: Context, courseId: Int): PendingIntent {
        return PendingIntent.getBroadcast(
            context,
            courseId,
            Intent(context, AlarmReceiver::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun reminderIntent(context: Context, courseId: Int): Intent {
        return Intent(context, AlarmReceiver::class.java).apply {
            action = ReminderSchedule.ACTION_REMIND
            data = Uri.parse(ReminderSchedule.alarmIdentity(courseId))
        }
    }

    private fun showPendingIntent(context: Context): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            data = Uri.parse("timetable://reminder/show")
        }
        return PendingIntent.getActivity(
            context,
            SHOW_REQUEST,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun acquireWakeLock(context: Context): PowerManager.WakeLock? {
        return try {
            val power = context.getSystemService(Context.POWER_SERVICE) as PowerManager
            power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "com.czy.timetable:preclass").apply {
                setReferenceCounted(false)
                acquire(20_000L)
            }
        } catch (t: RuntimeException) {
            Log.e(TAG, "wake lock failed", t)
            null
        }
    }
}
