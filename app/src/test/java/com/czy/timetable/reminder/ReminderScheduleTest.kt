package com.czy.timetable.reminder

import com.czy.timetable.AllPeriods
import com.czy.timetable.parseTimeToMinutes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

class ReminderScheduleTest {
    private val taipei: TimeZone = TimeZone.getTimeZone("Asia/Taipei")

    @Test
    fun zoneIsTaipeiAllYear() {
        assertEquals("Asia/Taipei", ReminderSchedule.zone().id)
        assertEquals(8 * 60 * 60 * 1000, taipei.getOffset(at(2026, 1, 15, 9, 0)))
        assertEquals(8 * 60 * 60 * 1000, taipei.getOffset(at(2026, 7, 15, 9, 0)))
    }

    @Test
    fun weekdayMappingMatchesTimetableMondayThroughSunday() {
        val now = at(2026, 12, 5, 12, 0) // Saturday
        val expected = listOf(
            0 to day(2026, 12, 7),
            1 to day(2026, 12, 8),
            2 to day(2026, 12, 9),
            3 to day(2026, 12, 10),
            4 to day(2026, 12, 11),
            5 to day(2026, 12, 12),
            6 to day(2026, 12, 6)
        )
        for ((dayIndex, date) in expected) {
            val next = ReminderSchedule.nextTrigger(dayIndex, "a", 15, now)!!
            assertLocal(next.classStartMillis, date.year, date.month, date.day, 8, 10)
            assertLocal(next.triggerAtMillis, date.year, date.month, date.day, 7, 55)
            assertEquals(iso(date), next.classDateIso)
            assertEquals(Calendar.MONDAY + if (dayIndex == 6) -1 else dayIndex, dayOfWeek(next.classStartMillis))
        }
        assertEquals(Calendar.SUNDAY, dayOfWeek(ReminderSchedule.nextTrigger(6, "a", 0, now)!!.classStartMillis))
    }

    @Test
    fun everyPeriodUsesItsRealStart() {
        val now = at(2026, 12, 5, 0, 0)
        for (period in AllPeriods) {
            val minutes = parseTimeToMinutes(period.start)
            val next = ReminderSchedule.nextTrigger(0, period.id, 0, now)!!
            assertLocal(next.triggerAtMillis, 2026, 12, 7, minutes / 60, minutes % 60)
            assertEquals(next.classStartMillis, next.triggerAtMillis)
        }
    }

    @Test
    fun noonBreakIsNoonNotEightAm() {
        val next = ReminderSchedule.nextTrigger(0, "z", 10, at(2026, 12, 1, 15, 24))!!
        assertLocal(next.classStartMillis, 2026, 12, 7, 12, 0)
        assertLocal(next.triggerAtMillis, 2026, 12, 7, 11, 50)
    }

    @Test
    fun periodIdIsCaseInsensitiveAndTrimmed() {
        val now = at(2026, 12, 1, 15, 0)
        val lower = ReminderSchedule.nextTrigger(0, "a", 15, now)!!
        val upper = ReminderSchedule.nextTrigger(0, " A ", 15, now)!!
        assertEquals(lower.triggerAtMillis, upper.triggerAtMillis)
    }

    @Test
    fun unknownPeriodOrDayIsNotScheduled() {
        val now = at(2026, 12, 1, 15, 0)
        assertNull(ReminderSchedule.nextTrigger(0, "q", 15, now))
        assertNull(ReminderSchedule.nextTrigger(0, "", 15, now))
        assertNull(ReminderSchedule.nextTrigger(7, "a", 15, now))
        assertNull(ReminderSchedule.nextTrigger(-1, "a", 15, now))
        assertNull(ReminderSchedule.periodStartMinutes("q"))
    }

    @Test
    fun sameDayBeforeTriggerUsesToday() {
        val next = ReminderSchedule.nextTrigger(0, "a", 15, at(2026, 12, 7, 7, 0))!!
        assertLocal(next.triggerAtMillis, 2026, 12, 7, 7, 55)
        assertEquals("2026-12-07", next.classDateIso)
    }

