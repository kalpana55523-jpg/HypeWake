package com.hypewake.app.ui

import android.app.TimePickerDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import com.hypewake.app.alarm.AlarmEntity
import com.hypewake.app.alarm.AlarmRepository
import com.hypewake.app.alarm.AlarmNotifications
import com.hypewake.app.alarm.AlarmOperations
import com.hypewake.app.alarm.AlarmRuntime
import com.hypewake.app.alarm.AlarmScheduler
import com.hypewake.app.alarm.AlarmTimeCalculator
import com.hypewake.app.ui.theme.HypeWakeColors
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import java.time.ZoneId
import java.util.UUID

@Composable
fun AlarmListScreen(repository: AlarmRepository) {
    val alarms by repository.alarms.collectAsState(initial = emptyList())
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var editing by remember { mutableStateOf<AlarmEntity?>(null) }
    var showNew by rememberSaveable { mutableStateOf(false) }
    var exactAllowed by remember { mutableStateOf(AlarmScheduler.canScheduleExact(context)) }
    var notificationsAllowed by remember { mutableStateOf(notificationsEnabled(context)) }
    var fullScreenAllowed by remember { mutableStateOf(AlarmNotifications.canUseFullScreenIntent(context)) }
    val notificationPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        notificationsAllowed = notificationsEnabled(context)
    }
    val notificationSettingsLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        notificationsAllowed = notificationsEnabled(context)
    }
    val exactAccessLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        exactAllowed = AlarmScheduler.canScheduleExact(context)
        fullScreenAllowed = AlarmNotifications.canUseFullScreenIntent(context)
        scope.launch {
            AlarmOperations.lock.withLock {
                AlarmRuntime.reconcile(context, repository.dao, resumeRinging = true)
            }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Column {
                Text("Your alarms", color = HypeWakeColors.Text, fontSize = 25.sp, fontWeight = FontWeight.Bold)
                Text("Stored only on this device", color = HypeWakeColors.TextMuted, fontSize = 13.sp)
            }
            Button(
                onClick = { showNew = true },
                colors = ButtonDefaults.buttonColors(containerColor = HypeWakeColors.Purple),
                shape = RoundedCornerShape(14.dp),
            ) { Text("＋ Add") }
        }
        if (!exactAllowed) {
            Card(colors = CardDefaults.cardColors(containerColor = HypeWakeColors.SurfaceRaised)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Exact alarm access is off", color = HypeWakeColors.Orange, fontWeight = FontWeight.SemiBold)
                    Text("Android may delay inexact alarms. Allow exact alarm access in system settings for more precise delivery.", color = HypeWakeColors.TextMuted)
                    OutlinedButton(onClick = { exactAccessLauncher.launch(exactAlarmSettingsIntent(context)) }) { Text("Open alarm access settings") }
                }
            }
        }
        if (!notificationsAllowed) {
            Card(colors = CardDefaults.cardColors(containerColor = HypeWakeColors.SurfaceRaised)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Allow notifications for the ringing screen and its Snooze/Dismiss controls.", color = HypeWakeColors.Orange)
                    OutlinedButton(
                        onClick = {
                            notificationSettingsLauncher.launch(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                                putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                            })
                        },
                    ) { Text("Open notification settings") }
                }
            }
        }
        if (!fullScreenAllowed) {
            Card(colors = CardDefaults.cardColors(containerColor = HypeWakeColors.SurfaceRaised)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Full-screen alarm display is off", color = HypeWakeColors.Orange, fontWeight = FontWeight.SemiBold)
                    Text("The alarm notification will still provide its controls, but Android may not open the ringing screen over the lock screen.", color = HypeWakeColors.TextMuted)
                    OutlinedButton(onClick = { exactAccessLauncher.launch(fullScreenSettingsIntent(context)) }) { Text("Open full-screen access settings") }
                }
            }
        }
        if (alarms.isEmpty()) {
            Text("No alarms yet. Add one to plan your next morning.", color = HypeWakeColors.TextMuted, modifier = Modifier.padding(top = 22.dp))
        }
        alarms.forEach { alarm ->
            AlarmCard(
                alarm = alarm,
                onEdit = { editing = alarm },
                onToggle = { enabled ->
                    scope.launch {
                        AlarmOperations.lock.withLock {
                            if (!enabled) {
                                val sessions = repository.dao.disableAlarmAndDismissSessions(alarm.id)
                                AlarmScheduler.cancel(context, alarm.id)
                                AlarmRuntime.afterAlarmMutation(context, repository.dao, sessions)
                            } else {
                                val at = AlarmTimeCalculator.nextTrigger(alarm.hour, alarm.minute, alarm.repeatDays, System.currentTimeMillis(), ZoneId.systemDefault())
                                val updated = alarm.copy(enabled = true, nextTriggerAtMillis = at)
                                repository.dao.saveAlarm(updated)
                                AlarmScheduler.schedule(context, updated, at)
                            }
                        }
                    }
                },
                onDelete = {
                    scope.launch {
                        AlarmOperations.lock.withLock {
                            val sessions = repository.dao.deleteAlarmAndDismissSessions(alarm.id)
                            AlarmScheduler.cancel(context, alarm.id)
                            AlarmRuntime.afterAlarmMutation(context, repository.dao, sessions)
                        }
                    }
                },
            )
        }
    }

    if (showNew || editing != null) {
        AlarmEditorDialog(
            initial = editing,
            onDismiss = { showNew = false; editing = null },
            onSave = { hour, minute, label, days ->
                val current = editing
                val result = AlarmEntity(
                    id = current?.id ?: UUID.randomUUID().toString(),
                    hour = hour,
                    minute = minute,
                    label = label.trim().ifBlank { "Alarm" },
                    repeatDays = days,
                    enabled = current?.enabled ?: true,
                    nextTriggerAtMillis = null,
                )
                scope.launch {
                    AlarmOperations.lock.withLock {
                        val at = if (result.enabled) AlarmTimeCalculator.nextTrigger(
                            hour, minute, days, System.currentTimeMillis(), ZoneId.systemDefault(),
                        ) else null
                        val scheduled = result.copy(nextTriggerAtMillis = at)
                        if (current == null) repository.dao.saveAlarm(scheduled)
                        else {
                            val sessions = repository.dao.saveAlarmAndDismissSessions(scheduled)
                            AlarmScheduler.cancel(context, result.id)
                            AlarmRuntime.afterAlarmMutation(context, repository.dao, sessions)
                        }
                        if (scheduled.enabled && at != null) AlarmScheduler.schedule(context, scheduled, at)
                    }
                }
                if (android.os.Build.VERSION.SDK_INT >= 33 && !notificationsAllowed) {
                    notificationPermissionLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                }
                showNew = false
                editing = null
            },
        )
    }
}

