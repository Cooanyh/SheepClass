package com.sheepclass.app.data.prefs

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class LlmProviderConfig(
    val apiKey: String = "",
    val model: String = "",
    val baseUrl: String = "",
    val availableModels: List<String> = emptyList()
)

data class LlmProviderPreset(
    val id: String,
    val displayName: String,
    val shortName: String,
    val defaultBaseUrl: String,
    val keyHint: String
)

object LlmProviderCatalog {
    const val DEFAULT_PROVIDER_ID = "volcengine"
    const val CUSTOM_PROVIDER_ID = "custom"

    private val catalogJson = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        isLenient = true
    }

    val presets: List<LlmProviderPreset> = listOf(
        LlmProviderPreset(
            id = "deepseek",
            displayName = "DeepSeek",
            shortName = "DeepSeek",
            defaultBaseUrl = "https://api.deepseek.com/v1",
            keyHint = "来自 DeepSeek 开放平台 (platform.deepseek.com)"
        ),
        LlmProviderPreset(
            id = "volcengine",
            displayName = "火山方舟",
            shortName = "方舟",
            defaultBaseUrl = "https://ark.cn-beijing.volces.com/api/v3",
            keyHint = "来自「火山方舟控制台 -> API Key 管理」（模型可填接入点 ep-...）"
        ),
        LlmProviderPreset(
            id = "qwen",
            displayName = "通义千问",
            shortName = "千问",
            defaultBaseUrl = "https://dashscope.aliyuncs.com/compatible-mode/v1",
            keyHint = "来自阿里云百炼控制台 (bailian.console.aliyun.com)"
        ),
        LlmProviderPreset(
            id = "kimi",
            displayName = "Kimi (月之暗面)",
            shortName = "Kimi",
            defaultBaseUrl = "https://api.moonshot.cn/v1",
            keyHint = "来自 Moonshot AI 开放平台 (platform.moonshot.cn)"
        ),
        LlmProviderPreset(
            id = "zhipu",
            displayName = "智谱清言",
            shortName = "智谱",
            defaultBaseUrl = "https://open.bigmodel.cn/api/paas/v4",
            keyHint = "来自智谱 AI 开放平台 (open.bigmodel.cn)"
        ),
        LlmProviderPreset(
            id = "siliconflow",
            displayName = "硅基流动",
            shortName = "硅基",
            defaultBaseUrl = "https://api.siliconflow.cn/v1",
            keyHint = "来自 SiliconCloud 控制台 (cloud.siliconflow.cn)"
        ),
        LlmProviderPreset(
            id = "openai",
            displayName = "OpenAI",
            shortName = "OpenAI",
            defaultBaseUrl = "https://api.openai.com/v1",
            keyHint = "来自 OpenAI API Keys (platform.openai.com)"
        ),
        LlmProviderPreset(
            id = CUSTOM_PROVIDER_ID,
            displayName = "自定义兼容接口",
            shortName = "自定义",
            defaultBaseUrl = "",
            keyHint = "填写任意 OpenAI 兼容协议的 Base URL、密钥，并读取或填写模型"
        )
    )

    fun findById(providerId: String): LlmProviderPreset {
        return presets.firstOrNull { it.id == providerId } ?: presets.first { it.id == DEFAULT_PROVIDER_ID }
    }

    fun inferProviderId(baseUrl: String): String {
        val normalized = baseUrl.trim().lowercase()
        if (normalized.isEmpty()) return DEFAULT_PROVIDER_ID
        return when {
            normalized.contains("api.deepseek.com") -> "deepseek"
            normalized.contains("volces.com") -> "volcengine"
            normalized.contains("dashscope.aliyuncs.com") -> "qwen"
            normalized.contains("moonshot.cn") -> "kimi"
            normalized.contains("bigmodel.cn") -> "zhipu"
            normalized.contains("siliconflow.cn") -> "siliconflow"
            normalized.contains("openai.com") -> "openai"
            else -> CUSTOM_PROVIDER_ID
        }
    }

    fun middleEllipsize(text: String, maxChars: Int = 14): String {
        val clean = text.trim()
        if (clean.length <= maxChars || maxChars < 5) return clean
        val head = (maxChars - 1) / 2 + 1
        val tail = maxChars - 1 - head
        return clean.take(head) + "…" + clean.takeLast(tail)
    }

    fun formatActiveBadge(providerId: String, model: String): String {
        val preset = findById(providerId)
        val trimmedModel = model.trim()
        if (trimmedModel.isEmpty()) return "${preset.shortName} · 未选"
        val compactModel = trimmedModel.substringAfterLast('/')
        val lower = compactModel.lowercase()
        val hasVendorPrefix = lower.startsWith("deepseek") ||
            lower.startsWith("qwen") ||
            lower.startsWith("glm") ||
            lower.startsWith("gpt") ||
            lower.startsWith("moonshot") ||
            lower.startsWith("kimi") ||
            lower.startsWith("doubao")
        return if (hasVendorPrefix) {
            middleEllipsize(compactModel, maxChars = 14)
        } else {
            "${preset.shortName}·${middleEllipsize(compactModel, maxChars = 10)}"
        }
    }

    fun encodeProviderConfigs(configs: Map<String, LlmProviderConfig>): String {
        val cleaned = configs.filterValues {
            it.apiKey.isNotBlank() || it.model.isNotBlank() || it.baseUrl.isNotBlank() || it.availableModels.isNotEmpty()
        }
        if (cleaned.isEmpty()) return ""
        return runCatching { catalogJson.encodeToString(cleaned) }.getOrDefault("")
    }

    fun decodeProviderConfigs(rawJson: String?): Map<String, LlmProviderConfig> {
        if (rawJson.isNullOrBlank()) return emptyMap()
        return runCatching {
            catalogJson.decodeFromString<Map<String, LlmProviderConfig>>(rawJson)
        }.getOrDefault(emptyMap())
    }
}
