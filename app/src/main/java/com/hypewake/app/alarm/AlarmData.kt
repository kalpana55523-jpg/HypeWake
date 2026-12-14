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
    /** Set only after the user dismisses the ringing screen; mutations/cancellation are not wake events. */
    val dismissedAtMillis: Long? = null,
    @ColumnInfo(defaultValue = "'VOICE_PENDING'") val audioStage: String = AlarmAudioPolicy.VOICE_PENDING,
    val voiceFinishedAtMillis: Long? = null,
)

@Entity(tableName = "morning_goals")
data class MorningGoalEntity(
    @PrimaryKey val id: String,
    val title: String,
    val createdAtMillis: Long,
    val active: Boolean = true,
)

@Entity(tableName = "goal_check_ins", primaryKeys = ["goalId", "dateKey"])
data class GoalCheckInEntity(
    val goalId: String,
    val dateKey: String,
    val completedAtMillis: Long,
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

    @Query("SELECT * FROM alarm_sessions WHERE state = 'DISMISSED' AND dismissedAtMillis IS NOT NULL ORDER BY dismissedAtMillis DESC")
    fun observeUserDismissedHistory(): Flow<List<AlarmSessionEntity>>

    @Query("UPDATE alarm_sessions SET state = :next WHERE id = :id AND state = :expected")
    suspend fun transitionSession(id: String, expected: String, next: String): Int

    @Query("UPDATE alarm_sessions SET state = 'DISMISSED', audioStage = 'FINISHED' WHERE id = :id AND state IN ('RINGING', 'SNOOZED')")
    suspend fun dismissSession(id: String): Int

    @Query("UPDATE alarm_sessions SET state = 'DISMISSED', dismissedAtMillis = :atMillis, audioStage = 'FINISHED' WHERE id = :id AND state IN ('RINGING', 'SNOOZED')")
    suspend fun dismissSessionByUser(id: String, atMillis: Long): Int

    @Query("UPDATE alarm_sessions SET audioStage = :nextStage, voiceFinishedAtMillis = :voiceFinishedAtMillis WHERE id = :id AND state = 'RINGING' AND audioStage = :expectedStage")
    suspend fun transitionAudioStage(id: String, expectedStage: String, nextStage: String, voiceFinishedAtMillis: Long?): Int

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

    @Query("UPDATE alarm_sessions SET state = 'DISMISSED', audioStage = 'FINISHED' WHERE alarmId = :alarmId AND state IN ('RINGING', 'SNOOZED')")
    suspend fun dismissSessionsForAlarm(alarmId: String)

    @Query("UPDATE alarms SET enabled = 0, nextTriggerAtMillis = NULL WHERE id = :alarmId")
    suspend fun disableAlarmRow(alarmId: String)

    @Query("DELETE FROM alarm_sessions WHERE state = 'DISMISSED' AND startedAtMillis < :cutoffMillis")
    suspend fun deleteOldDismissedSessions(cutoffMillis: Long): Int

    @Query("UPDATE alarm_sessions SET state = 'SNOOZED', snoozeAtMillis = :atMillis, audioStage = 'FINISHED' WHERE id = :id AND state = 'RINGING'")
    suspend fun markSnoozed(id: String, atMillis: Long): Int

    @Query("UPDATE alarm_sessions SET state = 'RINGING', snoozeAtMillis = NULL, audioStage = 'VOICE_PENDING', voiceFinishedAtMillis = NULL WHERE id = :id AND state = 'SNOOZED'")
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

@Dao
interface MorningGoalDao {
    @Query("SELECT * FROM morning_goals WHERE active = 1 ORDER BY createdAtMillis, title")
    fun observeActiveGoals(): Flow<List<MorningGoalEntity>>

    @Query("SELECT * FROM goal_check_ins ORDER BY dateKey DESC")
    fun observeCheckIns(): Flow<List<GoalCheckInEntity>>

    @Query("SELECT * FROM morning_goals WHERE id = :goalId LIMIT 1")
    suspend fun getGoal(goalId: String): MorningGoalEntity?

    @Query("SELECT * FROM goal_check_ins WHERE goalId = :goalId AND dateKey = :dateKey LIMIT 1")
    suspend fun getCheckIn(goalId: String, dateKey: String): GoalCheckInEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveGoal(goal: MorningGoalEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveCheckIn(checkIn: GoalCheckInEntity)

    @Query("DELETE FROM goal_check_ins WHERE goalId = :goalId AND dateKey = :dateKey")
    suspend fun deleteCheckIn(goalId: String, dateKey: String)

    @Query("DELETE FROM goal_check_ins WHERE goalId = :goalId")
    suspend fun deleteCheckInsForGoal(goalId: String)

    @Query("DELETE FROM morning_goals WHERE id = :goalId")
    suspend fun deleteGoal(goalId: String)

    @Transaction
    suspend fun deleteGoalAndCheckIns(goalId: String) {
        deleteCheckInsForGoal(goalId)
        deleteGoal(goalId)
    }
}

@Database(entities = [AlarmEntity::class, AlarmSessionEntity::class, MorningGoalEntity::class, GoalCheckInEntity::class], version = 4, exportSchema = true)
abstract class HypeWakeDatabase : RoomDatabase() {
    abstract fun alarmDao(): AlarmDao
    abstract fun morningGoalDao(): MorningGoalDao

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
        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE alarm_sessions ADD COLUMN dismissedAtMillis INTEGER")
                db.execSQL("CREATE TABLE IF NOT EXISTS morning_goals (id TEXT NOT NULL, title TEXT NOT NULL, createdAtMillis INTEGER NOT NULL, active INTEGER NOT NULL, PRIMARY KEY(id))")
                db.execSQL("CREATE TABLE IF NOT EXISTS goal_check_ins (goalId TEXT NOT NULL, dateKey TEXT NOT NULL, completedAtMillis INTEGER NOT NULL, PRIMARY KEY(goalId, dateKey))")
            }
        }
        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE alarm_sessions ADD COLUMN audioStage TEXT NOT NULL DEFAULT 'VOICE_PENDING'")
                db.execSQL("ALTER TABLE alarm_sessions ADD COLUMN voiceFinishedAtMillis INTEGER")
            }
        }
        internal val MIGRATIONS = arrayOf(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
    }
}

class AlarmRepository(context: Context) {
    val dao: AlarmDao = HypeWakeDatabase.get(context).alarmDao()
    val alarms: Flow<List<AlarmEntity>> = dao.observeAlarms()
    val goalDao: MorningGoalDao = HypeWakeDatabase.get(context).morningGoalDao()
    val goals: Flow<List<MorningGoalEntity>> = goalDao.observeActiveGoals()
    val checkIns: Flow<List<GoalCheckInEntity>> = goalDao.observeCheckIns()
    val dismissedHistory: Flow<List<AlarmSessionEntity>> = dao.observeUserDismissedHistory()
}
