package com.hypewake.app.alarm

import java.time.Instant
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/** Pure wall-clock calculation, intentionally recomputed after clock/time-zone changes. */
object AlarmTimeCalculator {
    fun nextTrigger(hour: Int, minute: Int, repeatDays: Int, nowMillis: Long, zone: ZoneId): Long {
        require(hour in 0..23 && minute in 0..59)
        val now = Instant.ofEpochMilli(nowMillis).atZone(zone)
        val time = LocalTime.of(hour, minute)
        if (repeatDays == 0) {
            var candidate = now.toLocalDate().atTime(time).atZone(zone)
            if (!candidate.toInstant().isAfter(now.toInstant())) {
                candidate = candidate.toLocalDate().plusDays(1).atTime(time).atZone(zone)
            }
            return candidate.toInstant().toEpochMilli()
        }
        require(repeatDays and 0x7f != 0) { "At least one repeat day is required" }
        for (offset in 0..7) {
            val day = now.toLocalDate().plusDays(offset.toLong())
            val mondayBasedBit = day.dayOfWeek.value - 1
            if (repeatDays and (1 shl mondayBasedBit) == 0) continue
            val candidate = LocalDateTime.of(day, time).atZone(zone)
            if (candidate.toInstant().isAfter(now.toInstant())) return candidate.toInstant().toEpochMilli()
        }
        error("Could not calculate next alarm")
    }

    fun nextAfter(alarm: AlarmEntity, fromMillis: Long, zone: ZoneId): Long? =
        if (alarm.repeatDays == 0) null
        else nextTrigger(alarm.hour, alarm.minute, alarm.repeatDays, fromMillis, zone)
}