private fun notificationsEnabled(context: Context): Boolean =
    android.os.Build.VERSION.SDK_INT < 33 ||
        (context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED &&
            context.getSystemService(android.app.NotificationManager::class.java).areNotificationsEnabled())

@Composable
private fun AlarmCard(alarm: AlarmEntity, onEdit: () -> Unit, onToggle: (Boolean) -> Unit, onDelete: () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = HypeWakeColors.Surface),
        shape = RoundedCornerShape(22.dp),
    ) {
        Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.weight(1f)) {
                    Text(String.format("%02d:%02d", alarm.hour, alarm.minute), color = HypeWakeColors.Text, fontSize = 34.sp, fontWeight = FontWeight.Light)
                    Text(alarm.label, color = HypeWakeColors.PurpleBright, fontWeight = FontWeight.SemiBold)
                    Text(repeatLabel(alarm.repeatDays), color = HypeWakeColors.TextMuted, fontSize = 12.sp)
                }
                Switch(checked = alarm.enabled, onCheckedChange = onToggle)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = onEdit) { Text("Edit") }
                TextButton(onClick = onDelete) { Text("Delete", color = HypeWakeColors.Orange) }
            }
        }
    }
}

@Composable
private fun AlarmEditorDialog(initial: AlarmEntity?, onDismiss: () -> Unit, onSave: (Int, Int, String, Int) -> Unit) {
    var hour by rememberSaveable(initial?.id) { mutableIntStateOf(initial?.hour ?: 7) }
    var minute by rememberSaveable(initial?.id) { mutableIntStateOf(initial?.minute ?: 0) }
    var label by rememberSaveable(initial?.id) { mutableStateOf(initial?.label.orEmpty()) }
    var days by rememberSaveable(initial?.id) { mutableIntStateOf(initial?.repeatDays ?: 0) }
    val context = LocalContext.current
    val weekdayLabels = listOf("M", "T", "W", "T", "F", "S", "S")

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "New alarm" else "Edit alarm") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = {
                    TimePickerDialog(context, { _, h, m -> hour = h; minute = m }, hour, minute, true).show()
                }, modifier = Modifier.fillMaxWidth()) { Text("Time  %02d:%02d".format(hour, minute), fontSize = 24.sp) }
                OutlinedTextField(value = label, onValueChange = { label = it.take(48) }, label = { Text("Label") }, singleLine = true)
                Text("Repeat", style = MaterialTheme.typography.labelLarge)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    weekdayLabels.forEachIndexed { index, day ->
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(day, color = HypeWakeColors.TextMuted)
                            Checkbox(checked = days and (1 shl index) != 0, onCheckedChange = { checked ->
                                days = if (checked) days or (1 shl index) else days and (1 shl index).inv()
                            })
                        }
                    }
                }
                Text("Leave all days off for a one-time alarm.", color = HypeWakeColors.TextMuted, fontSize = 12.sp)
            }
        },
        confirmButton = { TextButton(onClick = { onSave(hour, minute, label, days) }) { Text("Save", color = HypeWakeColors.PurpleBright) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

private fun repeatLabel(mask: Int): String = if (mask == 0) "Once" else buildList {
    listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun").forEachIndexed { index, day ->
        if (mask and (1 shl index) != 0) add(day)
    }
}.joinToString(" · ")

private fun exactAlarmSettingsIntent(context: Context): Intent {
    return if (android.os.Build.VERSION.SDK_INT >= 31) {
        Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
            data = Uri.parse("package:${context.packageName}")
        }
    } else Intent(Settings.ACTION_SETTINGS)
}

private fun fullScreenSettingsIntent(context: Context): Intent =
    if (android.os.Build.VERSION.SDK_INT >= 34) {
        Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT).apply {
            data = Uri.parse("package:${context.packageName}")
        }
    } else Intent(Settings.ACTION_SETTINGS)
