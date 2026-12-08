package com.sheepclass.app.data

import com.sheepclass.app.data.db.UsageCostRecordEntity
import com.sheepclass.app.data.prefs.AppSettings
import com.sheepclass.app.data.prefs.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class UsageCostTracker(
    private val classroomRepository: ClassroomRepository,
    private val settingsRepository: SettingsRepository
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun recordAsrUsage(
        sessionId: Long,
        sessionTitle: String,
        durationMs: Long,
        settings: AppSettings? = null,
        providerIdOverride: String? = null,
        modelNameOverride: String? = null
    ) {
        if (durationMs <= 0L) return
        scope.launch {
            val effectiveSettings = settings ?: settingsRepository.getCurrentSettings()
            val cost = CostPricingCalculator.calculateAsrCostCny(
                durationMs = durationMs,
                pricePerMinuteCny = effectiveSettings.effectiveAsrPricePerMinuteCny()
            )
            classroomRepository.insertUsageCostRecord(
                UsageCostRecordEntity(
                    sessionId = sessionId,
                    sessionTitle = sessionTitle,
                    category = CostCategory.ASR,
                    providerId = providerIdOverride ?: effectiveSettings.activeAsrProviderId(),
                    modelName = modelNameOverride ?: effectiveSettings.activeAsrModelLabel(),
                    audioDurationMs = durationMs,
                    costCny = cost
                )
            )
        }
    }

    fun recordLlmUsage(
        category: String,
        sessionId: Long = 0L,
        sessionTitle: String = "",
        settings: AppSettings? = null,
        inputTokens: Long,
        outputTokens: Long
    ) {
        if (inputTokens <= 0L && outputTokens <= 0L) return
        scope.launch {
            val baseSettings = settings ?: settingsRepository.getCurrentSettings()
            val effectiveSettings = if (category == CostCategory.REFINEMENT) {
                baseSettings.effectiveRefineLlmSettings()
            } else {
                baseSettings
            }
            val cost = CostPricingCalculator.calculateLlmCostCny(
                inputTokens = inputTokens,
                outputTokens = outputTokens,
                inputPricePerMillionCny = effectiveSettings.llmInputPricePerMillionCny,
                outputPricePerMillionCny = effectiveSettings.llmOutputPricePerMillionCny
            )
            classroomRepository.insertUsageCostRecord(
                UsageCostRecordEntity(
                    sessionId = sessionId,
                    sessionTitle = sessionTitle,
                    category = category,
                    providerId = effectiveSettings.llmProviderId,
                    modelName = effectiveSettings.llmModel.ifBlank { effectiveSettings.llmProviderId },
                    inputTokens = inputTokens,
                    outputTokens = outputTokens,
                    costCny = cost
                )
            )
        }
    }
}
