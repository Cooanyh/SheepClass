package com.sheepclass.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import com.sheepclass.app.SessionRuntimeState
import com.sheepclass.app.asr.AsrConnectionState
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.tanh

enum class SheepMascotState {
    IDLE,
    LISTENING,
    TRANSCRIBING,
    THINKING,
    QUESTION_ALERT,
    SPEAKING,
    CATCHUP,
    HAPPY,
    SLEEPY,
    RECONNECTING
}

fun resolveClassroomMascotState(
    runtime: SessionRuntimeState,
    hasSegments: Boolean,
    isChatThinking: Boolean = false
): SheepMascotState = when {
    runtime.activeTeacherQuestion != null -> SheepMascotState.QUESTION_ALERT
    isChatThinking ||
        runtime.isAnalyzingQuestion ||
        runtime.isGeneratingCatchup ||
        runtime.isGeneratingPostClass ||
        runtime.refiningCount > 0 -> SheepMascotState.THINKING
    runtime.connectionState == AsrConnectionState.RECONNECTING ||
        runtime.connectionState == AsrConnectionState.ERROR ||
        !runtime.errorMessage.isNullOrBlank() -> SheepMascotState.RECONNECTING
    runtime.catchupPoints.isNotEmpty() -> SheepMascotState.SPEAKING
    runtime.isPaused -> SheepMascotState.SLEEPY
    runtime.isRecording && (runtime.draftText.isNotBlank() || runtime.isSpeechActive) -> SheepMascotState.TRANSCRIBING
    runtime.isRecording -> SheepMascotState.LISTENING
    runtime.isSessionEnded && hasSegments -> SheepMascotState.HAPPY
    else -> SheepMascotState.IDLE
}

internal object SheepMascotGeometry {
    // Exact sub-pixel contours extracted from sheepclass_icon_foreground.png (432-space centered at 216, 200)
    val OUTER = floatArrayOf(
        -6.4f, -92.8f, -10.5f, -91.9f, -14.3f, -90.4f, -18.0f, -88.5f, -21.7f, -86.6f, -25.1f, -84.3f,
        -27.9f, -81.8f, -30.5f, -79.0f, -33.1f, -76.2f, -36.1f, -73.7f, -40.2f, -73.0f, -44.6f, -72.9f,
        -48.9f, -72.4f, -52.9f, -71.5f, -56.8f, -70.1f, -60.5f, -68.3f, -64.0f, -66.0f, -67.0f, -63.6f,
        -69.7f, -61.0f, -72.3f, -58.3f, -74.9f, -55.6f, -77.2f, -52.3f, -79.2f, -48.7f, -81.0f, -44.9f,
        -82.4f, -41.1f, -83.4f, -37.0f, -84.2f, -32.9f, -85.9f, -29.3f, -89.0f, -26.8f, -92.3f, -24.4f,
        -95.5f, -21.9f, -98.3f, -19.4f, -100.9f, -16.7f, -103.4f, -13.7f, -105.8f, -10.5f, -108.0f, -7.0f,
        -110.0f, -3.3f, -111.7f, 0.4f, -113.0f, 4.3f, -114.0f, 8.4f, -114.6f, 12.4f, -114.1f, 16.5f,
        -113.3f, 20.6f, -111.9f, 24.5f, -109.7f, 28.0f, -107.2f, 30.9f, -104.4f, 33.4f, -101.1f, 35.7f,
        -97.3f, 37.4f, -93.3f, 38.5f, -89.2f, 39.3f, -84.9f, 39.3f, -80.7f, 38.6f, -76.7f, 37.6f,
        -72.8f, 36.2f, -69.4f, 35.6f, -67.6f, 38.3f, -66.9f, 42.5f, -65.9f, 46.6f, -64.5f, 50.5f,
        -63.1f, 54.3f, -61.3f, 58.0f, -59.0f, 61.5f, -56.6f, 64.6f, -54.1f, 67.7f, -51.4f, 70.4f,
        -48.2f, 72.9f, -44.9f, 75.4f, -41.4f, 77.6f, -37.8f, 79.5f, -34.0f, 81.0f, -30.1f, 82.4f,
        -26.1f, 83.5f, -21.9f, 84.3f, -17.6f, 84.5f, -13.3f, 84.1f, -9.5f, 82.5f, -5.8f, 80.5f,
        -1.9f, 79.2f, 2.1f, 79.0f, 6.0f, 80.3f, 9.6f, 82.4f, 13.4f, 84.0f, 17.7f, 84.5f,
        22.0f, 84.3f, 26.1f, 83.5f, 30.2f, 82.5f, 34.2f, 81.4f, 38.0f, 79.8f, 41.6f, 77.9f,
        45.2f, 75.7f, 48.5f, 73.4f, 51.5f, 71.0f, 54.3f, 68.3f, 56.7f, 65.1f, 59.2f, 62.0f,
        61.5f, 58.6f, 63.4f, 55.0f, 64.9f, 51.1f, 66.2f, 47.2f, 67.1f, 43.1f, 67.6f, 38.9f,
        68.9f, 35.8f, 72.1f, 36.1f, 75.9f, 37.4f, 80.0f, 38.5f, 84.1f, 39.3f, 88.4f, 39.4f,
        92.7f, 38.9f, 96.7f, 37.8f, 100.4f, 36.0f, 103.9f, 33.9f, 107.0f, 31.3f, 109.4f, 28.1f,
        111.5f, 24.6f, 113.3f, 20.9f, 114.3f, 16.8f, 114.4f, 12.5f, 114.0f, 8.2f, 113.0f, 4.1f,
        111.7f, 0.2f, 110.2f, -3.6f, 108.1f, -7.3f, 105.8f, -10.7f, 103.4f, -13.9f, 101.0f, -17.0f,
        98.3f, -19.8f, 95.4f, -22.3f, 92.4f, -24.8f, 89.0f, -27.0f, 85.9f, -29.5f, 84.6f, -33.3f,
        84.2f, -37.6f, 83.5f, -41.7f, 82.4f, -45.7f, 80.8f, -49.6f, 78.9f, -53.2f, 76.6f, -56.5f,
        74.3f, -59.8f, 71.6f, -62.4f, 68.4f, -64.9f, 64.9f, -67.1f, 61.3f, -69.0f, 57.4f, -70.6f,
        53.4f, -71.7f, 49.1f, -72.0f, 44.6f, -72.0f, 40.5f, -72.5f, 37.4f, -74.6f, 34.8f, -77.5f,
        32.3f, -80.7f, 29.3f, -83.3f, 26.1f, -85.7f, 22.6f, -88.0f, 18.9f, -89.8f, 15.0f, -91.0f,
        10.9f, -92.0f, 6.8f, -92.8f, 2.4f, -93.0f, -2.0f, -93.0f
    )

