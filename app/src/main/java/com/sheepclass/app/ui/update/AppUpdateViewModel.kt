package com.sheepclass.app.ui.update

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.sheepclass.app.AppContainer
import com.sheepclass.app.BuildConfig
import com.sheepclass.app.update.AppReleaseInfo
import com.sheepclass.app.update.AppUpdateManager
import com.sheepclass.app.update.UpdateCheckResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

data class AppUpdateUiState(
    val currentVersionName: String = BuildConfig.VERSION_NAME,
    val currentVersionCode: Int = BuildConfig.VERSION_CODE,
    val isChecking: Boolean = false,
    val hasCheckedOnce: Boolean = false,
    val availableRelease: AppReleaseInfo? = null,
    val showStartupDialog: Boolean = false,
    val isDownloading: Boolean = false,
    val downloadProgress: Float = 0f,
    val downloadedApkFile: File? = null,
    val statusMessage: String? = null,
    val isError: Boolean = false,
    val customManifestUrl: String = ""
)

class AppUpdateViewModel(
    private val appUpdateManager: AppUpdateManager
) : ViewModel() {

    private val _uiState = MutableStateFlow(AppUpdateUiState())
    val uiState: StateFlow<AppUpdateUiState> = _uiState.asStateFlow()

    init {
        checkForUpdate(isSilentStartup = true)
    }

    fun updateCustomManifestUrl(url: String) {
        _uiState.update { it.copy(customManifestUrl = url) }
    }

    fun dismissStartupDialog() {
        _uiState.update { it.copy(showStartupDialog = false) }
    }

    fun checkForUpdate(isSilentStartup: Boolean = false) {
        if (_uiState.value.isChecking || _uiState.value.isDownloading) return
        val customUrl = _uiState.value.customManifestUrl
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isChecking = true,
                    statusMessage = if (isSilentStartup) it.statusMessage else null,
                    isError = false
                )
            }
            when (val result = appUpdateManager.checkLatestRelease(customUrl)) {
                is UpdateCheckResult.UpdateAvailable -> {
                    _uiState.update {
                        it.copy(
                            isChecking = false,
                            hasCheckedOnce = true,
                            availableRelease = result.release,
                            showStartupDialog = isSilentStartup || it.showStartupDialog,
                            statusMessage = "发现新版本 v${result.release.versionName}",
                            isError = false
                        )
                    }
                }

                UpdateCheckResult.UpToDate -> {
                    _uiState.update {
                        it.copy(
                            isChecking = false,
                            hasCheckedOnce = true,
                            availableRelease = null,
                            statusMessage = if (isSilentStartup) null else "当前已是最新版本 v${BuildConfig.VERSION_NAME}",
                            isError = false
                        )
                    }
                }

                is UpdateCheckResult.Error -> {
                    _uiState.update {
                        it.copy(
                            isChecking = false,
                            hasCheckedOnce = true,
                            statusMessage = if (isSilentStartup) null else result.message,
                            isError = !isSilentStartup
                        )
                    }
                }
            }
        }
    }

    fun downloadAndInstall(context: Context) {
        val release = _uiState.value.availableRelease ?: return
        val readyFile = _uiState.value.downloadedApkFile
        if (readyFile != null && readyFile.exists()) {
            val started = appUpdateManager.installApk(context, readyFile)
            if (!started) {
                _uiState.update {
                    it.copy(statusMessage = "请先在系统设置中允许「安装未知应用」，返回后再点安装", isError = false)
                }
            }
            return
        }

        if (_uiState.value.isDownloading) return
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isDownloading = true,
                    downloadProgress = 0f,
                    statusMessage = "正在下载 v${release.versionName}…",
                    isError = false
                )
            }
            runCatching {
                appUpdateManager.downloadApk(context.applicationContext, release) { progress ->
                    _uiState.update { it.copy(downloadProgress = progress) }
                }
            }.onSuccess { apkFile ->
                _uiState.update {
                    it.copy(
                        isDownloading = false,
                        downloadProgress = 1f,
                        downloadedApkFile = apkFile,
                        statusMessage = "安装包已就绪，请确认安装",
                        isError = false
                    )
                }
                val started = appUpdateManager.installApk(context, apkFile)
                if (!started) {
                    _uiState.update {
                        it.copy(statusMessage = "下载完成，请在系统权限页允许安装后点击「立即安装」", isError = false)
                    }
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isDownloading = false,
                        statusMessage = err.localizedMessage ?: "下载失败",
                        isError = true
                    )
                }
            }
        }
    }

    class Factory(private val container: AppContainer) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return AppUpdateViewModel(container.appUpdateManager) as T
        }
    }
}
