package com.hypewake.app.alarm

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer

/** A single local preview player. Alarm service start and alarm actions always stop it. */
object HypeMusicPreviewPlayer {
    private var player: MediaPlayer? = null
    private var playingTrackId: String? = null
    private var focus: AlarmAudioFocus? = null
    private var completion: (() -> Unit)? = null

    val activeTrackId: String? get() = playingTrackId

    fun play(context: Context, track: HypeMusicTrack, onFinished: () -> Unit = {}): Boolean {
        stop()
        val audioFocus = AlarmAudioFocus(context) { change ->
            if (change < AudioManager.AUDIOFOCUS_GAIN) stop(notify = true)
        }
        if (!audioFocus.request(AudioAttributes.CONTENT_TYPE_MUSIC, AudioAttributes.USAGE_MEDIA)) {
            audioFocus.abandon()
            return false
        }
        return try {
            val mediaPlayer = HypeMusicMedia.create(context.applicationContext, track, android.media.AudioAttributes.USAGE_MEDIA, looping = false)
            player = mediaPlayer
            playingTrackId = track.id
            focus = audioFocus
            completion = onFinished
            mediaPlayer.setOnPreparedListener { prepared ->
                if (player === prepared) prepared.start() else prepared.release()
            }
            mediaPlayer.setOnCompletionListener { stop(notify = true) }
            mediaPlayer.setOnErrorListener { _, _, _ -> stop(notify = true); true }
            mediaPlayer.prepareAsync()
            true
        } catch (_: RuntimeException) {
            audioFocus.abandon()
            stop()
            false
        }
    }

    fun stop() = stop(notify = false)

    private fun stop(notify: Boolean) {
        val current = player
        player = null
        playingTrackId = null
        current?.setOnCompletionListener(null)
        current?.setOnErrorListener(null)
        runCatching { current?.stop() }
        current?.release()
        focus?.abandon()
        focus = null
        val callback = completion
        completion = null
        if (notify) callback?.invoke()
    }
}