    val WOOL_HOLE = floatArrayOf(
        -1.0f, -81.9f, 3.7f, -81.9f, 8.5f, -81.3f, 13.0f, -79.9f, 17.3f, -77.9f, 21.2f, -75.4f,
        24.4f, -72.4f, 27.1f, -68.8f, 29.5f, -64.7f, 31.5f, -61.0f, 34.8f, -59.8f, 39.3f, -60.4f,
        44.1f, -60.9f, 48.7f, -60.4f, 53.3f, -59.5f, 57.8f, -57.8f, 61.8f, -55.4f, 65.1f, -52.3f,
        67.9f, -48.7f, 70.2f, -44.5f, 71.9f, -40.1f, 72.8f, -35.4f, 72.8f, -30.4f, 72.8f, -26.0f,
        75.1f, -22.7f, 79.0f, -20.3f, 83.0f, -17.6f, 86.8f, -14.9f, 90.0f, -12.0f, 92.9f, -8.8f,
        95.7f, -5.2f, 98.2f, -1.2f, 100.4f, 3.0f, 102.1f, 7.4f, 102.6f, 12.1f, 100.9f, 15.7f,
        96.9f, 16.6f, 92.4f, 15.2f, 88.1f, 13.1f, 84.0f, 10.8f, 80.1f, 8.1f, 76.3f, 5.3f,
        72.6f, 2.6f, 69.1f, -0.1f, 65.9f, -3.1f, 62.7f, -5.8f, 58.8f, -7.3f, 54.4f, -6.7f,
        49.5f, -6.1f, 44.6f, -6.4f, 40.1f, -8.0f, 36.1f, -10.3f, 32.9f, -13.2f, 30.0f, -15.2f,
        26.7f, -13.7f, 23.2f, -10.7f, 19.7f, -7.9f, 15.7f, -5.5f, 11.4f, -3.6f, 6.8f, -2.3f,
        1.8f, -2.0f, -3.2f, -2.2f, -8.0f, -3.0f, -12.6f, -4.4f, -16.8f, -6.4f, -20.7f, -9.1f,
        -23.8f, -12.0f, -26.9f, -14.5f, -30.2f, -14.6f, -33.5f, -12.1f, -37.1f, -9.2f, -41.3f, -7.2f,
        -46.0f, -6.2f, -51.0f, -6.2f, -55.8f, -7.0f, -60.2f, -7.2f, -63.7f, -5.0f, -66.9f, -2.0f,
        -70.2f, 0.9f, -73.5f, 3.8f, -77.1f, 6.5f, -81.1f, 9.2f, -85.1f, 11.8f, -89.3f, 14.0f,
        -93.6f, 15.9f, -98.0f, 16.8f, -101.4f, 15.0f, -102.5f, 11.1f, -101.8f, 6.6f, -100.0f, 2.2f,
        -97.6f, -1.9f, -95.0f, -5.8f, -92.1f, -9.3f, -89.2f, -12.3f, -86.0f, -15.3f, -82.4f, -18.0f,
        -78.4f, -20.4f, -74.5f, -22.8f, -72.2f, -26.1f, -72.3f, -30.6f, -72.1f, -35.5f, -71.0f, -40.1f,
        -69.2f, -44.5f, -66.8f, -48.6f, -64.1f, -52.2f, -60.9f, -55.2f, -57.0f, -57.5f, -52.7f, -59.6f,
        -48.1f, -60.8f, -43.2f, -61.4f, -38.3f, -61.2f, -33.7f, -60.5f, -30.0f, -61.6f, -27.6f, -65.2f,
        -25.2f, -69.2f, -22.3f, -72.7f, -18.7f, -75.5f, -14.7f, -78.0f, -10.4f, -79.9f, -5.8f, -81.3f
    )

