package com.sheepclass.app.data.prefs

enum class AsrAuthMode(val displayName: String) {
    SINGLE_KEY("新版单 Key (X-Api-Key)"),
    LEGACY_DUAL_KEY("旧版双 Key (AppKey + AccessKey)")
}

enum class AsrEngineType(val displayName: String, val shortName: String, val badge: String) {
    OPENAI_AUDIO_SEGMENT("免费云端 (推荐)", "免费云端", "0 元 · 不占内存"),
    DASHSCOPE_QWEN_SEGMENT("高精度云端 (按句)", "高精度云端", "约 2 毛/半h · 按句"),
    DASHSCOPE_REALTIME("高精度云端 (实时)", "高精度云端", "约 3 毛/半h · 逐字"),
    LOCAL_OFFLINE("本地离线模型", "本地离线", "0 元 · 免联网"),
    VOLC_REALTIME("火山豆包", "火山豆包", "原版流式")
}

enum class OpenAiAsrPreset(
    val displayName: String,
    val shortName: String,
    val baseUrl: String,
    val model: String,
    val pricePerMinCny: Float
) {
    SILICONFLOW_TELESPEECH(
        displayName = "硅基 TeleSpeech (免费·抗噪)",
        shortName = "硅基 TeleSpeech",
        baseUrl = "https://api.siliconflow.cn/v1",
        model = "TeleAI/TeleSpeechASR",
        pricePerMinCny = 0.0f
    ),
    SILICONFLOW_SENSEVOICE(
        displayName = "硅基 SenseVoice (免费·极速)",
        shortName = "硅基 SenseVoice",
        baseUrl = "https://api.siliconflow.cn/v1",
        model = "FunAudioLLM/SenseVoiceSmall",
        pricePerMinCny = 0.0f
    ),
    GROQ_WHISPER_TURBO(
        displayName = "Groq Whisper v3 Turbo",
        shortName = "Groq Whisper",
        baseUrl = "https://api.groq.com/openai/v1",
        model = "whisper-large-v3-turbo",
        pricePerMinCny = 0.005f
    ),
    CUSTOM(
        displayName = "自定义 / 自建服务",
        shortName = "自定义/自建",
        baseUrl = "",
        model = "",
        pricePerMinCny = 0.0f
    )
}

enum class ThemeMode(val displayName: String) {
    SYSTEM("跟随系统"),
    LIGHT("浅色"),
    DARK("深色")
}

enum class ThemePalette(val displayName: String) {
    OCEAN_BLUE("晴空蓝"),
    MONO_INK("极简黑白"),
    INDIGO_VIOLET("星夜紫"),
    WARM_TEAL("清雅青")
}

