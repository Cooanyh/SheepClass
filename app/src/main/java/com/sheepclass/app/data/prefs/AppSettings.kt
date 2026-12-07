package com.sheepclass.app.data.prefs

enum class AsrAuthMode(val displayName: String) {
    SINGLE_KEY("新版单 Key (X-Api-Key)"),
    LEGACY_DUAL_KEY("旧版双 Key (AppKey + AccessKey)")
}

data class AppSettings(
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
    val llmEnabled: Boolean = true,
    val llmBaseUrl: String = DEFAULT_LLM_BASE_URL,
    val llmApiKey: String = "",
    val llmModel: String = DEFAULT_LLM_MODEL
) {
    fun hasValidAsrCredentials(): Boolean {
        return when (authMode) {
            AsrAuthMode.SINGLE_KEY -> asrApiKey.isNotBlank()
            AsrAuthMode.LEGACY_DUAL_KEY -> asrAppKey.isNotBlank() && asrAccessKey.isNotBlank()
        }
    }

    fun hasValidLlmCredentials(): Boolean {
        return llmEnabled && llmBaseUrl.isNotBlank() && llmApiKey.isNotBlank() && llmModel.isNotBlank()
    }

    companion object {
        const val DEFAULT_ASR_ENDPOINT = "wss://openspeech.bytedance.com/api/v3/sauc/bigmodel_async"
        const val LEGACY_ASR_ENDPOINT = "wss://openspeech.bytedance.com/api/v3/sauc/bigmodel"

        const val DEFAULT_ASR_RESOURCE_ID = "volc.seedasr.sauc.duration"
        const val LEGACY_ASR_RESOURCE_ID = "volc.bigasr.sauc.duration"

        const val DEFAULT_DSP_MAX_GAIN = 6.0f
        const val MIN_DSP_MAX_GAIN = 1.0f
        const val MAX_DSP_MAX_GAIN = 12.0f

        const val DEFAULT_DSP_NOISE_GATE_RMS = 50.0f
        const val MIN_DSP_NOISE_GATE_RMS = 10.0f
        const val MAX_DSP_NOISE_GATE_RMS = 250.0f

        const val DEFAULT_DSP_TARGET_RMS = 3500.0f

        const val DEFAULT_LLM_BASE_URL = "https://ark.cn-beijing.volces.com/api/v3"
        const val DEFAULT_LLM_MODEL = "glm-4-7"
    }
}
