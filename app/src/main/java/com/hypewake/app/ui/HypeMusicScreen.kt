package com.hypewake.app.ui

import android.speech.tts.TextToSpeech
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.weight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hypewake.app.alarm.AlarmPreferences
import com.hypewake.app.alarm.HypeMusicCatalog
import com.hypewake.app.alarm.HypeMusicPreviewPlayer
import com.hypewake.app.alarm.HypeMusicTrack
import com.hypewake.app.alarm.OfflineVoiceCandidate
import com.hypewake.app.alarm.OfflineVoiceSelection
import com.hypewake.app.ui.theme.HypeWakeColors

@Composable
fun HypeMusicScreen() {
    val context = LocalContext.current
    var selectedTrackId by remember { mutableStateOf(AlarmPreferences.selectedHypeMusicId(context)) }
    var previewingTrackId by remember { mutableStateOf<String?>(null) }
    var previewError by remember { mutableStateOf(false) }
    var voiceStatus by remember { mutableStateOf("Checking installed offline speech voices…") }

    DisposableEffect(context) {
        lateinit var speech: TextToSpeech
        speech = TextToSpeech(context.applicationContext) { status ->
            val voices = if (status == TextToSpeech.SUCCESS) speech.voices.orEmpty() else emptySet()
            val candidates = voices.map { voice ->
                OfflineVoiceCandidate(
                    name = voice.name,
                    language = voice.locale.language,
                    requiresNetwork = voice.isNetworkConnectionRequired,
                    installed = voice.features.none { it.contains("notInstalled", ignoreCase = true) },
                    features = voice.features,
                )
            }
            val preferred = OfflineVoiceSelection.select(candidates)
            voiceStatus = when {
                preferred == null -> "No installed offline English voice found. The alarm will use the device alarm sound if speech is unavailable."
                OfflineVoiceSelection.isMaleLabeled(preferred) ->
                    "Offline English male voice available on this device."
                else -> "Offline English voice available; no male-labeled voice was detected."
            }
            speech.shutdown()
        }
        onDispose {
            runCatching { speech.stop() }
            speech.shutdown()
            HypeMusicPreviewPlayer.stop()
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("Hype Music", color = HypeWakeColors.Text, fontSize = 25.sp, fontWeight = FontWeight.Bold)
        Text("Original funk-inspired instrumentals, built into the app and ready offline.", color = HypeWakeColors.TextMuted)
        MusicInfoCard("Alarm sequence", "“You can do it... Yeahhhhhhh!” → voice ends → 10 seconds → your selected track.")
        MusicInfoCard("Offline voice status", voiceStatus)
        Text("Choose your alarm track", color = HypeWakeColors.Text, fontSize = 19.sp, fontWeight = FontWeight.Bold)
        HypeMusicCatalog.tracks.forEach { track ->
            val selected = selectedTrackId == track.id
            HypeMusicTrackCard(
                track = track,
                selected = selected,
                previewing = previewingTrackId == track.id,
                onPreview = {
                    if (previewingTrackId == track.id) {
                        HypeMusicPreviewPlayer.stop()
                        previewingTrackId = null
                    } else {
                        previewError = false
                        previewingTrackId = null
                        val started = HypeMusicPreviewPlayer.play(context, track) { previewingTrackId = null }
                        previewingTrackId = track.id.takeIf { started }
                        previewError = !started
                    }
                },
                onSelect = {
                    AlarmPreferences.selectHypeMusic(context, track.id)
                    selectedTrackId = track.id
                },
            )
        }
        if (previewError) Text("Preview could not start. Check your device audio settings and try again.", color = HypeWakeColors.Orange, fontSize = 13.sp)
        Text("Track previews play locally. No downloads, streaming or account are used.", color = HypeWakeColors.TextMuted, fontSize = 12.sp)
    }
}

@Composable
private fun HypeMusicTrackCard(
    track: HypeMusicTrack,
    selected: Boolean,
    previewing: Boolean,
    onPreview: () -> Unit,
    onSelect: () -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = HypeWakeColors.Surface),
        shape = RoundedCornerShape(22.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            HypeMusicArtwork(track, Modifier.size(100.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(track.title, color = HypeWakeColors.Text, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                Text(track.style, color = HypeWakeColors.PurpleBright, fontSize = 12.sp)
                Text("${AlarmMusicTime.format(track.durationMillis)} · Original instrumental", color = HypeWakeColors.TextMuted, fontSize = 11.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton(onClick = onPreview) { Text(if (previewing) "Stop" else "Preview") }
                    if (selected) Text("Selected", color = HypeWakeColors.Orange, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                    else Button(onClick = onSelect, colors = ButtonDefaults.buttonColors(containerColor = HypeWakeColors.Purple)) {
                        Text("Use for alarm", color = HypeWakeColors.Text, fontSize = 11.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun HypeMusicArtwork(track: HypeMusicTrack, modifier: Modifier = Modifier) {
    val palettes = listOf(
        listOf(Color(0xFF220B3D), Color(0xFF862EFF), Color(0xFFFF792A)),
        listOf(Color(0xFF150D35), Color(0xFFB04DFF), Color(0xFFFF9C38)),
        listOf(Color(0xFF30100D), Color(0xFFFF6D2D), Color(0xFF9C35FF)),
    )
    val colors = palettes[track.artworkVariant % palettes.size]
    Box(
        modifier = modifier.clip(RoundedCornerShape(18.dp)).background(Brush.linearGradient(colors)),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.matchParentSize()) {
            val center = androidx.compose.ui.geometry.Offset(size.width * .55f, size.height * .48f)
            drawCircle(Color.White.copy(alpha = .12f), radius = size.minDimension * .42f, center = center, style = Stroke(width = 2.dp.toPx()))
            drawCircle(colors[2].copy(alpha = .72f), radius = size.minDimension * .26f, center = center)
            val bolt = Path().apply {
                moveTo(size.width * .59f, size.height * .15f)
                lineTo(size.width * .37f, size.height * .54f)
                lineTo(size.width * .53f, size.height * .54f)
                lineTo(size.width * .43f, size.height * .84f)
                lineTo(size.width * .70f, size.height * .43f)
                lineTo(size.width * .55f, size.height * .43f)
                close()
            }
            drawPath(bolt, Color.White.copy(alpha = .94f))
            for (index in 0..2) {
                val y = size.height * (.80f + index * .045f)
                drawLine(Color.White.copy(alpha = .65f - index * .14f), androidx.compose.ui.geometry.Offset(size.width * .12f, y), androidx.compose.ui.geometry.Offset(size.width * .42f, y), strokeWidth = 1.5.dp.toPx(), cap = StrokeCap.Round)
            }
        }
        Text("HYPE ${track.artworkVariant + 1}", modifier = Modifier.align(Alignment.BottomStart).padding(8.dp), color = Color.White, fontWeight = FontWeight.Black, fontSize = 9.sp, letterSpacing = 1.sp)
    }
}

@Composable
private fun MusicInfoCard(title: String, detail: String) {
    Card(colors = CardDefaults.cardColors(containerColor = HypeWakeColors.Surface), shape = RoundedCornerShape(18.dp)) {
        Column(Modifier.fillMaxWidth().padding(15.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(title, color = HypeWakeColors.Text, fontWeight = FontWeight.SemiBold)
            Text(detail, color = HypeWakeColors.TextMuted, fontSize = 12.sp, lineHeight = 17.sp)
        }
    }
}

private object AlarmMusicTime {
    fun format(durationMillis: Long): String = com.hypewake.app.alarm.AlarmAudioPolicy.formatDuration(durationMillis)
}
