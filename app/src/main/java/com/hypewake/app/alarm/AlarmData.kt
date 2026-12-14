package com.hypewake.app.alarm

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow
import java.time.ZoneId

@Entity(tableName = "alarms")
data class AlarmEntity(
    @PrimaryKey val id: String,
    val hour: Int,
    val minute: Int,
    val label: String,
    /** Monday is bit 0 through Sunday at bit 6. */
    val repeatDays: Int,
    val enabled: Boolean,
    val nextTriggerAtMillis: Long? = null,
)

@Entity(tableName = "alarm_sessions", primaryKeys = ["id"])
data class AlarmSessionEntity(
    val id: String,
    val alarmId: String,
    val scheduledAtMillis: Long,
    val state: String,
    val startedAtMillis: Long,
    @ColumnInfo(defaultValue = "''") val label: String = "",
    val snoozeAtMillis: Long? = null,
)

data class OccurrenceClaim(
    val session: AlarmSessionEntity,
    val alarm: AlarmEntity?,
    val created: Boolean,
)

@Dao
interface AlarmDao {
    @Query("SELECT * FROM alarms ORDER BY hour, minute, label")
    fun observeAlarms(): Flow<List<AlarmEntity>>

    @Query("SELECT * FROM alarms WHERE enabled = 1")
    suspend fun enabledAlarms(): List<AlarmEntity>

    @Query("SELECT * FROM alarms")
    suspend fun allAlarms(): List<AlarmEntity>

    @Query("SELECT * FROM alarms WHERE id = :id LIMIT 1")
    suspend fun getAlarm(id: String): AlarmEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveAlarm(alarm: AlarmEntity)

    @Query("DELETE FROM alarms WHERE id = :id")
    suspend fun deleteAlarm(id: String)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertSessionIfAbsent(session: AlarmSessionEntity): Long

    @Query("SELECT * FROM alarm_sessions WHERE id = :id LIMIT 1")
    suspend fun getSession(id: String): AlarmSessionEntity?

    @Query("UPDATE alarm_sessions SET state = :next WHERE id = :id AND state = :expected")
    suspend fun transitionSession(id: String, expected: String, next: String): Int

    @Query("UPDATE alarm_sessions SET state = 'DISMISSED' WHERE id = :id AND state IN ('RINGING', 'SNOOZED')")
    suspend fun dismissSession(id: String): Int

    @Query("SELECT * FROM alarm_sessions WHERE state = 'RINGING' ORDER BY startedAtMillis DESC LIMIT 1")
    suspend fun activeSession(): AlarmSessionEntity?

    @Query("SELECT * FROM alarm_sessions WHERE state = 'RINGING' ORDER BY startedAtMillis DESC")
    suspend fun ringingSessions(): List<AlarmSessionEntity>

    @Query("SELECT id FROM alarm_sessions WHERE state IN ('RINGING', 'SNOOZED') AND alarmId NOT IN (SELECT id FROM alarms)")
    suspend fun orphanedActiveSessionIds(): List<String>

    @Query("SELECT * FROM alarm_sessions WHERE state = 'SNOOZED'")
    suspend fun snoozedSessions(): List<AlarmSessionEntity>

    @Query("SELECT id FROM alarm_sessions WHERE state = 'DISMISSED' AND snoozeAtMillis IS NOT NULL")
    suspend fun dismissedSnoozeIds(): List<String>

    @Query("SELECT id FROM alarm_sessions WHERE state = 'DISMISSED' ORDER BY startedAtMillis DESC LIMIT 5000")
    suspend fun dismissedSessionIds(): List<String>

    @Query("UPDATE alarm_sessions SET snoozeAtMillis = NULL WHERE id = :id AND state = 'DISMISSED'")
    suspend fun clearDismissedSnooze(id: String)

    @Query("SELECT id FROM alarm_sessions WHERE alarmId = :alarmId AND state IN ('RINGING', 'SNOOZED')")
    suspend fun activeSessionIds(alarmId: String): List<String>

    @Query("UPDATE alarm_sessions SET state = 'DISMISSED' WHERE alarmId = :alarmId AND state IN ('RINGING', 'SNOOZED')")
    suspend fun dismissSessionsForAlarm(alarmId: String)

    @Query("UPDATE alarms SET enabled = 0, nextTriggerAtMillis = NULL WHERE id = :alarmId")
    suspend fun disableAlarmRow(alarmId: String)

