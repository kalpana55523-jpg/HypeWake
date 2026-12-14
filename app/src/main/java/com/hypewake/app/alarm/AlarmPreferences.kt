package com.hypewake.app.alarm

import android.content.Context

/** Device-local preferences used by the alarm service and controls. */
object AlarmPreferences {
    private const val FILE = "hypewake_alarm_preferences"
    private const val KEY_SOUND_ENABLED = "sound_enabled"
    private const val KEY_SNOOZE_MINUTES = "snooze_minutes"
    private const val KEY_HYPE_MUSIC_ID = "hype_music_id"
    private val allowedSnoozeMinutes = setOf(5, 10, 15, 20)

    fun soundEnabled(context: Context): Boolean = preferences(context).getBoolean(KEY_SOUND_ENABLED, true)

    fun setSoundEnabled(context: Context, enabled: Boolean) {
        preferences(context).edit().putBoolean(KEY_SOUND_ENABLED, enabled).apply()
    }

    fun snoozeMinutes(context: Context): Int = preferences(context).getInt(KEY_SNOOZE_MINUTES, 10)
        .takeIf { it in allowedSnoozeMinutes } ?: 10

    fun setSnoozeMinutes(context: Context, minutes: Int) {
        require(minutes in allowedSnoozeMinutes)
        preferences(context).edit().putInt(KEY_SNOOZE_MINUTES, minutes).apply()
    }

    fun selectedHypeMusicId(context: Context): String = preferences(context)
        .getString(KEY_HYPE_MUSIC_ID, HypeMusicCatalog.DEFAULT_TRACK_ID)
        ?: HypeMusicCatalog.DEFAULT_TRACK_ID

    fun selectHypeMusic(context: Context, trackId: String) {
        require(HypeMusicCatalog.find(trackId) != null)
        preferences(context).edit().putString(KEY_HYPE_MUSIC_ID, trackId).apply()
    }

    private fun preferences(context: Context) =
        context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
}
