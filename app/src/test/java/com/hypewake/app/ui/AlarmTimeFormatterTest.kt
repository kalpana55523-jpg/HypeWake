package com.hypewake.app.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class AlarmTimeFormatterTest {
    @Test fun midnightUsesTwelveAm() = assertEquals("12:00 AM", formatAlarmTime(0, 0))
    @Test fun noonUsesTwelvePm() = assertEquals("12:00 PM", formatAlarmTime(12, 0))
    @Test fun morningPadsMinutesAndShowsAm() = assertEquals("7:05 AM", formatAlarmTime(7, 5))
    @Test fun eveningShowsPmAndKeepsTwentyFourHourStorageConvertible() = assertEquals("7:45 PM", formatAlarmTime(19, 45))
}