    @Test
    fun triggerInstantAndAnythingAfterItRollsToNextWeek() {
        val exact = ReminderSchedule.nextTrigger(0, "a", 15, at(2026, 12, 7, 7, 55))!!
        assertLocal(exact.triggerAtMillis, 2026, 12, 14, 7, 55)
        val duringLead = ReminderSchedule.nextTrigger(0, "a", 15, at(2026, 12, 7, 8, 0))!!
        assertLocal(duringLead.triggerAtMillis, 2026, 12, 14, 7, 55)
        assertLocal(duringLead.classStartMillis, 2026, 12, 14, 8, 10)
        val afterClass = ReminderSchedule.nextTrigger(0, "a", 15, at(2026, 12, 7, 9, 0))!!
        assertEquals("2026-12-14", afterClass.classDateIso)
    }

    @Test
    fun offsetZeroUsesClassStartAndNegativeOffsetIsIgnored() {
        val onTime = ReminderSchedule.nextTrigger(0, "a", 0, at(2026, 12, 7, 8, 9))!!
        assertLocal(onTime.triggerAtMillis, 2026, 12, 7, 8, 10)
        val passed = ReminderSchedule.nextTrigger(0, "a", 0, at(2026, 12, 7, 8, 10))!!
        assertLocal(passed.triggerAtMillis, 2026, 12, 14, 8, 10)
        val negative = ReminderSchedule.nextTrigger(0, "a", -30, at(2026, 12, 7, 7, 0))!!
        assertLocal(negative.triggerAtMillis, 2026, 12, 7, 8, 10)
    }

    @Test
    fun offsetThatCrossesMidnightStaysAttachedToTheClassDay() {
        val next = ReminderSchedule.nextTrigger(0, "a", 500, at(2026, 12, 5, 12, 0))!!
        assertEquals("2026-12-07", next.classDateIso)
        assertLocal(next.classStartMillis, 2026, 12, 7, 8, 10)
        assertLocal(next.triggerAtMillis, 2026, 12, 6, 23, 50)
    }

    @Test
    fun midnightOffsetAlreadyPassedRollsTheClassForwardOneWeek() {
        val next = ReminderSchedule.nextTrigger(0, "a", 500, at(2026, 12, 6, 23, 55))!!
        assertEquals("2026-12-14", next.classDateIso)
        assertLocal(next.triggerAtMillis, 2026, 12, 13, 23, 50)
    }

    @Test
    fun vacationSkipsTheClassDateNotTheTriggerDate() {
        val vacation = listOf(VacationRange("2026-12-07", "2026-12-07"))
        val skipped = ReminderSchedule.nextTrigger(0, "a", 500, at(2026, 12, 5, 12, 0), vacation)!!
        assertEquals("2026-12-14", skipped.classDateIso)
        assertLocal(skipped.triggerAtMillis, 2026, 12, 13, 23, 50)

        val sundayOnly = listOf(VacationRange("2026-12-06", "2026-12-06"))
        val kept = ReminderSchedule.nextTrigger(0, "a", 500, at(2026, 12, 5, 12, 0), sundayOnly)!!
        assertEquals("2026-12-07", kept.classDateIso)
        assertLocal(kept.triggerAtMillis, 2026, 12, 6, 23, 50)
    }

    @Test
    fun vacationIsInclusiveAndTheNextSchoolWeekIsUsed() {
        val ranges = listOf(VacationRange("2026-12-07", "2026-12-20"))
        val next = ReminderSchedule.nextTrigger(0, "a", 15, at(2026, 12, 8, 10, 0), ranges)!!
        assertEquals("2026-12-21", next.classDateIso)
        assertLocal(next.triggerAtMillis, 2026, 12, 21, 7, 55)
    }

