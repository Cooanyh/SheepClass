package com.sheepclass.app.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdateManagerTest {

    @Test
    fun isNewerVersionHandlesSemVerAndPrefixes() {
        assertTrue(AppUpdateManager.isNewerVersion("v1.0.1", "1.0.0"))
        assertTrue(AppUpdateManager.isNewerVersion("1.2.0", "1.1.9"))
        assertTrue(AppUpdateManager.isNewerVersion("2.0", "1.9.9"))
        assertFalse(AppUpdateManager.isNewerVersion("1.0.0", "1.0.0"))
        assertFalse(AppUpdateManager.isNewerVersion("0.9.9", "1.0.0"))
    }

    @Test
    fun parseGitHubReleaseJsonExtractsApkAsset() {
        val sample = """
            {
              "tag_name": "v1.2.0",
              "name": "v1.2.0",
              "body": "## 更新内容\n- 新增应用更新",
              "html_url": "https://github.com/Cooanyh/SheepClass/releases/tag/v1.2.0",
              "assets": [
                {
                  "name": "sheepclass-v1.2.0.apk",
                  "browser_download_url": "https://github.com/Cooanyh/SheepClass/releases/download/v1.2.0/sheepclass-v1.2.0.apk"
                }
              ]
            }
        """.trimIndent()
        val parsed = AppUpdateManager.parseGitHubReleaseJson(sample)
        assertNotNull(parsed)
        assertEquals("1.2.0", parsed!!.versionName)
        assertTrue(parsed.downloadUrl.endsWith(".apk"))
        assertTrue(parsed.changelog.contains("新增应用更新"))
    }

    @Test
    fun parseCustomManifestJsonExtractsAllFields() {
        val sample = """
            {
              "versionCode": 5,
              "versionName": "1.3.0",
              "changelog": "修复若干问题",
              "downloadUrl": "https://cdn.example.com/app.apk",
              "sha256": "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef",
              "forceUpdate": true
            }
        """.trimIndent()
        val parsed = AppUpdateManager.parseCustomManifestJson(sample)
        assertNotNull(parsed)
        assertEquals(5, parsed!!.versionCode)
        assertEquals("1.3.0", parsed.versionName)
        assertTrue(parsed.isForceUpdate)
        assertEquals("https://cdn.example.com/app.apk", parsed.downloadUrl)
    }

    @Test
    fun parseStackbricksManifestJsonParsesOssSchemaAndForceInstallThreshold() {
        val sample = """
            {
              "manifestVersion": 4,
              "latestStable": {
                "packageName": "com.sheepclass.app",
                "versionCode": 2,
                "versionName": "1.1.0",
                "changelog": "绵羊课堂 1.1.0 OSS 更新",
                "forceInstall": false,
                "forceInstallLessVersion": 2,
                "possibleDownloadPath": [
                  {
                    "authority": "org.aquamarine5.brainspark.stackbricks.downloadpath.cloudflare",
                    "filename": "SheepClass-1.1.0.apk",
                    "additionalInformation": {
                      "baseUrl": "https://static.coren.xin",
                      "objectKey": "software/update/sheepclass/SheepClass-1.1.0.apk",
                      "sha256": "4e9a3f91a269236afedc4f27f2db3eaf219a010b93a2bcb6442061600ac49130",
                      "sizeBytes": 54160218
                    }
                  }
                ]
              }
            }
        """.trimIndent()

        val parsed = AppUpdateManager.parseStackbricksManifestJson(sample, currentVersionCode = 1)
        assertNotNull(parsed)
        assertEquals("com.sheepclass.app", parsed!!.packageName)
        assertEquals(2, parsed.versionCode)
        assertEquals("1.1.0", parsed.versionName)
        assertEquals(
            "https://static.coren.xin/software/update/sheepclass/SheepClass-1.1.0.apk",
            parsed.downloadUrl
        )
        assertEquals(
            "4e9a3f91a269236afedc4f27f2db3eaf219a010b93a2bcb6442061600ac49130",
            parsed.sha256
        )
        assertEquals(54160218L, parsed.sizeBytes)
        assertTrue(parsed.isOssManifest)
        assertTrue(parsed.isForceUpdate)

        val notForced = AppUpdateManager.parseStackbricksManifestJson(sample, currentVersionCode = 2)
        assertFalse(notForced!!.isForceUpdate)
    }
}
