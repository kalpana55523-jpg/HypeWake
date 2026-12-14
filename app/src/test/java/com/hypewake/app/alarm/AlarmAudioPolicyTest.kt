package com.hypewake.app.alarm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AlarmAudioPolicyTest {
    @Test fun musicWaitBeginsAfterVoiceCompletionAndLastsExactlyTenSeconds() {
        val finishedAt = 50_000L
        assertEquals(10_000L, AlarmAudioPolicy.remainingMusicDelay(finishedAt, finishedAt))
        assertEquals(1_250L, AlarmAudioPolicy.remainingMusicDelay(finishedAt, finishedAt + 8_750L))
        assertEquals(0L, AlarmAudioPolicy.remainingMusicDelay(finishedAt, finishedAt + 10_000L))
    }

    @Test fun dismissedOrSnoozedSessionsCannotStartMusic() {
        assertTrue(AlarmAudioPolicy.mayStartMusic("RINGING", AlarmAudioPolicy.MUSIC_WAITING))
        assertFalse(AlarmAudioPolicy.mayStartMusic("DISMISSED", AlarmAudioPolicy.MUSIC_WAITING))
        assertFalse(AlarmAudioPolicy.mayStartMusic("SNOOZED", AlarmAudioPolicy.MUSIC_WAITING))
        assertFalse(AlarmAudioPolicy.mayStartMusic("RINGING", AlarmAudioPolicy.FINISHED))
    }

    @Test fun restartDoesNotReplayAlreadyStartedVoiceAndRecoversWithFreshDelay() {
        assertTrue(AlarmAudioPolicy.shouldSpeak(AlarmAudioPolicy.VOICE_PENDING))
        assertFalse(AlarmAudioPolicy.shouldSpeak(AlarmAudioPolicy.VOICE_PLAYING))
        assertEquals(
            AudioCheckpoint(AlarmAudioPolicy.MUSIC_WAITING, 123_456L),
            AlarmAudioPolicy.recoverInterruptedVoice(AlarmAudioPolicy.VOICE_PLAYING, 123_456L),
        )
        assertEquals(null, AlarmAudioPolicy.recoverInterruptedVoice(AlarmAudioPolicy.MUSIC_WAITING, 1L))
    }

    @Test fun voiceSelectionPrefersOfflineMaleEnglishAndRejectsNetworkVoices() {
        val femaleLocal = OfflineVoiceCandidate("en-us-female-local", "en", false, true)
        val maleNetwork = OfflineVoiceCandidate("en-us-male-network", "en", true, true)
        val maleLocal = OfflineVoiceCandidate("en-us-x-sfg#male_1-local", "en", false, true)
        assertEquals(maleLocal, OfflineVoiceSelection.select(listOf(femaleLocal, maleNetwork, maleLocal)))
        assertEquals(femaleLocal, OfflineVoiceSelection.select(listOf(femaleLocal, maleNetwork)))
        assertEquals(null, OfflineVoiceSelection.select(listOf(maleNetwork)))
    }
}
