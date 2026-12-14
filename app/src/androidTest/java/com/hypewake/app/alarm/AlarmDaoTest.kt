package com.hypewake.app.alarm

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import android.content.Context
import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Instant
import java.time.ZoneId

@RunWith(AndroidJUnit4::class)
class AlarmDaoTest {
    private lateinit var db: HypeWakeDatabase
    private lateinit var dao: AlarmDao

    @Before fun createDb() {
        db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext<Context>(), HypeWakeDatabase::class.java,
        ).allowMainThreadQueries().build()
        dao = db.alarmDao()
    }

    @After fun closeDb() = db.close()

    @Test fun alarmChangesPersistAndDuplicateRingSessionIsIgnored() = runBlocking {
        val alarm = AlarmEntity("a1", 7, 30, "Gym", 0b0010101, true, 1234L)
        dao.saveAlarm(alarm)
        assertEquals(alarm, dao.getAlarm("a1"))
        val session = AlarmSessionEntity("a1@1234", "a1", 1234L, "RINGING", 1234L)
        assertNotEquals(-1L, dao.insertSessionIfAbsent(session))
        assertEquals(-1L, dao.insertSessionIfAbsent(session))
        assertEquals(1, dao.transitionSession(session.id, "RINGING", "SNOOZED"))
        assertEquals(0, dao.transitionSession(session.id, "RINGING", "DISMISSED"))
        assertEquals(1, dao.dismissSession(session.id))
        assertEquals("DISMISSED", dao.getSession(session.id)?.state)
        dao.deleteAlarm("a1")
        assertEquals(null, dao.getAlarm("a1"))
    }

    @Test fun userDismissalIsRecordedButAlarmMutationDoesNotCountAsProgress() = runBlocking {
        dao.saveAlarm(AlarmEntity("dismissed", 7, 30, "Gym", 0, true, 1234L))
        dao.saveAlarm(AlarmEntity("disabled", 8, 0, "Work", 0, true, 2345L))
        dao.insertSessionIfAbsent(AlarmSessionEntity("dismissed@1234", "dismissed", 1234L, "RINGING", 1234L))
        dao.insertSessionIfAbsent(AlarmSessionEntity("disabled@2345", "disabled", 2345L, "RINGING", 2345L))

        assertEquals(1, dao.dismissSessionByUser("dismissed@1234", 9876L))
        dao.disableAlarmAndDismissSessions("disabled")

        assertEquals(9876L, dao.getSession("dismissed@1234")?.dismissedAtMillis)
        assertEquals(null, dao.getSession("disabled@2345")?.dismissedAtMillis)
    }

    @Test fun audioStageCompareAndSetPreventsDuplicateVoiceAndDismissalStopsSequence() = runBlocking {
        dao.saveAlarm(AlarmEntity("audio", 7, 0, "Audio", 0, true, 1234L))
        val session = AlarmSessionEntity("audio@1234", "audio", 1234L, "RINGING", 1234L)
        dao.insertSessionIfAbsent(session)

        assertEquals(1, dao.transitionAudioStage(session.id, AlarmAudioPolicy.VOICE_PENDING, AlarmAudioPolicy.VOICE_PLAYING, null))
        assertEquals(0, dao.transitionAudioStage(session.id, AlarmAudioPolicy.VOICE_PENDING, AlarmAudioPolicy.VOICE_PLAYING, null))
        assertEquals(1, dao.dismissSessionByUser(session.id, 9999L))
        val dismissed = dao.getSession(session.id)!!
        assertEquals(AlarmAudioPolicy.FINISHED, dismissed.audioStage)
        assertEquals(false, AlarmAudioPolicy.mayStartMusic(dismissed.state, dismissed.audioStage))
    }

    @Test fun snoozingStopsAudioAndFiringSnoozeStartsAFreshSequence() = runBlocking {
        val session = AlarmSessionEntity("snooze-audio", "alarm", 1234L, "RINGING", 1234L)
        dao.insertSessionIfAbsent(session)
        assertEquals(1, dao.transitionAudioStage(session.id, AlarmAudioPolicy.VOICE_PENDING, AlarmAudioPolicy.VOICE_PLAYING, null))
        assertEquals(1, dao.markSnoozed(session.id, 300_000L))
        assertEquals(AlarmAudioPolicy.FINISHED, dao.getSession(session.id)?.audioStage)
        assertEquals(1, dao.fireSnoozed(session.id))
        assertEquals(AlarmAudioPolicy.VOICE_PENDING, dao.getSession(session.id)?.audioStage)
        assertEquals(null, dao.getSession(session.id)?.voiceFinishedAtMillis)
    }

    @Test fun audioCheckpointSurvivesDatabaseReopenWithoutRepeatingVoice() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "audio-process-recovery-test.db"
        context.deleteDatabase(name)
        val firstDb = Room.databaseBuilder(context, HypeWakeDatabase::class.java, name)
            .addMigrations(*HypeWakeDatabase.MIGRATIONS).build()
        try {
            firstDb.alarmDao().saveAlarm(AlarmEntity("recover-audio", 7, 0, "Recover", 0, true, 1234L))
            firstDb.alarmDao().insertSessionIfAbsent(
                AlarmSessionEntity(
                    "recover-audio@1234", "recover-audio", 1234L, "RINGING", 1234L,
                    audioStage = AlarmAudioPolicy.VOICE_PLAYING,
                ),
            )
        } finally {
            firstDb.close()
        }

        val restartedDb = Room.databaseBuilder(context, HypeWakeDatabase::class.java, name)
            .addMigrations(*HypeWakeDatabase.MIGRATIONS).build()
        try {
            val restartedDao = restartedDb.alarmDao()
            val restored = restartedDao.getSession("recover-audio@1234")!!
            assertEquals(false, AlarmAudioPolicy.shouldSpeak(restored.audioStage))
            val checkpoint = AlarmAudioPolicy.recoverInterruptedVoice(restored.audioStage, 5_000L)!!
            assertEquals(
                1,
                restartedDao.transitionAudioStage(restored.id, restored.audioStage, checkpoint.stage, checkpoint.voiceFinishedAtMillis),
            )
            assertEquals(AlarmAudioPolicy.MUSIC_WAITING, restartedDao.getSession(restored.id)?.audioStage)
            assertEquals(10_000L, AlarmAudioPolicy.remainingMusicDelay(5_000L, 5_000L))
        } finally {
            restartedDb.close()
            context.deleteDatabase(name)
        }
    }

    @Test fun morningGoalsAndDailyCheckInsPersistAndCanBeRemoved() = runBlocking {
        val goals = db.morningGoalDao()
        goals.saveGoal(MorningGoalEntity("g1", "Stretch", 100L))
        goals.saveCheckIn(GoalCheckInEntity("g1", "2026-12-14", 200L))
        assertEquals("Stretch", goals.getGoal("g1")?.title)
        assertEquals(200L, goals.getCheckIn("g1", "2026-12-14")?.completedAtMillis)
        goals.deleteCheckIn("g1", "2026-12-14")
        goals.deleteGoalAndCheckIns("g1")
        assertEquals(null, goals.getGoal("g1"))
        assertEquals(null, goals.getCheckIn("g1", "2026-12-14"))
    }

    @Test fun occurrenceRetryRecoversOneExistingSessionWithoutCreatingAnother() = runBlocking {
        val zone = ZoneId.of("Asia/Kolkata")
        val now = Instant.parse("2026-12-14T00:00:00Z").toEpochMilli()
        val scheduled = AlarmTimeCalculator.nextTrigger(7, 0, 0, now, zone)
        dao.saveAlarm(AlarmEntity("recover", 7, 0, "Recovery", 0, true, scheduled))

        val first = dao.claimOccurrence("recover", scheduled, scheduled + 1_000, zone.id)
        val retry = dao.claimOccurrence("recover", scheduled, scheduled + 2_000, zone.id)

        assertEquals(true, first?.created)
        assertEquals(false, retry?.created)
        assertEquals(first?.session?.id, retry?.session?.id)
        assertEquals("RINGING", dao.getSession(first!!.session.id)?.state)
        assertEquals(false, dao.getAlarm("recover")?.enabled)
    }

    @Test fun ringingOccurrenceSurvivesDatabaseReopenAndRecoveryReusesItsSession() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "recovery-persistence-test.db"
        context.deleteDatabase(name)
        val zone = ZoneId.of("Asia/Kolkata")
        val now = Instant.parse("2026-12-14T00:00:00Z").toEpochMilli()
        val scheduled = AlarmTimeCalculator.nextTrigger(7, 0, 0, now, zone)

        val beforeRestart = Room.databaseBuilder(context, HypeWakeDatabase::class.java, name)
            .allowMainThreadQueries().addMigrations(*HypeWakeDatabase.MIGRATIONS).build()
        try {
            val beforeDao = beforeRestart.alarmDao()
            beforeDao.saveAlarm(AlarmEntity("persisted", 7, 0, "Persisted", 0, true, scheduled))
            val initial = beforeDao.claimOccurrence("persisted", scheduled, scheduled + 1_000, zone.id)
            assertEquals(true, initial?.created)
        } finally {
            beforeRestart.close()
        }

        val afterRestart = Room.databaseBuilder(context, HypeWakeDatabase::class.java, name)
            .allowMainThreadQueries().addMigrations(*HypeWakeDatabase.MIGRATIONS).build()
        try {
            val afterDao = afterRestart.alarmDao()
            val recovered = afterDao.claimOccurrence("persisted", scheduled, scheduled + 2_000, zone.id)
            assertEquals(false, recovered?.created)
            assertEquals("persisted@$scheduled", recovered?.session?.id)
            assertEquals(1, afterDao.ringingSessions().size)
        } finally {
            afterRestart.close()
            context.deleteDatabase(name)
        }
    }

    @Test fun staleOccurrenceCannotRecoverAfterAlarmRowWasDeleted() = runBlocking {
        val zone = ZoneId.of("Asia/Kolkata")
        val now = Instant.parse("2026-12-14T00:00:00Z").toEpochMilli()
        val scheduled = AlarmTimeCalculator.nextTrigger(7, 0, 0, now, zone)
        dao.saveAlarm(AlarmEntity("deleted", 7, 0, "Deleted", 0, true, scheduled))
        val first = dao.claimOccurrence("deleted", scheduled, scheduled + 1_000, zone.id)
        assertNotNull(first)
        dao.deleteAlarm("deleted")

        assertNull(dao.claimOccurrence("deleted", scheduled, scheduled + 2_000, zone.id))
        assertEquals("DISMISSED", dao.getSession("deleted@$scheduled")?.state)
        assertEquals(emptyList<String>(), dao.orphanedActiveSessionIds())
    }

    @Test fun startupCanIdentifyOrphanedRingingAndSnoozedSessions() = runBlocking {
        dao.insertSessionIfAbsent(AlarmSessionEntity("orphan-ring", "missing", 1L, "RINGING", 1L))
        dao.insertSessionIfAbsent(AlarmSessionEntity("orphan-snooze", "missing", 2L, "SNOOZED", 2L, snoozeAtMillis = 3L))

        assertEquals(setOf("orphan-ring", "orphan-snooze"), dao.orphanedActiveSessionIds().toSet())
    }

    @Test fun simultaneousAlarmsReceiveIndependentRingingSessions() = runBlocking {
        val zone = ZoneId.of("Asia/Kolkata")
        val now = Instant.parse("2026-12-14T00:00:00Z").toEpochMilli()
        val scheduled = AlarmTimeCalculator.nextTrigger(7, 0, 0, now, zone)
        listOf("first", "second").forEach { id ->
            dao.saveAlarm(AlarmEntity(id, 7, 0, id, 0, true, scheduled))
        }

        val first = dao.claimOccurrence("first", scheduled, scheduled + 1_000, zone.id)
        val second = dao.claimOccurrence("second", scheduled, scheduled + 1_000, zone.id)

        assertNotEquals(first?.session?.id, second?.session?.id)
        assertEquals(2, dao.ringingSessions().size)
    }

    @Test fun disablingOrDeletingAlarmDismissesAndInvalidatesItsSnooze() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val snoozeAt = System.currentTimeMillis() + 60_000L
        dao.saveAlarm(AlarmEntity("disable-me", 7, 0, "Disable", 0, true, 1000L))
        dao.saveAlarm(AlarmEntity("delete-me", 8, 0, "Delete", 0, true, 2000L))
        val disabledSession = AlarmSessionEntity("disable-me@1000", "disable-me", 1000L, "SNOOZED", 1000L, "Disable", snoozeAt)
        val deletedSession = AlarmSessionEntity("delete-me@2000", "delete-me", 2000L, "SNOOZED", 2000L, "Delete", snoozeAt)
        dao.insertSessionIfAbsent(disabledSession)
        dao.insertSessionIfAbsent(deletedSession)
        AlarmScheduler.scheduleSnooze(context, disabledSession)
        AlarmScheduler.scheduleSnooze(context, deletedSession)
        AlarmScheduler.scheduleOccurrenceRecovery(context, disabledSession.alarmId, disabledSession.scheduledAtMillis)
        AlarmScheduler.scheduleOccurrenceRecovery(context, deletedSession.alarmId, deletedSession.scheduledAtMillis)

        val disabledIds = dao.disableAlarmAndDismissSessions("disable-me")
        assertEquals(listOf(disabledSession.id), disabledIds)
        AlarmRuntime.afterAlarmMutation(context, dao, disabledIds)
        assertEquals("DISMISSED", dao.getSession(disabledSession.id)?.state)
        assertEquals(null, dao.getSession(disabledSession.id)?.snoozeAtMillis)
        assertNull(findSnooze(context, disabledSession.id))
        assertNull(findRecovery(context, disabledSession.id))

        val deletedIds = dao.deleteAlarmAndDismissSessions("delete-me")
        assertEquals(listOf(deletedSession.id), deletedIds)
        AlarmRuntime.afterAlarmMutation(context, dao, deletedIds)
        assertEquals("DISMISSED", dao.getSession(deletedSession.id)?.state)
        assertEquals(null, dao.getSession(deletedSession.id)?.snoozeAtMillis)
        assertEquals(null, dao.getAlarm("delete-me"))
        assertNull(findSnooze(context, deletedSession.id))
        assertNull(findRecovery(context, deletedSession.id))
    }

    @Test fun retentionOnlyRemovesOldDismissedHistory() = runBlocking {
        val cutoff = 90L * 24 * 60 * 60 * 1000
        dao.insertSessionIfAbsent(AlarmSessionEntity("old", "x", 1L, "DISMISSED", 1L))
        dao.insertSessionIfAbsent(AlarmSessionEntity("ringing", "x", 1L, "RINGING", 1L))
        dao.insertSessionIfAbsent(AlarmSessionEntity("snoozed", "x", 1L, "SNOOZED", 1L, snoozeAtMillis = 9_999_999L))

        assertEquals(1, dao.deleteOldDismissedSessions(cutoff))
        assertEquals(null, dao.getSession("old"))
        assertEquals("RINGING", dao.getSession("ringing")?.state)
        assertEquals("SNOOZED", dao.getSession("snoozed")?.state)
    }

    @Test fun cancellingSnoozeInvalidatesItsPendingIntentWithoutSchedulingAnAlarm() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val sessionId = "snooze-cancel-test"
        assertNotNull(AlarmScheduler.snoozePendingIntent(context, sessionId))
        AlarmScheduler.cancelSnooze(context, sessionId)

        val lookup = PendingIntent.getBroadcast(
            context,
            sessionId.hashCode(),
            Intent(context, AlarmActionReceiver::class.java).apply {
                action = AlarmScheduler.ACTION_SNOOZE_FIRE
                data = Uri.parse("hypewake://snooze/$sessionId")
            },
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
        )
        assertNull(lookup)
    }

    private fun findSnooze(context: Context, sessionId: String): PendingIntent? = PendingIntent.getBroadcast(
        context,
        sessionId.hashCode(),
        Intent(context, AlarmActionReceiver::class.java).apply {
            action = AlarmScheduler.ACTION_SNOOZE_FIRE
            data = Uri.parse("hypewake://snooze/$sessionId")
        },
        PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun findRecovery(context: Context, sessionId: String): PendingIntent? = PendingIntent.getBroadcast(
        context,
        sessionId.hashCode(),
        Intent(context, AlarmFireReceiver::class.java).apply {
            action = AlarmScheduler.ACTION_RECOVER_OCCURRENCE
            data = Uri.parse("hypewake://recover/$sessionId")
        },
        PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
    )
}
