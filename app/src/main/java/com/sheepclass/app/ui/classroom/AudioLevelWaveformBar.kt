package com.sheepclass.app.ui.classroom

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.sheepclass.app.audio.AudioEffectStatus
import com.sheepclass.app.data.ClassroomRepository
import com.sheepclass.app.ui.theme.StatusConnected
import com.sheepclass.app.ui.theme.StatusDisconnected

@Composable
fun AudioLevelWaveformBar(
    audioLevel: Float,
    isRecording: Boolean,
    isPaused: Boolean,
    isSpeechActive: Boolean,
    elapsedMs: Long,
    vadEnabled: Boolean,
    audioEffectStatus: AudioEffectStatus,
    modifier: Modifier = Modifier
) {
    val animatedLevel by animateFloatAsState(
        targetValue = if (isRecording) audioLevel.coerceIn(0f, 1f) else 0f,
        animationSpec = tween(durationMillis = 70),
        label = "audioLevel"
    )

    val barWeights = listOf(0.32f, 0.55f, 0.78f, 0.96f, 0.88f, 1.0f, 0.85f, 0.95f, 0.72f, 0.50f, 0.68f, 0.90f, 0.62f, 0.38f)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f))
            .padding(horizontal = 14.dp, vertical = 10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val dotColor = when {
                    isRecording && isSpeechActive -> StatusConnected
                    isRecording -> MaterialTheme.colorScheme.primary
                    else -> StatusDisconnected
                }
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(dotColor)
                )
                Spacer(modifier = Modifier.width(6.dp))
                val label = when {
                    isPaused -> "录音已暂停"
                    !isRecording -> "远场收音就绪"
                    isSpeechActive -> "Silero VAD · 捕获人声"
                    vadEnabled -> "Silero VAD · 静音预缓冲监听"
                    else -> "直通远场增强采集"
                }
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Text(
                text = ClassroomRepository.formatDurationReadable(elapsedMs),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
        }

        Spacer(modifier = Modifier.height(8.dp))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(26.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            barWeights.forEachIndexed { idx, weight ->
                val modulation = ((idx % 3) * 0.08f)
                val targetHeightFraction = if (isRecording) {
                    (0.14f + animatedLevel * weight * (0.85f + modulation)).coerceIn(0.12f, 1.0f)
                } else {
                    0.12f
                }
                val barColor = when {
                    !isRecording -> MaterialTheme.colorScheme.outline
                    isSpeechActive -> MaterialTheme.colorScheme.primary
                    else -> MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height((24f * targetHeightFraction).dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(barColor)
                )
            }
        }

        if (isRecording && (audioEffectStatus.noiseSuppressorEnabled || audioEffectStatus.automaticGainControlEnabled)) {
            Spacer(modifier = Modifier.height(6.dp))
            val tags = buildList {
                if (audioEffectStatus.noiseSuppressorEnabled) add("硬件 NS")
                if (audioEffectStatus.automaticGainControlEnabled) add("硬件 AGC")
                add("80Hz HPF + 软限幅")
            }
            Text(
                text = tags.joinToString(" · "),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f)
            )
        }
    }
}
