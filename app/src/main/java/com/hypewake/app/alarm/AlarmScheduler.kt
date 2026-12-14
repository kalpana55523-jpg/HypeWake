package com.hypewake.app.alarm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.hypewake.app.MainActivity
import android.net.Uri
import android.os.Build
import java.time.ZoneId

object AlarmScheduler {
    const val EXTRA_ALARM_ID = "alarm_id"
    const val EXTRA_SESSION_ID = "session_id"
    const val EXTRA_SCHEDULED_AT = "scheduled_at"
    const val ACTION_FIRE = "com.hypewake.app.action.FIRE_ALARM"
    const val ACTION_RECOVER_OCCURRENCE = "com.hypewake.app.action.RECOVER_OCCURRENCE"
    const val ACTION_SNOOZE_FIRE = "com.hypewake.app.action.FIRE_SNOOZE"
    const val ACTION_DISMISS = "com.hypewake.app.action.DISMISS_ALARM"
    const val ACTION_SNOOZE = "com.hypewake.app.action.SNOOZE_ALARM"
    private const val RECOVERY_RETRY_INTERVAL_MILLIS = 15 * 60 * 1000L

    /** Keep a durable, inexact watchdog armed while this occurrence remains RINGING. */
    fun scheduleOccurrenceRecovery(context: Context, alarmId: String, scheduledAtMillis: Long) {
        val sessionId = AlarmSessionIds.forOccurrence(alarmId, scheduledAtMillis)
        val intent = Intent(context, AlarmFireReceiver::class.java).apply {
            action = ACTION_RECOVER_OCCURRENCE
            data = Uri.parse("hypewake://recover/$sessionId")
            putExtra(EXTRA_ALARM_ID, alarmId)
            putExtra(EXTRA_SCHEDULED_AT, scheduledAtMillis)
        }
        val pending = PendingIntent.getBroadcast(
            context, sessionId.hashCode(), intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        context.getSystemService(AlarmManager::class.java).setAndAllowWhileIdle(
            AlarmManager.RTC_WAKEUP,
            System.currentTimeMillis() + RECOVERY_RETRY_INTERVAL_MILLIS,
            pending,
        )
    }

    fun cancelOccurrenceRecovery(context: Context, sessionId: String) {
        val intent = Intent(context, AlarmFireReceiver::class.java).apply {
            action = ACTION_RECOVER_OCCURRENCE
            data = Uri.parse("hypewake://recover/$sessionId")
        }
        PendingIntent.getBroadcast(
            context, sessionId.hashCode(), intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
        )?.let { context.getSystemService(AlarmManager::class.java).cancel(it); it.cancel() }
    }

    fun snoozePendingIntent(context: Context, sessionId: String): PendingIntent {
        val intent = Intent(context, AlarmActionReceiver::class.java).apply {
            action = ACTION_SNOOZE_FIRE
            data = Uri.parse("hypewake://snooze/$sessionId")
            putExtra(EXTRA_SESSION_ID, sessionId)
        }
        return PendingIntent.getBroadcast(
            context, sessionId.hashCode(), intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    fun scheduleSnooze(context: Context, session: AlarmSessionEntity) {
        val atMillis = session.snoozeAtMillis ?: return
        val manager = context.getSystemService(AlarmManager::class.java)
        val pending = snoozePendingIntent(context, session.id)
        if (canScheduleExact(context)) {
            manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMillis, pending)
        } else {
            manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMillis, pending)
        }
    }

    fun cancelSnooze(context: Context, sessionId: String) {
        val intent = Intent(context, AlarmActionReceiver::class.java).apply {
            action = ACTION_SNOOZE_FIRE
            data = Uri.parse("hypewake://snooze/$sessionId")
        }
        PendingIntent.getBroadcast(
            context, sessionId.hashCode(), intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
        )?.let { context.getSystemService(AlarmManager::class.java).cancel(it); it.cancel() }
    }

    fun canScheduleExact(context: Context): Boolean {
        val manager = context.getSystemService(AlarmManager::class.java)
        return Build.VERSION.SDK_INT < 31 || manager.canScheduleExactAlarms()
    }

    fun schedule(context: Context, alarm: AlarmEntity, atMillis: Long) {
        val manager = context.getSystemService(AlarmManager::class.java)
        val intent = Intent(context, AlarmFireReceiver::class.java).apply {
            action = ACTION_FIRE
            data = Uri.parse("hypewake://alarm/${alarm.id}")
            putExtra(EXTRA_ALARM_ID, alarm.id)
            putExtra(EXTRA_SCHEDULED_AT, atMillis)
        }
        val pending = PendingIntent.getBroadcast(
            context, alarm.id.hashCode(), intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        if (canScheduleExact(context)) {
            val showIntent = PendingIntent.getActivity(
                context, 0, context.packageManager.getLaunchIntentForPackage(context.packageName) ?: Intent(context, MainActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            manager.setAlarmClock(AlarmManager.AlarmClockInfo(atMillis, showIntent), pending)
        } else {
            // Android does not permit exact delivery without special access; retain an inexact alarm.
            manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMillis, pending)
        }
    }

    fun cancel(context: Context, alarmId: String) {
        val intent = Intent(context, AlarmFireReceiver::class.java).apply {
            action = ACTION_FIRE
            data = Uri.parse("hypewake://alarm/$alarmId")
        }
        PendingIntent.getBroadcast(
            context, alarmId.hashCode(), intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
        )?.let { context.getSystemService(AlarmManager::class.java).cancel(it); it.cancel() }
    }

    suspend fun rescheduleAll(context: Context, dao: AlarmDao, recalculate: Boolean) {
        val now = System.currentTimeMillis()
        val zone = ZoneId.systemDefault()
        val all = dao.allAlarms()
        all.filterNot { it.enabled }.forEach { cancel(context, it.id) }
        all.filter { it.enabled }.forEach { alarm ->
            val nextAt = AlarmSchedulePolicy.nextAt(alarm, now, zone, recalculate)
            if (nextAt != alarm.nextTriggerAtMillis) dao.saveAlarm(alarm.copy(nextTriggerAtMillis = nextAt))
            schedule(context, alarm, nextAt)
        }
        dao.snoozedSessions().forEach { session ->
            if (session.snoozeAtMillis != null) scheduleSnooze(context, session)
        }
        dao.dismissedSnoozeIds().forEach { id ->
            cancelSnooze(context, id)
            dao.clearDismissedSnooze(id)
        }
        dao.dismissedSessionIds().forEach { id ->
            cancelOccurrenceRecovery(context, id)
            AlarmNotifications.cancelFallback(context, id)
        }
        dao.deleteOldDismissedSessions(now - 90L * 24 * 60 * 60 * 1000)
    }
}