    @Test
    fun swappedOrBlankVacationBoundsDoNotHideARealClass() {
        val swapped = listOf(VacationRange("2026-12-20", "2026-12-01"))
        val inside = ReminderSchedule.nextTrigger(0, "a", 15, at(2026, 12, 1, 15, 0), swapped)!!
        assertEquals("2026-12-21", inside.classDateIso)

        val blank = ReminderSchedule.vacationRanges(enabled = true, "", "", "2026-07-01", "2026-08-31")
        val next = ReminderSchedule.nextTrigger(0, "a", 15, at(2026, 12, 1, 15, 0), blank)!!
        assertEquals("2026-12-07", next.classDateIso)
        assertTrue(ReminderSchedule.vacationRanges(false, "2026-12-01", "2026-12-31", "2026-07-01", "2026-08-31").isEmpty())
    }

    @Test
    fun invalidVacationDatesAreIgnored() {
        assertFalse(VacationRange("2026-02-29", "2026-03-01").contains("2026-03-01"))
        assertFalse(VacationRange("2026/12/01", "2026-12-31").contains("2026-12-07"))
        assertFalse(VacationRange("", "").contains("2026-12-07"))
        assertTrue(VacationRange("2028-02-29", "2028-02-29").contains("2028-02-29"))
        assertTrue(VacationRange("2026-12-07", "2026-12-07").contains("2026-12-07"))
        assertFalse(VacationRange("2026-12-01", "2026-12-06").contains("2026-12-07"))
    }

    @Test
    fun fullYearVacationProducesNoTrigger() {
        val ranges = listOf(VacationRange("2020-01-01", "2035-01-01"))
        assertNull(ReminderSchedule.nextTrigger(0, "a", 15, at(2026, 12, 1, 15, 0), ranges))
    }

    @Test
    fun yearBoundaryUsesTheNextMonday() {
        val next = ReminderSchedule.nextTrigger(0, "a", 15, at(2026, 12, 30, 12, 0))!!
        assertEquals("2027-01-04", next.classDateIso)
        assertLocal(next.triggerAtMillis, 2027, 1, 4, 7, 55)
    }

    @Test
    fun taipeiClockIsUsedWhenDeviceZoneAndLocaleDiffer() {
        val previousZone = TimeZone.getDefault()
        val previousLocale = Locale.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
        Locale.setDefault(Locale.forLanguageTag("th-TH"))
        try {
            val next = ReminderSchedule.nextTrigger(0, "a", 15, at(2026, 12, 1, 15, 24))!!
            assertEquals("2026-12-07", next.classDateIso)
            assertLocal(next.triggerAtMillis, 2026, 12, 7, 7, 55)
            assertEquals("12/07（週一）07:55", ReminderSchedule.formatLocal(next.triggerAtMillis))
            val utc = Calendar.getInstance(TimeZone.getTimeZone("UTC"), Locale.US)
            utc.timeInMillis = next.triggerAtMillis
            assertEquals(2026, utc.get(Calendar.YEAR))
            assertEquals(Calendar.DECEMBER, utc.get(Calendar.MONTH))
            assertEquals(6, utc.get(Calendar.DAY_OF_MONTH))
            assertEquals(23, utc.get(Calendar.HOUR_OF_DAY))
            assertEquals(55, utc.get(Calendar.MINUTE))
        } finally {
            TimeZone.setDefault(previousZone)
            Locale.setDefault(previousLocale)
        }
    }

    @Test
    fun alarmIdentitiesDoNotCollide() {
        val identities = (1..100).map { ReminderSchedule.alarmIdentity(it) }
        assertEquals(identities.size, identities.toSet().size)
        assertNotEquals(ReminderSchedule.alarmIdentity(1), ReminderSchedule.alarmIdentity(2))
        assertTrue(ReminderSchedule.alarmIdentity(12).contains("12"))
    }

