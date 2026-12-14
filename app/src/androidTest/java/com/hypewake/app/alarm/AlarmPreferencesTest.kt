package com.hypewake.app.alarm

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AlarmPreferencesTest {
    @Test fun soundAndSnoozeSettingsPersistOnDevice() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences("hypewake_alarm_preferences", Context.MODE_PRIVATE).edit().clear().commit()
        assertTrue(AlarmPreferences.soundEnabled(context))
        assertEquals(10, AlarmPreferences.snoozeMinutes(context))

        AlarmPreferences.setSoundEnabled(context, false)
        AlarmPreferences.setSnoozeMinutes(context, 15)

        assertFalse(AlarmPreferences.soundEnabled(context))
        assertEquals(15, AlarmPreferences.snoozeMinutes(context))
        AlarmPreferences.setSoundEnabled(context, true)
        AlarmPreferences.setSnoozeMinutes(context, 10)
    }
}
