package com.sheepclass.app.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.IOException

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "sheep_class_settings"
)

class SettingsRepository(context: Context) {

    private val dataStore = context.applicationContext.settingsDataStore

    val settingsFlow: Flow<AppSettings> = dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { prefs -> prefs.toAppSettings() }
        .flowOn(Dispatchers.IO)

    suspend fun getCurrentSettings(): AppSettings = withContext(Dispatchers.IO) {
        settingsFlow.first()
    }

    suspend fun saveSettings(settings: AppSettings) = withContext(Dispatchers.IO) {
        dataStore.edit { prefs ->
            prefs[Keys.ASR_ENGINE_TYPE] = settings.asrEngineType.name
            prefs[Keys.ASR_OPENAI_BASE_URL] = settings.asrOpenAiBaseUrl.trim()
            prefs[Keys.ASR_OPENAI_API_KEY] = settings.asrOpenAiApiKey.trim()
            prefs[Keys.ASR_OPENAI_MODEL] = settings.asrOpenAiModel.trim()
            prefs[Keys.ASR_DASHSCOPE_API_KEY] = settings.asrDashScopeApiKey.trim()
            prefs[Keys.ASR_DASHSCOPE_BASE_URL] = settings.asrDashScopeBaseUrl.trim()
            prefs[Keys.ASR_DASHSCOPE_SEGMENT_MODEL] = settings.asrDashScopeSegmentModel.trim()
            prefs[Keys.ASR_DASHSCOPE_WS_URL] = settings.asrDashScopeWsUrl.trim()
            prefs[Keys.ASR_DASHSCOPE_REALTIME_MODEL] = settings.asrDashScopeRealtimeModel.trim()
            prefs[Keys.ASR_IDLE_DISCONNECT_SEC] = settings.asrIdleDisconnectSec.coerceIn(0, 30)

            prefs[Keys.AUTH_MODE] = settings.authMode.name
            prefs[Keys.ASR_ENDPOINT] = settings.asrEndpoint.trim()
            prefs[Keys.ASR_RESOURCE_ID] = settings.asrResourceId.trim()
            prefs[Keys.ASR_API_KEY] = settings.asrApiKey.trim()
            prefs[Keys.ASR_APP_KEY] = settings.asrAppKey.trim()
            prefs[Keys.ASR_ACCESS_KEY] = settings.asrAccessKey.trim()
            prefs[Keys.ASR_ENABLE_NONSTREAM] = settings.asrEnableNonstream

            prefs[Keys.DSP_MAX_GAIN] = settings.dspMaxGain.coerceIn(
                AppSettings.MIN_DSP_MAX_GAIN,
                AppSettings.MAX_DSP_MAX_GAIN
            )
            prefs[Keys.DSP_NOISE_GATE_RMS] = settings.dspNoiseGateRms.coerceIn(
                AppSettings.MIN_DSP_NOISE_GATE_RMS,
                AppSettings.MAX_DSP_NOISE_GATE_RMS
            )
            prefs[Keys.DSP_TARGET_RMS] = settings.dspTargetRms
            prefs[Keys.VAD_ENABLED] = settings.vadEnabled
            prefs[Keys.HARDWARE_NS_ENABLED] = settings.hardwareNsEnabled
            prefs[Keys.SPEECH_CLARITY_BOOST] = settings.speechClarityBoost

            prefs[Keys.LLM_ENABLED] = settings.llmEnabled
            prefs[Keys.AUTO_DETECT_TEACHER_QUESTION] = settings.autoDetectTeacherQuestion
            prefs[Keys.AUTO_POST_CLASS_SUMMARY] = settings.autoPostClassSummary
            prefs[Keys.BACKGROUND_ASSISTANT_ENABLED] = settings.backgroundAssistantEnabled
            prefs[Keys.FLOATING_OVERLAY_ENABLED] = settings.floatingOverlayEnabled
            prefs[Keys.LLM_PROVIDER_ID] = settings.llmProviderId
            val mergedConfigs = settings.llmProviderConfigs.toMutableMap().apply {
                val existingModels = this[settings.llmProviderId]?.availableModels.orEmpty()
                this[settings.llmProviderId] = LlmProviderConfig(
                    apiKey = settings.llmApiKey.trim(),
                    model = settings.llmModel.trim(),
                    baseUrl = settings.llmBaseUrl.trim(),
                    availableModels = existingModels
                )
            }
            prefs[Keys.LLM_PROVIDER_CONFIGS_JSON] = LlmProviderCatalog.encodeProviderConfigs(mergedConfigs)
            prefs[Keys.LLM_BASE_URL] = settings.llmBaseUrl.trim()
            prefs[Keys.LLM_API_KEY] = settings.llmApiKey.trim()
            prefs[Keys.LLM_MODEL] = settings.llmModel.trim()
            prefs[Keys.REFINE_LLM_SEPARATE] = settings.refineLlmSeparate
            prefs[Keys.REFINE_LLM_PROVIDER_ID] = settings.refineLlmProviderId
            prefs[Keys.REFINE_LLM_BASE_URL] = settings.refineLlmBaseUrl.trim()
            prefs[Keys.REFINE_LLM_API_KEY] = settings.refineLlmApiKey.trim()
            prefs[Keys.REFINE_LLM_MODEL] = settings.refineLlmModel.trim()
            prefs[Keys.REFINE_LLM_INPUT_PRICE_PER_M_CNY] = settings.refineLlmInputPricePerMillionCny.coerceAtLeast(0f)
            prefs[Keys.REFINE_LLM_OUTPUT_PRICE_PER_M_CNY] = settings.refineLlmOutputPricePerMillionCny.coerceAtLeast(0f)
            prefs[Keys.REFINE_BATCH_SIZE] = settings.refineBatchSize.coerceIn(2, 12)
            prefs[Keys.THEME_MODE] = settings.themeMode.name
            prefs[Keys.THEME_PALETTE] = settings.themePalette.name
            prefs[Keys.ASR_PRICE_PER_MIN_CNY] = settings.asrPricePerMinuteCny.coerceAtLeast(0f)
            prefs[Keys.LLM_INPUT_PRICE_PER_M_CNY] = settings.llmInputPricePerMillionCny.coerceAtLeast(0f)
            prefs[Keys.LLM_OUTPUT_PRICE_PER_M_CNY] = settings.llmOutputPricePerMillionCny.coerceAtLeast(0f)
        }
        Unit
    }

