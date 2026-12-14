package com.hypewake.app.ui

import com.hypewake.app.alarm.AlarmSessionEntity
import com.hypewake.app.alarm.GoalCheckInEntity
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class ProgressCalculatorTest {
    @Test fun statisticsComeFromDistinctActivityDaysAndStoredEvents() {
        val today = LocalDate.parse("2026-12-14")
        val zone = ZoneId.of("UTC")
        val history = listOf(
            dismissed("a", "2026-12-14T06:00:00Z"),
            dismissed("b", "2026-12-13T06:00:00Z"),
            dismissed("c", "2026-12-12T06:00:00Z"),
            dismissed("old", "2026-11-30T06:00:00Z"),
            dismissed("invalid-active", "2026-12-14T07:00:00Z").copy(state = "RINGING"),
        )
        val goals = listOf(
            GoalCheckInEntity("g", "2026-12-14", 1L),
            GoalCheckInEntity("g", "2026-12-12", 2L),
            GoalCheckInEntity("g", "2026-12-01", 3L),
        )

        assertEquals(
            ProgressSummary(3, 3, 4, 3, 2),
            ProgressCalculator.calculate(history, goals, today, zone),
        )
    }

    private fun dismissed(id: String, at: String) = AlarmSessionEntity(
        id = id,
        alarmId = "alarm",
        scheduledAtMillis = 1L,
        state = "DISMISSED",
        startedAtMillis = 1L,
        dismissedAtMillis = java.time.Instant.parse(at).toEpochMilli(),
    )
}
