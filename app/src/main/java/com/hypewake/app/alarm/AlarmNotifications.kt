package com.hypewake.app.alarm

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import androidx.core.app.NotificationCompat
import com.hypewake.app.R

object AlarmNotifications {
    const val ACTIVE_CHANNEL = "active_alarm_silent_v2"
    private const val FALLBACK_CHANNEL = "alarm_fallback_v1"
    private const val FALLBACK_SILENT_CHANNEL = "alarm_fallback_silent_v1"

    fun createChannels(context: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val manager = context.getSystemService(NotificationManager::class.java)
        val alarmAttributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        val active = NotificationChannel(ACTIVE_CHANNEL, "Alarm controls", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "Silent controls for an alarm already ringing"
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            setSound(null, null)
        }
        val fallback = NotificationChannel(FALLBACK_CHANNEL, "Alarm fallback alerts", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "Audible system notification fallback when Android blocks background audio service start"
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM), alarmAttributes)
        }
        val silentFallback = NotificationChannel(FALLBACK_SILENT_CHANNEL, "Silent alarm fallback alerts", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "Silent controls when alarm sound is disabled"
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            setSound(null, null)
        }
        manager.createNotificationChannels(listOf(active, fallback, silentFallback))
    }

    fun canUseFullScreenIntent(context: Context): Boolean =
        Build.VERSION.SDK_INT < 34 || context.getSystemService(NotificationManager::class.java).canUseFullScreenIntent()

    fun fallback(context: Context, session: AlarmSessionEntity) {
        val manager = context.getSystemService(NotificationManager::class.java)
        val alarmId = session.alarmId
        val activity = Intent(context, RingingActivity::class.java).apply {
            putExtra(AlarmScheduler.EXTRA_SESSION_ID, session.id)
            putExtra(AlarmScheduler.EXTRA_ALARM_ID, alarmId)
            putExtra("alarm_label", session.label)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val screen = PendingIntent.getActivity(
            context, session.id.hashCode(), activity,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val channel = if (AlarmPreferences.soundEnabled(context)) FALLBACK_CHANNEL else FALLBACK_SILENT_CHANNEL
        val builder = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_hypewake_monochrome)
            .setContentTitle("HypeWake alarm")
            .setContentText(session.label.ifBlank { "Your alarm is ringing" })
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setOngoing(true)
            .addAction(0, "Snooze", action(context, AlarmScheduler.ACTION_SNOOZE, session))
            .addAction(0, "Dismiss", action(context, AlarmScheduler.ACTION_DISMISS, session))
        if (canUseFullScreenIntent(context)) builder.setFullScreenIntent(screen, true)
        try {
            manager.notify(notificationId(session.id), builder.build())
        } catch (_: SecurityException) {
            // Android can block notification display when the user denied notifications.
        }
    }

    fun cancelFallback(context: Context, sessionId: String) {
        context.getSystemService(NotificationManager::class.java).cancel(notificationId(sessionId))
    }

    private fun action(context: Context, action: String, session: AlarmSessionEntity): PendingIntent {
        val intent = Intent(context, AlarmActionReceiver::class.java).apply {
            this.action = action
            data = android.net.Uri.parse("hypewake://fallback/$action/${session.id}")
            putExtra(AlarmScheduler.EXTRA_SESSION_ID, session.id)
            putExtra(AlarmScheduler.EXTRA_ALARM_ID, session.alarmId)
        }
        return PendingIntent.getBroadcast(
            context, (session.id + action).hashCode(), intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun notificationId(sessionId: String): Int = (sessionId.hashCode() and 0x3fffffff) + 20_000
}
