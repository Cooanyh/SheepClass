package com.sheepclass.app.llm

import com.sheepclass.app.data.CostPricingCalculator
import com.sheepclass.app.data.prefs.AppSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

@OptIn(ExperimentalSerializationApi::class)
private val llmJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    explicitNulls = false
}

@Serializable
data class ChatCompletionRequest(
    val model: String,
    val messages: List<ChatMessage>,
    val temperature: Double = 0.0,
    val max_tokens: Int? = 512
)

@Serializable
data class ChatMessage(
    val role: String,
    val content: String
)

@Serializable
data class ChatResponseMessage(
    val role: String = "assistant",
    val content: String? = null,
    val reasoning_content: String? = null
)

@Serializable
data class ChatUsage(
    val prompt_tokens: Long = 0L,
    val completion_tokens: Long = 0L,
    val total_tokens: Long = 0L
)

@Serializable
data class ChatCompletionResponse(
    val choices: List<ChatChoice> = emptyList(),
    val usage: ChatUsage? = null
)

@Serializable
data class ChatChoice(
    val message: ChatResponseMessage? = null
)

class TranscriptRefiner(
    private val okHttpClient: OkHttpClient,
    private val onUsageRecorded: (settings: AppSettings, inputTokens: Long, outputTokens: Long) -> Unit = { _, _, _ -> }
) {
    suspend fun refineBatch(
        settings: AppSettings,
        outlineAndHotwords: String,
        previousFinalText: String?,
        sentencesToRefine: List<String>
    ): List<String>? = withContext(Dispatchers.IO) {
        val effectiveSettings = settings.effectiveRefineLlmSettings()
        if (sentencesToRefine.isEmpty() || !settings.hasValidRefineLlmCredentials()) {
            return@withContext null
        }

        val url = buildChatCompletionsUrl(effectiveSettings.llmBaseUrl)
        val contextSummary = outlineAndHotwords.trim().take(MAX_CONTEXT_CHARS)
        val userPrompt = buildUserPrompt(
            contextSummary = contextSummary,
            previousSentence = previousFinalText?.trim().orEmpty(),
            sentences = sentencesToRefine
        )

        val requestPayload = ChatCompletionRequest(
            model = effectiveSettings.llmModel.trim(),
            messages = listOf(
                ChatMessage(role = "system", content = RESTRAINED_SYSTEM_PROMPT),
                ChatMessage(role = "user", content = userPrompt)
            ),
            temperature = 0.0,
            max_tokens = 512
        )

        val bodyJson = llmJson.encodeToString(requestPayload)
        val request = runCatching {
            Request.Builder()
                .url(url)
                .header("Authorization", "Bearer ${effectiveSettings.llmApiKey.trim()}")
                .header("Content-Type", "application/json")
                .post(bodyJson.toRequestBody(JSON_MEDIA_TYPE))
                .build()
        }.getOrNull() ?: return@withContext null

        val responseText = runCatching {
            okHttpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@withContext null
                response.body?.string()
            }
        }.getOrNull() ?: return@withContext null

        val parsedResponse = runCatching {
            llmJson.decodeFromString<ChatCompletionResponse>(responseText)
        }.getOrNull() ?: return@withContext null

        val content = parsedResponse.choices.firstOrNull()?.message?.content?.trim()
            ?: return@withContext null

        val inputTokens = parsedResponse.usage?.prompt_tokens?.takeIf { it > 0L }
            ?: CostPricingCalculator.estimateTokensFromText(RESTRAINED_SYSTEM_PROMPT + userPrompt)
        val outputTokens = parsedResponse.usage?.completion_tokens?.takeIf { it > 0L }
            ?: CostPricingCalculator.estimateTokensFromText(content)
        onUsageRecorded(effectiveSettings, inputTokens, outputTokens)

        parseRefinedJsonArray(content, sentencesToRefine)
    }

    internal fun buildUserPrompt(
        contextSummary: String,
        previousSentence: String,
        sentences: List<String>
    ): String {
        val truncatedContext = contextSummary.take(MAX_CONTEXT_CHARS)
        val encodedBatch = llmJson.encodeToString(sentences)
        return buildString {
            appendLine("【本节课大纲与关键词】")
            appendLine(if (truncatedContext.isBlank()) "（无）" else truncatedContext)
            appendLine()
            appendLine("【前 1 句已定稿上下文】")
            appendLine(if (previousSentence.isBlank()) "（无）" else previousSentence)
            appendLine()
            appendLine("【待校对的 ${sentences.size} 句 ASR 原文（JSON 数组）】")
            append(encodedBatch)
        }
    }

    internal fun parseRefinedJsonArray(
        rawContent: String,
        originalSentences: List<String>
    ): List<String>? {
        val stripped = stripMarkdownCodeFences(rawContent).trim()
        val arraySlice = extractJsonArraySubstring(stripped) ?: return null

        val decoded = runCatching {
            llmJson.decodeFromString<List<String>>(arraySlice)
        }.getOrNull() ?: return null

        if (decoded.size != originalSentences.size) return null

        return decoded.mapIndexed { idx, candidate ->
            val clean = candidate.trim()
            val original = originalSentences[idx]
            val maxAllowedLen = maxOf((original.length * 2.5).toInt(), original.length + 30)
            if (clean.isEmpty() || clean.length > maxAllowedLen) {
                original
            } else {
                clean
            }
        }
    }

    private fun stripMarkdownCodeFences(text: String): String {
        var result = text.trim()
        if (result.startsWith("```")) {
            val firstNewline = result.indexOf('\n')
            if (firstNewline != -1) {
                result = result.substring(firstNewline + 1)
            }
            if (result.endsWith("```")) {
                result = result.dropLast(3)
            }
        }
        return result.trim()
    }

    private fun extractJsonArraySubstring(text: String): String? {
        val start = text.indexOf('[')
        val end = text.lastIndexOf(']')
        if (start == -1 || end <= start) return null
        return text.substring(start, end + 1)
    }

    companion object {
        const val MAX_CONTEXT_CHARS = 500
        const val BATCH_SIZE = 6
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private val NON_CONTENT_REGEX = Regex("[\\s\\p{Punct}，。！？、；：“”‘’（）【】《》…—]+")

        fun isTrivialFiller(text: String): Boolean {
            val stripped = NON_CONTENT_REGEX.replace(text, "")
            return stripped.length <= 4
        }

        const val RESTRAINED_SYSTEM_PROMPT =
            "你是严谨的课堂语音识别（ASR）文本校对器。你的唯一职责是修正语音转写产生的同音错别字、专业术语误差和明显标点错误。\n" +
                "必须严格遵守：\n" +
                "1. 严禁扩写、改写句式、补充解释或进行任何总结。\n" +
                "2. 严禁改变说话人原意或增删核心语义。\n" +
                "3. 若原句准确无误，必须保持原样。\n" +
                "4. 必须严格返回与输入句子数量一致的纯 JSON 字符串数组，格式如 [\"句子1\", \"句子2\", \"句子3\"]，禁止输出任何额外说明文字。"

        fun buildChatCompletionsUrl(baseUrl: String): String {
            val trimmed = baseUrl.trim().trimEnd('/')
            return if (trimmed.endsWith("/chat/completions", ignoreCase = true)) {
                trimmed
            } else {
                "$trimmed/chat/completions"
            }
        }
    }
}
