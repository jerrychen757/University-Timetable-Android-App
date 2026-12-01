package com.czy.timetable

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Alarm
import androidx.compose.material.icons.outlined.BatteryAlert
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.czy.timetable.reminder.ReminderReliability
import com.czy.timetable.reminder.ReminderSchedule
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ReminderReliabilityBanner(remindersEnabled: Boolean) {
    if (!remindersEnabled) return
    val context = LocalContext.current
    var refresh by remember { mutableIntStateOf(0) }
    ObserveResume { refresh++ }
    val exactAllowed = remember(refresh) { ReminderReliability.exactAlarmsAllowed(context) }
    val batteryExempt = remember(refresh) { ReminderReliability.ignoringBatteryOptimizations(context) }
    if (exactAllowed && batteryExempt) return

    val samsung = ReminderReliability.isSamsungDevice()
    val message = buildString {
        if (!exactAllowed) {
            append("上課前提醒還沒向系統登錄。請允許「鬧鐘與提醒」，才會在上課前準時通知。")
        }
        if (!batteryExempt) {
            if (isNotEmpty()) append(" ")
            append("電池最佳化會讓提醒遲到或消失，請關閉本程式的最佳化。")
            if (samsung) {
                append(" 三星還要在「電池 → 背景使用限制」把排課小幫手加入「不會進入睡眠的應用程式」。")
            }
        }
    }

    Surface(modifier = Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.errorContainer) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            Text(
                text = message,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onErrorContainer,
                lineHeight = 18.sp
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (!exactAllowed) {
                    TextButton(onClick = { ReminderReliability.openExactAlarmSettings(context) }) {
                        Text("允許精確鬧鐘", color = MaterialTheme.colorScheme.onErrorContainer)
                    }
                }
                if (!batteryExempt) {
                    TextButton(onClick = { ReminderReliability.openBatteryExemption(context) }) {
                        Text("關閉電池最佳化", color = MaterialTheme.colorScheme.onErrorContainer)
                    }
                }
                if (samsung && !batteryExempt) {
                    TextButton(onClick = { openSamsungBattery(context) }) {
                        Text("三星設定", color = MaterialTheme.colorScheme.onErrorContainer)
                    }
                }
            }
        }
    }
}

@Composable
fun UpcomingReminderSection(
    courses: List<Course>,
    globalNotify: Boolean,
    vacationEnabled: Boolean,
    winterStart: String,
    winterEnd: String,
    summerStart: String,
    summerEnd: String
) {
    val context = LocalContext.current
    var refresh by remember { mutableIntStateOf(0) }
    ObserveResume { refresh++ }
    val now = remember(refresh, courses, globalNotify, vacationEnabled, winterStart, winterEnd, summerStart, summerEnd) {
        System.currentTimeMillis()
    }
    val ranges = ReminderSchedule.vacationRanges(vacationEnabled, winterStart, winterEnd, summerStart, summerEnd)
    val classified = ReminderSchedule.classify(courses.map { it.toReminderInput() }, now, ranges)
    val exactAllowed = remember(refresh) { ReminderReliability.exactAlarmsAllowed(context) }
    val batteryExempt = remember(refresh) { ReminderReliability.ignoringBatteryOptimizations(context) }
    var note by remember { mutableStateOf("正在向系統登錄提醒…") }

    LaunchedEffect(refresh, courses, globalNotify, vacationEnabled, winterStart, winterEnd, summerStart, summerEnd) {
        note = "正在向系統登錄提醒…"
        note = try {
            withContext(Dispatchers.IO) {
                val result = AlarmManagerHelper.syncAllAlarms(context.applicationContext)
                registrationNote(globalNotify, result, context.applicationContext)
            }
        } catch (t: CancellationException) {
            throw t
        } catch (t: Exception) {
            "登錄失敗：${t.message ?: "未知錯誤"}"
        }
    }

    if (!exactAllowed) {
        SettingClickableCard(
            icon = Icons.Outlined.Alarm,
            title = "允許精確鬧鐘",
            subtitle = "沒有「鬧鐘與提醒」時，系統不會準時叫你。測試通知不會檢查這項。"
        ) { ReminderReliability.openExactAlarmSettings(context) }
    }
    if (!batteryExempt) {
        SettingClickableCard(
            icon = Icons.Outlined.BatteryAlert,
            title = "關閉電池最佳化",
            subtitle = "待機或 Doze 時，系統可能把提醒延後，甚至直接取消"
        ) { ReminderReliability.openBatteryExemption(context) }
    }
    if (ReminderReliability.isSamsungDevice()) {
        SettingClickableCard(
            icon = Icons.Outlined.PhoneAndroid,
            title = "三星：設為不會進入睡眠",
            subtitle = "電池 → 背景使用限制 → 不會進入睡眠的應用程式。這和上面的電池最佳化是兩件事。"
        ) { openSamsungBattery(context) }
    }

    Text(
        "下次提醒時間",
        fontSize = 14.sp,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 4.dp, top = 4.dp)
    )
    TextButton(onClick = { refresh++ }) {
        Text("重新檢查登錄")
    }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(note, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurface, lineHeight = 18.sp)
            if (!globalNotify) {
                Text(
                    "全域提醒目前是關閉的，下面的時間不會真正響。",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (classified.planned.isEmpty() && classified.skipped.isEmpty()) {
                Text(
                    "沒有開啟上課前提醒的課程。",
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            classified.planned.forEach { item ->
                Text(
                    "${item.name} · 週${ReminderSchedule.weekdayLabel(item.dayIndex)} ${item.periodId.uppercase()} · ${ReminderSchedule.formatLocal(item.triggerAtMillis)} · 提前 ${item.advanceMinutes} 分",
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurface,
                    lineHeight = 18.sp
                )
            }
            classified.skipped.forEach { item ->
                Text(
                    "${item.name}：${item.reason}",
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.error,
                    lineHeight = 18.sp
                )
            }
        }
    }
}

@Composable
private fun ObserveResume(onResume: () -> Unit) {
    val owner = LocalLifecycleOwner.current
    val current = rememberUpdatedState(onResume)
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) current.value.invoke()
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
}

private fun openSamsungBattery(context: android.content.Context) {
    if (!ReminderReliability.openSamsungNeverSleepingSettings(context)) {
        Toast.makeText(context, "找不到三星電池頁面，改開系統電池設定", Toast.LENGTH_LONG).show()
        ReminderReliability.openBatterySettingsList(context)
    }
}

private fun registrationNote(
    globalNotify: Boolean,
    result: ReminderSyncResult,
    context: android.content.Context
): String {
    if (!globalNotify) return "全域提醒已關閉，沒有向系統登錄鬧鐘。"
    if (!result.exactAlarmsAllowed) {
        return "尚未登錄。請允許「鬧鐘與提醒」。目前算出 ${result.withheld.size} 個時間，但系統不會準時叫。"
    }
    if (result.scheduled.isEmpty()) return "目前沒有需要登錄的上課前提醒。"
    val earliest = result.scheduled.first()
    val whenText = ReminderSchedule.formatLocal(earliest.triggerAtMillis)
    val systemNext = ReminderReliability.nextAlarmClockTrigger(context)
    val confirmed = if (systemNext == earliest.triggerAtMillis) {
        "系統已確認下一個鬧鐘是 $whenText。"
    } else {
        "最早是 $whenText。"
    }
    return "已用精確鬧鐘登錄 ${result.scheduled.size} 筆。$confirmed"
}
