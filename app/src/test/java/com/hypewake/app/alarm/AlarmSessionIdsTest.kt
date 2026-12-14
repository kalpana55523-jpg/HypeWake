package com.hypewake.app.alarm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class AlarmSessionIdsTest {
    @Test fun retryUsesTheSameOccurrenceIdButSimultaneousAlarmsDoNotCollide() {
        val firstAttempt = AlarmSessionIds.forOccurrence("alarm-a", 123456L)
        val retry = AlarmSessionIds.forOccurrence("alarm-a", 123456L)
        val otherAlarm = AlarmSessionIds.forOccurrence("alarm-b", 123456L)

        assertEquals(firstAttempt, retry)
        assertNotEquals(firstAttempt, otherAlarm)
    }
}
