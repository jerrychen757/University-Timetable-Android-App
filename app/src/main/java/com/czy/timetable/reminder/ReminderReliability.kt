package com.czy.timetable.reminder

import android.app.AlarmManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.util.Log

/**
 * Exact-alarm permission and Samsung / Doze battery exemptions.
 * Posting a test notification does not prove an alarm is registered.
 */
object ReminderReliability {
    private const val TAG = "PreClassReminder"

    fun exactAlarmsAllowed(context: Context): Boolean {
        val alarmManager = context.getSystemService(AlarmManager::class.java) ?: return false
        return exactAlarmsAllowed(alarmManager)
    }

    fun exactAlarmsAllowed(alarmManager: AlarmManager): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            alarmManager.canScheduleExactAlarms()
        } else {
            true
        }
    }

    fun ignoringBatteryOptimizations(context: Context): Boolean {
        val power = context.getSystemService(PowerManager::class.java) ?: return false
        return power.isIgnoringBatteryOptimizations(context.packageName)
    }

    fun isSamsungDevice(): Boolean {
        val manufacturer = Build.MANUFACTURER.orEmpty()
        val brand = Build.BRAND.orEmpty()
        return manufacturer.equals("samsung", ignoreCase = true) || brand.equals("samsung", ignoreCase = true)
    }

    fun nextAlarmClockTrigger(context: Context): Long? {
        val alarmManager = context.getSystemService(AlarmManager::class.java) ?: return null
        return alarmManager.nextAlarmClock?.triggerTime
    }

    fun openExactAlarmSettings(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val intent = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
                data = Uri.parse("package:${context.packageName}")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (start(context, intent)) return
        }
        openAppDetails(context)
    }

    fun openBatteryExemption(context: Context) {
        if (!ignoringBatteryOptimizations(context)) {
            val request = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                data = Uri.parse("package:${context.packageName}")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (start(context, request)) return
        }
        openBatterySettingsList(context)
    }

    fun openBatterySettingsList(context: Context) {
        val intent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (!start(context, intent)) openAppDetails(context)
    }

    /**
     * Opens Samsung's battery screen, where the user can add this app to
     * 「不會進入睡眠的應用程式」. That list is separate from Android's battery-optimization exemption.
     * Returns false when this device has none of the known screens.
     */
    fun openSamsungNeverSleepingSettings(context: Context): Boolean {
        val components = listOf(
            ComponentName("com.samsung.android.lool", "com.samsung.android.sm.ui.battery.BatteryActivity"),
            ComponentName("com.samsung.android.lool", "com.samsung.android.sm.battery.ui.BatteryActivity"),
            ComponentName("com.samsung.android.sm", "com.samsung.android.sm.ui.battery.BatteryActivity")
        )
        for (component in components) {
            val intent = Intent().setComponent(component).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (start(context, intent)) return true
        }
        return false
    }

    fun openAppDetails(context: Context) {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", context.packageName, null)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        start(context, intent)
    }

    private fun start(context: Context, intent: Intent): Boolean {
        return try {
            context.startActivity(intent)
            true
        } catch (e: ActivityNotFoundException) {
            Log.w(TAG, "settings activity missing: ${intent.action ?: intent.component}", e)
            false
        } catch (e: SecurityException) {
            Log.w(TAG, "settings activity blocked: ${intent.action ?: intent.component}", e)
            false
        }
    }
}
