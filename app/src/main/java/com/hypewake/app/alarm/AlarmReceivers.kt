package com.hypewake.app.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import java.time.ZoneId

class AlarmFireReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getStringExtra(AlarmScheduler.EXTRA_ALARM_ID) ?: return
        val scheduledAt = intent.getLongExtra(AlarmScheduler.EXTRA_SCHEDULED_AT, -1L)
        val action = intent.action
        if (scheduledAt < 0L ||
            (action != AlarmScheduler.ACTION_FIRE && action != AlarmScheduler.ACTION_RECOVER_OCCURRENCE)
        ) return
        // Arm another recovery before database work can be interrupted by process death.
        AlarmScheduler.scheduleOccurrenceRecovery(context, id, scheduledAt)
        val pending = goAsync()
        val appContext = context.applicationContext
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val dao = HypeWakeDatabase.get(appContext).alarmDao()
                AlarmOperations.lock.withLock {
                    val claim = dao.claimOccurrence(id, scheduledAt, System.currentTimeMillis(), ZoneId.systemDefault().id)
                        ?: run {
                            AlarmScheduler.cancelOccurrenceRecovery(
                                appContext, AlarmSessionIds.forOccurrence(id, scheduledAt),
                            )
                            return@withLock
                        }
                    val updatedAlarm = claim.alarm
                    if (updatedAlarm?.enabled == true) {
                        updatedAlarm.nextTriggerAtMillis?.let { AlarmScheduler.schedule(appContext, updatedAlarm, it) }
                    }
                    // Existing RINGING sessions are resumed; the watchdog remains until dismissal.
                    AlarmRuntime.startRingingSafely(appContext, claim.session)
                }
            } finally {
                pending.finish()
            }
        }
    }
}

class AlarmRestoreReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        val appContext = context.applicationContext
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val dao = HypeWakeDatabase.get(appContext).alarmDao()
                AlarmOperations.lock.withLock {
                    val recalculate = intent.action in setOf(
                        Intent.ACTION_BOOT_COMPLETED,
                        Intent.ACTION_TIME_CHANGED,
                        Intent.ACTION_TIMEZONE_CHANGED,
                    )
                    AlarmRuntime.reconcile(appContext, dao, resumeRinging = true, recalculate = recalculate)
                }
            } finally {
                pending.finish()
            }
        }
    }
}

class AlarmActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val appContext = context.applicationContext
        val sessionId = intent.getStringExtra(AlarmScheduler.EXTRA_SESSION_ID) ?: return
        if (intent.action == AlarmScheduler.ACTION_DISMISS || intent.action == AlarmScheduler.ACTION_SNOOZE) {
            HypeMusicPreviewPlayer.stop()
            appContext.stopService(Intent(appContext, AlarmRingingService::class.java))
        }
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val dao = HypeWakeDatabase.get(appContext).alarmDao()
                AlarmOperations.lock.withLock {
                    when (intent.action) {
                        AlarmScheduler.ACTION_DISMISS -> {
                            if (dao.dismissSessionByUser(sessionId, System.currentTimeMillis()) == 1) {
                                AlarmScheduler.cancelOccurrenceRecovery(appContext, sessionId)
                                AlarmScheduler.cancelSnooze(appContext, sessionId)
                                AlarmNotifications.cancelFallback(appContext, sessionId)
                                dao.clearDismissedSnooze(sessionId)
                                val active = dao.activeSession()
                                if (active == null) appContext.stopService(Intent(appContext, AlarmRingingService::class.java))
                                else AlarmRuntime.startRingingSafely(appContext, active)
                            }
                        }
                        AlarmScheduler.ACTION_SNOOZE -> {
                            val at = System.currentTimeMillis() + AlarmPreferences.snoozeMinutes(appContext) * 60_000L
                            if (dao.markSnoozed(sessionId, at) != 1) return@withLock
                            AlarmScheduler.cancelOccurrenceRecovery(appContext, sessionId)
                            val session = dao.getSession(sessionId) ?: return@withLock
                            AlarmScheduler.scheduleSnooze(appContext, session)
                            AlarmNotifications.cancelFallback(appContext, sessionId)
                            val active = dao.activeSession()
                            if (active == null) appContext.stopService(Intent(appContext, AlarmRingingService::class.java))
                            else AlarmRuntime.startRingingSafely(appContext, active)
                        }
                        AlarmScheduler.ACTION_SNOOZE_FIRE -> {
                            val pendingSession = dao.getSession(sessionId) ?: return@withLock
                            if (dao.getAlarm(pendingSession.alarmId) == null) {
                                dao.dismissSession(sessionId)
                                AlarmScheduler.cancelOccurrenceRecovery(appContext, sessionId)
                                AlarmScheduler.cancelSnooze(appContext, sessionId)
                                AlarmNotifications.cancelFallback(appContext, sessionId)
                                return@withLock
                            }
                            if (dao.fireSnoozed(sessionId) != 1) return@withLock
                            val session = dao.getSession(sessionId) ?: return@withLock
                            AlarmScheduler.scheduleOccurrenceRecovery(appContext, session.alarmId, session.scheduledAtMillis)
                            AlarmRuntime.startRingingSafely(appContext, session)
                        }
                    }
                }
            } finally {
                pending.finish()
            }
        }
    }
}
