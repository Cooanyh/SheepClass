package com.sheepclass.app.llm

import com.sheepclass.app.data.CostCategory
import com.sheepclass.app.data.CostPricingCalculator
import com.sheepclass.app.data.db.SessionChatMessageEntity
import com.sheepclass.app.data.db.TeacherQuestionEntity
import com.sheepclass.app.data.db.TranscriptSegmentEntity
import com.sheepclass.app.data.prefs.AppSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

@Serializable
data class TeacherQuestionAnalysis(
    val isQuestion: Boolean = false,
    val question: String = "",
    val shortAnswer: String = "",
    val detailedAnswer: String = ""
)

@Serializable
data class FastQuestionGateResult(
    val isQuestion: Boolean = false,
    val question: String = ""
)

@Serializable
data class MindMapNode(
    val title: String = "",
    val children: List<MindMapNode> = emptyList()
)

@Serializable
data class StudyFlashcard(
    val front: String = "",
    val back: String = "",
    val tag: String = ""
)

data class PostClassArtifacts(
    val polishedFullText: String,
    val classReportMarkdown: String,
    val mindMapJson: String
)

@OptIn(ExperimentalSerializationApi::class)
private val assistantJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    explicitNulls = false
    isLenient = true
}

class ClassroomAiAssistant(
    private val okHttpClient: OkHttpClient,
    private val onUsageRecorded: (category: String, settings: AppSettings, inputTokens: Long, outputTokens: Long) -> Unit = { _, _, _, _ -> }
) {
    @Volatile
    var lastErrorMessage: String? = null
        private set

    internal fun stripThinkBlocks(text: String): String {
        val closedRemoved = THINK_BLOCK_REGEX.replace(text, "")
        return UNCLOSED_THINK_REGEX.replace(closedRemoved, "").trim()
    }
    fun looksLikeTeacherQuestion(text: String): Boolean {
        return QuestionRadarDetector.evaluateCandidate(text, text) != QuestionTriggerDecision.IGNORE
    }

    suspend fun analyzeTeacherQuestion(
        settings: AppSettings,
        outlineAndHotwords: String,
        recentContextSentences: List<String>,
        candidateSentence: String,
        recentlyAnsweredQuestions: List<String> = emptyList()
    ): TeacherQuestionAnalysis? = withContext(Dispatchers.IO) {
        val effectiveSettings = when {
            settings.hasValidLlmCredentials() -> settings
            settings.hasValidRefineLlmCredentials() -> settings.effectiveRefineLlmSettings()
            else -> return@withContext null
        }
        val userPrompt = buildString {
            appendLine("【课程大纲与热词】")
            appendLine(outlineAndHotwords.trim().take(600).ifBlank { "（无）" })
            appendLine()
            appendLine("【刚刚讲过的上下文】")
            if (recentContextSentences.isEmpty()) {
                appendLine("（无）")
            } else {
                recentContextSentences.takeLast(8).forEach { appendLine("- $it") }
            }
            if (recentlyAnsweredQuestions.isNotEmpty()) {
                appendLine()
                appendLine("【最近 3 分钟已回答过的问题（若当前只是重复强调或点名追问同一问题，请务必返回 isQuestion: false）】")
                recentlyAnsweredQuestions.takeLast(5).forEach { appendLine("- $it") }
            }
            appendLine()
            appendLine("【当前最新一句（或跨句拼接片段）】")
            append(candidateSentence.trim())
        }

        val raw = callChatCompletion(
            category = CostCategory.QUESTION_RADAR,
            settings = effectiveSettings,
            systemPrompt = QUESTION_RADAR_SYSTEM_PROMPT,
            messages = listOf(ChatMessage(role = "user", content = userPrompt)),
            temperature = 0.0,
            maxTokens = 1200
        ) ?: return@withContext null

        parseQuestionAnalysis(raw)
    }

    /**
     * Stage-2 fast gate using the cheap/free Refinement LLM:
     * determines whether a candidate utterance is a genuine academic question,
     * strips classroom noise, resolves pronouns, and rejects duplicates.
     */
    suspend fun classifyTeacherQuestionFast(
        settings: AppSettings,
        outlineAndHotwords: String,
        recentContextSentences: List<String>,
        candidateSentence: String,
        recentlyAnsweredQuestions: List<String> = emptyList()
    ): FastQuestionGateResult? = withContext(Dispatchers.IO) {
        if (!settings.hasValidRefineLlmCredentials()) return@withContext null
        val gateSettings = settings.effectiveRefineLlmSettings()
        val userPrompt = buildString {
            appendLine("【课程大纲与热词】")
            appendLine(outlineAndHotwords.trim().take(500).ifBlank { "（无）" })
            appendLine()
            appendLine("【最近上下文】")
            if (recentContextSentences.isEmpty()) {
                appendLine("（无）")
            } else {
                recentContextSentences.takeLast(8).forEach { appendLine("- $it") }
            }
            if (recentlyAnsweredQuestions.isNotEmpty()) {
                appendLine()
                appendLine("【最近 3 分钟已回答过的问题（若只是重复强调或点名追问同一问题，返回 isQuestion: false）】")
                recentlyAnsweredQuestions.takeLast(5).forEach { appendLine("- $it") }
            }
            appendLine()
            appendLine("【待判定片段】")
            append(candidateSentence.trim())
        }

        val raw = callChatCompletion(
            category = CostCategory.QUESTION_RADAR,
            settings = gateSettings,
            systemPrompt = FAST_QUESTION_GATE_SYSTEM_PROMPT,
            messages = listOf(ChatMessage(role = "user", content = userPrompt)),
            temperature = 0.0,
            maxTokens = 600
        ) ?: return@withContext null

        parseFastQuestionGate(raw)
    }

    /**
     * Stage-3 answer generation using the strong Assistant LLM on an already-confirmed question.
     */
    suspend fun answerDetectedQuestion(
        settings: AppSettings,
        outlineAndHotwords: String,
        recentContextSentences: List<String>,
        cleanedQuestion: String
    ): TeacherQuestionAnalysis? = withContext(Dispatchers.IO) {
        if (!settings.hasValidLlmCredentials()) return@withContext null
        val userPrompt = buildString {
            appendLine("【课程大纲与热词】")
            appendLine(outlineAndHotwords.trim().take(600).ifBlank { "（无）" })
            appendLine()
            appendLine("【最近上下文】")
            if (recentContextSentences.isEmpty()) {
                appendLine("（无）")
            } else {
                recentContextSentences.takeLast(8).forEach { appendLine("- $it") }
            }
            appendLine()
            appendLine("【已确认的老师提问】")
            append(cleanedQuestion.trim())
        }

        val raw = callChatCompletion(
            category = CostCategory.QUESTION_RADAR,
            settings = settings,
            systemPrompt = CONFIRMED_QUESTION_ANSWER_SYSTEM_PROMPT,
            messages = listOf(ChatMessage(role = "user", content = userPrompt)),
            temperature = 0.0,
            maxTokens = 1200
        ) ?: return@withContext null

        val parsed = parseQuestionAnalysis(raw) ?: return@withContext null
        if (parsed.shortAnswer.isNotBlank()) {
            parsed.copy(
                isQuestion = true,
                question = parsed.question.ifBlank { cleanedQuestion.trim() }
            )
        } else {
            parsed
        }
    }

    internal fun parseFastQuestionGate(rawContent: String): FastQuestionGateResult? {
        val noThink = stripThinkBlocks(rawContent)
        val stripped = stripMarkdownCodeFences(noThink)
        val objSlice = extractJsonObjectSubstring(stripped) ?: return null
        return runCatching {
            val obj = assistantJson.parseToJsonElement(objSlice).jsonObject
            val isQPrim = (obj["isQuestion"] ?: obj["is_question"])?.jsonPrimitive
            val isQ = isQPrim?.booleanOrNull
                ?: isQPrim?.contentOrNull?.equals("true", ignoreCase = true)
                ?: false
            val q = (obj["question"] ?: obj["question_text"])?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            FastQuestionGateResult(isQuestion = isQ, question = q)
        }.getOrNull()
    }

    suspend fun generatePostClassArtifacts(
        settings: AppSettings,
        sessionTitle: String,
        outlineAndHotwords: String,
        segments: List<TranscriptSegmentEntity>,
        questions: List<TeacherQuestionEntity>,
        existingPolishedFullText: String = "",
        existingClassReportMarkdown: String = "",
        existingMindMapJson: String = ""
    ): PostClassArtifacts? = withContext(Dispatchers.IO) {
        if (!settings.hasValidLlmCredentials() || segments.isEmpty()) return@withContext null

        val transcriptText = buildTranscriptDigest(segments)
        val contextText = outlineAndHotwords.trim().take(800).ifBlank { "（无）" }
        val questionSummary = if (questions.isEmpty()) {
            "（无）"
        } else {
            questions.take(10).joinToString("\n") { "- 问：${it.questionText}\n  答：${it.shortAnswer}" }
        }

        val baseInput = buildString {
            appendLine("【课程标题】$sessionTitle")
            appendLine("【课程大纲与关键词】\n$contextText")
            appendLine("【课堂捕获提问】\n$questionSummary")
            appendLine("【课堂实录全文】\n$transcriptText")
        }

        var polished = existingPolishedFullText.trim()
        var report = existingClassReportMarkdown.trim()
        var mindMapJson = existingMindMapJson.trim()
        var executedCalls = 0
        var lastCallError: String? = null

        if (polished.isBlank()) {
            polished = callChatCompletion(
                category = CostCategory.POST_CLASS,
                settings = settings,
                systemPrompt = POLISH_FULL_TEXT_SYSTEM_PROMPT,
                messages = listOf(ChatMessage(role = "user", content = baseInput)),
                temperature = 0.1,
                maxTokens = 8192
            )?.let { stripMarkdownCodeFences(it) }.orEmpty()
            executedCalls++
            if (polished.isBlank()) {
                lastCallError = lastErrorMessage ?: lastCallError
            }
        }

        if (report.isBlank()) {
            if (executedCalls > 0) delay(250L)
            report = callChatCompletion(
                category = CostCategory.POST_CLASS,
                settings = settings,
                systemPrompt = CLASS_REPORT_SYSTEM_PROMPT,
                messages = listOf(ChatMessage(role = "user", content = baseInput)),
                temperature = 0.2,
                maxTokens = 4096
            )?.let { stripMarkdownCodeFences(it) }.orEmpty()
            executedCalls++
            if (report.isBlank()) {
                lastCallError = lastErrorMessage ?: lastCallError
            }
        }

        if (mindMapJson.isBlank()) {
            if (executedCalls > 0) delay(250L)
            val rawMap = callChatCompletion(
                category = CostCategory.POST_CLASS,
                settings = settings,
                systemPrompt = MIND_MAP_SYSTEM_PROMPT,
                messages = listOf(ChatMessage(role = "user", content = baseInput)),
                temperature = 0.1,
                maxTokens = 4096
            )
            executedCalls++
            val parsed = rawMap?.let { parseMindMap(it) }
            if (parsed != null) {
                mindMapJson = assistantJson.encodeToString(parsed)
            } else {
                lastCallError = lastErrorMessage ?: lastCallError
            }
        }

        if (polished.isBlank() || report.isBlank() || mindMapJson.isBlank()) {
            if (lastCallError != null) {
                lastErrorMessage = lastCallError
            }
        }

        if (polished.isBlank() && report.isBlank() && mindMapJson.isBlank()) {
            null
        } else {
            PostClassArtifacts(
                polishedFullText = polished,
                classReportMarkdown = report,
                mindMapJson = mindMapJson
            )
        }
    }

    suspend fun askCourseQuestion(
        settings: AppSettings,
        sessionTitle: String,
        outlineAndHotwords: String,
        classReport: String,
        transcriptText: String,
        history: List<SessionChatMessageEntity>,
        userQuestion: String
    ): String? = withContext(Dispatchers.IO) {
        if (!settings.hasValidLlmCredentials() || userQuestion.isBlank()) return@withContext null

        val systemContext = buildString {
            appendLine("你是「绵羊课堂」的专属课程 AI 助教。请严格依据以下本节课的真实课堂内容、大纲和课堂汇报回答学生提问。")
            appendLine("如果某个问题在课堂内容中没有提到，请诚实说明“本节课实录中未提及”，再结合通用学科知识补充说明。")
            appendLine("回答请条理清晰，可使用 Markdown 标题与要点列表。")
            appendLine()
            appendLine("【课程标题】$sessionTitle")
            if (outlineAndHotwords.isNotBlank()) {
                appendLine("【课程大纲与热词】\n${outlineAndHotwords.trim().take(600)}")
            }
            if (classReport.isNotBlank()) {
                appendLine("【课堂汇报】\n${classReport.trim().take(2500)}")
            }
            appendLine("【课堂实录内容】\n${transcriptText.trim().take(9000)}")
        }

        val chatMessages = ArrayList<ChatMessage>()
        history.takeLast(8).forEach { msg ->
            val role = if (msg.role == "assistant") "assistant" else "user"
            chatMessages.add(ChatMessage(role = role, content = msg.content))
        }
        chatMessages.add(ChatMessage(role = "user", content = userQuestion.trim()))

        callChatCompletion(
            category = CostCategory.CHAT,
            settings = settings,
            systemPrompt = systemContext,
            messages = chatMessages,
            temperature = 0.2,
            maxTokens = 1200
        )
    }

    internal fun parseQuestionAnalysis(rawContent: String): TeacherQuestionAnalysis? {
        val noThink = stripThinkBlocks(rawContent)
        val stripped = stripMarkdownCodeFences(noThink)
        val objSlice = extractJsonObjectSubstring(stripped) ?: return null
        return runCatching {
            val obj = assistantJson.parseToJsonElement(objSlice).jsonObject
            val isQPrim = (obj["isQuestion"] ?: obj["is_question"])?.jsonPrimitive
            val isQ = isQPrim?.booleanOrNull
                ?: isQPrim?.contentOrNull?.equals("true", ignoreCase = true)
                ?: false
            val q = (obj["question"] ?: obj["question_text"])?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            val shortAns = (obj["shortAnswer"] ?: obj["short_answer"])?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            val detailAns = (obj["detailedAnswer"] ?: obj["detailed_answer"])?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            TeacherQuestionAnalysis(
                isQuestion = isQ,
                question = q,
                shortAnswer = shortAns,
                detailedAnswer = detailAns
            )
        }.getOrNull()
    }

    fun parseMindMap(rawContent: String): MindMapNode? {
        if (rawContent.isBlank()) return null
        val stripped = stripMarkdownCodeFences(stripThinkBlocks(rawContent))
        val objSlice = extractJsonObjectSubstring(stripped) ?: return null
        return runCatching {
            val node = assistantJson.decodeFromString<MindMapNode>(objSlice)
            if (node.title.isBlank()) null else node
        }.getOrNull()
    }

    private fun buildTranscriptDigest(segments: List<TranscriptSegmentEntity>): String {
        val sb = StringBuilder()
        for (seg in segments) {
            val line = seg.displayText.trim()
            if (line.isEmpty()) continue
            if (sb.length + line.length + 2 > MAX_TRANSCRIPT_CHARS) break
            sb.appendLine(line)
        }
        return sb.toString()
    }

    private suspend fun callChatCompletion(
        category: String,
        settings: AppSettings,
        systemPrompt: String,
        messages: List<ChatMessage>,
        temperature: Double,
        maxTokens: Int?
    ): String? {
        lastErrorMessage = null
        val url = TranscriptRefiner.buildChatCompletionsUrl(settings.llmBaseUrl)
        val baseMessages = ArrayList<ChatMessage>(messages.size + 1).apply {
            add(ChatMessage(role = "system", content = systemPrompt))
            addAll(messages)
        }

        var currentMaxTokens: Int? = maxTokens
        var currentMessages = baseMessages
        for (attempt in 0..1) {
            val requestPayload = ChatCompletionRequest(
                model = settings.llmModel.trim(),
                messages = currentMessages,
                temperature = temperature,
                max_tokens = currentMaxTokens
            )
            val bodyJson = assistantJson.encodeToString(requestPayload)
            val request = try {
                Request.Builder()
                    .url(url)
                    .header("Authorization", "Bearer ${settings.llmApiKey.trim()}")
                    .header("Content-Type", "application/json")
                    .post(bodyJson.toRequestBody(JSON_MEDIA_TYPE))
                    .build()
            } catch (e: Exception) {
                lastErrorMessage = "请求地址无效（${e.message ?: "URL 错误"}）"
                return null
            }

            var responseText: String? = null
            var shouldRetry = false
            try {
                okHttpClient.newCall(request).execute().use { response ->
                    val code = response.code
                    val rawBody = response.body?.string().orEmpty()
                    if (response.isSuccessful) {
                        responseText = rawBody
                    } else if (code == 400 && attempt == 0) {
                        if (currentMaxTokens == null) {
                            currentMaxTokens = 4096
                            shouldRetry = true
                        } else if (currentMaxTokens > 2048) {
                            currentMaxTokens = 2048
                            shouldRetry = true
                        } else {
                            lastErrorMessage = formatHttpError(code, rawBody)
                            return null
                        }
                    } else if (attempt == 0 && code in RETRYABLE_HTTP_CODES) {
                        shouldRetry = true
                    } else {
                        lastErrorMessage = formatHttpError(code, rawBody)
                        return null
                    }
                }
            } catch (e: IOException) {
                if (attempt == 0) {
                    delay(900L)
                    continue
                }
                lastErrorMessage = when (e) {
                    is SocketTimeoutException -> "请求超时，模型响应过慢"
                    is UnknownHostException, is ConnectException -> "无法连接模型服务，请检查网络"
                    else -> "网络连接异常（${e.javaClass.simpleName}）"
                }
                return null
            }

            if (shouldRetry) {
                delay(900L)
                continue
            }

            val finalBody = responseText ?: return null
            val parsed = runCatching {
                assistantJson.decodeFromString<ChatCompletionResponse>(finalBody)
            }.getOrElse {
                lastErrorMessage = "模型响应格式异常，无法解析"
                return null
            }

            val rawContent = parsed.choices.firstOrNull()?.message?.content.orEmpty()
            val content = stripThinkBlocks(rawContent)
            if (content.isEmpty()) {
                if (attempt == 0) {
                    currentMaxTokens = null
                    currentMessages = ArrayList<ChatMessage>(messages.size + 1).apply {
                        add(ChatMessage(role = "system", content = "$systemPrompt\n请直接输出最终结果，避免冗长思考过程。"))
                        addAll(messages)
                    }
                    delay(400L)
                    continue
                }
                lastErrorMessage = "模型返回为空（可能思考内容过长被截断）"
                return null
            }

            val promptChars = currentMessages.joinToString("\n") { it.content }
            val inputTokens = parsed.usage?.prompt_tokens?.takeIf { it > 0L }
                ?: CostPricingCalculator.estimateTokensFromText(promptChars)
            val outputTokens = parsed.usage?.completion_tokens?.takeIf { it > 0L }
                ?: CostPricingCalculator.estimateTokensFromText(content)
            onUsageRecorded(category, settings, inputTokens, outputTokens)

            return content
        }
        return null
    }

    private fun formatHttpError(code: Int, rawBody: String): String {
        return when (code) {
            401, 403 -> "HTTP $code 密钥或权限无效"
            429 -> "HTTP 429 请求过于频繁，请稍后再试"
            else -> {
                val snippet = rawBody.replace(Regex("\\s+"), " ").trim().take(60)
                if (snippet.isNotBlank()) "HTTP $code $snippet" else "HTTP $code 请求失败"
            }
        }
    }

    suspend fun summarizeRecentCatchup(
        settings: AppSettings,
        outlineAndHotwords: String,
        recentSentences: List<String>
    ): List<String>? = withContext(Dispatchers.IO) {
        val cleaned = recentSentences.map { it.trim() }.filter { it.isNotEmpty() }.takeLast(12)
        val hasPrimary = settings.hasValidLlmCredentials()
        val hasRefineFallback = settings.refineLlmSeparate && settings.hasValidRefineLlmCredentials()
        if ((!hasPrimary && !hasRefineFallback) || cleaned.isEmpty()) return@withContext null

        val prompt = buildString {
            if (outlineAndHotwords.isNotBlank()) {
                appendLine("【课程大纲与热词】\n${outlineAndHotwords.trim().take(500)}")
                appendLine()
            }
            appendLine("【最近刚刚讲过的 ${cleaned.size} 句话】")
            cleaned.forEachIndexed { idx, s -> appendLine("${idx + 1}. $s") }
        }

        var raw: String? = if (hasPrimary) {
            callChatCompletion(
                category = CostCategory.CATCHUP,
                settings = settings,
                systemPrompt = CATCHUP_SYSTEM_PROMPT,
                messages = listOf(ChatMessage(role = "user", content = prompt)),
                temperature = 0.1,
                maxTokens = 2048
            )
        } else {
            null
        }

        if (raw == null && hasRefineFallback) {
            raw = callChatCompletion(
                category = CostCategory.CATCHUP,
                settings = settings.effectiveRefineLlmSettings(),
                systemPrompt = CATCHUP_SYSTEM_PROMPT,
                messages = listOf(ChatMessage(role = "user", content = prompt)),
                temperature = 0.1,
                maxTokens = 2048
            )
        }

        val finalRaw = raw ?: return@withContext null
        parseCatchupPoints(finalRaw)
    }

    internal fun parseCatchupPoints(rawContent: String): List<String>? {
        val stripped = stripMarkdownCodeFences(stripThinkBlocks(rawContent))
        val start = stripped.indexOf('[')
        val end = stripped.lastIndexOf(']')
        if (start != -1 && end > start) {
            val parsed = runCatching {
                assistantJson.decodeFromString<List<String>>(stripped.substring(start, end + 1))
            }.getOrNull()
            if (!parsed.isNullOrEmpty()) {
                return parsed.map { it.trim() }.filter { it.isNotEmpty() }.take(3)
            }
        }
        val lines = stripped.lines()
            .map { it.trim().removePrefix("- ").removePrefix("* ").replace(Regex("^\\d+[.、)\\s]+"), "").trim() }
            .filter { it.isNotEmpty() }
            .take(3)
        return lines.ifEmpty { null }
    }

    suspend fun generateFlashcards(
        settings: AppSettings,
        sessionTitle: String,
        outlineAndHotwords: String,
        transcriptText: String
    ): List<StudyFlashcard>? = withContext(Dispatchers.IO) {
        if (!settings.hasValidLlmCredentials() || transcriptText.isBlank()) return@withContext null

        val prompt = buildString {
            appendLine("【课程标题】$sessionTitle")
            if (outlineAndHotwords.isNotBlank()) {
                appendLine("【课程大纲与热词】\n${outlineAndHotwords.trim().take(600)}")
            }
            appendLine("【课堂内容】\n${transcriptText.trim().take(9000)}")
        }

        val raw = callChatCompletion(
            category = CostCategory.FLASHCARDS,
            settings = settings,
            systemPrompt = FLASHCARDS_SYSTEM_PROMPT,
            messages = listOf(ChatMessage(role = "user", content = prompt)),
            temperature = 0.2,
            maxTokens = 4096
        ) ?: return@withContext null

        parseFlashcards(raw).takeIf { it.isNotEmpty() }
    }

    fun parseFlashcards(rawContent: String): List<StudyFlashcard> {
        if (rawContent.isBlank()) return emptyList()
        val stripped = stripMarkdownCodeFences(stripThinkBlocks(rawContent))
        val start = stripped.indexOf('[')
        val end = stripped.lastIndexOf(']')
        if (start == -1 || end <= start) return emptyList()
        return runCatching {
            assistantJson.decodeFromString<List<StudyFlashcard>>(stripped.substring(start, end + 1))
                .filter { it.front.isNotBlank() && it.back.isNotBlank() }
        }.getOrDefault(emptyList())
    }

    fun encodeFlashcards(cards: List<StudyFlashcard>): String {
        return assistantJson.encodeToString(cards)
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

    private fun extractJsonObjectSubstring(text: String): String? {
        val start = text.indexOf('{')
        val end = text.lastIndexOf('}')
        if (start == -1 || end <= start) return null
        return text.substring(start, end + 1)
    }

    companion object {
        private const val MAX_TRANSCRIPT_CHARS = 12_000
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private val THINK_BLOCK_REGEX = Regex("<think>[\\s\\S]*?</think>", RegexOption.IGNORE_CASE)
        private val UNCLOSED_THINK_REGEX = Regex("<think>[\\s\\S]*$", RegexOption.IGNORE_CASE)
        private val RETRYABLE_HTTP_CODES = setOf(408, 429, 500, 502, 503, 504)

        private const val QUESTION_RADAR_SYSTEM_PROMPT =
            "你是课堂实时助教，擅长从冗长、口语化、掺杂杂音的课堂实录中精准提取老师向学生提出的知识性问题，并给出极速救场答案。\n" +
                "请严格返回纯 JSON 对象（禁止任何额外说明或思考过程），字段名必须为 camelCase：\n" +
                "{\"isQuestion\": true/false, \"question\": \"去噪并补全指代后的清晰核心问题\", \"shortAnswer\": \"20~40字一句话秒答，让学生站起来扫一眼就能直接开口\", \"detailedAnswer\": \"分点简明解析与关键公式/术语\"}\n" +
                "核心处理规则：\n" +
                "1. 长文本去噪：若输入混有“安静一下/翻到第几页/收作业/听得清吗”等课堂杂音、口头禅或无关闲聊，必须自动剥离，只提炼其中的学科核心问题作答。\n" +
                "2. 上下文指代消解：若问题中出现“它、这个公式、这两种方法、刚才那个过程”等指代词，必须结合【课程大纲与热词】和【刚刚讲过的上下文】还原出明确的主语再回答。\n" +
                "3. 广义提问全捕捉：凡是概念询问、原理/因果追问、选择题（A还是B）、假设推演（如果……会怎样）、英文提问、或要求学生复述/对比/举例/计算的指令，即使老师稍后可能自己解答，均必须返回 isQuestion: true。\n" +
                "4. 仅当整段话纯粹是课堂事务通知（无任何学科知识问题）、纯陈述讲课、或与【最近 3 分钟已回答过的问题】属于同一问题的重复强调/点名追问时，才返回 {\"isQuestion\": false, \"question\": \"\", \"shortAnswer\": \"\", \"detailedAnswer\": \"\"}。"

        private const val FAST_QUESTION_GATE_SYSTEM_PROMPT =
            "你是课堂提问快速分类器。只需判断【待判定片段】是否包含老师向学生提出的学科知识问题或思考指令，不要生成答案。\n" +
                "严格返回纯 JSON：{\"isQuestion\": true/false, \"question\": \"剥离课堂杂音并补全指代后的清晰问题\"}\n" +
                "规则：\n" +
                "1. 概念询问、原理解释、计算推导、二选一、假设推演、英文提问或要求学生复述/对比/举例，均返回 isQuestion: true。\n" +
                "2. 纯讲课陈述、纯事务通知（听得清吗/翻到第几页/交作业）或【最近3分钟已回答过】的重复追问，返回 {\"isQuestion\": false, \"question\": \"\"}。"

        private const val CONFIRMED_QUESTION_ANSWER_SYSTEM_PROMPT =
            "你是课堂实时助教，请针对【已确认的老师提问】立即给出极速救场答案。\n" +
                "严格返回纯 JSON：{\"isQuestion\": true, \"question\": \"问题\", \"shortAnswer\": \"20~40字一句话秒答，让学生站起来扫一眼就能直接开口\", \"detailedAnswer\": \"分点简明解析与关键公式/术语\"}"

        private const val POLISH_FULL_TEXT_SYSTEM_PROMPT =
            "你是专业课堂笔记整理编辑。请将口语化的课堂语音实录整理为结构清晰、连贯流畅的书面讲义全文。\n" +
                "要求：\n" +
                "1. 去除“嗯、啊、那个、就是说”等无意义口头禅和重复口误，修正同音专业术语。\n" +
                "2. 按讲课逻辑划分小节，使用 Markdown 二级标题 `## 小节标题`，重点概念用 `**加粗**`。\n" +
                "3. 忠实保留老师讲授的所有知识点、例题与结论，严禁凭空捏造。"

        private const val CLASS_REPORT_SYSTEM_PROMPT =
            "你是高效率课程总结助教。请依据课堂实录生成一份结构化课堂汇报（Markdown 格式），包含以下 4 个部分：\n" +
                "## 🎯 核心主旨\n（2~3 句话概括本节课核心主题）\n\n" +
                "## 📌 核心知识点\n（分条列出重点原理、结论与推导要点）\n\n" +
                "## 📝 作业与考点提醒\n（列出老师提到的作业、考试重点、截止时间；若无则写“本节课未提及明确作业或考点”）\n\n" +
                "## 📖 关键术语\n（列出 3~8 个本课核心术语及简短解释）"

        private const val CATCHUP_SYSTEM_PROMPT =
            "你是课堂走神救场助教。学生刚走神了 1 分钟，请根据最近几句课堂实录，提炼 3 条最核心的要点，帮他 5 秒接上老师思路。\n" +
                "要求：\n" +
                "1. 严格返回纯 JSON 字符串数组，格式如 [\"要点1\", \"要点2\", \"要点3\"]。\n" +
                "2. 每条 15~32 字，直说重点结论或正在讲的概念，不要废话。"

        private const val FLASHCARDS_SYSTEM_PROMPT =
            "你是高效期末复习导师。请根据课堂内容提炼 5~8 张高质量记忆闪卡，严格返回纯 JSON 数组（不要 Markdown 代码块、不要多余说明）。\n" +
                "格式：[{\"front\": \"考题或核心概念提问（简明）\", \"back\": \"精准答案与核心原理解析（2~3句话）\", \"tag\": \"考点/概念/公式\"}]\n" +
                "要求：聚焦本节课最核心的定义、对比、推导结论或易错点。"

        private const val MIND_MAP_SYSTEM_PROMPT =
            "你是知识结构化专家。请根据课堂实录提炼一棵层次清晰的思维导图，严格返回纯 JSON 对象（不要 Markdown 代码块、不要多余文字）。\n" +
                "格式：\n" +
                "{\"title\": \"中心主题（<=12字）\", \"children\": [{\"title\": \"一级分支（<=14字）\", \"children\": [{\"title\": \"二级要点（<=16字）\", \"children\": []}]}]}\n" +
                "要求：一级分支 3~6 个，每个一级分支下 2~4 个二级要点，节点文字精炼短小，方便手机屏幕绘制。"
    }
}