    val FACE_HOLE = floatArrayOf(
        -30.0f, -3.0f, -27.1f, -2.5f, -24.4f, -0.6f, -21.4f, 1.4f, -18.2f, 3.0f, -14.9f, 4.4f,
        -11.5f, 5.5f, -8.0f, 6.4f, -4.4f, 7.0f, -0.7f, 7.4f, 3.1f, 7.3f, 6.7f, 6.6f,
        10.3f, 6.0f, 13.7f, 5.0f, 17.1f, 3.8f, 20.3f, 2.2f, 23.5f, 0.4f, 26.5f, -1.5f,
        29.4f, -2.8f, 32.5f, -2.0f, 35.8f, -0.5f, 39.0f, 1.0f, 42.4f, 2.1f, 46.1f, 2.6f,
        49.3f, 3.6f, 50.9f, 6.3f, 51.5f, 9.9f, 52.1f, 13.6f, 53.0f, 17.1f, 53.8f, 20.6f,
        54.2f, 24.3f, 54.8f, 27.9f, 55.0f, 31.6f, 55.1f, 35.3f, 54.9f, 39.0f, 54.4f, 42.6f,
        53.3f, 46.1f, 52.0f, 49.4f, 50.3f, 52.6f, 48.3f, 55.5f, 46.1f, 58.0f, 44.0f, 60.4f,
        41.7f, 62.7f, 39.0f, 64.9f, 36.0f, 66.9f, 32.8f, 68.5f, 29.5f, 70.0f, 26.2f, 71.2f,
        22.7f, 72.1f, 19.2f, 73.0f, 15.6f, 73.8f, 11.9f, 74.1f, 8.2f, 74.4f, 4.5f, 74.9f,
        0.7f, 75.0f, -3.2f, 74.9f, -6.9f, 74.6f, -10.6f, 74.1f, -14.3f, 73.8f, -17.9f, 73.1f,
        -21.5f, 72.4f, -25.0f, 71.5f, -28.4f, 70.4f, -31.6f, 68.9f, -34.8f, 67.1f, -37.8f, 65.1f,
        -40.5f, 63.0f, -43.0f, 60.9f, -45.3f, 58.7f, -47.5f, 56.2f, -49.5f, 53.2f, -51.2f, 50.1f,
        -52.5f, 46.8f, -53.6f, 43.3f, -54.5f, 39.8f, -55.1f, 36.2f, -55.2f, 32.6f, -54.7f, 29.0f,
        -54.2f, 25.3f, -53.5f, 21.8f, -52.7f, 18.2f, -52.3f, 14.5f, -51.5f, 11.0f, -50.6f, 7.4f,
        -49.5f, 4.3f, -46.7f, 2.8f, -43.1f, 2.3f, -39.6f, 1.4f, -36.3f, 0.0f, -33.1f, -1.6f
    )
}

internal class SpringChannel(
    initial: Float = 0f,
    private val stiffness: Float = 200f,
    private val damping: Float = 24f
) {
    var value: Float = initial
    var target: Float = initial
    var velocity: Float = 0f

    fun step(dt: Float) {
        val force = (target - value) * stiffness - velocity * damping
        velocity += force * dt
        value += velocity * dt
    }

    fun impulse(dv: Float) {
        velocity += dv
    }
}

private data class MascotExpression(
    val eyeScaleL: Float,
    val eyeScaleR: Float,
    val eyeH: Float,
    val happyArc: Float,
    val sleepyArc: Float,
    val liftR: Float,
    val smile: Float
)

private data class MascotPose(
    val posX: Float,
    val posY: Float,
    val yaw: Float,
    val pitch: Float,
    val roll: Float,
    val scale: Float,
    val earL: Float,
    val earR: Float,
    val gazeBiasX: Float,
    val gazeBiasY: Float,
    val mouthOpen: Float,
    val blush: Float,
    val waveAmp: Float,
    val expr: MascotExpression
)

internal class SheepMascotEngine {
    var state: SheepMascotState = SheepMascotState.IDLE
        private set
    var liveAudioLevel: Float = 0f

    var time: Float = 0f
        private set
    private var accum: Float = 0f
    private val fixedDt = 1f / 120f

    val gazeX = SpringChannel(0f, 420f, 36f)
    val gazeY = SpringChannel(0f, 420f, 36f)
    val eyeScaleL = SpringChannel(1f, 260f, 26f)
    val eyeScaleR = SpringChannel(1f, 260f, 26f)
    val eyeH = SpringChannel(1f, 260f, 26f)
    val happyArc = SpringChannel(0f, 250f, 24f)
    val sleepyArc = SpringChannel(0f, 210f, 23f)
    val liftR = SpringChannel(0f, 240f, 24f)
    val smile = SpringChannel(0f, 220f, 23f)
    val blink = SpringChannel(0f, 560f, 38f)
    val mouthOpen = SpringChannel(0f, 260f, 24f)

    val posX = SpringChannel(0f, 170f, 22f)
    val posY = SpringChannel(0f, 170f, 22f)
    val dragX = SpringChannel(0f, 240f, 25f)
    val dragY = SpringChannel(0f, 240f, 25f)
    val yaw = SpringChannel(0f, 170f, 22f)
    val pitch = SpringChannel(0f, 170f, 22f)
    val roll = SpringChannel(0f, 155f, 21f)
    val scale = SpringChannel(1f, 240f, 25f)
    val squash = SpringChannel(0f, 260f, 25f)

    val woolLagX = SpringChannel(0f, 125f, 18f)
    val woolLagY = SpringChannel(0f, 125f, 18f)
    val earL = SpringChannel(0f, 130f, 18f)
    val earR = SpringChannel(0f, 130f, 18f)
    val blush = SpringChannel(0.16f, 100f, 17f)

    private val channels = listOf(
        gazeX, gazeY, eyeScaleL, eyeScaleR, eyeH, happyArc, sleepyArc, liftR, smile, blink, mouthOpen,
        posX, posY, dragX, dragY, yaw, pitch, roll, scale, squash, woolLagX, woolLagY, earL, earR, blush
    )

    val audioBands = FloatArray(5) { 0.16f }
    var audioEnergy: Float = 0f
        private set

    var isPressing: Boolean = false
    var dragTargetX: Float = 0f
    var dragTargetY: Float = 0f
    var petEnergy: Float = 0f
    private var petLean: Float = 0f
    private var lastPetX: Float? = null

    private var blinkTimer: Float = 2.4f
    private var blinkElapsed: Float = -1f
    private val blinkDuration: Float = 0.24f
    private var doubleBlinkQueued: Boolean = false

    // Deterministic mulberry32 PRNG
    private var rngState: UInt = 20261208u
    private fun nextRand(): Float {
        rngState += 0x6D2B79F5u
        var t = rngState
        t = (t xor (t shr 15)) * (t or 1u)
        t = t xor (t + ((t xor (t shr 7)) * (t or 61u)))
        return ((t xor (t shr 14)).toDouble() / 4294967296.0).toFloat()
    }

    private var idleClip: Int = -1
    private var idleClipTime: Float = 0f
    private var idleClipDur: Float = 0f
    private var nextIdleDelay: Float = 2.2f
    private var saccadeX: Float = 0f
    private var saccadeY: Float = 0f
    private var saccadeTimer: Float = 1.0f

