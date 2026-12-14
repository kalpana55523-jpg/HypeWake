package com.hypewake.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hypewake.app.alarm.AlarmPreferences
import com.hypewake.app.alarm.AlarmRepository
import com.hypewake.app.alarm.AlarmSessionEntity
import com.hypewake.app.alarm.GoalCheckInEntity
import com.hypewake.app.alarm.MorningGoalEntity
import com.hypewake.app.ui.theme.HypeWakeColors
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID

@Composable
fun GoalsScreen(repository: AlarmRepository) {
    val goals by repository.goals.collectAsState(initial = emptyList())
    val checkIns by repository.checkIns.collectAsState(initial = emptyList())
    val scope = rememberCoroutineScope()
    val today = LocalDate.now().toString()
    var addGoal by rememberSaveable { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("Morning goals", color = HypeWakeColors.Text, fontSize = 25.sp, fontWeight = FontWeight.Bold)
        Text("Choose a few things to do after you get up. Your check-ins stay on this device.", color = HypeWakeColors.TextMuted)
        Button(onClick = { addGoal = true }, colors = ButtonDefaults.buttonColors(containerColor = HypeWakeColors.Purple)) {
            Text("＋ Add a goal", color = HypeWakeColors.Text)
        }
        if (goals.isEmpty()) {
            InfoCard("Start with one small goal", "Add a goal such as stretching, drinking water or planning your day.")
        }
        goals.forEach { goal ->
            val done = checkIns.any { it.goalId == goal.id && it.dateKey == today }
            GoalCard(
                goal = goal,
                done = done,
                onCheck = {
                    scope.launch {
                        if (done) repository.goalDao.deleteCheckIn(goal.id, today)
                        else repository.goalDao.saveCheckIn(GoalCheckInEntity(goal.id, today, System.currentTimeMillis()))
                    }
                },
                onDelete = { scope.launch { repository.goalDao.deleteGoalAndCheckIns(goal.id) } },
            )
        }
        val completedToday = checkIns.count { checkIn ->
            checkIn.dateKey == today && goals.any { goal -> goal.id == checkIn.goalId }
        }
        Text("Today: $completedToday/${goals.size} complete", color = HypeWakeColors.PurpleBright, fontWeight = FontWeight.SemiBold)
    }

    if (addGoal) {
        var title by rememberSaveable { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { addGoal = false },
            title = { Text("Create a morning goal") },
            text = {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it.take(80) },
                    label = { Text("Goal") },
                    placeholder = { Text("For example, take a short walk") },
                    singleLine = true,
                )
            },
            confirmButton = {
                TextButton(
                    enabled = title.isNotBlank(),
                    onClick = {
                        scope.launch {
                            repository.goalDao.saveGoal(MorningGoalEntity(UUID.randomUUID().toString(), title.trim(), System.currentTimeMillis()))
                        }
                        addGoal = false
                    },
                ) { Text("Save", color = HypeWakeColors.PurpleBright) }
            },
            dismissButton = { TextButton(onClick = { addGoal = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun GoalCard(goal: MorningGoalEntity, done: Boolean, onCheck: () -> Unit, onDelete: () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = HypeWakeColors.Surface), shape = RoundedCornerShape(20.dp)) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(goal.title, color = HypeWakeColors.Text, fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onCheck, colors = ButtonDefaults.buttonColors(containerColor = if (done) HypeWakeColors.SurfaceRaised else HypeWakeColors.Purple)) {
                    Text(if (done) "✓ Done today · Undo" else "Mark done today", color = HypeWakeColors.Text)
                }
                TextButton(onClick = onDelete) { Text("Delete", color = HypeWakeColors.Orange) }
            }
        }
    }
}

@Composable
fun ProgressScreen(history: List<AlarmSessionEntity>, checkIns: List<GoalCheckInEntity>) {
    val today = LocalDate.now()
    val summary = remember(history, checkIns, today) { ProgressCalculator.calculate(history, checkIns, today) }
    val formatter = remember { DateTimeFormatter.ofPattern("EEE, d MMM · h:mm a") }
    val zone = remember { ZoneId.systemDefault() }
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("Your progress", color = HypeWakeColors.Text, fontSize = 25.sp, fontWeight = FontWeight.Bold)
        Text("Based on saved goal check-ins and alarm dismissals on this device.", color = HypeWakeColors.TextMuted)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            StatCard("Active-day streak", "${summary.streakDays} days", Modifier.weight(1f))
            StatCard("Active days · 7d", "${summary.activeDaysThisWeek}", Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            StatCard("Active days · month", "${summary.activeDaysThisMonth}", Modifier.weight(1f))
            StatCard("Alarm dismissals · 7d", "${summary.alarmDismissalsThisWeek}", Modifier.weight(1f))
        }
        StatCard("Goal check-ins · 7d", "${summary.goalCheckInsThisWeek}", Modifier.fillMaxWidth())
        InfoCard("What this measures", "An alarm dismissal records an app action. It cannot confirm that you physically woke up.")
        Text("Recent alarm history", color = HypeWakeColors.Text, fontWeight = FontWeight.Bold, fontSize = 19.sp)
        if (history.isEmpty()) {
            Text("No dismissed alarms have been recorded yet.", color = HypeWakeColors.TextMuted)
        } else {
            history.take(12).forEach { session ->
                val at = session.dismissedAtMillis ?: return@forEach
                InfoCard(
                    session.label.ifBlank { "Alarm" },
                    Instant.ofEpochMilli(at).atZone(zone).format(formatter),
                )
            }
        }
    }
}

