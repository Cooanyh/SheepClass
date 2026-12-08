package com.sheepclass.app.ui.components

import com.sheepclass.app.RecordingState
import com.sheepclass.app.SessionRuntimeState
import com.sheepclass.app.asr.AsrConnectionState
import com.sheepclass.app.data.db.TeacherQuestionEntity
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SheepMascotStateTest {

    @Test
    fun resolveClassroomMascotStateFollowsPriorityOrder() {
        val question = TeacherQuestionEntity(
            id = 1L,
            sessionId = 1L,
            questionText = "红黑树为什么最多两次旋转？",
            shortAnswer = "局部黑高平衡",
            detailedAnswer = "",
            createdAt = 1L
        )
        assertEquals(
            SheepMascotState.QUESTION_ALERT,
            resolveClassroomMascotState(
                SessionRuntimeState(
                    recordingState = RecordingState.RECORDING,
                    activeTeacherQuestion = question,
                    refiningCount = 1
                ),
                hasSegments = true
            )
        )
        assertEquals(
            SheepMascotState.THINKING,
            resolveClassroomMascotState(
                SessionRuntimeState(
                    recordingState = RecordingState.RECORDING,
                    refiningCount = 1,
                    connectionState = AsrConnectionState.RECONNECTING
                ),
                hasSegments = true
            )
        )
        assertEquals(
            SheepMascotState.THINKING,
            resolveClassroomMascotState(
                SessionRuntimeState(),
                hasSegments = false,
                isChatThinking = true
            )
        )
        assertEquals(
            SheepMascotState.RECONNECTING,
            resolveClassroomMascotState(
                SessionRuntimeState(
                    recordingState = RecordingState.RECORDING,
                    connectionState = AsrConnectionState.RECONNECTING
                ),
                hasSegments = false
            )
        )
        assertEquals(
            SheepMascotState.SPEAKING,
            resolveClassroomMascotState(
                SessionRuntimeState(
                    recordingState = RecordingState.RECORDING,
                    catchupPoints = listOf("要点1")
                ),
                hasSegments = true
            )
        )
        assertEquals(
            SheepMascotState.SLEEPY,
            resolveClassroomMascotState(
                SessionRuntimeState(recordingState = RecordingState.PAUSED),
                hasSegments = true
            )
        )
        assertEquals(
            SheepMascotState.TRANSCRIBING,
            resolveClassroomMascotState(
                SessionRuntimeState(
                    recordingState = RecordingState.RECORDING,
                    draftText = "今天讲平衡树"
                ),
                hasSegments = false
            )
        )
        assertEquals(
            SheepMascotState.LISTENING,
            resolveClassroomMascotState(
                SessionRuntimeState(recordingState = RecordingState.RECORDING),
                hasSegments = false
            )
        )
        assertEquals(
            SheepMascotState.HAPPY,
            resolveClassroomMascotState(
                SessionRuntimeState(
                    recordingState = RecordingState.IDLE,
                    isSessionEnded = true
                ),
                hasSegments = true
            )
        )
        assertEquals(
            SheepMascotState.IDLE,
            resolveClassroomMascotState(SessionRuntimeState(), hasSegments = false)
        )
    }

    @Test
    fun mascotEngineStaysSteadyAtRestAndRespondsToPoke() {
        val engine = SheepMascotEngine()
        repeat(120) {
            engine.step(1f / 60f)
        }
        assertTrue(
            "Expected zero idle vertical float, got posY=${engine.posY.value}",
            abs(engine.posY.value) < 0.05f
        )

        engine.triggerPoke(0.4f, 0.2f)
        repeat(10) {
            engine.step(1f / 60f)
        }
        assertTrue(
            "Expected squash impulse after poke, got squash=${engine.squash.value}",
            abs(engine.squash.value) > 0.01f
        )
    }
}