    var rippleProgress: Float = -1f
    var rippleAmber: Boolean = false

    fun setState(next: SheepMascotState) {
        if (state == next) return
        state = next
        when (next) {
            SheepMascotState.QUESTION_ALERT -> {
                squash.impulse(-1.0f)
                posY.impulse(-20f)
                rippleProgress = 0f
                rippleAmber = true
            }
            SheepMascotState.HAPPY -> {
                squash.impulse(-0.8f)
                posY.impulse(-16f)
                rippleProgress = 0f
                rippleAmber = false
            }
            else -> squash.impulse(0.38f)
        }
    }

    fun triggerBlink(doubleBlink: Boolean = false) {
        blinkElapsed = 0f
        doubleBlinkQueued = doubleBlink
    }

    fun triggerPoke(nx: Float = 0f, ny: Float = 0f) {
        squash.impulse(1.45f)
        roll.impulse(nx * 0.6f)
        yaw.impulse(nx * 0.5f)
        pitch.impulse(ny * 0.4f)
        earL.impulse(-0.95f)
        earR.impulse(-0.95f)
        triggerBlink(false)
        rippleProgress = 0f
        rippleAmber = false
    }

    fun feedPetMove(nx: Float, ny: Float) {
        if (ny < -0.05f && ny > -0.85f && abs(nx) < 0.72f) {
            val prev = lastPetX
            if (prev != null) {
                val dx = abs(nx - prev)
                if (dx > 0.012f) {
                    petEnergy = (petEnergy + dx * 1.45f).coerceIn(0f, 1.2f)
                    petLean = lerp(petLean, nx * 0.08f, 0.25f)
                }
            }
            lastPetX = nx
        } else {
            lastPetX = null
        }
    }

    fun clearTouch() {
        isPressing = false
        lastPetX = null
    }

    fun step(dtRaw: Float) {
        val dtClamped = dtRaw.coerceAtMost(0.05f)
        accum += dtClamped
        while (accum >= fixedDt) {
            fixedStep(fixedDt)
            accum -= fixedDt
        }
    }

    private fun fixedStep(dt: Float) {
        time += dt
        val p = poseFor(state)

        petEnergy = (petEnergy - dt * 0.46f).coerceAtLeast(0f)
        if (petEnergy <= 0.1f) {
            petLean = lerp(petLean, 0f, (dt * 6f).coerceAtMost(1f))
        }

        // Natural 0.24s blink envelope
        blinkTimer -= dt
        if (blinkTimer <= 0f && blinkElapsed < 0f) {
            blinkTimer = if (state == SheepMascotState.SLEEPY) {
                1.9f + nextRand() * 1.5f
            } else {
                2.6f + nextRand() * 3.0f
            }
            triggerBlink(nextRand() < 0.16f)
        }

        var blinkVal = 0f
        if (blinkElapsed >= 0f) {
            blinkElapsed += dt
            val u = blinkElapsed / blinkDuration
            if (u >= 1f) {
                blinkElapsed = -1f
                if (doubleBlinkQueued) {
                    doubleBlinkQueued = false
                    blinkElapsed = 0f
                }
            } else {
                blinkVal = when {
                    u < 0.32f -> sin((u / 0.32f) * (PI.toFloat() / 2f))
                    u < 0.46f -> 1.0f
                    else -> 1f - sin(((u - 0.46f) / 0.54f) * (PI.toFloat() / 2f))
                }
            }
        }
        blink.target = blinkVal

        // Subtle micro-saccades
        saccadeTimer -= dt
        if (saccadeTimer <= 0f) {
            saccadeTimer = 0.9f + nextRand() * 1.8f
            saccadeX = (nextRand() - 0.5f) * 0.10f
            saccadeY = (nextRand() - 0.5f) * 0.06f
        }

        // PRNG idle micro-clips (no vertical floating!)
        var idleYaw = 0f
        var idlePitch = 0f
        var idleRoll = 0f
        var idleEarL = 0f
        var idleEarR = 0f
        if (state == SheepMascotState.IDLE || state == SheepMascotState.LISTENING || state == SheepMascotState.SLEEPY) {
            if (idleClip < 0) {
                nextIdleDelay -= dt
                if (nextIdleDelay <= 0f) {
                    idleClip = (nextRand() * 5f).toInt().coerceIn(0, 4)
                    idleClipTime = 0f
                    idleClipDur = 1.4f + nextRand() * 1.2f
                    if (idleClip == 4) {
                        triggerBlink(true)
                        idleClipDur = 0.65f
                    }
                }
            } else {
                idleClipTime += dt
                val u = (idleClipTime / idleClipDur).coerceIn(0f, 1f)
                val env = sin(u * PI.toFloat())
                when (idleClip) {
                    0 -> { idlePitch = -0.10f * env; idleYaw = 0.08f * env }
                    1 -> { idleRoll = 0.10f * env; idleEarL = -0.12f * env }
                    2 -> { idleEarR = -0.18f * sin(u * PI.toFloat() * 3f) }
                    3 -> { idleYaw = sin(u * PI.toFloat() * 2f) * 0.14f }
                }
                if (u >= 1f) {
                    idleClip = -1
                    nextIdleDelay = 2.0f + nextRand() * 2.5f
                }
            }
        } else {
            idleClip = -1
        }

        // Soundwave envelope driven by real DSP audioLevel when active, calm baseline otherwise
        val baseAmp = if (liveAudioLevel > 0.01f) {
            (p.waveAmp * 0.35f + liveAudioLevel * 0.95f).coerceIn(0.08f, 1f)
        } else {
            p.waveAmp
        }
        val pulse = 0.5f + 0.25f * sin(time * 7.3f) + 0.15f * sin(time * 13.7f) + 0.10f * cos(time * 21.1f)
        audioEnergy = lerp(audioEnergy, (baseAmp * pulse).coerceIn(0.04f, 1f), 0.20f)
        for (i in 0..4) {
            val bias = 1f - abs(i - 2) * 0.18f
            val targetBand = (baseAmp * bias * (0.45f + 0.55f * abs(sin(time * (5.5f + i * 2.1f) + i * 1.3f)))).coerceIn(0.1f, 1f)
            audioBands[i] = lerp(audioBands[i], targetBand, 0.26f)
        }

        // Zero idle vertical floating! Only hop/speak during active states or press
        val speakingBob = if (state == SheepMascotState.SPEAKING || state == SheepMascotState.TRANSCRIBING) {
            sin(time * 8.0f) * 1.5f * audioEnergy
        } else 0f
        val happyHop = if (state == SheepMascotState.HAPPY) abs(sin(time * 4.8f)) * -4.2f else 0f
        val reconnectScan = if (state == SheepMascotState.RECONNECTING) sin(time * 2.4f) * 0.15f else 0f

        val petActive = petEnergy > 0.25f
        val pressY = if (isPressing) 2.4f else 0f
        val pressScale = if (isPressing) -0.035f else 0f
        val pressSquash = if (isPressing) 0.05f else 0f

        dragX.target = if (isPressing) dragTargetX else 0f
        dragY.target = if (isPressing) dragTargetY else 0f

        posX.target = p.posX
        posY.target = p.posY + speakingBob + happyHop + pressY
        yaw.target = p.yaw + idleYaw + reconnectScan + dragX.value * 0.005f
        pitch.target = p.pitch + idlePitch + dragY.value * 0.004f
        roll.target = p.roll + idleRoll + petLean + (if (state == SheepMascotState.SPEAKING) sin(time * 3.6f) * 0.032f else 0f) + dragX.value * 0.003f
        scale.target = p.scale + pressScale
        squash.target = pressSquash

        woolLagX.target = (-posX.velocity * 0.03f - dragX.velocity * 0.015f).coerceIn(-4.5f, 4.5f)
        woolLagY.target = (-posY.velocity * 0.03f - dragY.velocity * 0.015f).coerceIn(-4.5f, 4.5f)

        val earFlutter = if (state == SheepMascotState.HAPPY) sin(time * 9f) * 0.08f else 0f
        earL.target = p.earL + idleEarL + earFlutter - roll.velocity * 0.03f
        earR.target = p.earR + idleEarR - earFlutter + roll.velocity * 0.03f

        gazeX.target = p.gazeBiasX + saccadeX + reconnectScan * 0.75f
        gazeY.target = p.gazeBiasY + saccadeY

        val expr = if (petActive) EXPR_SHY else p.expr
        eyeScaleL.target = expr.eyeScaleL
        eyeScaleR.target = expr.eyeScaleR
        eyeH.target = expr.eyeH
        happyArc.target = expr.happyArc
        sleepyArc.target = expr.sleepyArc
        liftR.target = expr.liftR
        smile.target = expr.smile

        mouthOpen.target = when (state) {
            SheepMascotState.SPEAKING -> (0.18f + audioEnergy * 0.80f).coerceIn(0f, 1f)
            SheepMascotState.TRANSCRIBING -> audioEnergy * 0.20f
            else -> p.mouthOpen
        }
        blush.target = if (petActive) 0.82f else p.blush

        for (c in channels) c.step(dt)

        if (rippleProgress >= 0f) {
            rippleProgress += dt / 0.58f
            if (rippleProgress >= 1f) rippleProgress = -1f
        }
    }

