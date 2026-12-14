package com.hypewake.app.alarm

import android.content.Intent
import android.os.Bundle
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import com.hypewake.app.ui.theme.HypeWakeColors
import com.hypewake.app.ui.theme.HypeWakeTheme

class RingingActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        updateAlarmIntent(intent)
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or android.view.WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        }
        setContent {
            HypeWakeTheme {
                RingingScreen(
                    session = AlarmDisplayState.activeSession,
                    onSnooze = { session -> sendAction(AlarmScheduler.ACTION_SNOOZE, session) },
                    onDismiss = { session -> sendAction(AlarmScheduler.ACTION_DISMISS, session) },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        updateAlarmIntent(intent)
    }

    private fun updateAlarmIntent(alarmIntent: Intent) {
        AlarmDisplayState.show(
            AlarmSessionEntity(
                id = alarmIntent.getStringExtra(AlarmScheduler.EXTRA_SESSION_ID).orEmpty(),
                alarmId = alarmIntent.getStringExtra(AlarmScheduler.EXTRA_ALARM_ID).orEmpty(),
                scheduledAtMillis = 0L,
                state = "RINGING",
                startedAtMillis = System.currentTimeMillis(),
                label = alarmIntent.getStringExtra("alarm_label").orEmpty(),
            ),
        )
    }

    private fun sendAction(action: String, session: AlarmSessionEntity) {
        HypeMusicPreviewPlayer.stop()
        stopService(Intent(this, AlarmRingingService::class.java))
        sendBroadcast(Intent(this, AlarmActionReceiver::class.java).apply {
            this.action = action
            putExtra(AlarmScheduler.EXTRA_SESSION_ID, session.id)
            putExtra(AlarmScheduler.EXTRA_ALARM_ID, session.alarmId)
        })
        finish()
    }
}

@Composable
private fun RingingScreen(
    session: AlarmSessionEntity?,
    onSnooze: (AlarmSessionEntity) -> Unit,
    onDismiss: (AlarmSessionEntity) -> Unit,
) {
    val context = LocalContext.current
    val snoozeMinutes = AlarmPreferences.snoozeMinutes(context)
    Surface(color = HypeWakeColors.Background) {
        Column(
            modifier = Modifier.fillMaxSize().padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text("HYPEWAKE", color = HypeWakeColors.PurpleBright, letterSpacing = 4.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(28.dp))
            Text(session?.label?.ifBlank { "Time to get up" } ?: "Time to get up", color = HypeWakeColors.Text, fontSize = 34.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(40.dp))
            Button(
                onClick = { session?.let(onSnooze) },
                enabled = session != null,
                shape = RoundedCornerShape(18.dp),
                colors = ButtonDefaults.buttonColors(containerColor = HypeWakeColors.SurfaceRaised),
            ) { Text("Snooze · $snoozeMinutes min", color = HypeWakeColors.Text, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) }
            Spacer(Modifier.height(14.dp))
            Button(
                onClick = { session?.let(onDismiss) },
                enabled = session != null,
                shape = RoundedCornerShape(18.dp),
                colors = ButtonDefaults.buttonColors(containerColor = HypeWakeColors.Orange),
            ) { Text("Dismiss", color = Color(0xFF160B04), fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 36.dp, vertical = 8.dp)) }
        }
    }
}
