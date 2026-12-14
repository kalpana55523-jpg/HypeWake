package com.hypewake.app.alarm

import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import android.content.pm.ServiceInfo
import com.hypewake.app.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.Locale

class AlarmRingingService : Service() {
    private var ringtone: Ringtone? = null
    private var legacyPlayer: MediaPlayer? = null
    private var hypePlayer: MediaPlayer? = null
    private var speech: TextToSpeech? = null
    private var activeSessionId: String? = null
    private lateinit var audioFocus: AlarmAudioFocus
    private val mainHandler = Handler(Looper.getMainLooper())
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var pendingMusicStart: Runnable? = null
    private val legacyRingtoneRepeater = object : Runnable {
        override fun run() {
            val current = ringtone ?: return
            if (!current.isPlaying) current.play()
            mainHandler.postDelayed(this, LEGACY_RINGTONE_POLL_MILLIS)
        }
    }

    override fun onCreate() {
        super.onCreate()
        audioFocus = AlarmAudioFocus(this) { change ->
            mainHandler.post {
                if (change == AudioManager.AUDIOFOCUS_GAIN) {
                    runCatching { if (hypePlayer?.isPlaying == false) hypePlayer?.start() }
                } else if (change < AudioManager.AUDIOFOCUS_GAIN) {
                    runCatching { hypePlayer?.pause() }
                    speech?.stop()
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val sessionId = intent?.getStringExtra(AlarmScheduler.EXTRA_SESSION_ID) ?: run {
            stopSelf(startId)
            return START_NOT_STICKY
        }
        if (activeSessionId == sessionId) return START_NOT_STICKY

        // The service owns one alarm audio sequence at a time; release a previous owner before switching.
        stopPlaybackResources()
        activeSessionId = sessionId
        HypeMusicPreviewPlayer.stop()
        val alarmId = intent.getStringExtra(AlarmScheduler.EXTRA_ALARM_ID).orEmpty()
        val label = intent.getStringExtra("alarm_label").orEmpty()
        val display = AlarmSessionEntity(sessionId, alarmId, 0L, "RINGING", System.currentTimeMillis(), label)
        AlarmDisplayState.show(display)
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
            .setSmallIcon(R.drawable.ic_hypewake_monochrome)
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
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        } catch (_: IllegalStateException) {
            AlarmNotifications.fallback(this, display)
            stopSelf(startId)
            return START_NOT_STICKY
        } catch (_: SecurityException) {
            AlarmNotifications.fallback(this, display)
            stopSelf(startId)
            return START_NOT_STICKY
        }
        AlarmNotifications.cancelFallback(this, sessionId)

        serviceScope.launch {
            val dao = HypeWakeDatabase.get(this@AlarmRingingService).alarmDao()
            val session = dao.getSession(sessionId)
            if (session == null || session.state != "RINGING" || activeSessionId != sessionId) {
                if (activeSessionId == sessionId) stopSelf(startId)
                return@launch
            }
            AlarmDisplayState.show(session)
            resumeSequence(dao, session)
        }
        return START_NOT_STICKY
    }

    private suspend fun resumeSequence(dao: AlarmDao, session: AlarmSessionEntity) {
        when (session.audioStage) {
            AlarmAudioPolicy.VOICE_PENDING -> {
                if (dao.transitionAudioStage(
                        session.id, AlarmAudioPolicy.VOICE_PENDING, AlarmAudioPolicy.VOICE_PLAYING, null,
                    ) == 1
                ) startMotivationalVoice(session)
            }
            AlarmAudioPolicy.VOICE_PLAYING -> {
                // A process may have died after voice start. Never replay the phrase; restart its delay safely.
                val checkpoint = AlarmAudioPolicy.recoverInterruptedVoice(session.audioStage, System.currentTimeMillis())
                    ?: return
                if (dao.transitionAudioStage(session.id, session.audioStage, checkpoint.stage, checkpoint.voiceFinishedAtMillis) == 1) {
                    scheduleMusic(session.id, checkpoint.voiceFinishedAtMillis!!)
                }
            }
            AlarmAudioPolicy.MUSIC_WAITING -> session.voiceFinishedAtMillis?.let { scheduleMusic(session.id, it) }
                ?: startFallback(dao, session, AlarmAudioPolicy.MUSIC_WAITING)
            AlarmAudioPolicy.MUSIC_PLAYING -> startHypeMusic(dao, session, alreadyClaimed = true)
            AlarmAudioPolicy.RINGTONE_FALLBACK -> startDefaultRingtone(session)
            else -> Unit
        }
    }

    private fun startMotivationalVoice(session: AlarmSessionEntity) {
        if (!audioFocus.request(AudioAttributes.CONTENT_TYPE_SPEECH)) {
            audioFocus.abandon()
            serviceScope.launch {
                val fallbackEnabled = AlarmPreferences.soundEnabled(this@AlarmRingingService)
                HypeWakeDatabase.get(this@AlarmRingingService).alarmDao().transitionAudioStage(
                    session.id,
                    AlarmAudioPolicy.VOICE_PLAYING,
                    if (fallbackEnabled) AlarmAudioPolicy.RINGTONE_FALLBACK else AlarmAudioPolicy.FINISHED,
                    null,
                )
                if (fallbackEnabled) startDefaultRingtone(session)
            }
            return
        }
        lateinit var engine: TextToSpeech
        engine = TextToSpeech(this) { status ->
            if (activeSessionId != session.id) {
                engine.shutdown()
                return@TextToSpeech
            }
            if (status != TextToSpeech.SUCCESS) {
                engine.shutdown()
                voiceUnavailable(session)
                return@TextToSpeech
            }
            val localVoices = engine.voices.orEmpty().filter(::isInstalledOfflineVoice)
            val selected = OfflineVoiceSelection.select(localVoices.map(::voiceCandidate))
            val selectedVoice = selected?.let { candidate -> localVoices.firstOrNull { it.name == candidate.name } }
            if (selectedVoice == null || engine.setVoice(selectedVoice) != TextToSpeech.SUCCESS) {
                engine.shutdown()
                voiceUnavailable(session)
                return@TextToSpeech
            }
            engine.setAudioAttributes(alarmAudioAttributes(AudioAttributes.CONTENT_TYPE_SPEECH))
            engine.setSpeechRate(1.08f)
            engine.setPitch(0.94f)
            engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) = Unit
                override fun onDone(utteranceId: String?) {
                    mainHandler.post { voiceFinished(session.id) }
                }
                @Deprecated("Deprecated by Android")
                override fun onError(utteranceId: String?) {
                    mainHandler.post { voiceUnavailable(session) }
                }
                override fun onError(utteranceId: String?, errorCode: Int) {
                    mainHandler.post { voiceUnavailable(session) }
                }
                override fun onStop(utteranceId: String?, interrupted: Boolean) {
                    if (interrupted) mainHandler.post { voiceUnavailable(session) }
                }
            })
            speech = engine
            if (engine.speak(MOTIVATIONAL_MESSAGE, TextToSpeech.QUEUE_FLUSH, Bundle(), VOICE_UTTERANCE_ID) == TextToSpeech.ERROR) {
                voiceUnavailable(session)
            }
        }
        speech = engine
    }

    private fun isInstalledOfflineVoice(voice: Voice): Boolean =
        !voice.isNetworkConnectionRequired && voice.features.none { it.contains("notInstalled", ignoreCase = true) }

    private fun voiceCandidate(voice: Voice) = OfflineVoiceCandidate(
        name = voice.name,
        language = voice.locale.language,
        requiresNetwork = voice.isNetworkConnectionRequired,
        installed = isInstalledOfflineVoice(voice),
        features = voice.features,
    )

    private fun voiceFinished(sessionId: String) {
        if (activeSessionId != sessionId) return
        releaseSpeech()
        audioFocus.abandon()
        serviceScope.launch {
            val dao = HypeWakeDatabase.get(this@AlarmRingingService).alarmDao()
            val finishedAt = System.currentTimeMillis()
            if (dao.transitionAudioStage(
                    sessionId, AlarmAudioPolicy.VOICE_PLAYING, AlarmAudioPolicy.MUSIC_WAITING, finishedAt,
                ) == 1
            ) scheduleMusic(sessionId, finishedAt)
        }
    }

    private fun voiceUnavailable(session: AlarmSessionEntity) {
        if (activeSessionId != session.id) return
        releaseSpeech()
        audioFocus.abandon()
        serviceScope.launch {
            val dao = HypeWakeDatabase.get(this@AlarmRingingService).alarmDao()
            val finishedAt = System.currentTimeMillis()
            if (dao.transitionAudioStage(
                    session.id, AlarmAudioPolicy.VOICE_PLAYING, AlarmAudioPolicy.MUSIC_WAITING, finishedAt,
                ) == 1
            ) {
                if (AlarmPreferences.soundEnabled(this@AlarmRingingService)) startDefaultRingtone(session)
                scheduleMusic(session.id, finishedAt)
            }
        }
    }

    private fun scheduleMusic(sessionId: String, voiceFinishedAt: Long) {
        if (activeSessionId != sessionId) return
        pendingMusicStart?.let(mainHandler::removeCallbacks)
        val delay = AlarmAudioPolicy.remainingMusicDelay(voiceFinishedAt, System.currentTimeMillis())
        val task = Runnable {
            serviceScope.launch {
                if (activeSessionId != sessionId) return@launch
                val dao = HypeWakeDatabase.get(this@AlarmRingingService).alarmDao()
                val session = dao.getSession(sessionId) ?: return@launch
                if (AlarmAudioPolicy.mayStartMusic(session.state, session.audioStage)) startHypeMusic(dao, session)
            }
        }
        pendingMusicStart = task
        mainHandler.postDelayed(task, delay)
    }

    private suspend fun startHypeMusic(dao: AlarmDao, session: AlarmSessionEntity, alreadyClaimed: Boolean = false) {
        if (session.state != "RINGING" || activeSessionId != session.id) return
        val track = HypeMusicCatalog.find(AlarmPreferences.selectedHypeMusicId(this))
        if (track == null) {
            startFallback(dao, session, if (alreadyClaimed) AlarmAudioPolicy.MUSIC_PLAYING else AlarmAudioPolicy.MUSIC_WAITING)
            return
        }
        if (!audioFocus.request(AudioAttributes.CONTENT_TYPE_MUSIC)) {
            if (!alreadyClaimed) {
                dao.transitionAudioStage(session.id, AlarmAudioPolicy.MUSIC_WAITING, AlarmAudioPolicy.FINISHED, session.voiceFinishedAtMillis)
            }
            return
        }
        if (!alreadyClaimed && dao.transitionAudioStage(
                session.id, AlarmAudioPolicy.MUSIC_WAITING, AlarmAudioPolicy.MUSIC_PLAYING, session.voiceFinishedAtMillis,
            ) != 1
        ) {
            audioFocus.abandon()
            return
        }
        stopRingtone()
        releaseSpeech()
        try {
            val player = HypeMusicMedia.create(this, track, AudioAttributes.USAGE_ALARM, looping = true)
            player.setOnPreparedListener { prepared ->
                if (activeSessionId == session.id && hypePlayer === prepared) prepared.start()
                else prepared.release()
            }
            player.setOnErrorListener { _, _, _ ->
                serviceScope.launch { startFallback(dao, session, AlarmAudioPolicy.MUSIC_PLAYING) }
                true
            }
            hypePlayer = player
            player.prepareAsync()
        } catch (_: RuntimeException) {
            startFallback(dao, session, AlarmAudioPolicy.MUSIC_PLAYING)
        }
    }

    private suspend fun startFallback(dao: AlarmDao, session: AlarmSessionEntity, expectedStage: String) {
        stopHypeMusic()
        audioFocus.abandon()
        val shouldRing = AlarmPreferences.soundEnabled(this)
        val nextStage = if (shouldRing) AlarmAudioPolicy.RINGTONE_FALLBACK else AlarmAudioPolicy.FINISHED
        if (dao.transitionAudioStage(session.id, expectedStage, nextStage, session.voiceFinishedAtMillis) != 1) return
        if (shouldRing && activeSessionId == session.id) startDefaultRingtone(session)
    }

    private fun startDefaultRingtone(session: AlarmSessionEntity) {
        if (activeSessionId != session.id || !AlarmPreferences.soundEnabled(this)) return
        val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            ?: return
        if (!audioFocus.request(AudioAttributes.CONTENT_TYPE_SONIFICATION)) {
            audioFocus.abandon()
            return
        }
        if (android.os.Build.VERSION.SDK_INT < 28) startLegacyLoop(uri)
        else ringtone = RingtoneManager.getRingtone(this, uri)?.apply {
            audioAttributes = alarmAudioAttributes(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            isLooping = true
            play()
        }
        if (ringtone == null && android.os.Build.VERSION.SDK_INT >= 28) audioFocus.abandon()
    }

    private fun startLegacyLoop(uri: android.net.Uri) {
        val player = MediaPlayer()
        try {
            player.setAudioAttributes(alarmAudioAttributes(AudioAttributes.CONTENT_TYPE_SONIFICATION))
            player.isLooping = true
            player.setDataSource(this, uri)
            player.setOnPreparedListener { if (activeSessionId != null) it.start() else it.release() }
            player.setOnErrorListener { failed, _, _ ->
                if (legacyPlayer === failed) {
                    legacyPlayer = null
                    failed.release()
                    playRingtoneFallback(uri)
                }
                true
            }
            legacyPlayer = player
            player.prepareAsync()
        } catch (_: RuntimeException) {
            player.release()
            playRingtoneFallback(uri)
        }
    }

    private fun playRingtoneFallback(uri: android.net.Uri) {
        ringtone = RingtoneManager.getRingtone(this, uri)?.apply {
            audioAttributes = alarmAudioAttributes(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            play()
        }
        if (android.os.Build.VERSION.SDK_INT < 28 && ringtone != null) {
            mainHandler.removeCallbacks(legacyRingtoneRepeater)
            mainHandler.postDelayed(legacyRingtoneRepeater, LEGACY_RINGTONE_POLL_MILLIS)
        }
    }

    private fun alarmAudioAttributes(contentType: Int) = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ALARM)
        .setContentType(contentType)
        .build()

    private fun releaseSpeech() {
        speech?.setOnUtteranceProgressListener(null)
        runCatching { speech?.stop() }
        speech?.shutdown()
        speech = null
    }

    private fun stopRingtone() {
        mainHandler.removeCallbacks(legacyRingtoneRepeater)
        ringtone?.stop()
        ringtone = null
        legacyPlayer?.setOnPreparedListener(null)
        legacyPlayer?.setOnErrorListener(null)
        runCatching { legacyPlayer?.stop() }
        legacyPlayer?.release()
        legacyPlayer = null
    }

    private fun stopHypeMusic() {
        hypePlayer?.setOnErrorListener(null)
        hypePlayer?.setOnPreparedListener(null)
        runCatching { hypePlayer?.stop() }
        hypePlayer?.release()
        hypePlayer = null
    }

    private fun stopPlaybackResources() {
        pendingMusicStart?.let(mainHandler::removeCallbacks)
        pendingMusicStart = null
        releaseSpeech()
        stopRingtone()
        stopHypeMusic()
        if (::audioFocus.isInitialized) audioFocus.abandon()
    }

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
        activeSessionId = null
        stopPlaybackResources()
        HypeMusicPreviewPlayer.stop()
        serviceScope.cancel()
        AlarmDisplayState.clear()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val MOTIVATIONAL_MESSAGE = "You can do it... Yeahhhhhhh!"
        private const val VOICE_UTTERANCE_ID = "hypewake-motivational-alarm"
        private const val NOTIFICATION_ID = 4101
        private const val LEGACY_RINGTONE_POLL_MILLIS = 1_000L
    }
}
