package com.hypewake.app.alarm

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer

object HypeMusicMedia {
    fun create(context: Context, track: HypeMusicTrack, usage: Int, looping: Boolean): MediaPlayer {
        val descriptor = context.resources.openRawResourceFd(track.audioResource)
            ?: throw IllegalArgumentException("Bundled Hype Music asset is missing: ${track.id}")
        val player = MediaPlayer()
        try {
            player.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(usage)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build(),
            )
            player.setDataSource(descriptor.fileDescriptor, descriptor.startOffset, descriptor.length)
            player.isLooping = looping
        } catch (failure: RuntimeException) {
            player.release()
            throw failure
        } finally {
            descriptor.close()
        }
        return player
    }
}
