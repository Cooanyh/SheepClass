package com.sheepclass.app.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import com.sheepclass.app.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.security.MessageDigest

data class AppReleaseInfo(
    val versionName: String,
    val versionCode: Int = 0,
    val changelog: String = "",
    val downloadUrl: String = "",
    val sha256: String = "",
    val sizeBytes: Long = 0L,
    val packageName: String = "",
    val htmlUrl: String = "",
    val isForceUpdate: Boolean = false,
    val isOssManifest: Boolean = false
)

sealed interface UpdateCheckResult {
    data class UpdateAvailable(val release: AppReleaseInfo) : UpdateCheckResult
    data object UpToDate : UpdateCheckResult
    data class Error(val message: String) : UpdateCheckResult
}

class AppUpdateManager(
    private val okHttpClient: OkHttpClient
) {
    suspend fun checkLatestRelease(customManifestUrl: String = ""): UpdateCheckResult =
        withContext(Dispatchers.IO) {
            val cleanCustom = customManifestUrl.trim()
            val rawUrl = cleanCustom.ifBlank { DEFAULT_OSS_MANIFEST_URL }
            val parsedHttpUrl = rawUrl.toHttpUrlOrNull()
                ?: return@withContext UpdateCheckResult.Error("更新清单 URL 格式无效")

            // Match study-helper OssCheckedPackageProvider: bypass CDN cache on stackbricks_manifest.json
            val finalUrl = if (parsedHttpUrl.encodedPath.endsWith("stackbricks_manifest.json")) {
                parsedHttpUrl.newBuilder()
                    .setQueryParameter("t", System.currentTimeMillis().toString())
                    .build()
            } else {
                parsedHttpUrl
            }

            val request = Request.Builder()
                .url(finalUrl)
                .header("Accept", "application/json, application/vnd.github+json")
                .header("Cache-Control", "no-cache")
                .get()
                .build()

            runCatching {
                okHttpClient.newCall(request).execute().use { response ->
                    val body = response.body?.string().orEmpty()
                    if (!response.isSuccessful) {
                        val hint = when (response.code) {
                            404 -> "OSS 暂未上传版本清单 (404)"
                            403, 429 -> "更新服务器访问受限 (${response.code})，请稍后再试"
                            else -> "检查更新失败 (${response.code})"
                        }
                        return@use UpdateCheckResult.Error(hint)
                    }

                    val parsed = parseStackbricksManifestJson(body, BuildConfig.VERSION_CODE)
                        ?: parseCustomManifestJson(body)
                        ?: parseGitHubReleaseJson(body)
                        ?: return@use UpdateCheckResult.Error("未能解析 OSS 版本清单数据")

                    if (parsed.packageName.isNotBlank() && parsed.packageName != BuildConfig.APPLICATION_ID) {
                        return@use UpdateCheckResult.Error("版本清单包名不匹配 (${parsed.packageName})")
                    }

                    val hasUpdate = if (parsed.versionCode > 0) {
                        parsed.versionCode > BuildConfig.VERSION_CODE ||
                            isNewerVersion(parsed.versionName, BuildConfig.VERSION_NAME)
                    } else {
                        isNewerVersion(parsed.versionName, BuildConfig.VERSION_NAME)
                    }

                    if (hasUpdate) {
                        UpdateCheckResult.UpdateAvailable(parsed)
                    } else {
                        UpdateCheckResult.UpToDate
                    }
                }
            }.getOrElse { err ->
                UpdateCheckResult.Error("网络异常：${err.localizedMessage ?: "无法连接 OSS 更新服务器"}")
            }
        }

    suspend fun downloadApk(
        context: Context,
        release: AppReleaseInfo,
        onProgress: (Float) -> Unit
    ): File = withContext(Dispatchers.IO) {
        val downloadUrl = release.downloadUrl.trim()
        require(downloadUrl.isNotEmpty()) { "版本清单中缺少 APK 下载地址" }

        val expectedSha = release.sha256.trim().lowercase()
        if (release.isOssManifest) {
            require(Regex("[0-9a-f]{64}").matches(expectedSha)) {
                "OSS 更新清单缺少有效的 SHA-256 校验值"
            }
        } else if (expectedSha.isNotEmpty()) {
            require(Regex("[0-9a-f]{64}").matches(expectedSha)) {
                "更新清单 SHA-256 格式无效"
            }
        }

        val updateDir = File(context.cacheDir, "updates").apply { mkdirs() }
        val apkFile = File(updateDir, "sheepclass-update.apk")
        val tempFile = File(updateDir, "sheepclass-update.apk.tmp")
        tempFile.delete()

        val request = Request.Builder()
            .url(downloadUrl)
            .get()
            .build()

        okHttpClient.newCall(request).execute().use { response ->
            require(response.isSuccessful) { "安装包下载失败 (${response.code})" }
            val body = response.body ?: error("安装包响应体为空")
            val totalBytes = body.contentLength().takeIf { it > 0L } ?: release.sizeBytes
            var downloadedBytes = 0L

            body.byteStream().use { input ->
                tempFile.outputStream().use { output ->
                    val buffer = ByteArray(128 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        downloadedBytes += read
                        if (totalBytes > 0L) {
                            onProgress((downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f))
                        }
                    }
                }
            }
        }

        if (expectedSha.isNotEmpty()) {
            val actualSha = computeSha256(tempFile)
            if (actualSha != expectedSha) {
                tempFile.delete()
                error("OSS 安装包 SHA-256 校验不匹配，已中止安装")
            }
        }

        @Suppress("DEPRECATION")
        val pkgInfo = context.packageManager.getPackageArchiveInfo(tempFile.absolutePath, 0)
        if (pkgInfo == null) {
            tempFile.delete()
            error("下载的文件不是有效的 Android 安装包")
        }
        if (pkgInfo.packageName != BuildConfig.APPLICATION_ID) {
            tempFile.delete()
            error("安装包包名不匹配 (${pkgInfo.packageName})")
        }
        if (release.versionCode > 0 && PackageInfoCompat.getLongVersionCode(pkgInfo) != release.versionCode.toLong()) {
            tempFile.delete()
            error("APK 版本号与 OSS 清单不一致")
        }

        if (apkFile.exists()) apkFile.delete()
        check(tempFile.renameTo(apkFile)) { "保存安装包文件失败" }
        onProgress(1f)
        apkFile
    }

    fun installApk(context: Context, apkFile: File): Boolean {
        if (!apkFile.exists()) return false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !context.packageManager.canRequestPackageInstalls()
        ) {
            val permIntent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(permIntent)
            return false
        }

        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile
        )
        val installIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(installIntent)
        return true
    }

    private fun computeSha256(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buf = ByteArray(128 * 1024)
            while (true) {
                val read = input.read(buf)
                if (read < 0) break
                md.update(buf, 0, read)
            }
        }
        return md.digest().joinToString("") { b -> "%02x".format(b.toInt() and 0xff) }
    }

    companion object {
        const val DEFAULT_OSS_BASE_URL = "https://static.coren.xin"
        const val DEFAULT_OSS_MANIFEST_URL =
            "https://static.coren.xin/software/update/sheepclass/stackbricks_manifest.json"

        private val json = Json {
            ignoreUnknownKeys = true
            isLenient = true
        }

        fun isNewerVersion(remote: String, current: String): Boolean {
            val rParts = parseVersionParts(remote)
            val cParts = parseVersionParts(current)
            if (rParts.isEmpty()) return false
            val maxLen = maxOf(rParts.size, cParts.size)
            for (i in 0 until maxLen) {
                val r = rParts.getOrElse(i) { 0 }
                val c = cParts.getOrElse(i) { 0 }
                if (r > c) return true
                if (r < c) return false
            }
            return false
        }

        private fun parseVersionParts(raw: String): List<Int> {
            val clean = raw.trim().removePrefix("v").removePrefix("V")
                .substringBefore('-')
                .substringBefore('+')
            if (clean.isEmpty()) return emptyList()
            return clean.split('.').mapNotNull { it.trim().toIntOrNull() }
        }

        fun parseStackbricksManifestJson(
            rawJson: String,
            currentVersionCode: Int = 1
        ): AppReleaseInfo? {
            if (rawJson.isBlank()) return null
            return runCatching {
                val root = json.parseToJsonElement(rawJson).jsonObject
                val stable = root["latestStable"]?.jsonObject ?: return null

                val packageName = stable["packageName"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                val versionCode = stable["versionCode"]?.jsonPrimitive?.intOrNull ?: 0
                val versionName = stable["versionName"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                if (versionName.isBlank() && versionCode <= 0) return null

                val changelog = stable["changelog"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                val forceInstall = stable["forceInstall"]?.jsonPrimitive?.booleanOrNull ?: false
                val forceLessVer = stable["forceInstallLessVersion"]?.jsonPrimitive?.intOrNull ?: 0
                val isForce = forceInstall || (forceLessVer > 0 && currentVersionCode < forceLessVer)

                val firstPath = stable["possibleDownloadPath"]?.jsonArray?.firstOrNull()?.jsonObject
                val addInfo = firstPath?.get("additionalInformation")?.jsonObject
                val baseUrl = addInfo?.get("baseUrl")?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                    .ifBlank { DEFAULT_OSS_BASE_URL }
                val objectKey = addInfo?.get("objectKey")?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                val filename = firstPath?.get("filename")?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                val sha256 = addInfo?.get("sha256")?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                val sizeBytes = addInfo?.get("sizeBytes")?.jsonPrimitive?.longOrNull ?: 0L

                val resolvedDownloadUrl = when {
                    objectKey.startsWith("http://") || objectKey.startsWith("https://") -> objectKey
                    objectKey.isNotBlank() -> "${baseUrl.trimEnd('/')}/${objectKey.trimStart('/')}"
                    filename.isNotBlank() -> "${baseUrl.trimEnd('/')}/$filename"
                    else -> ""
                }

                AppReleaseInfo(
                    versionName = versionName.ifBlank { versionCode.toString() },
                    versionCode = versionCode,
                    changelog = changelog,
                    downloadUrl = resolvedDownloadUrl,
                    sha256 = sha256,
                    sizeBytes = sizeBytes,
                    packageName = packageName,
                    isForceUpdate = isForce,
                    isOssManifest = true
                )
            }.getOrNull()
        }

        fun parseGitHubReleaseJson(rawJson: String): AppReleaseInfo? {
            if (rawJson.isBlank()) return null
            return runCatching {
                val root = json.parseToJsonElement(rawJson).jsonObject
                val tag = root["tag_name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                val name = root["name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                val versionName = (tag.ifBlank { name }).removePrefix("v").removePrefix("V")
                if (versionName.isBlank()) return null

                val changelog = root["body"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                val htmlUrl = root["html_url"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()

                val assets = root["assets"]?.jsonArray.orEmpty()
                val apkAsset = assets.firstOrNull { el ->
                    val assetName = el.jsonObject["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    assetName.endsWith(".apk", ignoreCase = true)
                }?.jsonObject

                val downloadUrl = apkAsset?.get("browser_download_url")?.jsonPrimitive?.contentOrNull.orEmpty()

                AppReleaseInfo(
                    versionName = versionName,
                    versionCode = 0,
                    changelog = changelog,
                    downloadUrl = downloadUrl,
                    htmlUrl = htmlUrl
                )
            }.getOrNull()
        }

        fun parseCustomManifestJson(rawJson: String): AppReleaseInfo? {
            if (rawJson.isBlank()) return null
            return runCatching {
                val root = json.parseToJsonElement(rawJson).jsonObject
                val versionName = root["versionName"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                val versionCode = root["versionCode"]?.jsonPrimitive?.intOrNull ?: 0
                if (versionName.isBlank() && versionCode <= 0) return null

                val changelog = root["changelog"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                val downloadUrl = root["downloadUrl"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                val sha256 = root["sha256"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                val htmlUrl = root["htmlUrl"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                val isForce = root["forceUpdate"]?.jsonPrimitive?.booleanOrNull ?: false

                AppReleaseInfo(
                    versionName = versionName.ifBlank { "v$versionCode" },
                    versionCode = versionCode,
                    changelog = changelog,
                    downloadUrl = downloadUrl,
                    sha256 = sha256,
                    htmlUrl = htmlUrl,
                    isForceUpdate = isForce
                )
            }.getOrNull()
        }
    }
}
