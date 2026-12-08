package com.sheepclass.app.llm

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.Locale

data class OnlineModelPricingMatch(
    val matchedModelId: String,
    val inputPricePerMillionCny: Float,
    val outputPricePerMillionCny: Float,
    val usdToCnyRate: Double
)

sealed interface OnlinePricingResult {
    data class Success(val match: OnlineModelPricingMatch) : OnlinePricingResult
    data class Error(val message: String) : OnlinePricingResult
}

class OnlinePricingClient(
    private val okHttpClient: OkHttpClient
) {
    suspend fun fetchOnlinePricing(
        providerId: String,
        modelId: String
    ): OnlinePricingResult = withContext(Dispatchers.IO) {
        val cleanModel = modelId.trim()
        if (cleanModel.isEmpty()) {
            return@withContext OnlinePricingResult.Error("请先在设置中选定当前使用的模型，再联网获取单价")
        }

        matchKnownDomesticModelPricing(providerId, cleanModel)?.let { localMatch ->
            return@withContext OnlinePricingResult.Success(localMatch)
        }

        coroutineScope {
            val rateDeferred = async { fetchUsdToCnyRate() }
            val modelsJsonDeferred = async { fetchOpenRouterModelsJson() }

            val usdToCny = rateDeferred.await()
            val modelsJson = modelsJsonDeferred.await()
                ?: return@coroutineScope OnlinePricingResult.Error("无法连接公开价目表服务，请检查网络或代理设置")

            val match = matchOpenRouterModelPricing(
                modelsJson = modelsJson,
                providerId = providerId,
                modelId = cleanModel,
                usdToCny = usdToCny
            ) ?: return@coroutineScope OnlinePricingResult.Error(
                "公开价目表暂未收录「$cleanModel」，请参考服务商控制台手动填写"
            )

            OnlinePricingResult.Success(match)
        }
    }

    private fun fetchUsdToCnyRate(): Double {
        val request = Request.Builder()
            .url(EXCHANGE_RATE_URL)
            .get()
            .build()
        return runCatching {
            okHttpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use DEFAULT_USD_TO_CNY
                parseUsdToCnyRate(response.body?.string().orEmpty()) ?: DEFAULT_USD_TO_CNY
            }
        }.getOrDefault(DEFAULT_USD_TO_CNY)
    }

    private fun fetchOpenRouterModelsJson(): String? {
        val request = Request.Builder()
            .url(OPENROUTER_MODELS_URL)
            .get()
            .build()
        return runCatching {
            okHttpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use null
                response.body?.string()?.takeIf { it.isNotBlank() }
            }
        }.getOrNull()
    }

    companion object {
        private const val OPENROUTER_MODELS_URL = "https://openrouter.ai/api/v1/models"
        private const val EXCHANGE_RATE_URL = "https://open.er-api.com/v6/latest/USD"
        const val DEFAULT_USD_TO_CNY = 7.25

        private val json = Json {
            ignoreUnknownKeys = true
            isLenient = true
        }

        fun matchKnownDomesticModelPricing(
            providerId: String,
            modelId: String
        ): OnlineModelPricingMatch? {
            val lower = modelId.trim().lowercase(Locale.US)
            val leaf = lower.substringAfterLast('/')
            val isSiliconFree = providerId == "siliconflow" && (
                leaf == "qwen2.5-7b-instruct" ||
                    leaf == "qwen2.5-coder-7b-instruct" ||
                    leaf == "glm-4-9b-chat" ||
                    leaf == "internlm2_5-7b-chat" ||
                    leaf == "qwen3-8b"
                )
            val isZhipuFree = providerId == "zhipu" && (leaf == "glm-4-flash" || leaf == "glm-4-flash-250414")
            if (isSiliconFree || isZhipuFree) {
                return OnlineModelPricingMatch(
                    matchedModelId = "$providerId/$leaf (官方免费档)",
                    inputPricePerMillionCny = 0.0f,
                    outputPricePerMillionCny = 0.0f,
                    usdToCnyRate = DEFAULT_USD_TO_CNY
                )
            }
            return null
        }

        fun parseUsdToCnyRate(rawJson: String): Double? {
            if (rawJson.isBlank()) return null
            return runCatching {
                val root = json.parseToJsonElement(rawJson).jsonObject
                root["rates"]?.jsonObject?.get("CNY")?.jsonPrimitive?.doubleOrNull
                    ?.takeIf { it in 4.0..12.0 }
            }.getOrNull()
        }

        fun matchOpenRouterModelPricing(
            modelsJson: String,
            providerId: String,
            modelId: String,
            usdToCny: Double = DEFAULT_USD_TO_CNY
        ): OnlineModelPricingMatch? {
            if (modelsJson.isBlank() || modelId.isBlank()) return null
            val targetRaw = modelId.trim().lowercase(Locale.US)
            val targetLeaf = targetRaw.substringAfterLast('/')
            val normalizedTarget = normalizeModelKey(targetLeaf)

            val candidates = runCatching {
                val root = json.parseToJsonElement(modelsJson).jsonObject
                root["data"]?.jsonArray.orEmpty().mapNotNull { el ->
                    val obj = el.jsonObject
                    val id = obj["id"]?.jsonPrimitive?.contentOrNull?.trim() ?: return@mapNotNull null
                    val pricingObj = obj["pricing"]?.jsonObject ?: return@mapNotNull null
                    val promptUsdPerToken = pricingObj["prompt"]?.jsonPrimitive?.contentOrNull?.toDoubleOrNull()
                        ?: return@mapNotNull null
                    val completionUsdPerToken = pricingObj["completion"]?.jsonPrimitive?.contentOrNull?.toDoubleOrNull()
                        ?: return@mapNotNull null
                    if (promptUsdPerToken < 0.0 || completionUsdPerToken < 0.0) return@mapNotNull null
                    Triple(id, promptUsdPerToken, completionUsdPerToken)
                }
            }.getOrNull() ?: return null

            if (candidates.isEmpty()) return null

            val scored = candidates.mapNotNull { (id, promptUsd, completionUsd) ->
                val lowerId = id.lowercase(Locale.US)
                val leaf = lowerId.substringAfterLast('/')
                val normLeaf = normalizeModelKey(leaf)

                var score = when {
                    lowerId == targetRaw -> 100
                    leaf == targetLeaf -> 92
                    normLeaf == normalizedTarget && normalizedTarget.isNotEmpty() -> 84
                    leaf.startsWith(targetLeaf) || targetLeaf.startsWith(leaf) -> 70
                    normalizedTarget.length >= 5 && (normLeaf.contains(normalizedTarget) || normalizedTarget.contains(normLeaf)) -> 55
                    else -> 0
                }

                if (score > 0 && providerId == "deepseek" && lowerId.startsWith("deepseek/")) {
                    score += 8
                } else if (score > 0 && providerId == "qwen" && lowerId.startsWith("qwen/")) {
                    score += 8
                } else if (score > 0 && providerId == "zhipu" && lowerId.startsWith("z-ai/")) {
                    score += 8
                } else if (score > 0 && providerId == "openai" && lowerId.startsWith("openai/")) {
                    score += 8
                }

                if (score > 0) Triple(score, id, promptUsd to completionUsd) else null
            }.maxByOrNull { it.first } ?: return null

            val (_, matchedId, pricesUsd) = scored
            val inPerMillionCny = (pricesUsd.first * 1_000_000.0 * usdToCny).toFloat()
            val outPerMillionCny = (pricesUsd.second * 1_000_000.0 * usdToCny).toFloat()

            return OnlineModelPricingMatch(
                matchedModelId = matchedId,
                inputPricePerMillionCny = roundPrice(inPerMillionCny),
                outputPricePerMillionCny = roundPrice(outPerMillionCny),
                usdToCnyRate = usdToCny
            )
        }

        private fun normalizeModelKey(raw: String): String {
            return raw
                .replace("-2025", "")
                .replace("-2024", "")
                .replace(Regex("-[0-9]{4,8}$"), "")
                .replace("deepseek-v3", "deepseek-chat")
                .replace("deepseek-r1", "deepseek-reasoner")
                .trim()
        }

        private fun roundPrice(value: Float): Float {
            return kotlin.math.round(value * 1000f) / 1000f
        }
    }
}