    @Query("DELETE FROM alarm_sessions WHERE state = 'DISMISSED' AND startedAtMillis < :cutoffMillis")
    suspend fun deleteOldDismissedSessions(cutoffMillis: Long): Int

    @Query("UPDATE alarm_sessions SET state = 'SNOOZED', snoozeAtMillis = :atMillis WHERE id = :id AND state = 'RINGING'")
    suspend fun markSnoozed(id: String, atMillis: Long): Int

    @Query("UPDATE alarm_sessions SET state = 'RINGING', snoozeAtMillis = NULL WHERE id = :id AND state = 'SNOOZED'")
    suspend fun fireSnoozed(id: String): Int

    @Transaction
    suspend fun claimOccurrence(
        alarmId: String,
        scheduledAtMillis: Long,
        nowMillis: Long,
        zoneId: String,
    ): OccurrenceClaim? {
        val sessionId = AlarmSessionIds.forOccurrence(alarmId, scheduledAtMillis)
        val previous = getSession(sessionId)
        if (previous != null) {
            if (previous.state != "RINGING") return null
            // A stale OS PendingIntent must not revive an occurrence after its alarm was deleted.
            val existingAlarm = getAlarm(alarmId) ?: run {
                dismissSession(sessionId)
                return null
            }
            return OccurrenceClaim(previous, existingAlarm, created = false)
        }

        val alarm = getAlarm(alarmId) ?: return null
        if (!alarm.enabled || alarm.nextTriggerAtMillis != scheduledAtMillis) return null

        val nextAt = AlarmTimeCalculator.nextAfter(alarm, nowMillis, ZoneId.of(zoneId))
        val nextEnabled = nextAt != null
        if (advanceAlarm(alarmId, scheduledAtMillis, nextEnabled, nextAt) != 1) return null

        val session = AlarmSessionEntity(
            id = sessionId,
            alarmId = alarmId,
            scheduledAtMillis = scheduledAtMillis,
            state = "RINGING",
            startedAtMillis = nowMillis,
            label = alarm.label,
        )
        val insertId = insertSessionIfAbsent(session)
        if (insertId == -1L) return getSession(sessionId)?.takeIf { it.state == "RINGING" }?.let {
            OccurrenceClaim(it, getAlarm(alarmId), created = false)
        }
        return OccurrenceClaim(session, alarm.copy(enabled = nextEnabled, nextTriggerAtMillis = nextAt), created = true)
    }

    @Query("UPDATE alarms SET enabled = :nextEnabled, nextTriggerAtMillis = :nextAt WHERE id = :alarmId AND enabled = 1 AND nextTriggerAtMillis = :scheduledAt")
    suspend fun advanceAlarm(alarmId: String, scheduledAt: Long, nextEnabled: Boolean, nextAt: Long?): Int

    @Transaction
    suspend fun saveAlarmAndDismissSessions(alarm: AlarmEntity): List<String> {
        val sessions = activeSessionIds(alarm.id)
        saveAlarm(alarm)
        dismissSessionsForAlarm(alarm.id)
        return sessions
    }

    @Transaction
    suspend fun disableAlarmAndDismissSessions(alarmId: String): List<String> {
        val sessions = activeSessionIds(alarmId)
        disableAlarmRow(alarmId)
        dismissSessionsForAlarm(alarmId)
        return sessions
    }

    @Transaction
    suspend fun deleteAlarmAndDismissSessions(alarmId: String): List<String> {
        val sessions = activeSessionIds(alarmId)
        dismissSessionsForAlarm(alarmId)
        deleteAlarm(alarmId)
        return sessions
    }
}

@Database(entities = [AlarmEntity::class, AlarmSessionEntity::class], version = 2, exportSchema = true)
abstract class HypeWakeDatabase : RoomDatabase() {
    abstract fun alarmDao(): AlarmDao

    companion object {
        @Volatile private var instance: HypeWakeDatabase? = null
        fun get(context: Context): HypeWakeDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(
                context.applicationContext,
                HypeWakeDatabase::class.java,
                "hypewake.db",
            ).addMigrations(*MIGRATIONS).build().also { instance = it }
        }

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE alarm_sessions ADD COLUMN label TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE alarm_sessions ADD COLUMN snoozeAtMillis INTEGER")
            }
        }
        internal val MIGRATIONS = arrayOf(MIGRATION_1_2)
    }
}

class AlarmRepository(context: Context) {
    val dao: AlarmDao = HypeWakeDatabase.get(context).alarmDao()
    val alarms: Flow<List<AlarmEntity>> = dao.observeAlarms()
}