    private companion object {
        val EXPR_NEUTRAL = MascotExpression(1.00f, 1.00f, 1.00f, 0f, 0f, 0f, 0f)
        val EXPR_FOCUSED = MascotExpression(1.04f, 1.04f, 1.12f, 0f, 0f, 0f, 0f)
        val EXPR_HAPPY = MascotExpression(1.00f, 1.00f, 1.00f, 1f, 0f, 0f, 0.85f)
        val EXPR_SHY = MascotExpression(1.05f, 1.05f, 1.00f, 1f, 0f, 0f, 1.00f)
        val EXPR_SURPRISED = MascotExpression(1.28f, 1.28f, 1.22f, 0f, 0f, 0f, 0f)
        val EXPR_THINKING = MascotExpression(0.96f, 0.96f, 0.92f, 0f, 0f, 0f, 0f)
        val EXPR_SLEEPY = MascotExpression(1.00f, 1.00f, 1.00f, 0f, 1f, 0f, 0f)
        val EXPR_CONFUSED = MascotExpression(1.16f, 0.78f, 0.95f, 0f, 0f, -3.2f, 0f)

        fun poseFor(state: SheepMascotState): MascotPose = when (state) {
            SheepMascotState.IDLE -> MascotPose(0f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 0f, 0.16f, 0.14f, EXPR_NEUTRAL)
            SheepMascotState.LISTENING -> MascotPose(0f, -2f, 0.05f, -0.04f, -0.02f, 1.015f, -0.22f, -0.22f, 0.12f, -0.10f, 0f, 0.20f, 0.58f, EXPR_FOCUSED)
            SheepMascotState.TRANSCRIBING -> MascotPose(0f, 0f, -0.04f, 0.04f, 0.02f, 1f, -0.14f, -0.14f, 0f, 0.05f, 0.05f, 0.22f, 0.85f, EXPR_FOCUSED)
            SheepMascotState.THINKING -> MascotPose(0f, -2f, 0.10f, -0.10f, 0.05f, 0.99f, -0.08f, 0.06f, 0.45f, -0.55f, 0f, 0.10f, 0.22f, EXPR_THINKING)
            SheepMascotState.QUESTION_ALERT -> MascotPose(0f, -5f, 0f, -0.05f, 0f, 1.045f, -0.34f, -0.34f, 0f, -0.10f, 0.30f, 0.30f, 0.72f, EXPR_SURPRISED)
            SheepMascotState.SPEAKING -> MascotPose(0f, -2f, 0f, 0f, 0.035f, 1.015f, -0.10f, -0.10f, 0f, 0f, 0.60f, 0.32f, 0.92f, EXPR_HAPPY)
            SheepMascotState.CATCHUP -> MascotPose(0f, 0f, -0.10f, 0.04f, 0.16f, 1f, -0.26f, 0.14f, -0.20f, -0.15f, 0.06f, 0.18f, 0.35f, EXPR_CONFUSED)
            SheepMascotState.HAPPY -> MascotPose(0f, -4f, 0f, -0.04f, 0f, 1.03f, -0.22f, -0.22f, 0f, 0f, 0.18f, 0.72f, 0.45f, EXPR_HAPPY)
            SheepMascotState.SLEEPY -> MascotPose(0f, 4f, 0.04f, 0.12f, -0.05f, 0.975f, 0.22f, 0.22f, 0f, 0.25f, 0f, 0.16f, 0.04f, EXPR_SLEEPY)
            SheepMascotState.RECONNECTING -> MascotPose(0f, 1f, 0.12f, 0.05f, -0.09f, 0.985f, 0.10f, -0.16f, 0f, 0f, 0.06f, 0.10f, 0.18f, EXPR_CONFUSED)
        }
    }
}

