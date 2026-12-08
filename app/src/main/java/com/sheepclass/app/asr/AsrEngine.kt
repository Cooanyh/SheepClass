package com.sheepclass.app.asr

import com.sheepclass.app.audio.VadGateResult
import com.sheepclass.app.data.prefs.AppSettings
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow

sealed interface AsrEngineEvent {
    data class DraftUpdated(val text: String) : AsrEngineEvent

    data class UtteranceFinalized(val utterances: List<FinalizedUtterance>) : AsrEngineEvent

    data class AudioBilled(
        val durationMs: Long,
        val providerId: String,
        val modelName: String
    ) : AsrEngineEvent

    data class ErrorOccurred(
        val code: Int,
        val message: String,
        val fatal: Boolean
    ) : AsrEngineEvent
}

interface AsrEngine {
    val connectionState: StateFlow<AsrConnectionState>
    val events: SharedFlow<AsrEngineEvent>

    fun start(
        settings: AppSettings,
        hotwords: List<String>,
        uid: String
    )

    fun onAudioFrame(
        vadResult: VadGateResult,
        boostedFrames: List<ShortArray>,
        currentElapsedMs: Long
    )

    suspend fun finishAndClose(waitForLastMs: Long = 1200L)

    fun closeImmediately()
}
