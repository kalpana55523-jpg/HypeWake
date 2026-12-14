package com.hypewake.app.alarm

import com.hypewake.app.R

data class HypeMusicTrack(
    val id: String,
    val title: String,
    val style: String,
    val durationMillis: Long,
    val audioResource: Int,
    val artworkVariant: Int,
)

object HypeMusicCatalog {
    const val DEFAULT_TRACK_ID = "hype_spark"

    val tracks = listOf(
        HypeMusicTrack("hype_spark", "Neon Kickstart", "Bright funk · 112 BPM", 25_714L, R.raw.hype_spark, 0),
        HypeMusicTrack("purple_sunrise", "Purple Sunrise", "Smooth funk · 118 BPM", 24_407L, R.raw.purple_sunrise, 1),
        HypeMusicTrack("orange_circuit", "Orange Circuit", "Upbeat funk · 124 BPM", 23_226L, R.raw.orange_circuit, 2),
    )

    fun find(trackId: String?): HypeMusicTrack? = tracks.firstOrNull { it.id == trackId }
}

data class OfflineVoiceCandidate(
    val name: String,
    val language: String,
    val requiresNetwork: Boolean,
    val installed: Boolean,
    val features: Set<String> = emptySet(),
)

object OfflineVoiceSelection {
    fun select(candidates: List<OfflineVoiceCandidate>): OfflineVoiceCandidate? {
        val offlineEnglish = candidates.filter {
            it.language.equals("en", ignoreCase = true) && !it.requiresNetwork && it.installed
        }
        return offlineEnglish.firstOrNull(::isMaleLabeled) ?: offlineEnglish.firstOrNull()
    }

    fun isMaleLabeled(candidate: OfflineVoiceCandidate): Boolean {
        val label = (candidate.name + " " + candidate.features.joinToString(" ")).lowercase()
        return Regex("(^|[^a-z])male([^a-z]|$)|male[_-]\\d").containsMatchIn(label) &&
            !Regex("(^|[^a-z])female([^a-z]|$)").containsMatchIn(label)
    }
}

data class AudioCheckpoint(val stage: String, val voiceFinishedAtMillis: Long?)

object AlarmAudioPolicy {
    const val VOICE_PENDING = "VOICE_PENDING"
    const val VOICE_PLAYING = "VOICE_PLAYING"
    const val MUSIC_WAITING = "MUSIC_WAITING"
    const val MUSIC_PLAYING = "MUSIC_PLAYING"
    const val RINGTONE_FALLBACK = "RINGTONE_FALLBACK"
    const val FINISHED = "FINISHED"
    const val MUSIC_DELAY_MILLIS = 10_000L

    fun shouldSpeak(stage: String): Boolean = stage == VOICE_PENDING

    fun remainingMusicDelay(voiceFinishedAtMillis: Long, nowMillis: Long): Long =
        (voiceFinishedAtMillis + MUSIC_DELAY_MILLIS - nowMillis).coerceAtLeast(0L)

    fun mayStartMusic(sessionState: String, stage: String): Boolean =
        sessionState == "RINGING" && stage == MUSIC_WAITING

    /** An interrupted voice is never replayed; recovery starts the delay from this checkpoint. */
    fun recoverInterruptedVoice(stage: String, nowMillis: Long): AudioCheckpoint? =
        if (stage == VOICE_PLAYING) AudioCheckpoint(MUSIC_WAITING, nowMillis) else null

    fun formatDuration(durationMillis: Long): String {
        val totalSeconds = (durationMillis / 1000L).toInt()
        return "%d:%02d".format(totalSeconds / 60, totalSeconds % 60)
    }
}
