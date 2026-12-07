package com.sheepclass.app.llm

/**
 * Pure local Kotlin extractor for 2~6 character Chinese domain terms from lecture outlines or PPT text.
 */
object HotwordExtractor {

    const val MIN_TERM_LEN = 2
    const val MAX_TERM_LEN = 6
    const val MAX_RETURNED_TERMS = 100

    private val boundaryStopChars: Set<Char> = setOf(
        '的', '地', '得', '了', '着', '过', '吗', '呢', '吧', '啊', '呀',
        '和', '与', '及', '或', '在', '从', '到', '把', '被', '让', '对',
        '为', '以', '而', '并', '且', '但', '却', '就', '都', '也', '很',
        '更', '最', '这', '那', '其', '它', '他', '她', '我', '你', '们',
        '之', '于', '中', '里', '上', '下', '内', '外', '前', '后', '间',
        '等', '个', '种', '类', '次', '条', '点', '项', '是', '有', '无',
        '不', '非', '所', '能', '会', '可', '要', '将', '由', '向', '把'
    )

    private val stopWords: Set<String> = setOf(
        "我们", "你们", "他们", "大家", "同学", "老师", "今天", "明天", "昨天",
        "本节", "这节", "课程", "课堂", "内容", "主要", "包括", "以及", "如果",
        "因为", "所以", "但是", "然而", "虽然", "可以", "需要", "进行", "通过",
        "基于", "关于", "对于", "方面", "部分", "重点", "难点", "概述", "介绍",
        "总结", "复习", "思考", "问题", "方法", "原理", "概念", "定义", "特点",
        "例如", "比如", "什么", "怎么", "如何", "为什么", "一种", "一些", "一个",
        "很多", "非常", "比较", "相关", "基本", "常见", "实际", "过程", "结果",
        "实现", "使用", "应用", "分析", "讨论", "学习", "理解", "掌握"
    )

    private data class CandidateStat(
        var frequency: Int = 0,
        var bonusScore: Double = 0.0
    )

    fun extract(rawText: String, limit: Int = MAX_RETURNED_TERMS): List<String> {
        if (rawText.isBlank() || limit <= 0) return emptyList()
        val effectiveLimit = limit.coerceAtMost(MAX_RETURNED_TERMS)

        val stats = HashMap<String, CandidateStat>()
        val lines = rawText.lines()

        for (rawLine in lines) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue

            val isHeadingLine = line.startsWith("#") ||
                HEADING_PREFIX_REGEX.containsMatchIn(line)

            // Collect Chinese segments bounded by non-CJK characters / punctuation
            val segmentBuilder = StringBuilder()
            var insideBrackets = false

            fun flushSegment(inBracket: Boolean) {
                if (segmentBuilder.length < MIN_TERM_LEN) {
                    segmentBuilder.clear()
                    return
                }
                val chunk = segmentBuilder.toString()
                segmentBuilder.clear()

                val isStandalonePhrase = chunk.length in MIN_TERM_LEN..MAX_TERM_LEN
                val maxLen = minOf(MAX_TERM_LEN, chunk.length)

                for (len in MIN_TERM_LEN..maxLen) {
                    for (start in 0..(chunk.length - len)) {
                        val candidate = chunk.substring(start, start + len)
                        if (!isValidCandidate(candidate)) continue

                        val stat = stats.getOrPut(candidate) { CandidateStat() }
                        stat.frequency += 1
                        if (isHeadingLine) stat.bonusScore += 0.8
                        if (inBracket) stat.bonusScore += 1.0
                        if (isStandalonePhrase && candidate.length == chunk.length) {
                            stat.bonusScore += 1.8
                        }
                    }
                }
            }

            for (ch in line) {
                when {
                    isChineseChar(ch) -> segmentBuilder.append(ch)
                    ch == '《' || ch == '【' || ch == '（' || ch == '(' || ch == '“' -> {
                        flushSegment(insideBrackets)
                        insideBrackets = true
                    }
                    ch == '》' || ch == '】' || ch == '）' || ch == ')' || ch == '”' -> {
                        flushSegment(insideBrackets)
                        insideBrackets = false
                    }
                    else -> flushSegment(insideBrackets)
                }
            }
            flushSegment(insideBrackets)
        }

        if (stats.isEmpty()) return emptyList()

        data class ScoredCandidate(
            val word: String,
            val freq: Int,
            val score: Double
        )

        val scored = stats.entries
            .asSequence()
            .filter { (word, stat) ->
                // Filter out noisy single-occurrence substrings from long body prose unless standalone/boosted
                stat.frequency >= 2 || stat.bonusScore >= 1.5 || word.length >= 3 && stat.bonusScore >= 0.8
            }
            .map { (word, stat) ->
                val lengthFactor = 1.0 + 0.30 * (word.length - MIN_TERM_LEN)
                val score = stat.frequency * lengthFactor + stat.bonusScore
                ScoredCandidate(word = word, freq = stat.frequency, score = score)
            }
            .sortedWith(
                compareByDescending<ScoredCandidate> { it.score }
                    .thenByDescending { it.word.length }
                    .thenByDescending { it.freq }
            )
            .toList()

        val selected = ArrayList<ScoredCandidate>()
        for (candidate in scored) {
            if (selected.size >= effectiveLimit) break

            val isRedundantSubstring = selected.any { accepted ->
                accepted.word.length > candidate.word.length &&
                    accepted.word.contains(candidate.word) &&
                    candidate.freq <= accepted.freq + 1
            }
            if (!isRedundantSubstring) {
                selected.add(candidate)
            }
        }

        return selected.map { it.word }
    }

    private fun isValidCandidate(word: String): Boolean {
        if (word.length !in MIN_TERM_LEN..MAX_TERM_LEN) return false
        if (word in stopWords) return false
        val first = word.first()
        val last = word.last()
        if (first in boundaryStopChars || last in boundaryStopChars) return false
        // Avoid trivial repeated character sequences like "哈哈" / "一一"
        if (word.all { it == first }) return false
        return true
    }

    private fun isChineseChar(ch: Char): Boolean {
        return ch in '\u4E00'..'\u9FFF'
    }

    private val HEADING_PREFIX_REGEX =
        Regex("^([0-9]+[.、)）]|[一二三四五六七八九十]+[.、]|[-*•])\\s*")
}
