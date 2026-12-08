package com.sheepclass.app.llm

/**
 * Normalizes teacher questions by stripping classroom framing phrases, filler particles,
 * and punctuation, then detects semantic/fuzzy duplicates via containment & 2-gram Jaccard.
 */
object QuestionDeduplicator {

    private val PUNCT_AND_SPACE = Regex("[\\s\\p{Punct}，。！？、；：“”‘’（）【】《》…—]+")
    private val FILLER_PREFIXES = listOf(
        "那么我们再次强调一下",
        "那么我们再次强调",
        "我们再次强调一下",
        "我们再次强调",
        "再次强调一下",
        "再次强调",
        "我再问一遍",
        "再问一遍",
        "哪位同学来回答一下",
        "哪位同学来回答",
        "这位同学来回答一下",
        "这位同学来回答",
        "请同学来回答一下",
        "请同学来回答",
        "谁来回答一下",
        "谁来回答",
        "来回答一下",
        "来回答",
        "那你告诉我",
        "那你提到",
        "告诉我",
        "那你",
        "告诉我们一下",
        "告诉我们",
        "大家想一想",
        "大家想一下",
        "同学们想一想",
        "同学们想一下",
        "同学们说一下",
        "大家说一下",
        "大家安静一下",
        "安静一下",
        "回到刚才",
        "顺便问一下",
        "顺便说一下",
        "请问一下",
        "请问",
        "是什么东西",
        "是什么",
        "又是啥",
        "是啥",
        "进行解释",
        "解释一下",
        "这个",
        "那个",
        "那么"
    )
    private val TRAILING_PARTICLES = setOf('啊', '呢', '吗', '吧', '呀', '嘛', '哦', '哈')

    fun normalizeQuestionCore(text: String): String {
        var core = PUNCT_AND_SPACE.replace(text.trim(), "")
        if (core.isEmpty()) return ""
        var changed = true
        while (changed) {
            changed = false
            for (phrase in FILLER_PREFIXES) {
                val idx = core.indexOf(phrase)
                if (idx >= 0) {
                    core = core.removeRange(idx, idx + phrase.length)
                    changed = true
                }
            }
        }
        while (core.isNotEmpty() && core.last() in TRAILING_PARTICLES) {
            core = core.dropLast(1)
        }
        return core.lowercase()
    }

    fun isSemanticallyDuplicate(candidate: String, existing: String): Boolean {
        val coreA = normalizeQuestionCore(candidate)
        val coreB = normalizeQuestionCore(existing)
        if (coreA.length < 4 || coreB.length < 4) return false
        if (coreA == coreB) return true
        if (coreA.contains(coreB) || coreB.contains(coreA)) {
            val shorter = minOf(coreA.length, coreB.length)
            val longer = maxOf(coreA.length, coreB.length)
            if (shorter.toFloat() / longer.toFloat() >= 0.45f) return true
        }
        val gramsA = bigrams(coreA)
        val gramsB = bigrams(coreB)
        if (gramsA.isEmpty() || gramsB.isEmpty()) return false
        val intersection = gramsA.count { it in gramsB }
        val union = gramsA.size + gramsB.size - intersection
        val jaccard = if (union > 0) intersection.toFloat() / union.toFloat() else 0f
        if (jaccard >= 0.55f) return true
        val minGrams = minOf(gramsA.size, gramsB.size)
        val overlapCoeff = if (minGrams > 0) intersection.toFloat() / minGrams.toFloat() else 0f
        return minOf(coreA.length, coreB.length) >= 6 && intersection >= 4 && overlapCoeff >= 0.78f
    }

    private fun bigrams(s: String): Set<String> {
        if (s.length < 2) return setOf(s)
        val out = HashSet<String>(s.length)
        for (i in 0 until s.length - 1) {
            out.add(s.substring(i, i + 2))
        }
        return out
    }
}

class RecentQuestionWindow(
    private val windowMs: Long = DEFAULT_WINDOW_MS
) {
    private data class Entry(val timestampMs: Long, val text: String)

    private val entries = ArrayList<Entry>()

    @Synchronized
    fun isDuplicate(candidate: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        pruneLocked(nowMs)
        return entries.any { QuestionDeduplicator.isSemanticallyDuplicate(candidate, it.text) }
    }

    @Synchronized
    fun record(questionText: String, nowMs: Long = System.currentTimeMillis()) {
        pruneLocked(nowMs)
        val clean = questionText.trim()
        if (clean.isNotEmpty()) {
            entries.add(Entry(nowMs, clean))
        }
    }

    @Synchronized
    fun recentTexts(nowMs: Long = System.currentTimeMillis(), limit: Int = 5): List<String> {
        pruneLocked(nowMs)
        return entries.takeLast(limit).map { it.text }
    }

    @Synchronized
    fun remove(questionText: String) {
        val clean = questionText.trim()
        if (clean.isEmpty()) return
        entries.removeAll { it.text == clean || QuestionDeduplicator.isSemanticallyDuplicate(clean, it.text) }
    }

    @Synchronized
    fun clear() {
        entries.clear()
    }

    private fun pruneLocked(nowMs: Long) {
        entries.removeAll { nowMs - it.timestampMs > windowMs }
    }

    companion object {
        const val DEFAULT_WINDOW_MS = 180_000L
    }
}
