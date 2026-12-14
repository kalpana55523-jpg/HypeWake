package com.hypewake.app.alarm

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat

object AlarmRuntime {
    fun startRingingSafely(context: Context, session: AlarmSessionEntity) {
        val intent = Intent(context, AlarmRingingService::class.java)
            .putExtra(AlarmScheduler.EXTRA_SESSION_ID, session.id)
            .putExtra(AlarmScheduler.EXTRA_ALARM_ID, session.alarmId)
            .putExtra("alarm_label", session.label)
        try {
            ContextCompat.startForegroundService(context, intent)
        } catch (_: IllegalStateException) {
            AlarmNotifications.fallback(context, session)
        } catch (_: SecurityException) {
            AlarmNotifications.fallback(context, session)
        }
    }

    suspend fun reconcile(context: Context, dao: AlarmDao, resumeRinging: Boolean, recalculate: Boolean = false) {
        dao.orphanedActiveSessionIds().forEach { id ->
            dao.dismissSession(id)
            AlarmScheduler.cancelOccurrenceRecovery(context, id)
            AlarmScheduler.cancelSnooze(context, id)
            AlarmNotifications.cancelFallback(context, id)
            dao.clearDismissedSnooze(id)
        }
        AlarmScheduler.rescheduleAll(context, dao, recalculate)
        dao.ringingSessions().forEach { session ->
            AlarmScheduler.scheduleOccurrenceRecovery(context, session.alarmId, session.scheduledAtMillis)
        }
        if (resumeRinging) dao.activeSession()?.let { startRingingSafely(context, it) }
    }

    suspend fun afterAlarmMutation(context: Context, dao: AlarmDao, cancelledSessionIds: List<String>) {
        cancelledSessionIds.forEach { id ->
            AlarmScheduler.cancelOccurrenceRecovery(context, id)
            AlarmScheduler.cancelSnooze(context, id)
            AlarmNotifications.cancelFallback(context, id)
            dao.clearDismissedSnooze(id)
        }
        val active = dao.activeSession()
        if (active == null) context.stopService(Intent(context, AlarmRingingService::class.java))
        else startRingingSafely(context, active)
    }
}
