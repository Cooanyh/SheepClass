package com.sheepclass.app.llm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HotwordExtractorTest {

    @Test
    fun extractsDomainChineseTermsAndSuppressesStopwords() {
        val outline = """
            # 第三章 深度神经网络与反向传播
            1. 梯度下降算法与动量优化
            2. 卷积神经网络（卷积核、池化层）
            3. 激活函数与批归一化

            今天我们重点介绍反向传播与梯度下降算法。
            在训练深度神经网络时，需要结合激活函数以及批归一化来缓解梯度消失。
            反向传播和梯度下降算法是本节基础内容，卷积神经网络会用卷积核提取特征。
        """.trimIndent()

        val terms = HotwordExtractor.extract(outline)
        assertTrue(terms.isNotEmpty())
        assertTrue("Expected 反向传播 in $terms", terms.contains("反向传播"))
        assertTrue(
            "Expected 梯度下降算法 or 梯度下降 in $terms",
            terms.contains("梯度下降算法") || terms.contains("梯度下降")
        )
        assertTrue("Expected 卷积神经网络 in $terms", terms.contains("卷积神经网络"))
        assertTrue("Expected 激活函数 in $terms", terms.contains("激活函数"))
        assertFalse("Stopword 今天 should be excluded", terms.contains("今天"))
        assertFalse("Stopword 我们 should be excluded", terms.contains("我们"))
        assertTrue("All extracted terms must be 2..6 chars", terms.all { it.length in 2..6 })
    }

    @Test
    fun respectsMaxLimitOf100Terms() {
        val builder = StringBuilder()
        val prefixes = listOf("量子", "拓扑", "随机", "离散", "数值", "偏微", "矩阵", "线性", "图论", "优化", "并发", "分布")
        val suffixes = listOf("力学", "空间", "过程", "结构", "分析", "方程", "分解", "规划", "遍历", "算法", "控制", "调度")
        for (p in prefixes) {
            for (s in suffixes) {
                val term = "$p$s"
                builder.append("1. ").append(term).append("、").append(term).append('\n')
            }
        }

        val extracted = HotwordExtractor.extract(builder.toString(), limit = 150)
        assertEquals(100, extracted.size)
    }
}
