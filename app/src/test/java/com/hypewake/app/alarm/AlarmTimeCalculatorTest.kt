package com.hypewake.app.alarm

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class AlarmTimeCalculatorTest {
    private val zone = ZoneId.of("Asia/Kolkata")

    @Test
    fun oneTimeAlarmMovesToTomorrowWhenTodayHasPassed() {
        val now = Instant.parse("2026-12-14T03:00:00Z").toEpochMilli() // 08:30 local
        val expected = LocalDate.parse("2026-12-15").atTime(7, 0).atZone(zone).toInstant().toEpochMilli()
        assertEquals(expected, AlarmTimeCalculator.nextTrigger(7, 0, 0, now, zone))
    }

    @Test
    fun repeatingAlarmUsesSelectedTodayWhenStillAhead() {
        val now = Instant.parse("2026-12-14T01:00:00Z").toEpochMilli() // Monday 06:30 local
        val mondayOnly = 1
        val expected = LocalDate.parse("2026-12-14").atTime(7, 0).atZone(zone).toInstant().toEpochMilli()
        assertEquals(expected, AlarmTimeCalculator.nextTrigger(7, 0, mondayOnly, now, zone))
    }

    @Test
    fun repeatingAlarmMovesToNextSelectedWeekdayAfterTodaysTime() {
        val now = Instant.parse("2026-12-14T03:00:00Z").toEpochMilli() // Monday 08:30 local
        val mondayAndWednesday = (1 shl 0) or (1 shl 2)
        val expected = LocalDate.parse("2026-12-16").atTime(7, 0).atZone(zone).toInstant().toEpochMilli()
        assertEquals(expected, AlarmTimeCalculator.nextTrigger(7, 0, mondayAndWednesday, now, zone))
    }

    @Test
    fun sameWallClockAlarmRecomputesForNewTimezone() {
        val now = Instant.parse("2026-12-14T00:00:00Z").toEpochMilli()
        val kolkata = AlarmTimeCalculator.nextTrigger(7, 0, 0, now, ZoneId.of("Asia/Kolkata"))
        val london = AlarmTimeCalculator.nextTrigger(7, 0, 0, now, ZoneId.of("Europe/London"))
        assertEquals(-5L * 60 * 60 * 1000 - 30L * 60 * 1000, kolkata - london)
    }

    @Test
    fun storedMidnightNoonAndEveningHoursScheduleAtTheirExact24HourValues() {
        val now = Instant.parse("2026-12-13T18:00:00Z").toEpochMilli() // Sunday 23:30 local
        val expected = listOf(0, 12, 19).map { hour ->
            LocalDate.parse("2026-12-14").atTime(hour, 0).atZone(zone).toInstant().toEpochMilli()
        }
        val actual = listOf(0, 12, 19).map { hour -> AlarmTimeCalculator.nextTrigger(hour, 0, 0, now, zone) }
        assertEquals(expected, actual)
    }
}