@Composable
fun SheepMascot(
    state: SheepMascotState = SheepMascotState.IDLE,
    audioLevel: Float = 0f,
    showSoundwave: Boolean = true,
    interactive: Boolean = true,
    modifier: Modifier = Modifier
) {
    val engine = remember { SheepMascotEngine() }
    val haptic = LocalHapticFeedback.current
    val currentHaptic by rememberUpdatedState(haptic)

    LaunchedEffect(state) {
        engine.setState(state)
    }
    LaunchedEffect(audioLevel) {
        engine.liveAudioLevel = audioLevel.coerceIn(0f, 1f)
    }

    var frameTick by remember { mutableLongStateOf(0L) }
    LaunchedEffect(engine) {
        var lastNanos = 0L
        while (true) {
            withFrameNanos { nanos ->
                if (lastNanos != 0L) {
                    val dt = (nanos - lastNanos) / 1_000_000_000f
                    engine.step(dt)
                }
                lastNanos = nanos
                frameTick = nanos
            }
        }
    }

    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val inkColor = if (isDark) Color(0xFFEAE7E0) else Color(0xFF414141)
    val fillColor = if (isDark) Color(0xFF20232B) else Color(0xFFFFFFFF)
    val waveColor = Color(0xFFA6B396)
    val amberColor = Color(0xFFD97706)

    // Pre-allocated Paths reused every frame for zero GC pressure
    val fillPath = remember { Path() }
    val evenOddPath = remember { Path().apply { fillType = PathFillType.EvenOdd } }
    val featurePath = remember { Path() }

    val touchModifier = if (interactive) {
        Modifier.pointerInput(engine) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                engine.isPressing = true
                val cx = size.width * 0.5f
                val cy = size.height * 0.5f
                val downPos = down.position
                var maxMoved = 0f

                while (true) {
                    val event = awaitPointerEvent()
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    if (!change.pressed) break
                    val dx = change.position.x - downPos.x
                    val dy = change.position.y - downPos.y
                    maxMoved = maxOf(maxMoved, hypot(dx, dy))
                    engine.dragTargetX = tanh(dx / 60f) * 28f
                    engine.dragTargetY = tanh(dy / 60f) * 28f
                    val nx = ((change.position.x - cx) / (size.width * 0.5f)).coerceIn(-1f, 1f)
                    val ny = ((change.position.y - cy) / (size.height * 0.5f)).coerceIn(-1f, 1f)
                    engine.feedPetMove(nx, ny)
                }
                engine.clearTouch()
                if (maxMoved < 14f) {
                    val nx = ((downPos.x - cx) / (size.width * 0.5f)).coerceIn(-1f, 1f)
                    val ny = ((downPos.y - cy) / (size.height * 0.5f)).coerceIn(-1f, 1f)
                    engine.triggerPoke(nx, ny)
                    currentHaptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                } else {
                    engine.squash.impulse(-0.6f)
                }
            }
        }
    } else {
        Modifier
    }

    Box(modifier = modifier.then(touchModifier)) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            // Read frameTick inside Canvas draw scope only so parent never recomposes
            @Suppress("UNUSED_VARIABLE")
            val tick = frameTick

            val w = size.width
            val h = size.height
            val unit = min(w, h)
            val s = (unit / 340f) * (if (showSoundwave) 0.92f else 1.24f)
            val cx = w * 0.5f
            val cy = h * (if (showSoundwave) 0.43f else 0.51f)

            val px = cx + (engine.posX.value + engine.dragX.value) * (unit / 340f)
            val py = cy + (engine.posY.value + engine.dragY.value) * (unit / 340f)

            // Sonar alert ring
            if (engine.state == SheepMascotState.QUESTION_ALERT) {
                val pulse = (engine.time * 1.35f) % 1f
                drawCircle(
                    color = amberColor.copy(alpha = (1f - pulse) * 0.42f),
                    radius = (112f + pulse * 46f) * s,
                    center = Offset(px, py),
                    style = Stroke(width = (3f * s).coerceAtLeast(1.5f))
                )
            }
            if (engine.rippleProgress >= 0f) {
                val u = engine.rippleProgress.coerceIn(0f, 1f)
                val col = if (engine.rippleAmber) amberColor else waveColor
                drawCircle(
                    color = col.copy(alpha = (1f - u) * 0.40f),
                    radius = (108f + u * 42f) * s,
                    center = Offset(px, py),
                    style = Stroke(width = (2.5f * s).coerceAtLeast(1.2f))
                )
            }

            // Unified elliptical look rig (guarantees zero eye collision)
            val rawLx = engine.gazeX.value + engine.yaw.value * 0.50f
            val rawLy = engine.gazeY.value + engine.pitch.value * 0.50f
            val lMag = hypot(rawLx, rawLy)
            val lx = if (lMag > 1f) rawLx / lMag else rawLx
            val ly = if (lMag > 1f) rawLy / lMag else rawLy
            val faceShiftX = lx * 13.5f
            val faceShiftY = ly * 7.5f

            translate(left = px, top = py) {
                rotate(degrees = engine.roll.value * (180f / PI.toFloat()), pivot = Offset.Zero) {
                    val sc = s * engine.scale.value
                    scale(scaleX = sc, scaleY = sc, pivot = Offset.Zero) {
                        val earL = engine.earL.value
                        val earR = engine.earR.value
                        val woolLagX = engine.woolLagX.value
                        val woolLagY = engine.woolLagY.value
                        val sq = engine.squash.value

                        // 1. Interior white/dark fill
                        fillPath.reset()
                        addDeformedContour(
                            fillPath, SheepMascotGeometry.OUTER,
                            earL, earR, woolLagX, woolLagY, sq, faceShiftX
                        )
                        drawPath(fillPath, color = fillColor)

                        // 2. Main charcoal ink (outer + woolHole + faceHole with EvenOdd fill)
                        evenOddPath.reset()
                        addDeformedContour(
                            evenOddPath, SheepMascotGeometry.OUTER,
                            earL, earR, woolLagX, woolLagY, sq, faceShiftX
                        )
                        addDeformedContour(
                            evenOddPath, SheepMascotGeometry.WOOL_HOLE,
                            earL, earR, woolLagX, woolLagY, sq, faceShiftX
                        )
                        addDeformedContour(
                            evenOddPath, SheepMascotGeometry.FACE_HOLE,
                            earL, earR, woolLagX, woolLagY, sq, faceShiftX
                        )
                        drawPath(evenOddPath, color = inkColor)

                        // 3. Facial features
                        val halfGap = 28.2f * (1f - abs(lx) * 0.08f).coerceIn(0.90f, 1.0f)
                        val exL = faceShiftX - halfGap
                        val exR = faceShiftX + halfGap
                        val eyL = 23.5f + faceShiftY
                        val eyR = 23.5f + faceShiftY + engine.liftR.value
                        val mx = faceShiftX * 1.12f
                        val my = 50.5f + faceShiftY * 1.08f

                        // Cheek blush
                        val blushAlpha = (engine.blush.value * 0.42f).coerceIn(0f, 0.52f)
                        if (blushAlpha > 0.02f) {
                            for (side in intArrayOf(-1, 1)) {
                                val bx = faceShiftX + side * 38f
                                val by = 37f + faceShiftY
                                drawOval(
                                    brush = Brush.radialGradient(
                                        colors = listOf(
                                            Color(0xFFF28894).copy(alpha = blushAlpha),
                                            Color.Transparent
                                        ),
                                        center = Offset(bx, by),
                                        radius = 14f
                                    ),
                                    topLeft = Offset(bx - 14f, by - 8.5f),
                                    size = Size(28f, 17f)
                                )
                            }
                        }

                        // Pure vector eyes
                        drawSheepEye(
                            path = featurePath,
                            ex = exL,
                            ey = eyL,
                            eyeScale = engine.eyeScaleL.value,
                            eyeH = engine.eyeH.value,
                            happyArc = engine.happyArc.value,
                            sleepyArc = engine.sleepyArc.value,
                            blink = engine.blink.value,
                            color = inkColor
                        )
                        drawSheepEye(
                            path = featurePath,
                            ex = exR,
                            ey = eyR,
                            eyeScale = engine.eyeScaleR.value,
                            eyeH = engine.eyeH.value,
                            happyArc = engine.happyArc.value,
                            sleepyArc = engine.sleepyArc.value,
                            blink = engine.blink.value,
                            color = inkColor
                        )

                        // Official rounded 'Y' / talking lamb mouth
                        if (engine.mouthOpen.value > 0.14f) {
                            val ow = 7.5f + engine.mouthOpen.value * 3.5f
                            val oh = 4.5f + engine.mouthOpen.value * 7.2f
                            drawOval(
                                color = inkColor,
                                topLeft = Offset(mx - ow, my + 2f - oh),
                                size = Size(ow * 2f, oh * 2f)
                            )
                        } else {
                            val sm = engine.smile.value
                            featurePath.reset()
                            featurePath.moveTo(mx - 9.5f, my - 4.5f * (1f - sm * 0.6f))
                            featurePath.quadraticTo(mx - 4.0f, my + 2.0f + sm * 4.5f, mx, my + 0.5f)
                            featurePath.quadraticTo(mx + 4.0f, my + 2.0f + sm * 4.5f, mx + 9.5f, my - 4.5f * (1f - sm * 0.6f))
                            if (sm < 0.6f) {
                                featurePath.moveTo(mx, my + 0.5f)
                                featurePath.lineTo(mx, my + 8.8f * (1f - sm * 0.65f))
                            }
                            drawPath(
                                path = featurePath,
                                color = inkColor,
                                style = Stroke(width = 5.4f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                            )
                        }

                        // 3 Grok thinking orbs floating cleanly above wool crown
                        if (engine.state == SheepMascotState.THINKING) {
                            for (i in 0..2) {
                                val phase = engine.time * 4.2f - i * 0.75f
                                val dy = -114f + sin(phase) * 5.0f
                                val dr = 5.2f + sin(phase) * 1.1f
                                drawCircle(
                                    color = inkColor.copy(alpha = 0.92f),
                                    radius = dr,
                                    center = Offset((i - 1) * 22f, dy)
                                )
                            }
                        }

                        // Minimalist vector 'z' for sleepy state
                        if (engine.state == SheepMascotState.SLEEPY) {
                            val zu = (engine.time * 0.55f) % 1f
                            val zAlpha = (sin(zu * PI.toFloat()) * 0.85f).coerceIn(0f, 1f)
                            val zx = 82f
                            val zy = -80f - zu * 24f
                            featurePath.reset()
                            featurePath.moveTo(zx - 6f, zy - 7f)
                            featurePath.lineTo(zx + 6f, zy - 7f)
                            featurePath.lineTo(zx - 6f, zy + 7f)
                            featurePath.lineTo(zx + 6f, zy + 7f)
                            drawPath(
                                path = featurePath,
                                color = inkColor.copy(alpha = zAlpha * 0.6f),
                                style = Stroke(width = 3.2f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                            )
                        }

                        // Reconnecting amber indicator dot
                        if (engine.state == SheepMascotState.RECONNECTING) {
                            val pulse = 0.45f + 0.55f * sin(engine.time * 5f)
                            drawCircle(
                                color = Color(0xFFF59E0B).copy(alpha = pulse),
                                radius = 8.5f,
                                center = Offset(88f, -82f)
                            )
                        }
                    }
                }
            }

            // 4. Exact official 7-bar sage-green soundwave
            if (showSoundwave) {
                val wy = py + 106f * s
                val strokeW = (7.2f * s).coerceAtLeast(2.2f)
                drawLine(
                    color = waveColor,
                    start = Offset(px - 82f * s, wy),
                    end = Offset(px - 49f * s, wy),
                    strokeWidth = strokeW,
                    cap = StrokeCap.Round
                )
                drawLine(
                    color = waveColor,
                    start = Offset(px + 49f * s, wy),
                    end = Offset(px + 82f * s, wy),
                    strokeWidth = strokeW,
                    cap = StrokeCap.Round
                )
                val xs = floatArrayOf(-30.5f, -15.2f, 0f, 15.2f, 30.5f)
                val maxH = floatArrayOf(8.5f, 13.5f, 19.0f, 13.5f, 8.5f)
                for (i in 0..4) {
                    val bx = px + xs[i] * s
                    val bh = (3.5f + engine.audioBands[i] * maxH[i]) * s
                    drawLine(
                        color = waveColor,
                        start = Offset(bx, wy - bh),
                        end = Offset(bx, wy + bh),
                        strokeWidth = strokeW,
                        cap = StrokeCap.Round
                    )
                }
            }
        }
    }
}

