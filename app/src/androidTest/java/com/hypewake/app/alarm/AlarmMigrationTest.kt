package com.hypewake.app.alarm

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class AlarmMigrationTest {
    @Test fun versionOneAlarmAndSessionDataSurviveMigrationToVersionFour() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "migration-test.db"
        context.deleteDatabase(name)
        val path = context.getDatabasePath(name)
        path.parentFile?.mkdirs()
        val oldDb = SQLiteDatabase.openOrCreateDatabase(path, null)
        oldDb.version = 1
        oldDb.execSQL("CREATE TABLE alarms (id TEXT NOT NULL, hour INTEGER NOT NULL, minute INTEGER NOT NULL, label TEXT NOT NULL, repeatDays INTEGER NOT NULL, enabled INTEGER NOT NULL, nextTriggerAtMillis INTEGER, PRIMARY KEY(id))")
        oldDb.execSQL("CREATE TABLE alarm_sessions (id TEXT NOT NULL, alarmId TEXT NOT NULL, scheduledAtMillis INTEGER NOT NULL, state TEXT NOT NULL, startedAtMillis INTEGER NOT NULL, PRIMARY KEY(id))")
        oldDb.execSQL("INSERT INTO alarms VALUES ('keep', 7, 15, 'Keep me', 0, 1, 123456)")
        oldDb.execSQL("INSERT INTO alarm_sessions VALUES ('keep@123456', 'keep', 123456, 'DISMISSED', 123456)")
        oldDb.close()

        val upgraded = Room.databaseBuilder(context, HypeWakeDatabase::class.java, name)
            .addMigrations(*HypeWakeDatabase.MIGRATIONS)
            .build()
        try {
            val alarm = upgraded.alarmDao().getAlarm("keep")
            assertEquals(7, alarm?.hour)
            assertEquals(15, alarm?.minute)
            assertEquals("Keep me", alarm?.label)
            assertEquals(0, alarm?.repeatDays)
            assertEquals(true, alarm?.enabled)
            assertEquals(123456L, alarm?.nextTriggerAtMillis)
            val session = upgraded.alarmDao().getSession("keep@123456")
            assertEquals("keep", session?.alarmId)
            assertEquals(123456L, session?.scheduledAtMillis)
            assertEquals("DISMISSED", session?.state)
            assertEquals(123456L, session?.startedAtMillis)
            assertEquals("", session?.label)
            assertEquals(null, session?.snoozeAtMillis)
            assertEquals(null, session?.dismissedAtMillis)
            assertEquals(AlarmAudioPolicy.VOICE_PENDING, session?.audioStage)
            assertEquals(null, session?.voiceFinishedAtMillis)
            upgraded.morningGoalDao().saveGoal(MorningGoalEntity("goal", "Walk", 2L))
            assertEquals("Walk", upgraded.morningGoalDao().getGoal("goal")?.title)
        } finally {
            upgraded.close()
            context.deleteDatabase(name)
        }
    }
}