    suspend fun updateAppearance(themeMode: ThemeMode, themePalette: ThemePalette) = withContext(Dispatchers.IO) {
        dataStore.edit { prefs ->
            prefs[Keys.THEME_MODE] = themeMode.name
            prefs[Keys.THEME_PALETTE] = themePalette.name
        }
        Unit
    }

    suspend fun switchLlmProvider(providerId: String, modelOverride: String? = null) = withContext(Dispatchers.IO) {
        updateSettings { current ->
            current.switchLlmProvider(providerId, modelOverride)
        }
    }

    suspend fun saveProviderConfig(
        providerId: String,
        apiKey: String,
        model: String,
        baseUrl: String
    ) = withContext(Dispatchers.IO) {
        updateSettings { current ->
            current
                .switchLlmProvider(providerId, modelOverride = model)
                .updateCurrentLlmCredentials(
                    apiKey = apiKey.trim(),
                    model = model.trim(),
                    baseUrl = baseUrl.trim()
                )
        }
    }

    suspend fun updateProviderModels(providerId: String, models: List<String>) = withContext(Dispatchers.IO) {
        updateSettings { current ->
            current.updateProviderModels(providerId, models)
        }
    }

    suspend fun updateCostPricing(
        asrPricePerMinuteCny: Float,
        llmInputPricePerMillionCny: Float,
        llmOutputPricePerMillionCny: Float,
        refineLlmInputPricePerMillionCny: Float? = null,
        refineLlmOutputPricePerMillionCny: Float? = null
    ) = withContext(Dispatchers.IO) {
        dataStore.edit { prefs ->
            prefs[Keys.ASR_PRICE_PER_MIN_CNY] = asrPricePerMinuteCny.coerceAtLeast(0f)
            prefs[Keys.LLM_INPUT_PRICE_PER_M_CNY] = llmInputPricePerMillionCny.coerceAtLeast(0f)
            prefs[Keys.LLM_OUTPUT_PRICE_PER_M_CNY] = llmOutputPricePerMillionCny.coerceAtLeast(0f)
            if (refineLlmInputPricePerMillionCny != null) {
                prefs[Keys.REFINE_LLM_INPUT_PRICE_PER_M_CNY] = refineLlmInputPricePerMillionCny.coerceAtLeast(0f)
            }
            if (refineLlmOutputPricePerMillionCny != null) {
                prefs[Keys.REFINE_LLM_OUTPUT_PRICE_PER_M_CNY] = refineLlmOutputPricePerMillionCny.coerceAtLeast(0f)
            }
        }
        Unit
    }

    suspend fun updateSettings(transform: (AppSettings) -> AppSettings) = withContext(Dispatchers.IO) {
        val current = getCurrentSettings()
        saveSettings(transform(current))
    }

