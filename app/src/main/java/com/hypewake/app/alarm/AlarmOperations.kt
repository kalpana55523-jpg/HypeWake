package com.hypewake.app.alarm

import kotlinx.coroutines.sync.Mutex
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Serializes UI edits, alarm delivery, snooze and dismissal within the app's single process. */
object AlarmOperations {
    val lock = Mutex()
}

object AlarmSessionIds {
    fun forOccurrence(alarmId: String, scheduledAtMillis: Long): String = "$alarmId@$scheduledAtMillis"
}

/** Shared process state lets an already-visible ringing screen follow the newest alarm session. */
object AlarmDisplayState {
    var activeSession by mutableStateOf<AlarmSessionEntity?>(null)
        private set

    fun show(session: AlarmSessionEntity) { activeSession = session }
    fun clear() { activeSession = null }
}
