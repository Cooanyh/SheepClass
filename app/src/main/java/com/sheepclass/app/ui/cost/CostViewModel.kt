package com.sheepclass.app.ui.cost

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.sheepclass.app.AppContainer
import com.sheepclass.app.data.ClassroomRepository
import com.sheepclass.app.data.CostCategory
import com.sheepclass.app.data.db.UsageCostRecordEntity
import com.sheepclass.app.data.prefs.AppSettings
import com.sheepclass.app.data.prefs.SettingsRepository
import com.sheepclass.app.llm.OnlinePricingClient
import com.sheepclass.app.llm.OnlinePricingResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.Calendar

enum class CostTimeRange(val label: String) {
    TODAY("今日"),
    WEEK("本周"),
    MONTH("本月"),
    ALL("全部")
}

data class CategoryCostBreakdown(
    val category: String,
    val label: String,
    val costCny: Double,
    val count: Int,
    val ratio: Float
)

data class ModelCostBreakdown(
    val modelName: String,
    val costCny: Double,
    val callCount: Int,
    val inputTokens: Long,
    val outputTokens: Long,
    val audioDurationMs: Long
)

data class CostDashboardUiState(
    val selectedRange: CostTimeRange = CostTimeRange.MONTH,
    val totalCostCny: Double = 0.0,
    val monthCostCny: Double = 0.0,
    val allTimeCostCny: Double = 0.0,
    val totalAudioMs: Long = 0L,
    val totalInputTokens: Long = 0L,
    val totalOutputTokens: Long = 0L,
    val categoryBreakdowns: List<CategoryCostBreakdown> = emptyList(),
    val modelBreakdowns: List<ModelCostBreakdown> = emptyList(),
    val filteredRecords: List<UsageCostRecordEntity> = emptyList(),
    val settings: AppSettings = AppSettings()
)

data class OnlinePricingFetchState(
    val isFetching: Boolean = false,
    val message: String? = null,
    val isError: Boolean = false
)