    private fun Preferences.toAppSettings(): AppSettings {
        val authModeName = this[Keys.AUTH_MODE] ?: AsrAuthMode.SINGLE_KEY.name
        val authMode = runCatching { AsrAuthMode.valueOf(authModeName) }
            .getOrDefault(AsrAuthMode.SINGLE_KEY)
        val themeMode = runCatching { ThemeMode.valueOf(this[Keys.THEME_MODE] ?: ThemeMode.SYSTEM.name) }
            .getOrDefault(ThemeMode.SYSTEM)
        val themePalette = runCatching { ThemePalette.valueOf(this[Keys.THEME_PALETTE] ?: ThemePalette.MONO_INK.name) }
            .getOrDefault(ThemePalette.MONO_INK)

        val resolvedBaseUrl = this[Keys.LLM_BASE_URL]?.takeIf { it.isNotBlank() }
            ?: AppSettings.DEFAULT_LLM_BASE_URL
        val resolvedProviderId = this[Keys.LLM_PROVIDER_ID]?.takeIf { it.isNotBlank() }
            ?: LlmProviderCatalog.inferProviderId(resolvedBaseUrl)
        val resolvedApiKey = this[Keys.LLM_API_KEY] ?: ""
        val resolvedModel = this[Keys.LLM_MODEL] ?: AppSettings.DEFAULT_LLM_MODEL
        val parsedConfigs = LlmProviderCatalog.decodeProviderConfigs(this[Keys.LLM_PROVIDER_CONFIGS_JSON]).toMutableMap()
        if (resolvedApiKey.isNotBlank() && !parsedConfigs.containsKey(resolvedProviderId)) {
            parsedConfigs[resolvedProviderId] = LlmProviderConfig(
                apiKey = resolvedApiKey,
                model = resolvedModel,
                baseUrl = resolvedBaseUrl
            )
        }

        val resolvedAsrApiKey = this[Keys.ASR_API_KEY] ?: ""
        val resolvedAsrAppKey = this[Keys.ASR_APP_KEY] ?: ""
        val storedEngineName = this[Keys.ASR_ENGINE_TYPE]
        val resolvedEngineType = if (storedEngineName != null) {
            runCatching { AsrEngineType.valueOf(storedEngineName) }
                .getOrDefault(AsrEngineType.OPENAI_AUDIO_SEGMENT)
        } else if (resolvedAsrApiKey.isNotBlank() || resolvedAsrAppKey.isNotBlank()) {
            AsrEngineType.VOLC_REALTIME
        } else {
            AsrEngineType.OPENAI_AUDIO_SEGMENT
        }

        return AppSettings(
            asrEngineType = resolvedEngineType,
            asrOpenAiBaseUrl = this[Keys.ASR_OPENAI_BASE_URL]?.takeIf { it.isNotBlank() }
                ?: OpenAiAsrPreset.SILICONFLOW_TELESPEECH.baseUrl,
            asrOpenAiApiKey = this[Keys.ASR_OPENAI_API_KEY] ?: "",
            asrOpenAiModel = this[Keys.ASR_OPENAI_MODEL]?.takeIf { it.isNotBlank() }
                ?: OpenAiAsrPreset.SILICONFLOW_TELESPEECH.model,
            asrDashScopeApiKey = this[Keys.ASR_DASHSCOPE_API_KEY] ?: "",
            asrDashScopeBaseUrl = this[Keys.ASR_DASHSCOPE_BASE_URL]?.takeIf { it.isNotBlank() }
                ?: AppSettings.DEFAULT_DASHSCOPE_BASE_URL,
            asrDashScopeSegmentModel = this[Keys.ASR_DASHSCOPE_SEGMENT_MODEL]?.takeIf { it.isNotBlank() }
                ?: AppSettings.DEFAULT_DASHSCOPE_SEGMENT_MODEL,
            asrDashScopeWsUrl = this[Keys.ASR_DASHSCOPE_WS_URL]?.takeIf { it.isNotBlank() }
                ?: AppSettings.DEFAULT_DASHSCOPE_WS_URL,
            asrDashScopeRealtimeModel = this[Keys.ASR_DASHSCOPE_REALTIME_MODEL]?.takeIf { it.isNotBlank() }
                ?: AppSettings.DEFAULT_DASHSCOPE_REALTIME_MODEL,
            asrIdleDisconnectSec = (this[Keys.ASR_IDLE_DISCONNECT_SEC] ?: AppSettings.DEFAULT_ASR_IDLE_DISCONNECT_SEC)
                .coerceIn(0, 30),
            authMode = authMode,
            asrEndpoint = this[Keys.ASR_ENDPOINT]?.takeIf { it.isNotBlank() }
                ?: AppSettings.DEFAULT_ASR_ENDPOINT,
            asrResourceId = this[Keys.ASR_RESOURCE_ID]?.takeIf { it.isNotBlank() }
                ?: AppSettings.DEFAULT_ASR_RESOURCE_ID,
            asrApiKey = resolvedAsrApiKey,
            asrAppKey = resolvedAsrAppKey,
            asrAccessKey = this[Keys.ASR_ACCESS_KEY] ?: "",
            asrEnableNonstream = this[Keys.ASR_ENABLE_NONSTREAM] ?: true,
            dspMaxGain = (this[Keys.DSP_MAX_GAIN] ?: AppSettings.DEFAULT_DSP_MAX_GAIN)
                .coerceIn(AppSettings.MIN_DSP_MAX_GAIN, AppSettings.MAX_DSP_MAX_GAIN),
            dspNoiseGateRms = (this[Keys.DSP_NOISE_GATE_RMS] ?: AppSettings.DEFAULT_DSP_NOISE_GATE_RMS)
                .coerceIn(AppSettings.MIN_DSP_NOISE_GATE_RMS, AppSettings.MAX_DSP_NOISE_GATE_RMS),
            dspTargetRms = this[Keys.DSP_TARGET_RMS] ?: AppSettings.DEFAULT_DSP_TARGET_RMS,
            vadEnabled = this[Keys.VAD_ENABLED] ?: true,
            hardwareNsEnabled = this[Keys.HARDWARE_NS_ENABLED] ?: false,
            speechClarityBoost = this[Keys.SPEECH_CLARITY_BOOST] ?: true,
            llmEnabled = this[Keys.LLM_ENABLED] ?: true,
            autoDetectTeacherQuestion = this[Keys.AUTO_DETECT_TEACHER_QUESTION] ?: true,
            autoPostClassSummary = this[Keys.AUTO_POST_CLASS_SUMMARY] ?: true,
            backgroundAssistantEnabled = this[Keys.BACKGROUND_ASSISTANT_ENABLED] ?: true,
            floatingOverlayEnabled = this[Keys.FLOATING_OVERLAY_ENABLED] ?: true,
            llmProviderId = resolvedProviderId,
            llmProviderConfigs = parsedConfigs,
            llmBaseUrl = resolvedBaseUrl,
            llmApiKey = resolvedApiKey,
            llmModel = resolvedModel,
            refineLlmSeparate = this[Keys.REFINE_LLM_SEPARATE] ?: true,
            refineLlmProviderId = this[Keys.REFINE_LLM_PROVIDER_ID]?.takeIf { it.isNotBlank() }
                ?: AppSettings.DEFAULT_REFINE_PROVIDER_ID,
            refineLlmBaseUrl = this[Keys.REFINE_LLM_BASE_URL]?.takeIf { it.isNotBlank() }
                ?: AppSettings.DEFAULT_REFINE_BASE_URL,
            refineLlmApiKey = this[Keys.REFINE_LLM_API_KEY] ?: "",
            refineLlmModel = this[Keys.REFINE_LLM_MODEL] ?: "",
            refineLlmInputPricePerMillionCny = (this[Keys.REFINE_LLM_INPUT_PRICE_PER_M_CNY] ?: 0.0f).coerceAtLeast(0f),
            refineLlmOutputPricePerMillionCny = (this[Keys.REFINE_LLM_OUTPUT_PRICE_PER_M_CNY] ?: 0.0f).coerceAtLeast(0f),
            refineBatchSize = (this[Keys.REFINE_BATCH_SIZE] ?: AppSettings.DEFAULT_REFINE_BATCH_SIZE).coerceIn(2, 12),
            themeMode = themeMode,
            themePalette = themePalette,
            asrPricePerMinuteCny = (this[Keys.ASR_PRICE_PER_MIN_CNY] ?: AppSettings.DEFAULT_ASR_PRICE_PER_MIN_CNY)
                .coerceAtLeast(0f),
            llmInputPricePerMillionCny = (this[Keys.LLM_INPUT_PRICE_PER_M_CNY] ?: AppSettings.DEFAULT_LLM_INPUT_PRICE_PER_MILLION_CNY)
                .coerceAtLeast(0f),
            llmOutputPricePerMillionCny = (this[Keys.LLM_OUTPUT_PRICE_PER_M_CNY] ?: AppSettings.DEFAULT_LLM_OUTPUT_PRICE_PER_MILLION_CNY)
                .coerceAtLeast(0f)
        )
    }