data class ProgressSummary(
    val streakDays: Int,
    val activeDaysThisWeek: Int,
    val activeDaysThisMonth: Int,
    val alarmDismissalsThisWeek: Int,
    val goalCheckInsThisWeek: Int,
)

object ProgressCalculator {
    fun calculate(
        history: List<AlarmSessionEntity>,
        checkIns: List<GoalCheckInEntity>,
        today: LocalDate,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): ProgressSummary {
        val alarmDays = history.mapNotNull { session ->
            if (session.state != "DISMISSED") null
            else session.dismissedAtMillis?.let { Instant.ofEpochMilli(it).atZone(zoneId).toLocalDate() }
        }
        val goalDays = checkIns.mapNotNull { runCatching { LocalDate.parse(it.dateKey) }.getOrNull() }
        val activity = (alarmDays + goalDays).toSet()
        val weekStart = today.minusDays(6)
        val weekActivity = activity.count { !it.isBefore(weekStart) && !it.isAfter(today) }
        val monthActivity = activity.count { it.year == today.year && it.month == today.month && !it.isAfter(today) }
        var cursor = if (today in activity) today else today.minusDays(1)
        var streak = 0
        while (cursor in activity) {
            streak++
            cursor = cursor.minusDays(1)
        }
        return ProgressSummary(
            streakDays = streak,
            activeDaysThisWeek = weekActivity,
            activeDaysThisMonth = monthActivity,
            alarmDismissalsThisWeek = alarmDays.count { !it.isBefore(weekStart) && !it.isAfter(today) },
            goalCheckInsThisWeek = checkIns.count { runCatching { LocalDate.parse(it.dateKey) }.getOrNull()?.let { date -> !date.isBefore(weekStart) && !date.isAfter(today) } == true },
        )
    }
}

@Composable
private fun StatCard(title: String, value: String, modifier: Modifier = Modifier) {
    Card(modifier = modifier, colors = CardDefaults.cardColors(containerColor = HypeWakeColors.Surface), shape = RoundedCornerShape(20.dp)) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, color = HypeWakeColors.TextMuted, fontSize = 12.sp)
            Text(value, color = HypeWakeColors.PurpleBright, fontSize = 21.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
fun ProfileScreen(onManageAlarms: () -> Unit) {
    val context = LocalContext.current
    var soundEnabled by rememberSaveable { mutableStateOf(AlarmPreferences.soundEnabled(context)) }
    var snoozeMinutes by rememberSaveable { mutableStateOf(AlarmPreferences.snoozeMinutes(context)) }
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("Settings", color = HypeWakeColors.Text, fontSize = 25.sp, fontWeight = FontWeight.Bold)
        Text("Alarm preferences are saved locally on this device.", color = HypeWakeColors.TextMuted)
        Card(colors = CardDefaults.cardColors(containerColor = HypeWakeColors.Surface), shape = RoundedCornerShape(20.dp)) {
            Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Column(Modifier.weight(1f)) {
                    Text("Fallback alarm ringtone", color = HypeWakeColors.Text, fontWeight = FontWeight.SemiBold)
                    Text(if (soundEnabled) "Use the device sound if voice or music is unavailable" else "Fallback ringtone is off", color = HypeWakeColors.TextMuted, fontSize = 12.sp)
                    Text("Motivational voice and your selected music stay separate.", color = HypeWakeColors.TextMuted, fontSize = 11.sp)
                }
                Switch(checked = soundEnabled, onCheckedChange = {
                    soundEnabled = it
                    AlarmPreferences.setSoundEnabled(context, it)
                })
            }
        }
        Card(colors = CardDefaults.cardColors(containerColor = HypeWakeColors.Surface), shape = RoundedCornerShape(20.dp)) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Snooze duration", color = HypeWakeColors.Text, fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(5, 10, 15, 20).forEach { minutes ->
                        val saveDuration = {
                            snoozeMinutes = minutes
                            AlarmPreferences.setSnoozeMinutes(context, minutes)
                        }
                        if (snoozeMinutes == minutes) Button(
                            onClick = saveDuration,
                            colors = ButtonDefaults.buttonColors(containerColor = HypeWakeColors.Purple),
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        ) { Text("${minutes}m") } else OutlinedButton(
                            onClick = saveDuration,
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        ) { Text("${minutes}m") }
                    }
                }
                Text("The selected duration applies to the next snooze.", color = HypeWakeColors.TextMuted, fontSize = 12.sp)
            }
        }
        Button(onClick = onManageAlarms, colors = ButtonDefaults.buttonColors(containerColor = HypeWakeColors.Purple)) {
            Text("Manage alarms and Android permissions", color = HypeWakeColors.Text)
        }
        InfoCard("Offline by design", "Alarms, goals, check-ins and preferences stay on this device. No account is required.")
        Spacer(Modifier.height(4.dp))
    }
}

@Composable
private fun InfoCard(title: String, body: String) {
    Card(colors = CardDefaults.cardColors(containerColor = HypeWakeColors.Surface), shape = RoundedCornerShape(20.dp)) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(title, color = HypeWakeColors.Text, fontWeight = FontWeight.SemiBold)
            Text(body, color = HypeWakeColors.TextMuted, fontSize = 13.sp, lineHeight = 18.sp)
        }
    }
}
