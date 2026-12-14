package com.hypewake.app.alarm

import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import java.io.IOException
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import android.content.pm.ServiceInfo

class AlarmRingingService : Service() {
    private var ringtone: Ringtone? = null
    private var legacyPlayer: MediaPlayer? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private val legacyRingtoneRepeater = object : Runnable {
        override fun run() {
            val current = ringtone ?: return
            if (!current.isPlaying) current.play()
            mainHandler.postDelayed(this, LEGACY_RINGTONE_POLL_MILLIS)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val sessionId = intent?.getStringExtra(AlarmScheduler.EXTRA_SESSION_ID) ?: run {
            stopSelf(startId)
            return START_NOT_STICKY
        }
        val alarmId = intent.getStringExtra(AlarmScheduler.EXTRA_ALARM_ID).orEmpty()
        val label = intent.getStringExtra("alarm_label").orEmpty()
        AlarmDisplayState.show(
            AlarmSessionEntity(sessionId, alarmId, 0L, "RINGING", System.currentTimeMillis(), label),
        )
        val activityIntent = Intent(this, RingingActivity::class.java).apply {
            putExtra(AlarmScheduler.EXTRA_SESSION_ID, sessionId)
            putExtra(AlarmScheduler.EXTRA_ALARM_ID, alarmId)
            putExtra("alarm_label", label)
            this.flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val screen = PendingIntent.getActivity(
            this, sessionId.hashCode(), activityIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(this, AlarmNotifications.ACTIVE_CHANNEL)
            .setSmallIcon(com.hypewake.app.R.drawable.ic_hypewake_monochrome)
            .setContentTitle("HypeWake alarm")
            .setContentText(label.ifBlank { "Your alarm is ringing" })
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setOngoing(true)
            .setFullScreenIntent(screen.takeIf { AlarmNotifications.canUseFullScreenIntent(this) }, true)
            .addAction(0, "Snooze", actionPending(AlarmScheduler.ACTION_SNOOZE, sessionId, alarmId))
            .addAction(0, "Dismiss", actionPending(AlarmScheduler.ACTION_DISMISS, sessionId, alarmId))
            .build()
        try {
            ServiceCompat.startForeground(
                this, 4101, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK,
            )
        } catch (_: IllegalStateException) {
            AlarmNotifications.fallback(this, AlarmSessionEntity(sessionId, alarmId, 0L, "RINGING", System.currentTimeMillis(), label))
            stopSelf(startId)
            return START_NOT_STICKY
        } catch (_: SecurityException) {
            AlarmNotifications.fallback(this, AlarmSessionEntity(sessionId, alarmId, 0L, "RINGING", System.currentTimeMillis(), label))
            stopSelf(startId)
            return START_NOT_STICKY
        }

        AlarmNotifications.cancelFallback(this, sessionId)

        if (ringtone == null && legacyPlayer == null && AlarmPreferences.soundEnabled(this)) {
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            if (uri != null && android.os.Build.VERSION.SDK_INT < 28) {
                startLegacyLoop(uri)
            } else {
                ringtone = uri?.let { RingtoneManager.getRingtone(this, it) }?.apply {
                    audioAttributes = alarmAudioAttributes()
                    isLooping = true
                    play()
                }
            }
        }
        return START_NOT_STICKY
    }

    /** MediaPlayer looping is available on API 26–27 and does not override device volume. */
    private fun startLegacyLoop(uri: android.net.Uri) {
        val player = MediaPlayer()
        try {
            player.setAudioAttributes(alarmAudioAttributes())
            player.isLooping = true
            player.setDataSource(this, uri)
            player.setOnPreparedListener { it.start() }
            player.setOnErrorListener { failedPlayer, _, _ ->
                if (legacyPlayer === failedPlayer) {
                    legacyPlayer = null
                    failedPlayer.release()
                    playRingtoneFallback(uri)
                }
                true
            }
            legacyPlayer = player
            player.prepareAsync()
        } catch (_: IOException) {
            player.release()
            playRingtoneFallback(uri)
        } catch (_: IllegalArgumentException) {
            player.release()
            playRingtoneFallback(uri)
        } catch (_: IllegalStateException) {
            player.release()
            playRingtoneFallback(uri)
        } catch (_: SecurityException) {
            player.release()
            playRingtoneFallback(uri)
        }
    }

    private fun playRingtoneFallback(uri: android.net.Uri) {
        ringtone = RingtoneManager.getRingtone(this, uri)?.apply {
            audioAttributes = alarmAudioAttributes()
            play()
        }
        if (android.os.Build.VERSION.SDK_INT < 28 && ringtone != null) {
            mainHandler.removeCallbacks(legacyRingtoneRepeater)
            mainHandler.postDelayed(legacyRingtoneRepeater, LEGACY_RINGTONE_POLL_MILLIS)
        }
    }

    private fun alarmAudioAttributes(): AudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ALARM)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
        .build()

    private fun actionPending(action: String, sessionId: String, alarmId: String): PendingIntent {
        val intent = Intent(this, AlarmActionReceiver::class.java).apply {
            this.action = action
            data = android.net.Uri.parse("hypewake://action/$action/$sessionId")
            putExtra(AlarmScheduler.EXTRA_SESSION_ID, sessionId)
            putExtra(AlarmScheduler.EXTRA_ALARM_ID, alarmId)
        }
        return PendingIntent.getBroadcast(
            this, (sessionId + action).hashCode(), intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    override fun onDestroy() {
        mainHandler.removeCallbacks(legacyRingtoneRepeater)
        ringtone?.stop()
        ringtone = null
        legacyPlayer?.setOnPreparedListener(null)
        legacyPlayer?.setOnErrorListener(null)
        legacyPlayer?.release()
        legacyPlayer = null
        AlarmDisplayState.clear()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private companion object {
        const val LEGACY_RINGTONE_POLL_MILLIS = 1_000L
    }
}
