package com.sheepclass.app.asr

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@OptIn(ExperimentalSerializationApi::class)
val volcJson: Json = Json {
    encodeDefaults = true
    explicitNulls = false
    ignoreUnknownKeys = true
}

@Serializable
data class VolcFullClientRequest(
    val user: VolcUser,
    val audio: VolcAudioConfig,
    val request: VolcRequestConfig
)

@Serializable
data class VolcUser(
    val uid: String
)

@Serializable
data class VolcAudioConfig(
    val format: String = "pcm",
    val rate: Int = 16000,
    val bits: Int = 16,
    val channel: Int = 1,
    val codec: String = "raw"
)

@Serializable
data class VolcRequestConfig(
    val model_name: String = "bigmodel",
    val enable_itn: Boolean = true,
    val enable_punc: Boolean = true,
    val enable_ddc: Boolean = true,
    val show_utterances: Boolean = true,
    val enable_nonstream: Boolean? = null,
    val end_window_size: Int? = null,
    val force_to_speech_time: Int? = null,
    val vad_segment_duration: Int? = null,
    val corpus: VolcCorpus? = null
)

@Serializable
data class VolcCorpus(
    val context: String
)

@Serializable
data class VolcHotwordsContext(
    val hotwords: List<VolcHotwordItem>
)

@Serializable
data class VolcHotwordItem(
    val word: String
)

@Serializable
data class VolcAsrResponsePayload(
    val audio_info: VolcAudioInfo? = null,
    val result: VolcAsrResult? = null,
    val code: Int? = null,
    val message: String? = null
)

@Serializable
data class VolcAudioInfo(
    val duration: Long = 0L
)

@Serializable
data class VolcAsrResult(
    val text: String = "",
    val utterances: List<VolcUtterance> = emptyList()
)

@Serializable
data class VolcUtterance(
    val text: String = "",
    val start_time: Long = 0L,
    val end_time: Long = 0L,
    val definite: Boolean = false
)

object VolcRequestFactory {
    const val MAX_HOTWORDS = 100

    fun buildHotwordsContextJson(hotwords: List<String>): String? {
        val cleaned = hotwords
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .take(MAX_HOTWORDS)
        if (cleaned.isEmpty()) return null
        val contextObj = VolcHotwordsContext(
            hotwords = cleaned.map { VolcHotwordItem(word = it) }
        )
        return volcJson.encodeToString(contextObj)
    }

    fun buildFullClientRequestJson(
        uid: String,
        enableNonstream: Boolean,
        endpoint: String,
        hotwords: List<String>
    ): String {
        val contextJson = buildHotwordsContextJson(hotwords)
        val corpus = contextJson?.let { VolcCorpus(context = it) }
        val isAsyncEndpoint = endpoint.contains("bigmodel_async", ignoreCase = true)
        val nonstreamFlag = if (isAsyncEndpoint) enableNonstream else null
        val endWindowSize = if (isAsyncEndpoint) 550 else null
        val forceToSpeechTime = if (isAsyncEndpoint) 1000 else null
        val vadSegmentDuration = if (isAsyncEndpoint) 5000 else null
        val payload = VolcFullClientRequest(
            user = VolcUser(uid = uid),
            audio = VolcAudioConfig(
                format = "pcm",
                rate = 16000,
                bits = 16,
                channel = 1,
                codec = "raw"
            ),
            request = VolcRequestConfig(
                model_name = "bigmodel",
                enable_itn = true,
                enable_punc = true,
                enable_ddc = true,
                show_utterances = true,
                enable_nonstream = nonstreamFlag,
                end_window_size = endWindowSize,
                force_to_speech_time = forceToSpeechTime,
                vad_segment_duration = vadSegmentDuration,
                corpus = corpus
            )
        )
        return volcJson.encodeToString(payload)
    }
}
