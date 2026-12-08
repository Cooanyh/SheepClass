package com.sheepclass.app.asr

import com.sheepclass.app.data.prefs.AsrEngineType
import okhttp3.OkHttpClient

object AsrEngineFactory {
    fun create(
        engineType: AsrEngineType,
        wsOkHttpClient: OkHttpClient,
        httpOkHttpClient: OkHttpClient,
        localModelManager: LocalModelManager? = null
    ): AsrEngine {
        return when (engineType) {
            AsrEngineType.OPENAI_AUDIO_SEGMENT -> OpenAiAudioSegmentAsrEngine(httpOkHttpClient)
            AsrEngineType.DASHSCOPE_QWEN_SEGMENT -> DashScopeQwenSegmentAsrEngine(httpOkHttpClient)
            AsrEngineType.DASHSCOPE_REALTIME -> DashScopeRealtimeAsrEngine(wsOkHttpClient)
            AsrEngineType.LOCAL_OFFLINE -> LocalOfflineAsrEngine(
                requireNotNull(localModelManager) { "LocalModelManager is required for LOCAL_OFFLINE" }
            )
            AsrEngineType.VOLC_REALTIME -> VolcRealtimeAsrEngine(wsOkHttpClient)
        }
    }
}