    @Test
    fun classifySortsEnablesOnlyAndSkipsBadRows() {
        val now = at(2026, 12, 1, 7, 0)
        val courses = listOf(
            input(id = 1, name = "微積分", day = 0, period = "a", minutes = 15, notify = true),
            input(id = 2, name = "微積分", day = 0, period = "b", minutes = 15, notify = false),
            input(id = 3, name = "物理", day = 1, period = "a", minutes = 15, notify = true),
            input(id = 0, name = "撞號", day = 1, period = "c", minutes = 10, notify = true),
            input(id = 4, name = "bad", day = 9, period = "a", minutes = 10, notify = true),
            input(id = 5, name = "  ", day = 2, period = "q", minutes = 10, notify = true),
            input(id = 3, name = "物理重複", day = 1, period = "e", minutes = 5, notify = true)
        )
        val classified = ReminderSchedule.classify(courses, now)
        assertEquals(listOf(3, 1), classified.planned.map { it.courseId })
        assertEquals("物理", classified.planned[0].name)
        assertTrue(classified.planned[0].triggerAtMillis < classified.planned[1].triggerAtMillis)
        assertEquals(setOf(0, 4, 5), classified.skipped.map { it.courseId }.toSet())
        assertTrue(classified.skipped.first { it.courseId == 5 }.name == "未命名課程")
    }

    @Test
    fun rejectionReasonExplainsVacationCoveringTheWholeLookahead() {
        val course = input(id = 8, name = "通識", day = 0, period = "d", minutes = 15, notify = true)
        val reason = ReminderSchedule.rejectionReason(
            course,
            at(2026, 12, 1, 12, 0),
            listOf(VacationRange("2020-01-01", "2035-01-01"))
        )
        assertEquals("接下來一年的上課日都在假期內", reason)
        assertNull(ReminderSchedule.rejectionReason(course.copy(shouldNotify = false), at(2026, 12, 1, 12, 0)))
    }

    private fun input(
        id: Int,
        name: String,
        day: Int,
        period: String,
        minutes: Int,
        notify: Boolean
    ) = CourseReminderInput(id, name, day, period, minutes, notify)

    private fun at(year: Int, month: Int, day: Int, hour: Int, minute: Int): Long {
        val calendar = Calendar.getInstance(taipei, Locale.US)
        calendar.set(Calendar.YEAR, year)
        calendar.set(Calendar.MONTH, month - 1)
        calendar.set(Calendar.DAY_OF_MONTH, day)
        calendar.set(Calendar.HOUR_OF_DAY, hour)
        calendar.set(Calendar.MINUTE, minute)
        calendar.set(Calendar.SECOND, 0)
        calendar.set(Calendar.MILLISECOND, 0)
        return calendar.timeInMillis
    }

    private fun assertLocal(millis: Long, year: Int, month: Int, day: Int, hour: Int, minute: Int) {
        val calendar = Calendar.getInstance(taipei, Locale.US)
        calendar.timeInMillis = millis
        assertEquals(year, calendar.get(Calendar.YEAR))
        assertEquals(month, calendar.get(Calendar.MONTH) + 1)
        assertEquals(day, calendar.get(Calendar.DAY_OF_MONTH))
        assertEquals(hour, calendar.get(Calendar.HOUR_OF_DAY))
        assertEquals(minute, calendar.get(Calendar.MINUTE))
        assertEquals(0, calendar.get(Calendar.SECOND))
        assertEquals(0, calendar.get(Calendar.MILLISECOND))
    }

    private fun dayOfWeek(millis: Long): Int {
        val calendar = Calendar.getInstance(taipei, Locale.US)
        calendar.timeInMillis = millis
        return calendar.get(Calendar.DAY_OF_WEEK)
    }

    private data class Ymd(val year: Int, val month: Int, val day: Int)

    private fun day(year: Int, month: Int, day: Int) = Ymd(year, month, day)

    private fun iso(date: Ymd) = "%04d-%02d-%02d".format(Locale.US, date.year, date.month, date.day)
}
