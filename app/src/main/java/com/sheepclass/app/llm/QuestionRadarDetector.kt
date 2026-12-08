package com.sheepclass.app.llm

enum class QuestionTriggerDecision {
    IGNORE,
    DEBOUNCE_WAIT,
    TRIGGER_NOW
}

/**
 * High-recall, noise-tolerant detector for classroom teacher questions.
 * Handles:
 * - Long noisy multi-sentence questions mixed with classroom chatter ("安静一下", "翻到第42页").
 * - Implicit, imperative, choice, hypothetical, and English questions without `?`.
 * - Pure classroom logistics filtering (only when no academic question is present).
 * - Unfinished half-sentence detection for micro-debouncing.
 */
object QuestionRadarDetector {

    private val NON_CONTENT_REGEX = Regex("[\\s\\p{Punct}，。！？、；：“”‘’（）【】《》…—]+")

    private val LOGISTICS_PHRASES_REGEX = Regex(
        "(大家|同学们|后面同学|前排同学)?(都)?(安静|静一静|别说话|看黑板|看屏幕|听我说)(一下)?|" +
            "(声音|麦|麦克风|屏幕上的字|黑板上的字)(听得清|看得清|大不大|小不小|清楚)(吗|么|呀|啊)?|" +
            "(听得清|看得清|看得见|听懂了|明白了|清楚了|跟得上|记住了)(吗|么|没有|了没|啊)?|" +
            "(讲到这里|说到这里|先说到这|翻到|打开|看)(教材|课本|书|PPT|第)?\\s*[0-9一二三四五六七八九十百]*\\s*页?|" +
            "(昨天|今天|上周)?(的)?(作业|实验报告|练习册)(交了|写完了|带了)(吗|没有)?|" +
            "(签到了|点名了|下课了)(吗|没有)?|" +
            "(有没有|还有没有)(什么)?问题|" +
            "^(是|对|好)(不|的|啊|吧)?(是|对|吗|呢)?$"
    )

    private val STRONG_QUESTION_REGEX = Regex(
        "(什么|啥|是啥|又是啥|为什么|为何|怎么|怎样|如何|哪个|哪些|哪里|哪儿|多少|几个|几种|何时|什么时候|哪一年|" +
            "区别|联系|异同|谁来|谁能|谁知道|大家想想|想想看|思考一下|请问|是不是|对不对|能不能|有没有|" +
            "记得吗|还记得|知道吗|举个例子|等于多少|怎么算|叫什么|说说|讲讲|解释一下|分析一下|总结一下|" +
            "比较一下|推导一下|证明一下|算一下|画一下|写一下|复述|回答一下|请回答|来回答|你觉得|你认为|" +
            "猜一下|谈谈|简述|列举|对比一下|还是|会不会|会发生|意味着|代表什么|作用是|原理是|特点是|" +
            "定义是|概念是|公式是|一起说|大家说)"
    )

    private val HYPOTHETICAL_QUESTION_REGEX = Regex(
        "(如果|假设|假如|设想|当).{3,}(会|那么|结果|变化|怎样|怎么|什么|变成)"
    )

    private val ENGLISH_QUESTION_REGEX = Regex(
        "\\b(what|why|how|which|when|where|who|explain|compare|define|calculate)\\b",
        RegexOption.IGNORE_CASE
    )

    private val TRAILING_QUESTION_PARTICLE = Regex("(吗|呢|么)[。！？?!\\s]*$")

    private val INCOMPLETE_ENDING_REGEX = Regex(
        "(如果|假设|假如|因为|所以|那么|但是|而且|关于|对于|比如|例如|就是|这个|那个|在|把|将|的|和|与|或者|以及)[，、\\s]*$"
    )

    private val COMPLETE_ENDING_REGEX = Regex(
        "([?？吗呢么]|一下|回答|说说|讲讲|举例|谈谈|简述)[。！？?!\\s]*$"
    )

    private val SOFT_TEACHER_CUE_REGEX = Regex(
        "(大家|同学|黑板|公式|定理|定义|性质|条件|结论|计算|等于|结果|答案|考点|注意|记住|例子|思路|步骤|方法|原因|影响|特点|意义|作用|关系)"
    )

    fun isPureClassroomLogistics(text: String): Boolean {
        val clean = text.trim()
        if (clean.isEmpty()) return true
        val withoutLogistics = LOGISTICS_PHRASES_REGEX.replace(clean, "")
        val remainingCore = NON_CONTENT_REGEX.replace(withoutLogistics, "")
        return remainingCore.length <= 6
    }

    fun hasQuestionSignal(text: String): Boolean {
        val clean = text.trim()
        if (clean.length < 5) return false
        if (clean.contains('?') || clean.contains('？')) return true
        if (STRONG_QUESTION_REGEX.containsMatchIn(clean)) return true
        if (HYPOTHETICAL_QUESTION_REGEX.containsMatchIn(clean)) return true
        if (ENGLISH_QUESTION_REGEX.containsMatchIn(clean)) return true
        return clean.length >= 6 && TRAILING_QUESTION_PARTICLE.containsMatchIn(clean)
    }

    fun hasSoftTeacherPromptCue(text: String): Boolean {
        val clean = text.trim()
        if (NON_CONTENT_REGEX.replace(clean, "").length < 8) return false
        if (isPureClassroomLogistics(clean)) return false
        return SOFT_TEACHER_CUE_REGEX.containsMatchIn(clean)
    }

    fun evaluateCandidate(
        latestUtterance: String,
        slidingWindowText: String,
        allowSoftCues: Boolean = false
    ): QuestionTriggerDecision {
        val latestClean = latestUtterance.trim()
        val windowClean = slidingWindowText.trim()
        if (NON_CONTENT_REGEX.replace(windowClean, "").length < 4) {
            return QuestionTriggerDecision.IGNORE
        }

        // Only filter out pure housekeeping if the sliding window itself has no academic question signal
        if (isPureClassroomLogistics(latestClean) &&
            (isPureClassroomLogistics(windowClean) || !hasQuestionSignal(windowClean))
        ) {
            return QuestionTriggerDecision.IGNORE
        }

        val looksIncomplete = !COMPLETE_ENDING_REGEX.containsMatchIn(latestClean) &&
            INCOMPLETE_ENDING_REGEX.containsMatchIn(latestClean)

        val hasSignal = hasQuestionSignal(latestClean) || hasQuestionSignal(windowClean)
        val hasSoft = allowSoftCues && (hasSoftTeacherPromptCue(latestClean) || hasSoftTeacherPromptCue(windowClean))
        if (!hasSignal && !hasSoft) {
            // If teacher starts a hypothetical ("假设...", "如果...") and pauses mid-sentence, debounce wait
            if (looksIncomplete && (latestClean.startsWith("假设") || latestClean.startsWith("如果") || latestClean.startsWith("假如"))) {
                return QuestionTriggerDecision.DEBOUNCE_WAIT
            }
            return QuestionTriggerDecision.IGNORE
        }

        return if (looksIncomplete) {
            QuestionTriggerDecision.DEBOUNCE_WAIT
        } else {
            QuestionTriggerDecision.TRIGGER_NOW
        }
    }
}
