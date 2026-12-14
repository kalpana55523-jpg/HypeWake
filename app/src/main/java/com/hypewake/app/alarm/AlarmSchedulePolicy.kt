package com.hypewake.app.alarm

import java.time.ZoneId

object AlarmSchedulePolicy {
    fun nextAt(alarm: AlarmEntity, nowMillis: Long, zone: ZoneId, recalculate: Boolean): Long =
        if (!recalculate && alarm.nextTriggerAtMillis != null) alarm.nextTriggerAtMillis
        else AlarmTimeCalculator.nextTrigger(alarm.hour, alarm.minute, alarm.repeatDays, nowMillis, zone)
}