    private object Keys {
        val ASR_ENGINE_TYPE = stringPreferencesKey("asr_engine_type")
        val ASR_OPENAI_BASE_URL = stringPreferencesKey("asr_openai_base_url")
        val ASR_OPENAI_API_KEY = stringPreferencesKey("asr_openai_api_key")
        val ASR_OPENAI_MODEL = stringPreferencesKey("asr_openai_model")
        val ASR_DASHSCOPE_API_KEY = stringPreferencesKey("asr_dashscope_api_key")
        val ASR_DASHSCOPE_BASE_URL = stringPreferencesKey("asr_dashscope_base_url")
        val ASR_DASHSCOPE_SEGMENT_MODEL = stringPreferencesKey("asr_dashscope_segment_model")
        val ASR_DASHSCOPE_WS_URL = stringPreferencesKey("asr_dashscope_ws_url")
        val ASR_DASHSCOPE_REALTIME_MODEL = stringPreferencesKey("asr_dashscope_realtime_model")
        val ASR_IDLE_DISCONNECT_SEC = intPreferencesKey("asr_idle_disconnect_sec")

        val AUTH_MODE = stringPreferencesKey("asr_auth_mode")
        val ASR_ENDPOINT = stringPreferencesKey("asr_endpoint")
        val ASR_RESOURCE_ID = stringPreferencesKey("asr_resource_id")
        val ASR_API_KEY = stringPreferencesKey("asr_api_key")
        val ASR_APP_KEY = stringPreferencesKey("asr_app_key")
        val ASR_ACCESS_KEY = stringPreferencesKey("asr_access_key")
        val ASR_ENABLE_NONSTREAM = booleanPreferencesKey("asr_enable_nonstream")