class CostViewModel(
    private val classroomRepository: ClassroomRepository,
    private val settingsRepository: SettingsRepository,
    private val onlinePricingClient: OnlinePricingClient
) : ViewModel() {

    private val _selectedRange = MutableStateFlow(CostTimeRange.MONTH)
    private val _pricingFetchState = MutableStateFlow(OnlinePricingFetchState())
    val pricingFetchState: StateFlow<OnlinePricingFetchState> = _pricingFetchState.asStateFlow()

    val uiState: StateFlow<CostDashboardUiState> = combine(
        classroomRepository.observeAllUsageCostRecords(),
        settingsRepository.settingsFlow,
        _selectedRange
    ) { records, settings, range ->
        val now = System.currentTimeMillis()
        val todayStart = startOfDayMs(now)
        val weekStart = startOfWeekMs(now)
        val monthStart = startOfMonthMs(now)

        val monthCost = records.filter { it.createdAt >= monthStart }.sumOf { it.costCny }
        val allCost = records.sumOf { it.costCny }

        val minTime = when (range) {
            CostTimeRange.TODAY -> todayStart
            CostTimeRange.WEEK -> weekStart
            CostTimeRange.MONTH -> monthStart
            CostTimeRange.ALL -> 0L
        }
        val filtered = if (minTime == 0L) records else records.filter { it.createdAt >= minTime }

        val totalCost = filtered.sumOf { it.costCny }
        val totalAudio = filtered.sumOf { it.audioDurationMs }
        val totalIn = filtered.sumOf { it.inputTokens }
        val totalOut = filtered.sumOf { it.outputTokens }

        val categories = filtered
            .groupBy { it.category }
            .map { (cat, items) ->
                val sum = items.sumOf { it.costCny }
                CategoryCostBreakdown(
                    category = cat,
                    label = CostCategory.displayName(cat),
                    costCny = sum,
                    count = items.size,
                    ratio = if (totalCost > 0.0) (sum / totalCost).toFloat().coerceIn(0f, 1f) else 0f
                )
            }
            .sortedByDescending { it.costCny }

        val models = filtered
            .groupBy { it.modelName.ifBlank { it.providerId.ifBlank { "未知模型" } } }
            .map { (model, items) ->
                ModelCostBreakdown(
                    modelName = model,
                    costCny = items.sumOf { it.costCny },
                    callCount = items.size,
                    inputTokens = items.sumOf { it.inputTokens },
                    outputTokens = items.sumOf { it.outputTokens },
                    audioDurationMs = items.sumOf { it.audioDurationMs }
                )
            }
            .sortedByDescending { it.costCny }

        CostDashboardUiState(
            selectedRange = range,
            totalCostCny = totalCost,
            monthCostCny = monthCost,
            allTimeCostCny = allCost,
            totalAudioMs = totalAudio,
            totalInputTokens = totalIn,
            totalOutputTokens = totalOut,
            categoryBreakdowns = categories,
            modelBreakdowns = models,
            filteredRecords = filtered,
            settings = settings
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = CostDashboardUiState()
    )

    fun selectRange(range: CostTimeRange) {
        _selectedRange.value = range
    }

    fun updatePricing(
        asrPerMin: Float,
        llmInPerM: Float,
        llmOutPerM: Float,
        refineInPerM: Float? = null,
        refineOutPerM: Float? = null
    ) {
        viewModelScope.launch {
            settingsRepository.updateCostPricing(
                asrPricePerMinuteCny = asrPerMin,
                llmInputPricePerMillionCny = llmInPerM,
                llmOutputPricePerMillionCny = llmOutPerM,
                refineLlmInputPricePerMillionCny = refineInPerM,
                refineLlmOutputPricePerMillionCny = refineOutPerM
            )
        }
    }

    fun clearAllRecords() {
        viewModelScope.launch {
            classroomRepository.clearAllUsageCostRecords()
        }
    }

    fun fetchOnlinePricing(
        onApplied: (
            asrPerMinCny: Float,
            inputPerMillionCny: Float,
            outputPerMillionCny: Float,
            refineInPerMillionCny: Float?,
            refineOutPerMillionCny: Float?
        ) -> Unit
    ) {
        if (_pricingFetchState.value.isFetching) return
        val currentSettings = uiState.value.settings
        val recommendedAsrPrice = currentSettings.effectiveAsrPricePerMinuteCny()
        viewModelScope.launch {
            _pricingFetchState.update {
                OnlinePricingFetchState(isFetching = true, message = null, isError = false)
            }
            val assistantRes = if (currentSettings.llmModel.isNotBlank()) {
                onlinePricingClient.fetchOnlinePricing(
                    providerId = currentSettings.llmProviderId,
                    modelId = currentSettings.llmModel
                )
            } else {
                null
            }

            val refineRes = if (currentSettings.refineLlmSeparate && currentSettings.refineLlmModel.isNotBlank()) {
                onlinePricingClient.fetchOnlinePricing(
                    providerId = currentSettings.refineLlmProviderId,
                    modelId = currentSettings.refineLlmModel
                )
            } else {
                null
            }

            val assistantMatch = (assistantRes as? OnlinePricingResult.Success)?.match
            val refineMatch = (refineRes as? OnlinePricingResult.Success)?.match

            val statusNotes = buildList {
                add("语音(${currentSettings.asrEngineType.shortName}): ¥${String.format(java.util.Locale.US, "%.4f", recommendedAsrPrice)}/分")
                if (assistantMatch != null) {
                    add("助教: ${assistantMatch.matchedModelId}")
                }
                if (refineMatch != null) {
                    add("精修: ${refineMatch.matchedModelId}")
                }
            }

            if (assistantMatch != null || refineMatch != null || assistantRes == null) {
                val exchangeNote = assistantMatch?.usdToCnyRate ?: refineMatch?.usdToCnyRate
                val rateLabel = if (exchangeNote != null) " · 汇率 ${String.format(java.util.Locale.US, "%.2f", exchangeNote)}" else ""
                _pricingFetchState.update {
                    OnlinePricingFetchState(
                        isFetching = false,
                        message = statusNotes.joinToString(" | ") + rateLabel,
                        isError = false
                    )
                }
                onApplied(
                    recommendedAsrPrice,
                    assistantMatch?.inputPricePerMillionCny ?: currentSettings.llmInputPricePerMillionCny,
                    assistantMatch?.outputPricePerMillionCny ?: currentSettings.llmOutputPricePerMillionCny,
                    refineMatch?.inputPricePerMillionCny,
                    refineMatch?.outputPricePerMillionCny
                )
            } else {
                val errMsg = (assistantRes as? OnlinePricingResult.Error)?.message
                    ?: (refineRes as? OnlinePricingResult.Error)?.message
                    ?: "未匹配到公开价目表"
                _pricingFetchState.update {
                    OnlinePricingFetchState(
                        isFetching = false,
                        message = "已同步当前语音单价（¥${String.format(java.util.Locale.US, "%.4f", recommendedAsrPrice)}/分）；$errMsg",
                        isError = true
                    )
                }
                onApplied(
                    recommendedAsrPrice,
                    currentSettings.llmInputPricePerMillionCny,
                    currentSettings.llmOutputPricePerMillionCny,
                    null,
                    null
                )
            }
        }
    }

    fun clearPricingFetchState() {
        _pricingFetchState.value = OnlinePricingFetchState()
    }

    private fun startOfDayMs(nowMs: Long): Long {
        return Calendar.getInstance().apply {
            timeInMillis = nowMs
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    private fun startOfWeekMs(nowMs: Long): Long {
        return Calendar.getInstance().apply {
            timeInMillis = nowMs
            firstDayOfWeek = Calendar.MONDAY
            set(Calendar.DAY_OF_WEEK, Calendar.MONDAY)
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    private fun startOfMonthMs(nowMs: Long): Long {
        return Calendar.getInstance().apply {
            timeInMillis = nowMs
            set(Calendar.DAY_OF_MONTH, 1)
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    class Factory(private val container: AppContainer) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return CostViewModel(
                classroomRepository = container.classroomRepository,
                settingsRepository = container.settingsRepository,
                onlinePricingClient = container.onlinePricingClient
            ) as T
        }
    }
}
