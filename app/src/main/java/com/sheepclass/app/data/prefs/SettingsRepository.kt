package com.sheepclass.app.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.floatPreferencesKey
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

            prefs[Keys.LLM_ENABLED] = settings.llmEnabled
            prefs[Keys.LLM_BASE_URL] = settings.llmBaseUrl.trim()
            prefs[Keys.LLM_API_KEY] = settings.llmApiKey.trim()
            prefs[Keys.LLM_MODEL] = settings.llmModel.trim()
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

        return AppSettings(
            authMode = authMode,
            asrEndpoint = this[Keys.ASR_ENDPOINT]?.takeIf { it.isNotBlank() }
                ?: AppSettings.DEFAULT_ASR_ENDPOINT,
            asrResourceId = this[Keys.ASR_RESOURCE_ID]?.takeIf { it.isNotBlank() }
                ?: AppSettings.DEFAULT_ASR_RESOURCE_ID,
            asrApiKey = this[Keys.ASR_API_KEY] ?: "",
            asrAppKey = this[Keys.ASR_APP_KEY] ?: "",
            asrAccessKey = this[Keys.ASR_ACCESS_KEY] ?: "",
            asrEnableNonstream = this[Keys.ASR_ENABLE_NONSTREAM] ?: true,
            dspMaxGain = (this[Keys.DSP_MAX_GAIN] ?: AppSettings.DEFAULT_DSP_MAX_GAIN)
                .coerceIn(AppSettings.MIN_DSP_MAX_GAIN, AppSettings.MAX_DSP_MAX_GAIN),
            dspNoiseGateRms = (this[Keys.DSP_NOISE_GATE_RMS] ?: AppSettings.DEFAULT_DSP_NOISE_GATE_RMS)
                .coerceIn(AppSettings.MIN_DSP_NOISE_GATE_RMS, AppSettings.MAX_DSP_NOISE_GATE_RMS),
            dspTargetRms = this[Keys.DSP_TARGET_RMS] ?: AppSettings.DEFAULT_DSP_TARGET_RMS,
            vadEnabled = this[Keys.VAD_ENABLED] ?: true,
            llmEnabled = this[Keys.LLM_ENABLED] ?: true,
            llmBaseUrl = this[Keys.LLM_BASE_URL]?.takeIf { it.isNotBlank() }
                ?: AppSettings.DEFAULT_LLM_BASE_URL,
            llmApiKey = this[Keys.LLM_API_KEY] ?: "",
            llmModel = this[Keys.LLM_MODEL]?.takeIf { it.isNotBlank() }
                ?: AppSettings.DEFAULT_LLM_MODEL
        )
    }

    private object Keys {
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

        val LLM_ENABLED = booleanPreferencesKey("llm_enabled")
        val LLM_BASE_URL = stringPreferencesKey("llm_base_url")
        val LLM_API_KEY = stringPreferencesKey("llm_api_key")
        val LLM_MODEL = stringPreferencesKey("llm_model")
    }
}
