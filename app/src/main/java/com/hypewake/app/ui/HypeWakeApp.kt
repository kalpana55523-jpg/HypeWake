package com.hypewake.app.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hypewake.app.R
import com.hypewake.app.alarm.AlarmRepository
import com.hypewake.app.alarm.AlarmEntity
import com.hypewake.app.ui.theme.HypeWakeColors
import java.time.LocalDate
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
fun HypeWakeApp(alarmRepository: AlarmRepository) {
    var selectedDestination by rememberSaveable { mutableStateOf(AppDestination.HOME) }
    val alarms by alarmRepository.alarms.collectAsState(initial = emptyList())
    val goals by alarmRepository.goals.collectAsState(initial = emptyList())
    val checkIns by alarmRepository.checkIns.collectAsState(initial = emptyList())
    val history by alarmRepository.dismissedHistory.collectAsState(initial = emptyList())
    val today = LocalDate.now().toString()
    val activeGoalIds = goals.map { it.id }.toSet()
    val nextAlarm = alarms.filter { it.enabled && it.nextTriggerAtMillis != null }
        .minByOrNull { it.nextTriggerAtMillis ?: Long.MAX_VALUE }

    Scaffold(
        containerColor = HypeWakeColors.Background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            NavigationBar(
                containerColor = HypeWakeColors.Surface,
                contentColor = HypeWakeColors.TextMuted,
                modifier = Modifier.windowInsetsPadding(WindowInsets.navigationBars),
            ) {
                AppDestination.entries.forEach { destination ->
                    NavigationBarItem(
                        selected = selectedDestination == destination,
                        onClick = { selectedDestination = destination },
                        icon = {
                            Text(
                                text = destination.icon,
                                fontSize = 20.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        },
                        label = { Text(destination.label, fontSize = 10.sp) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = HypeWakeColors.PurpleBright,
                            selectedTextColor = HypeWakeColors.PurpleBright,
                            unselectedIconColor = HypeWakeColors.TextMuted,
                            unselectedTextColor = HypeWakeColors.TextMuted,
                            indicatorColor = HypeWakeColors.Purple.copy(alpha = 0.15f),
                        ),
                    )
                }
            }
        },
    ) { contentPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(contentPadding),
            contentAlignment = Alignment.TopCenter,
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 640.dp)
                    .padding(horizontal = 22.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                item { Spacer(Modifier.height(12.dp)) }
                item { BrandHeader() }
                item {
                    if (selectedDestination == AppDestination.HOME) {
                        HomeContent(
                            nextAlarm = nextAlarm,
                            enabledAlarmCount = alarms.count { it.enabled },
                            goalCount = goals.size,
                            completedGoalsToday = checkIns.count { it.dateKey == today && it.goalId in activeGoalIds },
                            onAlarmsClick = { selectedDestination = AppDestination.ALARMS },
                            onGoalsClick = { selectedDestination = AppDestination.HYPE_ZONE },
                        )
                    } else {
                        when (selectedDestination) {
                            AppDestination.ALARMS -> AlarmListScreen(alarmRepository)
                            AppDestination.HYPE_MUSIC -> HypeMusicScreen()
                            AppDestination.HYPE_ZONE -> GoalsScreen(alarmRepository)
                            AppDestination.PROGRESS -> ProgressScreen(history, checkIns)
                            AppDestination.PROFILE -> ProfileScreen(
                                onManageAlarms = { selectedDestination = AppDestination.ALARMS },
                            )
                            AppDestination.HOME -> Unit
                        }
                    }
                }
                item { Spacer(Modifier.height(8.dp)) }
            }
        }
    }
}

@Composable
private fun BrandHeader() {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Image(
            painter = painterResource(R.drawable.ic_hypewake_mark),
            contentDescription = "HypeWake logo",
            contentScale = ContentScale.Fit,
            modifier = Modifier.size(56.dp),
        )
        Column(Modifier.padding(start = 10.dp)) {
            Text(
                text = "HYPEWAKE",
                style = MaterialTheme.typography.labelLarge,
                color = HypeWakeColors.PurpleBright,
                letterSpacing = 3.sp,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "Wake Up. Get HYPED. Make It Count.",
                style = MaterialTheme.typography.labelSmall,
                color = HypeWakeColors.TextMuted,
            )
        }
    }
}

@Composable
private fun HomeContent(
    nextAlarm: AlarmEntity?,
    enabledAlarmCount: Int,
    goalCount: Int,
    completedGoalsToday: Int,
    onAlarmsClick: () -> Unit,
    onGoalsClick: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
        Column {
            Text("YOUR MORNING,", color = HypeWakeColors.TextMuted, letterSpacing = 2.sp, fontSize = 12.sp)
            Text("ON YOUR TERMS.", color = HypeWakeColors.Text, fontSize = 30.sp, fontWeight = FontWeight.ExtraBold, lineHeight = 36.sp)
        }

        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(28.dp),
            color = HypeWakeColors.Surface,
        ) {
            Column(Modifier.padding(22.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text("NEXT ALARM", color = HypeWakeColors.TextMuted, letterSpacing = 2.sp, fontSize = 11.sp)
                Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        nextAlarm?.let { formatAlarmTime(it.hour, it.minute) } ?: "--:--",
                        color = HypeWakeColors.Text,
                        fontSize = 42.sp,
                        fontWeight = FontWeight.Light,
                        lineHeight = 58.sp,
                    )
                    Text(
                        nextAlarm?.label ?: "No alarms set",
                        color = HypeWakeColors.TextMuted,
                        modifier = Modifier.padding(bottom = 9.dp),
                    )
                }
                nextAlarm?.nextTriggerAtMillis?.let {
                    Text(
                        Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("EEEE, d MMM")),
                        color = HypeWakeColors.TextMuted,
                        fontSize = 13.sp,
                    )
                }
                Button(
                    onClick = onAlarmsClick,
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = HypeWakeColors.Purple),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(if (nextAlarm == null) "Set your first alarm" else "Manage alarms", color = HypeWakeColors.Text, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(vertical = 5.dp))
                }
                Text("$enabledAlarmCount enabled", color = HypeWakeColors.TextMuted, fontSize = 12.sp)
            }
        }

        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(24.dp),
            color = HypeWakeColors.Surface,
        ) {
            Row(
                modifier = Modifier.padding(20.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(shape = CircleShape, color = HypeWakeColors.Orange.copy(alpha = 0.14f), modifier = Modifier.size(48.dp)) {
                    Box(contentAlignment = Alignment.Center) {
                        Text("✦", color = HypeWakeColors.Orange, fontSize = 22.sp)
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Today's goals", color = HypeWakeColors.Text, fontWeight = FontWeight.SemiBold)
                    Text("$completedGoalsToday of $goalCount completed", color = HypeWakeColors.TextMuted, fontSize = 13.sp)
                    Button(onClick = onGoalsClick, colors = ButtonDefaults.buttonColors(containerColor = HypeWakeColors.Purple)) {
                        Text("Track goals", color = HypeWakeColors.Text)
                    }
                }
            }
        }

        Text(
            text = "Your mornings stay on this device.",
            color = HypeWakeColors.TextMuted,
            fontSize = 12.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
        )
    }
}
