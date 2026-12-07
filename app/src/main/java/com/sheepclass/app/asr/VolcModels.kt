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
        val nonstreamFlag = if (endpoint.contains("bigmodel_async", ignoreCase = true)) {
            enableNonstream
        } else {
            null
        }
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
                corpus = corpus
            )
        )
        return volcJson.encodeToString(payload)
    }
}
