package com.hypewake.app.alarm

import android.content.Context
import android.media.AudioAttributes
import android.content.res.Resources
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AlarmPreferencesTest {
    @Test fun soundAndSnoozeSettingsPersistOnDevice() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences("hypewake_alarm_preferences", Context.MODE_PRIVATE).edit().clear().commit()
        assertTrue(AlarmPreferences.soundEnabled(context))
        assertEquals(10, AlarmPreferences.snoozeMinutes(context))
        assertEquals(HypeMusicCatalog.DEFAULT_TRACK_ID, AlarmPreferences.selectedHypeMusicId(context))

        AlarmPreferences.setSoundEnabled(context, false)
        AlarmPreferences.setSnoozeMinutes(context, 15)
        AlarmPreferences.selectHypeMusic(context, "purple_sunrise")

        assertFalse(AlarmPreferences.soundEnabled(context))
        assertEquals(15, AlarmPreferences.snoozeMinutes(context))
        assertEquals("purple_sunrise", AlarmPreferences.selectedHypeMusicId(context))
        AlarmPreferences.setSoundEnabled(context, true)
        AlarmPreferences.setSnoozeMinutes(context, 10)
        AlarmPreferences.selectHypeMusic(context, HypeMusicCatalog.DEFAULT_TRACK_ID)
    }

    @Test fun allBuiltInTracksHaveReadableBundledAudioAssets() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        HypeMusicCatalog.tracks.forEach { track ->
            assertTrue("${track.id} must have positive duration", track.durationMillis > 0L)
            context.resources.openRawResource(track.audioResource).use { stream ->
                assertNotNull("${track.id} must be bundled", stream)
                assertTrue("${track.id} asset cannot be empty", stream.readBytes().isNotEmpty())
            }
            val player = HypeMusicMedia.create(context, track, AudioAttributes.USAGE_MEDIA, looping = false)
            try {
                player.prepare()
                assertTrue("${track.id} must decode", player.duration > 0)
            } finally {
                player.release()
            }
        }
        assertEquals(null, HypeMusicCatalog.find("missing_track"))
    }

    @Test fun previewCleanupIsIdempotent() {
        HypeMusicPreviewPlayer.stop()
        HypeMusicPreviewPlayer.stop()
        assertEquals(null, HypeMusicPreviewPlayer.activeTrackId)
    }

    @Test(expected = Resources.NotFoundException::class)
    fun missingBundledResourceFailsExplicitlyForAlarmFallback() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        HypeMusicMedia.create(
            context,
            HypeMusicCatalog.tracks.first().copy(audioResource = 0),
            AudioAttributes.USAGE_ALARM,
            looping = true,
        )
    }
}