private fun DrawScope.drawSheepEye(
    path: Path,
    ex: Float,
    ey: Float,
    eyeScale: Float,
    eyeH: Float,
    happyArc: Float,
    sleepyArc: Float,
    blink: Float,
    color: Color
) {
    val arcBlend = maxOf(happyArc, sleepyArc).coerceIn(0f, 1f)
    val capW = 9.5f * eyeScale
    val capH = 16.5f * eyeScale * eyeH * (1f - blink * 0.88f)
    val halfSpan = lerp(0f, 11.5f * eyeScale, arcBlend)
    val archLift = (happyArc - sleepyArc * 0.82f) * 9.5f * (1f - blink * 0.75f)
    val thick = lerp(capW, 7.0f, arcBlend * 0.85f).coerceAtLeast(2f)
    val halfH = ((capH - capW) * 0.5f * (1f - arcBlend)).coerceAtLeast(0.5f)

    path.reset()
    if (arcBlend < 0.04f) {
        path.moveTo(ex, ey - halfH)
        path.lineTo(ex, ey + halfH)
    } else {
        path.moveTo(ex - halfSpan, ey + archLift * 0.45f)
        path.quadraticTo(ex, ey - archLift * 0.88f, ex + halfSpan, ey + archLift * 0.45f)
    }
    drawPath(
        path = path,
        color = color,
        style = Stroke(width = thick, cap = StrokeCap.Round, join = StrokeJoin.Round)
    )

    if (arcBlend < 0.35f && blink < 0.4f) {
        val glossAlpha = (1f - arcBlend / 0.35f) * (1f - blink / 0.4f) * 0.75f
        drawCircle(
            color = Color.White.copy(alpha = glossAlpha),
            radius = (thick * 0.17f).coerceAtLeast(1.0f),
            center = Offset(ex - thick * 0.16f, ey - halfH * 0.45f - thick * 0.10f)
        )
    }
}