data class AppSettings(
    val asrEngineType: AsrEngineType = AsrEngineType.OPENAI_AUDIO_SEGMENT,
    val asrOpenAiBaseUrl: String = OpenAiAsrPreset.SILICONFLOW_TELESPEECH.baseUrl,
    val asrOpenAiApiKey: String = "",
    val asrOpenAiModel: String = OpenAiAsrPreset.SILICONFLOW_TELESPEECH.model,
    val asrDashScopeApiKey: String = "",
    val asrDashScopeBaseUrl: String = DEFAULT_DASHSCOPE_BASE_URL,
    val asrDashScopeSegmentModel: String = DEFAULT_DASHSCOPE_SEGMENT_MODEL,
    val asrDashScopeWsUrl: String = DEFAULT_DASHSCOPE_WS_URL,
    val asrDashScopeRealtimeModel: String = DEFAULT_DASHSCOPE_REALTIME_MODEL,
    val asrIdleDisconnectSec: Int = DEFAULT_ASR_IDLE_DISCONNECT_SEC,
    val authMode: AsrAuthMode = AsrAuthMode.SINGLE_KEY,
    val asrEndpoint: String = DEFAULT_ASR_ENDPOINT,
    val asrResourceId: String = DEFAULT_ASR_RESOURCE_ID,
    val asrApiKey: String = "",
    val asrAppKey: String = "",
    val asrAccessKey: String = "",
    val asrEnableNonstream: Boolean = true,
    val dspMaxGain: Float = DEFAULT_DSP_MAX_GAIN,
    val dspNoiseGateRms: Float = DEFAULT_DSP_NOISE_GATE_RMS,
    val dspTargetRms: Float = DEFAULT_DSP_TARGET_RMS,
    val vadEnabled: Boolean = true,
    val hardwareNsEnabled: Boolean = false,
    val speechClarityBoost: Boolean = true,
    val llmEnabled: Boolean = true,
    val autoDetectTeacherQuestion: Boolean = true,
    val autoPostClassSummary: Boolean = true,
    val backgroundAssistantEnabled: Boolean = true,
    val floatingOverlayEnabled: Boolean = true,
    val llmProviderId: String = LlmProviderCatalog.DEFAULT_PROVIDER_ID,
    val llmProviderConfigs: Map<String, LlmProviderConfig> = emptyMap(),
    val llmBaseUrl: String = DEFAULT_LLM_BASE_URL,
    val llmApiKey: String = "",
    val llmModel: String = DEFAULT_LLM_MODEL,
    val refineLlmSeparate: Boolean = true,
    val refineLlmProviderId: String = DEFAULT_REFINE_PROVIDER_ID,
    val refineLlmBaseUrl: String = DEFAULT_REFINE_BASE_URL,
    val refineLlmApiKey: String = "",
    val refineLlmModel: String = "",
    val refineLlmInputPricePerMillionCny: Float = 0.0f,
    val refineLlmOutputPricePerMillionCny: Float = 0.0f,
    val refineBatchSize: Int = DEFAULT_REFINE_BATCH_SIZE,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val themePalette: ThemePalette = ThemePalette.MONO_INK,
    val asrPricePerMinuteCny: Float = DEFAULT_ASR_PRICE_PER_MIN_CNY,
    val llmInputPricePerMillionCny: Float = DEFAULT_LLM_INPUT_PRICE_PER_MILLION_CNY,
    val llmOutputPricePerMillionCny: Float = DEFAULT_LLM_OUTPUT_PRICE_PER_MILLION_CNY
) {
    fun hasValidAsrCredentials(): Boolean {
        return when (asrEngineType) {
            AsrEngineType.OPENAI_AUDIO_SEGMENT -> {
                val base = asrOpenAiBaseUrl.trim()
                val model = asrOpenAiModel.trim()
                base.isNotBlank() && model.isNotBlank() &&
                    (asrOpenAiApiKey.isNotBlank() || isLocalCustomUrl(base))
            }
            AsrEngineType.DASHSCOPE_QWEN_SEGMENT -> {
                asrDashScopeApiKey.isNotBlank() &&
                    asrDashScopeBaseUrl.isNotBlank() &&
                    asrDashScopeSegmentModel.isNotBlank()
            }
            AsrEngineType.DASHSCOPE_REALTIME -> {
                asrDashScopeApiKey.isNotBlank() &&
                    asrDashScopeWsUrl.isNotBlank() &&
                    asrDashScopeRealtimeModel.isNotBlank()
            }
            AsrEngineType.LOCAL_OFFLINE -> true
            AsrEngineType.VOLC_REALTIME -> when (authMode) {
                AsrAuthMode.SINGLE_KEY -> asrApiKey.isNotBlank()
                AsrAuthMode.LEGACY_DUAL_KEY -> asrAppKey.isNotBlank() && asrAccessKey.isNotBlank()
            }
        }
    }

    fun effectiveAsrPricePerMinuteCny(): Float {
        return when (asrEngineType) {
            AsrEngineType.OPENAI_AUDIO_SEGMENT -> {
                val baseLower = asrOpenAiBaseUrl.trim().lowercase()
                val modelLower = asrOpenAiModel.trim().lowercase()
                when {
                    baseLower.contains("siliconflow") -> 0.0f
                    baseLower.contains("groq.com") -> 0.005f
                    isLocalCustomUrl(baseLower) -> 0.0f
                    modelLower.contains("whisper") && baseLower.contains("openai.com") -> 0.043f
                    else -> 0.0f
                }
            }
            AsrEngineType.DASHSCOPE_QWEN_SEGMENT -> 0.0132f
            AsrEngineType.DASHSCOPE_REALTIME -> {
                if (asrDashScopeRealtimeModel.contains("qwen3-asr", ignoreCase = true)) {
                    0.0198f
                } else {
                    0.0144f
                }
            }
            AsrEngineType.LOCAL_OFFLINE -> 0.0f
            AsrEngineType.VOLC_REALTIME -> asrPricePerMinuteCny.coerceAtLeast(0f)
        }
    }

    fun activeAsrProviderId(): String = when (asrEngineType) {
        AsrEngineType.OPENAI_AUDIO_SEGMENT -> {
            val baseLower = asrOpenAiBaseUrl.trim().lowercase()
            when {
                baseLower.contains("siliconflow") -> "siliconflow_asr"
                baseLower.contains("groq.com") -> "groq_asr"
                else -> "openai_audio_asr"
            }
        }
        AsrEngineType.DASHSCOPE_QWEN_SEGMENT,
        AsrEngineType.DASHSCOPE_REALTIME -> "dashscope_asr"
        AsrEngineType.LOCAL_OFFLINE -> "local_sensevoice"
        AsrEngineType.VOLC_REALTIME -> "volcengine_asr"
    }

    fun activeAsrModelLabel(): String = when (asrEngineType) {
        AsrEngineType.OPENAI_AUDIO_SEGMENT ->
            asrOpenAiModel.trim().substringAfterLast('/').ifBlank { "OpenAI Audio" }
        AsrEngineType.DASHSCOPE_QWEN_SEGMENT ->
            asrDashScopeSegmentModel.trim().ifBlank { DEFAULT_DASHSCOPE_SEGMENT_MODEL }
        AsrEngineType.DASHSCOPE_REALTIME ->
            asrDashScopeRealtimeModel.trim().ifBlank { DEFAULT_DASHSCOPE_REALTIME_MODEL }
        AsrEngineType.LOCAL_OFFLINE -> "SenseVoice 离线"
        AsrEngineType.VOLC_REALTIME ->
            asrResourceId.trim().ifBlank { "豆包流式 ASR" }
    }

    fun applyOpenAiAsrPreset(preset: OpenAiAsrPreset): AppSettings {
        return copy(
            asrEngineType = AsrEngineType.OPENAI_AUDIO_SEGMENT,
            asrOpenAiBaseUrl = if (preset == OpenAiAsrPreset.CUSTOM) asrOpenAiBaseUrl else preset.baseUrl,
            asrOpenAiModel = if (preset == OpenAiAsrPreset.CUSTOM) asrOpenAiModel else preset.model
        )
    }

    fun inferOpenAiAsrPreset(): OpenAiAsrPreset {
        val base = asrOpenAiBaseUrl.trim().lowercase()
        val model = asrOpenAiModel.trim()
        return when {
            base.contains("siliconflow") && model.equals(OpenAiAsrPreset.SILICONFLOW_TELESPEECH.model, ignoreCase = true) ->
                OpenAiAsrPreset.SILICONFLOW_TELESPEECH
            base.contains("siliconflow") && model.equals(OpenAiAsrPreset.SILICONFLOW_SENSEVOICE.model, ignoreCase = true) ->
                OpenAiAsrPreset.SILICONFLOW_SENSEVOICE
            base.contains("groq.com") -> OpenAiAsrPreset.GROQ_WHISPER_TURBO
            else -> OpenAiAsrPreset.CUSTOM
        }
    }

    fun hasValidLlmCredentials(): Boolean {
        return llmEnabled && llmBaseUrl.isNotBlank() && llmApiKey.isNotBlank() && llmModel.isNotBlank()
    }

    fun hasValidRefineLlmCredentials(): Boolean {
        if (!llmEnabled) return false
        return if (refineLlmSeparate) {
            refineLlmBaseUrl.isNotBlank() && refineLlmApiKey.isNotBlank() && refineLlmModel.isNotBlank()
        } else {
            hasValidLlmCredentials()
        }
    }

    fun effectiveRefineLlmSettings(): AppSettings {
        if (!refineLlmSeparate) return this
        return copy(
            llmProviderId = refineLlmProviderId,
            llmBaseUrl = refineLlmBaseUrl,
            llmApiKey = refineLlmApiKey,
            llmModel = refineLlmModel,
            llmInputPricePerMillionCny = refineLlmInputPricePerMillionCny,
            llmOutputPricePerMillionCny = refineLlmOutputPricePerMillionCny
        )
    }

    fun activeRefineLlmBadgeLabel(): String {
        return if (!refineLlmSeparate) {
            "复用助教 · ${activeLlmBadgeLabel()}"
        } else {
            LlmProviderCatalog.formatActiveBadge(refineLlmProviderId, refineLlmModel)
        }
    }

    fun switchRefineLlmProvider(providerId: String, modelOverride: String? = null): AppSettings {
        val preset = LlmProviderCatalog.findById(providerId)
        val stored = llmProviderConfigs[providerId]
        val nextBase = stored?.baseUrl?.takeIf { it.isNotBlank() } ?: preset.defaultBaseUrl
        val nextKey = stored?.apiKey?.takeIf { it.isNotBlank() }
            ?: if (providerId == llmProviderId) llmApiKey else ""
        val nextModel = modelOverride?.trim()?.takeIf { it.isNotBlank() }
            ?: stored?.model?.takeIf { it.isNotBlank() }
            ?: ""
        return copy(
            refineLlmProviderId = providerId,
            refineLlmBaseUrl = nextBase,
            refineLlmApiKey = nextKey,
            refineLlmModel = nextModel
        )
    }

    private fun isLocalCustomUrl(url: String): Boolean {
        val lower = url.trim().lowercase()
        return lower.startsWith("http://127.0.0.1") ||
            lower.startsWith("http://localhost") ||
            lower.startsWith("http://192.168.") ||
            lower.startsWith("http://10.") ||
            lower.startsWith("http://100.")
    }

    fun isProviderConfigured(providerId: String): Boolean {
        if (providerId == llmProviderId) {
            return llmApiKey.isNotBlank() && llmBaseUrl.isNotBlank() && llmModel.isNotBlank()
        }
        val stored = llmProviderConfigs[providerId] ?: return false
        val preset = LlmProviderCatalog.findById(providerId)
        val effectiveBase = stored.baseUrl.ifBlank { preset.defaultBaseUrl }
        return stored.apiKey.isNotBlank() && effectiveBase.isNotBlank() && stored.model.isNotBlank()
    }

    fun configForProvider(providerId: String): LlmProviderConfig {
        val preset = LlmProviderCatalog.findById(providerId)
        if (providerId == llmProviderId) {
            return LlmProviderConfig(
                apiKey = llmApiKey,
                model = llmModel,
                baseUrl = llmBaseUrl.ifBlank { preset.defaultBaseUrl },
                availableModels = llmProviderConfigs[providerId]?.availableModels.orEmpty()
            )
        }
        val saved = llmProviderConfigs[providerId]
        return LlmProviderConfig(
            apiKey = saved?.apiKey.orEmpty(),
            model = saved?.model.orEmpty(),
            baseUrl = saved?.baseUrl?.takeIf { it.isNotBlank() } ?: preset.defaultBaseUrl,
            availableModels = saved?.availableModels.orEmpty()
        )
    }

    fun availableModelsFor(providerId: String): List<String> {
        return llmProviderConfigs[providerId]?.availableModels.orEmpty()
    }

    fun switchLlmProvider(providerId: String, modelOverride: String? = null): AppSettings {
        val updatedConfigs = llmProviderConfigs.toMutableMap()
        val existingCurrentModels = updatedConfigs[llmProviderId]?.availableModels.orEmpty()
        updatedConfigs[llmProviderId] = LlmProviderConfig(
            apiKey = llmApiKey.trim(),
            model = llmModel.trim(),
            baseUrl = llmBaseUrl.trim(),
            availableModels = existingCurrentModels
        )
        val targetPreset = LlmProviderCatalog.findById(providerId)
        val savedTarget = updatedConfigs[providerId]
        val nextApiKey = savedTarget?.apiKey.orEmpty()
        val nextBaseUrl = savedTarget?.baseUrl?.takeIf { it.isNotBlank() } ?: targetPreset.defaultBaseUrl
        val nextModel = modelOverride?.trim()?.takeIf { it.isNotBlank() }
            ?: savedTarget?.model.orEmpty()
        val nextModels = savedTarget?.availableModels.orEmpty()

        updatedConfigs[providerId] = LlmProviderConfig(
            apiKey = nextApiKey,
            model = nextModel,
            baseUrl = nextBaseUrl,
            availableModels = nextModels
        )
        return copy(
            llmProviderId = providerId,
            llmProviderConfigs = updatedConfigs,
            llmBaseUrl = nextBaseUrl,
            llmApiKey = nextApiKey,
            llmModel = nextModel
        )
    }

    fun updateCurrentLlmCredentials(
        apiKey: String = llmApiKey,
        model: String = llmModel,
        baseUrl: String = llmBaseUrl
    ): AppSettings {
        val updatedConfigs = llmProviderConfigs.toMutableMap()
        val existingModels = updatedConfigs[llmProviderId]?.availableModels.orEmpty()
        updatedConfigs[llmProviderId] = LlmProviderConfig(
            apiKey = apiKey,
            model = model,
            baseUrl = baseUrl,
            availableModels = existingModels
        )
        return copy(
            llmProviderConfigs = updatedConfigs,
            llmApiKey = apiKey,
            llmModel = model,
            llmBaseUrl = baseUrl
        )
    }

    fun updateProviderModels(providerId: String, models: List<String>): AppSettings {
        val normalized = models.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        val updatedConfigs = llmProviderConfigs.toMutableMap()
        val baseConfig = configForProvider(providerId)
        updatedConfigs[providerId] = baseConfig.copy(availableModels = normalized)
        return copy(llmProviderConfigs = updatedConfigs)
    }

    fun activeLlmBadgeLabel(): String {
        return LlmProviderCatalog.formatActiveBadge(llmProviderId, llmModel)
    }

    companion object {
        const val DEFAULT_ASR_ENDPOINT = "wss://openspeech.bytedance.com/api/v3/sauc/bigmodel_async"
        const val LEGACY_ASR_ENDPOINT = "wss://openspeech.bytedance.com/api/v3/sauc/bigmodel"

        const val DEFAULT_ASR_RESOURCE_ID = "volc.seedasr.sauc.duration"
        const val LEGACY_ASR_RESOURCE_ID = "volc.bigasr.sauc.duration"

        const val DEFAULT_DSP_MAX_GAIN = 10.0f
        const val MIN_DSP_MAX_GAIN = 1.0f
        const val MAX_DSP_MAX_GAIN = 20.0f

        const val DEFAULT_DSP_NOISE_GATE_RMS = 15.0f
        const val MIN_DSP_NOISE_GATE_RMS = 5.0f
        const val MAX_DSP_NOISE_GATE_RMS = 250.0f

        const val DEFAULT_DSP_TARGET_RMS = 3500.0f

        const val DEFAULT_LLM_BASE_URL = "https://ark.cn-beijing.volces.com/api/v3"
        const val DEFAULT_LLM_MODEL = ""

        const val DEFAULT_ASR_PRICE_PER_MIN_CNY = 0.06f
        const val DEFAULT_LLM_INPUT_PRICE_PER_MILLION_CNY = 2.0f
        const val DEFAULT_LLM_OUTPUT_PRICE_PER_MILLION_CNY = 8.0f

        const val DEFAULT_DASHSCOPE_BASE_URL = "https://dashscope.aliyuncs.com/compatible-mode/v1"
        const val DEFAULT_DASHSCOPE_SEGMENT_MODEL = "qwen3-asr-flash"
        const val DEFAULT_DASHSCOPE_WS_URL = "wss://dashscope.aliyuncs.com/api-ws/v1/inference/"
        const val DEFAULT_DASHSCOPE_QWEN_REALTIME_WS_URL = "wss://dashscope.aliyuncs.com/api-ws/v1/realtime"
        const val DEFAULT_DASHSCOPE_REALTIME_MODEL = "qwen3-asr-flash-realtime"
        const val DEFAULT_ASR_IDLE_DISCONNECT_SEC = 7

        const val DEFAULT_REFINE_PROVIDER_ID = "siliconflow"
        const val DEFAULT_REFINE_BASE_URL = "https://api.siliconflow.cn/v1"
        const val DEFAULT_REFINE_BATCH_SIZE = 6
    }
}