        val DSP_MAX_GAIN = floatPreferencesKey("dsp_max_gain")
        val DSP_NOISE_GATE_RMS = floatPreferencesKey("dsp_noise_gate_rms")
        val DSP_TARGET_RMS = floatPreferencesKey("dsp_target_rms")
        val VAD_ENABLED = booleanPreferencesKey("vad_enabled")
        val HARDWARE_NS_ENABLED = booleanPreferencesKey("hardware_ns_enabled")
        val SPEECH_CLARITY_BOOST = booleanPreferencesKey("speech_clarity_boost")

        val LLM_ENABLED = booleanPreferencesKey("llm_enabled")
        val AUTO_DETECT_TEACHER_QUESTION = booleanPreferencesKey("auto_detect_teacher_question")
        val AUTO_POST_CLASS_SUMMARY = booleanPreferencesKey("auto_post_class_summary")
        val BACKGROUND_ASSISTANT_ENABLED = booleanPreferencesKey("background_assistant_enabled")
        val FLOATING_OVERLAY_ENABLED = booleanPreferencesKey("floating_overlay_enabled")
        val LLM_PROVIDER_ID = stringPreferencesKey("llm_provider_id")
        val LLM_PROVIDER_CONFIGS_JSON = stringPreferencesKey("llm_provider_configs_json")
        val LLM_BASE_URL = stringPreferencesKey("llm_base_url")
        val LLM_API_KEY = stringPreferencesKey("llm_api_key")
        val LLM_MODEL = stringPreferencesKey("llm_model")
        val REFINE_LLM_SEPARATE = booleanPreferencesKey("refine_llm_separate")
        val REFINE_LLM_PROVIDER_ID = stringPreferencesKey("refine_llm_provider_id")
        val REFINE_LLM_BASE_URL = stringPreferencesKey("refine_llm_base_url")
        val REFINE_LLM_API_KEY = stringPreferencesKey("refine_llm_api_key")
        val REFINE_LLM_MODEL = stringPreferencesKey("refine_llm_model")
        val REFINE_LLM_INPUT_PRICE_PER_M_CNY = floatPreferencesKey("refine_llm_input_price_per_m_cny")
        val REFINE_LLM_OUTPUT_PRICE_PER_M_CNY = floatPreferencesKey("refine_llm_output_price_per_m_cny")
        val REFINE_BATCH_SIZE = intPreferencesKey("refine_batch_size")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val THEME_PALETTE = stringPreferencesKey("theme_palette")
        val ASR_PRICE_PER_MIN_CNY = floatPreferencesKey("asr_price_per_min_cny")
        val LLM_INPUT_PRICE_PER_M_CNY = floatPreferencesKey("llm_input_price_per_m_cny")
        val LLM_OUTPUT_PRICE_PER_M_CNY = floatPreferencesKey("llm_output_price_per_m_cny")
    }
}
