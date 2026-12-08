package com.sheepclass.app.ui.classroom

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sheepclass.app.audio.AudioEffectStatus
import com.sheepclass.app.audio.DspMetrics
import com.sheepclass.app.data.ClassroomRepository
import com.sheepclass.app.ui.theme.StatusConnected
import com.sheepclass.app.ui.theme.StatusDisconnected
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

@Composable
fun AudioLevelWaveformBar(
    audioLevel: Float,
    isRecording: Boolean,
    isPaused: Boolean,
    isSpeechActive: Boolean,
    elapsedMs: Long,
    vadEnabled: Boolean,
    audioEffectStatus: AudioEffectStatus,
    dspMetrics: DspMetrics = DspMetrics(),
    modifier: Modifier = Modifier
) {
    val currentMetrics by rememberUpdatedState(dspMetrics)
    var displayedMetrics by remember { mutableStateOf(dspMetrics) }
    LaunchedEffect(isRecording) {
        if (!isRecording) {
            displayedMetrics = currentMetrics
            return@LaunchedEffect
        }
        while (true) {
            displayedMetrics = currentMetrics
            delay(300L)
        }
    }

    val animatedLevel by animateFloatAsState(
        targetValue = if (isRecording) audioLevel.coerceIn(0f, 1f) else 0f,
        animationSpec = tween(durationMillis = 70),
        label = "audioLevel"
    )
    val infiniteTransition = rememberInfiniteTransition(label = "wavePhase")
    val phase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "phase"
    )

    val waveColor = when {
        !isRecording -> MaterialTheme.colorScheme.outline
        isSpeechActive -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.primary.copy(alpha = 0.50f)
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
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
                        isSpeechActive -> "正在捕获人声"
                        vadEnabled -> "静音监听中（自动防吞字）"
                        else -> "极速直推采集中"
                    }
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Text(
                    text = ClassroomRepository.formatDurationReadable(elapsedMs),
                    style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }

            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(26.dp)
            ) {
                val midY = size.height / 2f
                val amplitude = if (isRecording) {
                    (0.10f + animatedLevel * 0.85f) * (size.height * 0.46f)
                } else {
                    1.5f
                }

                val path = Path()
                val steps = 48
                for (i in 0..steps) {
                    val fraction = i.toFloat() / steps
                    val x = fraction * size.width
                    val envelope = sin(fraction * PI).toFloat()
                    val yOffset = if (isRecording) {
                        sin(fraction * 4.0 * PI + phase).toFloat() * amplitude * envelope
                    } else {
                        0f
                    }
                    val y = midY + yOffset
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                drawPath(
                    path = path,
                    color = waveColor,
                    style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round)
                )
            }

            if (isRecording) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "音量 ${displayedMetrics.inputRms.roundToInt()}",
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                        maxLines = 1,
                        modifier = Modifier.widthIn(min = 66.dp)
                    )
                    Text(
                        text = "放大 ${String.format(Locale.US, "%.1fx", displayedMetrics.currentGain)}",
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                        maxLines = 1,
                        modifier = Modifier.widthIn(min = 68.dp)
                    )
                    if (audioEffectStatus.noiseSuppressorEnabled) {
                        Text(
                            text = "系统降噪",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                            maxLines = 1
                        )
                    }
                    if (audioEffectStatus.automaticGainControlEnabled) {
                        Text(
                            text = "自动增益",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}
