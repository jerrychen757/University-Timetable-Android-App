package com.czy.timetable.reminder

import com.czy.timetable.AllPeriods
import com.czy.timetable.parseTimeToMinutes
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

/**
 * Next pre-class reminder instant.
 *
 * Class times are Taiwan school times (Asia/Taipei), not the device zone.
 * The offset is applied after the next real class start is found, so a lead
 * time that crosses midnight still belongs to that class meeting.
 * Dates inside [vacationRanges] are skipped and the following week is used.
 */
object ReminderSchedule {
    const val ZONE_ID = "Asia/Taipei"
    const val ACTION_REMIND = "com.czy.timetable.action.PRE_CLASS_REMINDER"
    const val MAX_LOOKAHEAD_WEEKS = 53

    private val dayOfWeekByIndex = intArrayOf(
        Calendar.MONDAY,
        Calendar.TUESDAY,
        Calendar.WEDNESDAY,
        Calendar.THURSDAY,
        Calendar.FRIDAY,
        Calendar.SATURDAY,
        Calendar.SUNDAY
    )

    fun zone(): TimeZone = TimeZone.getTimeZone(ZONE_ID)

    /** Stable alarm identity. Request codes alone are not enough: same-base intents overwrite each other. */
    fun alarmIdentity(courseId: Int): String = "timetable://reminder/$courseId"

    fun weekdayLabel(dayIndex: Int): String = when (dayIndex) {
        0 -> "一"
        1 -> "二"
        2 -> "三"
        3 -> "四"
        4 -> "五"
        5 -> "六"
        6 -> "日"
        else -> "?"
    }

    fun periodStartMinutes(periodId: String): Int? {
        val key = periodId.trim()
        if (key.isEmpty()) return null
        val period = AllPeriods.firstOrNull { it.id.equals(key, ignoreCase = true) } ?: return null
        val minutes = parseTimeToMinutes(period.start)
        val parts = period.start.split(":")
        if (parts.size != 2 || parts[0].toIntOrNull() == null || parts[1].toIntOrNull() == null) return null
        return minutes
    }

    fun vacationRanges(
        enabled: Boolean,
        winterStart: String,
        winterEnd: String,
        summerStart: String,
        summerEnd: String
    ): List<VacationRange> {
        if (!enabled) return emptyList()
        return listOf(
            VacationRange(winterStart, winterEnd),
            VacationRange(summerStart, summerEnd)
        )
    }

    fun nextTrigger(
        dayIndex: Int,
        periodId: String,
        advanceMinutes: Int,
        nowMillis: Long,
        vacationRanges: List<VacationRange> = emptyList(),
        timeZone: TimeZone = zone()
    ): NextTrigger? {
        if (dayIndex !in dayOfWeekByIndex.indices) return null
        val startMinutes = periodStartMinutes(periodId) ?: return null
        val advance = advanceMinutes.coerceAtLeast(0)
        val targetDow = dayOfWeekByIndex[dayIndex]

        val classStart = Calendar.getInstance(timeZone, Locale.US)
        classStart.timeInMillis = nowMillis
        classStart.set(Calendar.HOUR_OF_DAY, startMinutes / 60)
        classStart.set(Calendar.MINUTE, startMinutes % 60)
        classStart.set(Calendar.SECOND, 0)
        classStart.set(Calendar.MILLISECOND, 0)

        var steps = 0
        while (classStart.get(Calendar.DAY_OF_WEEK) != targetDow) {
            classStart.add(Calendar.DAY_OF_YEAR, 1)
            if (++steps > 7) return null
        }

        repeat(MAX_LOOKAHEAD_WEEKS) {
            val classIso = isoDate(classStart)
            val blocked = vacationRanges.any { it.contains(classIso) }
            val trigger = (classStart.clone() as Calendar).apply {
                add(Calendar.MINUTE, -advance)
            }
            if (!blocked && trigger.timeInMillis > nowMillis) {
                return NextTrigger(
                    triggerAtMillis = trigger.timeInMillis,
                    classStartMillis = classStart.timeInMillis,
                    classDateIso = classIso
                )
            }
            classStart.add(Calendar.DAY_OF_YEAR, 7)
        }
        return null
    }

    fun classify(
        courses: List<CourseReminderInput>,
        nowMillis: Long,
        vacationRanges: List<VacationRange> = emptyList(),
        timeZone: TimeZone = zone()
    ): ClassifiedReminders {
        val planned = mutableListOf<PlannedReminder>()
        val skipped = mutableListOf<SkippedReminder>()
        for (course in courses) {
            if (!course.shouldNotify) continue
            val reason = rejectionReason(course, nowMillis, vacationRanges, timeZone)
            if (reason != null) {
                skipped += SkippedReminder(
                    courseId = course.id,
                    name = displayName(course.name),
                    reason = reason
                )
                continue
            }
            val next = nextTrigger(
                course.dayIndex,
                course.periodId,
                course.advanceMinutes,
                nowMillis,
                vacationRanges,
                timeZone
            ) ?: continue
            planned += PlannedReminder(
                courseId = course.id,
                name = displayName(course.name),
                dayIndex = course.dayIndex,
                periodId = course.periodId.trim().lowercase(Locale.US),
                advanceMinutes = course.advanceMinutes.coerceAtLeast(0),
                triggerAtMillis = next.triggerAtMillis,
                classStartMillis = next.classStartMillis,
                classDateIso = next.classDateIso
            )
        }
        val unique = planned
            .groupBy { it.courseId }
            .map { (_, group) -> group.minBy { it.triggerAtMillis } }
            .sortedBy { it.triggerAtMillis }
        return ClassifiedReminders(unique, skipped)
    }

