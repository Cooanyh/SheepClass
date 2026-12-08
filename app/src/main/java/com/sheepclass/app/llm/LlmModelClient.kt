package com.sheepclass.app.llm

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

sealed interface FetchModelsResult {
    data class Success(val models: List<String>, val latencyMs: Long) : FetchModelsResult
    data class Error(val message: String) : FetchModelsResult
}

sealed interface ConnectionTestResult {
    data class Success(val latencyMs: Long) : ConnectionTestResult
    data class Error(val message: String) : ConnectionTestResult
}

class LlmModelClient(
    private val okHttpClient: OkHttpClient
) {
    suspend fun fetchModels(baseUrl: String, apiKey: String): FetchModelsResult = withContext(Dispatchers.IO) {
        val cleanBase = normalizeBaseUrl(baseUrl)
        val cleanKey = apiKey.trim()
        if (cleanBase.isEmpty()) {
            return@withContext FetchModelsResult.Error("请先填写接口地址 (Base URL)")
        }
        if (cleanKey.isEmpty()) {
            return@withContext FetchModelsResult.Error("请先填写 API Key")
        }

        val url = "$cleanBase/models"
        val request = Request.Builder()
            .url(url)
            .addHeader("Authorization", "Bearer $cleanKey")
            .get()
            .build()

        val startMs = System.currentTimeMillis()
        runCatching {
            okHttpClient.newCall(request).execute().use { response ->
                val elapsed = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val detail = parseErrorMessage(body)
                    val friendly = when (response.code) {
                        401, 403 -> "密钥无效或无权限 (${response.code})"
                        404 -> "该接口不支持 /models 读取列表，请手动填写模型名"
                        else -> "读取失败 (${response.code})"
                    }
                    val suffix = if (detail.isNotBlank()) "：$detail" else ""
                    return@use FetchModelsResult.Error("$friendly$suffix")
                }

                val models = parseModelIdsFromJson(body)
                if (models.isEmpty()) {
                    FetchModelsResult.Error("接口已连通但未返回可用模型，请手动填写模型名")
                } else {
                    FetchModelsResult.Success(models = models, latencyMs = elapsed)
                }
            }
        }.getOrElse { err ->
            FetchModelsResult.Error("网络请求失败：${err.localizedMessage ?: "请检查网络或接口地址"}")
        }
    }

    suspend fun testConnection(
        baseUrl: String,
        apiKey: String,
        model: String
    ): ConnectionTestResult = withContext(Dispatchers.IO) {
        val cleanBase = normalizeBaseUrl(baseUrl)
        val cleanKey = apiKey.trim()
        val cleanModel = model.trim()
        if (cleanBase.isEmpty()) {
            return@withContext ConnectionTestResult.Error("请先填写接口地址 (Base URL)")
        }
        if (cleanKey.isEmpty()) {
            return@withContext ConnectionTestResult.Error("请先填写 API Key")
        }
        if (cleanModel.isEmpty()) {
            return@withContext ConnectionTestResult.Error("请先读取并选择或填写模型名称")
        }

        val payload = JSONObject().apply {
            put("model", cleanModel)
            put("max_tokens", 8)
            put("temperature", 0.0)
            put(
                "messages",
                JSONArray().put(
                    JSONObject().apply {
                        put("role", "user")
                        put("content", "hi")
                    }
                )
            )
        }.toString()

        val request = Request.Builder()
            .url("$cleanBase/chat/completions")
            .addHeader("Authorization", "Bearer $cleanKey")
            .addHeader("Content-Type", "application/json")
            .post(payload.toRequestBody(JSON_MEDIA_TYPE))
            .build()

        val startMs = System.currentTimeMillis()
        runCatching {
            okHttpClient.newCall(request).execute().use { response ->
                val elapsed = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val detail = parseErrorMessage(body)
                    val friendly = when (response.code) {
                        401, 403 -> "鉴权失败 (${response.code})，请检查 API Key"
                        404 -> "模型不存在或接入点无效 (${response.code})"
                        429 -> "请求受限或额度不足 (429)"
                        else -> "连接失败 (${response.code})"
                    }
                    val suffix = if (detail.isNotBlank()) "：$detail" else ""
                    return@use ConnectionTestResult.Error("$friendly$suffix")
                }
                ConnectionTestResult.Success(latencyMs = elapsed)
            }
        }.getOrElse { err ->
            ConnectionTestResult.Error("网络异常：${err.localizedMessage ?: "无法连接服务器"}")
        }
    }

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private val parser = Json {
            ignoreUnknownKeys = true
            isLenient = true
        }

        fun normalizeBaseUrl(raw: String): String {
            var clean = raw.trim().trimEnd('/')
            val suffixes = listOf("/chat/completions", "/models")
            for (suffix in suffixes) {
                if (clean.endsWith(suffix, ignoreCase = true)) {
                    clean = clean.dropLast(suffix.length).trimEnd('/')
                }
            }
            return clean
        }

        fun parseModelIdsFromJson(body: String): List<String> {
            if (body.isBlank()) return emptyList()
            return runCatching {
                val root = parser.parseToJsonElement(body)
                val array: JsonArray? = when (root) {
                    is JsonObject -> root["data"]?.jsonArray ?: root["models"]?.jsonArray
                    is JsonArray -> root
                    else -> null
                }
                array.orEmpty()
                    .mapNotNull { el ->
                        when (el) {
                            is JsonObject -> el["id"]?.jsonPrimitive?.contentOrNull
                                ?: el["name"]?.jsonPrimitive?.contentOrNull
                            is JsonPrimitive -> el.contentOrNull
                            else -> null
                        }
                    }
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                    .distinct()
                    .sorted()
            }.getOrDefault(emptyList())
        }

        fun parseErrorMessage(body: String): String {
            if (body.isBlank()) return ""
            return runCatching {
                val root = parser.parseToJsonElement(body).jsonObject
                val errObj = root["error"]
                val raw = when {
                    errObj is JsonObject -> errObj["message"]?.jsonPrimitive?.contentOrNull
                    errObj is JsonPrimitive -> errObj.contentOrNull
                    else -> root["message"]?.jsonPrimitive?.contentOrNull
                }.orEmpty().trim()
                if (raw.length > 90) raw.take(89) + "…" else raw
            }.getOrDefault("")
        }
    }
}
