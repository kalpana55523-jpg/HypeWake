package com.hypewake.app.alarm

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class AlarmMigrationTest {
    @Test fun versionOneAlarmAndSessionDataSurviveMigrationToVersionTwo() = runBlocking {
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
            assertEquals("Keep me", upgraded.alarmDao().getAlarm("keep")?.label)
            val session = upgraded.alarmDao().getSession("keep@123456")
            assertEquals("", session?.label)
            assertEquals(null, session?.snoozeAtMillis)
        } finally {
            upgraded.close()
            context.deleteDatabase(name)
        }
    }
}