    fun rejectionReason(
        course: CourseReminderInput,
        nowMillis: Long,
        vacationRanges: List<VacationRange> = emptyList(),
        timeZone: TimeZone = zone()
    ): String? {
        if (!course.shouldNotify) return null
        if (course.id <= 0) return "這筆課程沒有有效編號，略過以免鬧鐘互相覆蓋"
        if (course.dayIndex !in dayOfWeekByIndex.indices) return "星期資料無法對應到週一到週日"
        if (periodStartMinutes(course.periodId) == null) return "節次沒有上課開始時間"
        if (nextTrigger(
                course.dayIndex,
                course.periodId,
                course.advanceMinutes,
                nowMillis,
                vacationRanges,
                timeZone
            ) == null
        ) {
            return "接下來一年的上課日都在假期內"
        }
        return null
    }

    fun formatLocal(millis: Long, timeZone: TimeZone = zone()): String {
        val calendar = Calendar.getInstance(timeZone, Locale.US)
        calendar.timeInMillis = millis
        val week = when (calendar.get(Calendar.DAY_OF_WEEK)) {
            Calendar.MONDAY -> "一"
            Calendar.TUESDAY -> "二"
            Calendar.WEDNESDAY -> "三"
            Calendar.THURSDAY -> "四"
            Calendar.FRIDAY -> "五"
            Calendar.SATURDAY -> "六"
            Calendar.SUNDAY -> "日"
            else -> "?"
        }
        return String.format(
            Locale.US,
            "%02d/%02d（週%s）%02d:%02d",
            calendar.get(Calendar.MONTH) + 1,
            calendar.get(Calendar.DAY_OF_MONTH),
            week,
            calendar.get(Calendar.HOUR_OF_DAY),
            calendar.get(Calendar.MINUTE)
        )
    }

    private fun displayName(name: String): String = name.trim().ifEmpty { "未命名課程" }

    private fun isoDate(calendar: Calendar): String {
        return String.format(
            Locale.US,
            "%04d-%02d-%02d",
            calendar.get(Calendar.YEAR),
            calendar.get(Calendar.MONTH) + 1,
            calendar.get(Calendar.DAY_OF_MONTH)
        )
    }
}

data class NextTrigger(
    val triggerAtMillis: Long,
    val classStartMillis: Long,
    val classDateIso: String
)

data class CourseReminderInput(
    val id: Int,
    val name: String,
    val dayIndex: Int,
    val periodId: String,
    val advanceMinutes: Int,
    val shouldNotify: Boolean
)

data class PlannedReminder(
    val courseId: Int,
    val name: String,
    val dayIndex: Int,
    val periodId: String,
    val advanceMinutes: Int,
    val triggerAtMillis: Long,
    val classStartMillis: Long,
    val classDateIso: String
)

data class SkippedReminder(
    val courseId: Int,
    val name: String,
    val reason: String
)

data class ClassifiedReminders(
    val planned: List<PlannedReminder>,
    val skipped: List<SkippedReminder>
)

data class VacationRange(val startIso: String, val endIso: String) {
    fun contains(isoDate: String): Boolean {
        val start = canonical(startIso) ?: return false
        val end = canonical(endIso) ?: return false
        val day = canonical(isoDate) ?: return false
        return day in minOf(start, end)..maxOf(start, end)
    }

    companion object {
        private val ISO = Regex("""\d{4}-\d{2}-\d{2}""")

        fun canonical(raw: String): String? {
            val value = raw.trim()
            if (!ISO.matches(value) || !isRealDate(value)) return null
            return value
        }

        private fun isRealDate(value: String): Boolean {
            val year = value.substring(0, 4).toInt()
            val month = value.substring(5, 7).toInt()
            val day = value.substring(8, 10).toInt()
            if (year !in 1970..2100 || month !in 1..12) return false
            val maxDay = when (month) {
                1, 3, 5, 7, 8, 10, 12 -> 31
                4, 6, 9, 11 -> 30
                2 -> if (isLeapYear(year)) 29 else 28
                else -> return false
            }
            return day in 1..maxDay
        }

        private fun isLeapYear(year: Int): Boolean {
            return year % 4 == 0 && (year % 100 != 0 || year % 400 == 0)
        }
    }
}
