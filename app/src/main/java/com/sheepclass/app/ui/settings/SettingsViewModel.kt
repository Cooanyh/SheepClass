package com.sheepclass.app.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.sheepclass.app.AppContainer
import com.sheepclass.app.asr.LocalModelManager
import com.sheepclass.app.asr.LocalModelState
import com.sheepclass.app.data.prefs.AppSettings
import com.sheepclass.app.data.prefs.LlmProviderCatalog
import com.sheepclass.app.data.prefs.SettingsRepository
import com.sheepclass.app.data.prefs.ThemeMode
import com.sheepclass.app.data.prefs.ThemePalette
import com.sheepclass.app.llm.ConnectionTestResult
import com.sheepclass.app.llm.FetchModelsResult
import com.sheepclass.app.llm.LlmModelClient
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class LlmProbeUiState(
    val isFetchingModels: Boolean = false,
    val fetchMessage: String? = null,
    val fetchIsError: Boolean = false,
    val isTestingConnection: Boolean = false,
    val testMessage: String? = null,
    val testSuccess: Boolean? = null
)

class SettingsViewModel(
    private val settingsRepository: SettingsRepository,
    private val llmModelClient: LlmModelClient,
    private val localModelManager: LocalModelManager
) : ViewModel() {

    val localModelState: StateFlow<LocalModelState> = localModelManager.state
    val deviceTotalRamGb: Int = localModelManager.getDeviceTotalRamGb()
    val isRecommendedForLocalModel: Boolean = localModelManager.isRecommendedDevice()

    fun startLocalModelDownload() = localModelManager.startDownload()
    fun cancelLocalModelDownload() = localModelManager.cancelDownload()
    fun deleteLocalModel() = localModelManager.deleteModel()

    val savedSettings: StateFlow<AppSettings> = settingsRepository.settingsFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = AppSettings()
        )

    private val _savedMessage = MutableStateFlow<String?>(null)
    val savedMessage: StateFlow<String?> = _savedMessage.asStateFlow()

    private val _probeState = MutableStateFlow(LlmProbeUiState())
    val probeState: StateFlow<LlmProbeUiState> = _probeState.asStateFlow()

    fun saveSettings(settings: AppSettings) {
        viewModelScope.launch {
            settingsRepository.saveSettings(settings)
            _savedMessage.value = "设置已保存至本地 DataStore"
        }
    }

    fun updateAppearance(themeMode: ThemeMode, themePalette: ThemePalette) {
        viewModelScope.launch {
            settingsRepository.updateAppearance(themeMode, themePalette)
        }
    }

    fun switchLlmProvider(providerId: String, modelOverride: String? = null) {
        viewModelScope.launch {
            settingsRepository.switchLlmProvider(providerId, modelOverride)
        }
    }

    fun saveProviderConfig(
        providerId: String,
        apiKey: String,
        model: String,
        baseUrl: String
    ) {
        viewModelScope.launch {
            settingsRepository.saveProviderConfig(providerId, apiKey, model, baseUrl)
            _savedMessage.value = "已切换至 ${LlmProviderCatalog.findById(providerId).displayName}"
        }
    }

    fun fetchModels(
        providerId: String,
        baseUrl: String,
        apiKey: String,
        onModelsLoaded: (List<String>) -> Unit = {}
    ) {
        viewModelScope.launch {
            _probeState.update {
                it.copy(
                    isFetchingModels = true,
                    fetchMessage = null,
                    fetchIsError = false
                )
            }
            when (val result = llmModelClient.fetchModels(baseUrl, apiKey)) {
                is FetchModelsResult.Success -> {
                    settingsRepository.updateProviderModels(providerId, result.models)
                    _probeState.update {
                        it.copy(
                            isFetchingModels = false,
                            fetchMessage = "已读取 ${result.models.size} 个可用模型 (${result.latencyMs}ms)",
                            fetchIsError = false
                        )
                    }
                    onModelsLoaded(result.models)
                }

                is FetchModelsResult.Error -> {
                    _probeState.update {
                        it.copy(
                            isFetchingModels = false,
                            fetchMessage = result.message,
                            fetchIsError = true
                        )
                    }
                }
            }
        }
    }

    fun testConnection(
        baseUrl: String,
        apiKey: String,
        model: String
    ) {
        viewModelScope.launch {
            _probeState.update {
                it.copy(
                    isTestingConnection = true,
                    testMessage = null,
                    testSuccess = null
                )
            }
            when (val result = llmModelClient.testConnection(baseUrl, apiKey, model)) {
                is ConnectionTestResult.Success -> {
                    _probeState.update {
                        it.copy(
                            isTestingConnection = false,
                            testMessage = "连通性测试成功 · 响应 ${result.latencyMs}ms",
                            testSuccess = true
                        )
                    }
                }

                is ConnectionTestResult.Error -> {
                    _probeState.update {
                        it.copy(
                            isTestingConnection = false,
                            testMessage = result.message,
                            testSuccess = false
                        )
                    }
                }
            }
        }
    }

    fun clearProbeState() {
        _probeState.value = LlmProbeUiState()
    }

    fun clearMessage() {
        _savedMessage.value = null
    }

    class Factory(private val container: AppContainer) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return SettingsViewModel(
                settingsRepository = container.settingsRepository,
                llmModelClient = container.llmModelClient,
                localModelManager = container.localModelManager
            ) as T
        }
    }
}
