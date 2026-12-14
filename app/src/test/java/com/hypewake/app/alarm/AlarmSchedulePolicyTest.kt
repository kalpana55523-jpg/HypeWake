package com.hypewake.app.alarm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

class AlarmSchedulePolicyTest {
    @Test fun normalResumePreservesAnAlreadyPendingOccurrence() {
        val scheduled = 1_800_000_000_000L
        val alarm = AlarmEntity("a", 7, 0, "Wake", 0, true, scheduled)
        assertEquals(scheduled, AlarmSchedulePolicy.nextAt(alarm, scheduled + 60_000, ZoneId.of("UTC"), recalculate = false))
    }

    @Test fun timezoneReconciliationRecomputesTheLocalWallClockTime() {
        val now = Instant.parse("2026-12-14T00:00:00Z").toEpochMilli()
        val alarm = AlarmEntity("a", 7, 0, "Wake", 0, true, now + 60_000)
        val next = AlarmSchedulePolicy.nextAt(alarm, now, ZoneId.of("Asia/Kolkata"), recalculate = true)
        assertNotEquals(alarm.nextTriggerAtMillis, next)
    }
}