private fun addDeformedContour(
    path: Path,
    pts: FloatArray,
    earL: Float,
    earR: Float,
    woolLagX: Float,
    woolLagY: Float,
    squash: Float,
    parallaxX: Float
) {
    val n = pts.size / 2
    val sq = squash.coerceIn(-0.11f, 0.13f)
    for (i in 0 until n) {
        var px = pts[i * 2]
        var py = pts[i * 2 + 1]

        val wEarL = sigmoid((-px - 50f) / 7.5f) * sigmoid((46f - py) / 8.0f)
        val wEarR = sigmoid((px - 50f) / 7.5f) * sigmoid((46f - py) / 8.0f)

        if (wEarL > 0.005f && abs(earL) > 1e-4f) {
            val hx = -58f
            val hy = -4f
            val dx = px - hx
            val dy = py - hy
            val a = earL * wEarL
            val c = cos(a)
            val s = sin(a)
            px = hx + dx * c - dy * s
            py = hy + dx * s + dy * c
        }
        if (wEarR > 0.005f && abs(earR) > 1e-4f) {
            val hx = 58f
            val hy = -4f
            val dx = px - hx
            val dy = py - hy
            val a = -earR * wEarR
            val c = cos(a)
            val s = sin(a)
            px = hx + dx * c - dy * s
            py = hy + dx * s + dy * c
        }

        val wCrown = sigmoid((-py - 6f) / 14f)
        px += woolLagX * wCrown * 0.9f - parallaxX * 0.18f * (wEarL + wEarR)
        py += woolLagY * wCrown * 0.9f

        val sx = 1f + sq * (0.45f + 0.55f * wCrown)
        val sy = 1f / sx
        px *= sx
        py *= sy

        if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
    }
    path.close()
}

private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t
private fun sigmoid(x: Float): Float = 1f / (1f + exp(-x.coerceIn(-12f, 12f)))
