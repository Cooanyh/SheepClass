package com.sheepclass.app.asr

import android.app.ActivityManager
import android.content.Context
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineSenseVoiceModelConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import kotlin.math.roundToInt

sealed interface LocalModelState {
    data object NotDownloaded : LocalModelState
    data class Downloading(
        val progress: Float,
        val downloadedMb: Float,
        val totalMb: Float,
        val mirrorName: String
    ) : LocalModelState

    data class Ready(val sizeMb: Float) : LocalModelState
    data class Error(val message: String) : LocalModelState
}

/**
 * Manages on-demand download, verification, RAM recommendation, and cleanup
 * of the Sherpa-ONNX SenseVoice-Small (Int8) offline ASR model.
 */
class LocalModelManager(
    private val context: Context,
    private val okHttpClient: OkHttpClient
) {
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var downloadJob: Job? = null
    private val recognizerLock = Any()

    @Volatile
    private var cachedRecognizer: OfflineRecognizer? = null

    val modelDir: File = File(context.applicationContext.filesDir, "asr_models/sensevoice-int8")
    val modelFile: File = File(modelDir, "model.int8.onnx")
    val tokensFile: File = File(modelDir, "tokens.txt")

    private val _state = MutableStateFlow<LocalModelState>(initialState())
    val state: StateFlow<LocalModelState> = _state.asStateFlow()

    private fun initialState(): LocalModelState {
        return if (isModelReady()) {
            LocalModelState.Ready(sizeMb = currentModelSizeMb())
        } else {
            LocalModelState.NotDownloaded
        }
    }

    fun isModelReady(): Boolean {
        return modelFile.exists() &&
            modelFile.length() > MIN_MODEL_BYTES &&
            tokensFile.exists() &&
            tokensFile.length() > MIN_TOKENS_BYTES
    }

    fun currentModelSizeMb(): Float {
        if (!modelFile.exists()) return 0f
        return (modelFile.length() + tokensFile.length()) / (1024f * 1024f)
    }

    fun getDeviceTotalRamGb(): Int {
        val am = context.applicationContext.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            ?: return 0
        val memInfo = ActivityManager.MemoryInfo()
        am.getMemoryInfo(memInfo)
        return (memInfo.totalMem.toDouble() / (1024.0 * 1024.0 * 1024.0)).roundToInt()
    }

    fun isRecommendedDevice(): Boolean {
        val am = context.applicationContext.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            ?: return false
        val memInfo = ActivityManager.MemoryInfo()
        am.getMemoryInfo(memInfo)
        return memInfo.totalMem >= RECOMMENDED_MIN_RAM_BYTES
    }

    fun startDownload() {
        if (downloadJob?.isActive == true) return
        if (isModelReady()) {
            _state.value = LocalModelState.Ready(currentModelSizeMb())
            return
        }

        downloadJob = ioScope.launch {
            modelDir.mkdirs()
            var lastError = "下载失败，请检查网络连接"

            for (mirror in MIRRORS) {
                if (!isActive) return@launch
                try {
                    _state.value = LocalModelState.Downloading(
                        progress = 0f,
                        downloadedMb = 0f,
                        totalMb = ESTIMATED_TOTAL_MB,
                        mirrorName = mirror.name
                    )

                    downloadFile(
                        url = mirror.baseUrl + "tokens.txt",
                        targetFile = tokensFile,
                        reportProgress = false,
                        mirrorName = mirror.name
                    )
                    downloadFile(
                        url = mirror.baseUrl + "model.int8.onnx",
                        targetFile = modelFile,
                        reportProgress = true,
                        mirrorName = mirror.name
                    )

                    if (isModelReady()) {
                        _state.value = LocalModelState.Ready(currentModelSizeMb())
                        return@launch
                    }
                } catch (ce: CancellationException) {
                    cleanupTempFiles()
                    _state.value = LocalModelState.NotDownloaded
                    throw ce
                } catch (t: Throwable) {
                    cleanupTempFiles()
                    lastError = "${mirror.name} 下载失败：${t.message ?: "网络异常"}"
                }
            }

            _state.value = LocalModelState.Error(lastError)
        }
    }

    fun cancelDownload() {
        downloadJob?.cancel()
        downloadJob = null
        cleanupTempFiles()
        _state.value = if (isModelReady()) {
            LocalModelState.Ready(currentModelSizeMb())
        } else {
            LocalModelState.NotDownloaded
        }
    }

    fun deleteModel() {
        cancelDownload()
        releaseCachedRecognizer()
        runCatching { modelFile.delete() }
        runCatching { tokensFile.delete() }
        cleanupTempFiles()
        _state.value = LocalModelState.NotDownloaded
    }

    fun getOrCreateRecognizer(): OfflineRecognizer {
        cachedRecognizer?.let { return it }
        synchronized(recognizerLock) {
            cachedRecognizer?.let { return it }
            val senseVoiceConfig = OfflineSenseVoiceModelConfig(
                model = modelFile.absolutePath,
                language = "auto",
                useInverseTextNormalization = true
            )
            val modelConfig = OfflineModelConfig(
                senseVoice = senseVoiceConfig,
                tokens = tokensFile.absolutePath,
                numThreads = Runtime.getRuntime().availableProcessors().coerceIn(2, 4),
                debug = false
            )
            val config = OfflineRecognizerConfig(modelConfig = modelConfig)
            return OfflineRecognizer(assetManager = null, config = config).also {
                cachedRecognizer = it
            }
        }
    }

    fun preloadIfReady() {
        if (!isModelReady() || cachedRecognizer != null) return
        ioScope.launch(Dispatchers.Default) {
            runCatching { getOrCreateRecognizer() }
        }
    }

    fun releaseCachedRecognizer() {
        synchronized(recognizerLock) {
            runCatching { cachedRecognizer?.release() }
            cachedRecognizer = null
        }
    }

    private fun cleanupTempFiles() {
        runCatching { File(modelDir, "model.int8.onnx.tmp").delete() }
        runCatching { File(modelDir, "tokens.txt.tmp").delete() }
    }

    private suspend fun downloadFile(
        url: String,
        targetFile: File,
        reportProgress: Boolean,
        mirrorName: String
    ) {
        val tempFile = File(targetFile.parentFile, "${targetFile.name}.tmp")
        val request = Request.Builder().url(url).build()
        okHttpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                error("HTTP ${response.code}")
            }
            val body = response.body ?: error("空响应体")
            val totalBytes = body.contentLength().takeIf { it > 0L } ?: ESTIMATED_MODEL_BYTES
            var downloaded = 0L
            var lastEmitTime = 0L

            body.byteStream().use { input ->
                FileOutputStream(tempFile).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                        downloaded += read
                        if (reportProgress) {
                            val now = System.currentTimeMillis()
                            if (now - lastEmitTime >= 150L) {
                                lastEmitTime = now
                                val progress = (downloaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 0.99f)
                                _state.value = LocalModelState.Downloading(
                                    progress = progress,
                                    downloadedMb = downloaded / (1024f * 1024f),
                                    totalMb = totalBytes / (1024f * 1024f),
                                    mirrorName = mirrorName
                                )
                            }
                        }
                    }
                    output.flush()
                }
            }
        }
        if (targetFile.exists()) {
            targetFile.delete()
        }
        if (!tempFile.renameTo(targetFile)) {
            error("无法保存模型文件")
        }
    }

    private data class MirrorSource(val name: String, val baseUrl: String)

    companion object {
        private const val MIN_MODEL_BYTES = 50_000_000L
        private const val MIN_TOKENS_BYTES = 1_000L
        private const val ESTIMATED_MODEL_BYTES = 228_000_000L
        private const val ESTIMATED_TOTAL_MB = 220f
        private const val RECOMMENDED_MIN_RAM_BYTES = 10L * 1024L * 1024L * 1024L

        private val MIRRORS = listOf(
            MirrorSource(
                name = "ModelScope 国内镜像",
                baseUrl = "https://www.modelscope.cn/models/pengzhendong/sherpa-onnx-sense-voice-zh-en-ja-ko-yue/resolve/master/"
            ),
            MirrorSource(
                name = "HF-Mirror 国内镜像",
                baseUrl = "https://hf-mirror.com/csukuangfj/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-2024-07-17/resolve/main/"
            ),
            MirrorSource(
                name = "HuggingFace 官方",
                baseUrl = "https://huggingface.co/csukuangfj/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-2024-07-17/resolve/main/"
            )
        )
    }
}
