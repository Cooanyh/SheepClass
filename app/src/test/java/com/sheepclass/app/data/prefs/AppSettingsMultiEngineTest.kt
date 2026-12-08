package com.sheepclass.app.data.prefs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppSettingsMultiEngineTest {

    @Test
    fun validatesCredentialsAndPricingPerAsrEngine() {
        val siliconFlow = AppSettings(
            asrEngineType = AsrEngineType.OPENAI_AUDIO_SEGMENT,
            asrOpenAiBaseUrl = "https://api.siliconflow.cn/v1",
            asrOpenAiApiKey = "sk-sf",
            asrOpenAiModel = "TeleAI/TeleSpeechASR"
        )
        assertTrue(siliconFlow.hasValidAsrCredentials())
        assertEquals(0.0f, siliconFlow.effectiveAsrPricePerMinuteCny(), 1e-6f)

        val localCustomNoKey = AppSettings(
            asrEngineType = AsrEngineType.OPENAI_AUDIO_SEGMENT,
            asrOpenAiBaseUrl = "http://192.168.1.10:8000/v1",
            asrOpenAiApiKey = "",
            asrOpenAiModel = "faster-whisper"
        )
        assertTrue(localCustomNoKey.hasValidAsrCredentials())
        assertEquals(0.0f, localCustomNoKey.effectiveAsrPricePerMinuteCny(), 1e-6f)

        val dashQwen = AppSettings(
            asrEngineType = AsrEngineType.DASHSCOPE_QWEN_SEGMENT,
            asrDashScopeApiKey = "ds-key"
        )
        assertTrue(dashQwen.hasValidAsrCredentials())
        assertEquals(0.0132f, dashQwen.effectiveAsrPricePerMinuteCny(), 1e-6f)

        val dashRealtimeBlank = AppSettings(
            asrEngineType = AsrEngineType.DASHSCOPE_REALTIME,
            asrDashScopeApiKey = ""
        )
        assertFalse(dashRealtimeBlank.hasValidAsrCredentials())
    }

    @Test
    fun effectiveRefineLlmSettingsRespectsSeparateToggle() {
        val settings = AppSettings(
            llmEnabled = true,
            llmProviderId = "deepseek",
            llmBaseUrl = "https://api.deepseek.com/v1",
            llmApiKey = "ds-main",
            llmModel = "deepseek-chat",
            llmInputPricePerMillionCny = 2.0f,
            llmOutputPricePerMillionCny = 8.0f,
            refineLlmSeparate = true,
            refineLlmProviderId = "siliconflow",
            refineLlmBaseUrl = "https://api.siliconflow.cn/v1",
            refineLlmApiKey = "sf-refine",
            refineLlmModel = "Qwen/Qwen2.5-7B-Instruct",
            refineLlmInputPricePerMillionCny = 0.0f,
            refineLlmOutputPricePerMillionCny = 0.0f
        )
        assertTrue(settings.hasValidRefineLlmCredentials())
        val effective = settings.effectiveRefineLlmSettings()
        assertEquals("sf-refine", effective.llmApiKey)
        assertEquals("Qwen/Qwen2.5-7B-Instruct", effective.llmModel)
        assertEquals(0.0f, effective.llmInputPricePerMillionCny, 1e-6f)

        val shared = settings.copy(refineLlmSeparate = false).effectiveRefineLlmSettings()
        assertEquals("ds-main", shared.llmApiKey)
        assertEquals("deepseek-chat", shared.llmModel)
    }
}
