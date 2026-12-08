package com.sheepclass.app.data

import java.util.Locale

object CostCategory {
    const val ASR = "ASR"
    const val REFINEMENT = "REFINEMENT"
    const val QUESTION_RADAR = "QUESTION_RADAR"
    const val CATCHUP = "CATCHUP"
    const val POST_CLASS = "POST_CLASS"
    const val FLASHCARDS = "FLASHCARDS"
    const val CHAT = "CHAT"

    val allOrdered: List<String> = listOf(
        ASR,
        REFINEMENT,
        QUESTION_RADAR,
        CATCHUP,
        POST_CLASS,
        FLASHCARDS,
        CHAT
    )

    fun displayName(category: String): String = when (category) {
        ASR -> "语音转写"
        REFINEMENT -> "字幕精修"
        QUESTION_RADAR -> "提问雷达"
        CATCHUP -> "走神速览"
        POST_CLASS -> "课后整理"
        FLASHCARDS -> "复习闪卡"
        CHAT -> "AI 问答"
        else -> category
    }
}

object CostPricingCalculator {
    const val DEFAULT_ASR_PRICE_PER_MIN_CNY = 0.06f
    const val DEFAULT_LLM_INPUT_PRICE_PER_MILLION_CNY = 2.0f
    const val DEFAULT_LLM_OUTPUT_PRICE_PER_MILLION_CNY = 8.0f

    fun calculateAsrCostCny(durationMs: Long, pricePerMinuteCny: Float): Double {
        if (durationMs <= 0L || pricePerMinuteCny <= 0f) return 0.0
        val minutes = durationMs.toDouble() / 60_000.0
        return minutes * pricePerMinuteCny.toDouble()
    }

    fun calculateLlmCostCny(
        inputTokens: Long,
        outputTokens: Long,
        inputPricePerMillionCny: Float,
        outputPricePerMillionCny: Float
    ): Double {
        val inCost = if (inputTokens > 0L && inputPricePerMillionCny > 0f) {
            (inputTokens.toDouble() / 1_000_000.0) * inputPricePerMillionCny.toDouble()
        } else {
            0.0
        }
        val outCost = if (outputTokens > 0L && outputPricePerMillionCny > 0f) {
            (outputTokens.toDouble() / 1_000_000.0) * outputPricePerMillionCny.toDouble()
        } else {
            0.0
        }
        return inCost + outCost
    }

    fun estimateTokensFromText(text: String): Long {
        val clean = text.trim()
        if (clean.isEmpty()) return 0L
        var cjkCount = 0
        var otherCount = 0
        for (ch in clean) {
            if (Character.UnicodeScript.of(ch.code) == Character.UnicodeScript.HAN) {
                cjkCount++
            } else {
                otherCount++
            }
        }
        // ~1.5 tokens per CJK char, ~0.35 tokens per ASCII/Latin char
        val est = (cjkCount * 1.5) + (otherCount * 0.35)
        return est.toLong().coerceAtLeast(1L)
    }

    fun formatCny(amount: Double): String {
        val safe = if (amount < 0.0) 0.0 else amount
        return when {
            safe == 0.0 -> "¥0.00"
            safe < 0.01 -> String.format(Locale.US, "¥%.4f", safe)
            safe < 1.0 -> String.format(Locale.US, "¥%.3f", safe)
            else -> String.format(Locale.US, "¥%.2f", safe)
        }
    }

    fun formatTokenCount(tokens: Long): String {
        if (tokens <= 0L) return "0"
        return when {
            tokens >= 1_000_000L -> String.format(Locale.US, "%.2fM", tokens / 1_000_000.0)
            tokens >= 1_000L -> String.format(Locale.US, "%.1fK", tokens / 1_000.0)
            else -> tokens.toString()
        }
    }
}
