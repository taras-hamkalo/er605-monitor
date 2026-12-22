package com.er605.monitor

import com.er605.monitor.data.update.AppUpdateManager
import com.er605.monitor.data.update.SemVer
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class AppUpdateManagerTest {

    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun semVerCompare_handlesVPrefixAndPatchMinorMajor() {
        assertTrue(SemVer.compare("v0.2.0", "0.1.0") > 0)
        assertTrue(SemVer.compare("1.0.0", "0.9.9") > 0)
        assertTrue(SemVer.compare("0.1.2", "0.1.1") > 0)
        assertEquals(0, SemVer.compare("v0.1.0", "0.1.0"))
        assertTrue(SemVer.compare("0.1.0", "0.2.0") < 0)
    }

    @Test
    fun checkLatestRelease_parsesApkAssetAndNewerFlag() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """{
                  "tag_name": "v0.2.0",
                  "body": "Added WireGuard peer restart",
                  "html_url": "https://github.com/taras-hamkalo/er605-monitor/releases/tag/v0.2.0",
                  "assets": [
                    {
                      "name": "er605-monitor-v0.2.0.apk",
                      "size": 17825792,
                      "browser_download_url": "https://github.com/taras-hamkalo/er605-monitor/releases/download/v0.2.0/er605-monitor-v0.2.0.apk"
                    }
                  ]
                }"""
            )
        )

        val manager = AppUpdateManager(
            httpClient = OkHttpClient(),
            apiBaseUrl = server.url("").toString().trimEnd('/'),
        )
        val release = manager.checkLatestRelease(
            githubRepo = "taras-hamkalo/er605-monitor",
            currentVersion = "0.1.0",
        )
        assertTrue(release.isNewer)
        assertEquals("0.2.0", release.versionName)
        assertEquals("er605-monitor-v0.2.0.apk", release.apkFileName)
        assertEquals(17825792L, release.apkSizeBytes)
        assertTrue(release.apkDownloadUrl!!.endsWith(".apk"))
    }

    @Test
    fun checkLatestRelease_sameVersionIsNotNewer() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """{
                  "tag_name": "v0.1.0",
                  "body": "Initial release",
                  "assets": []
                }"""
            )
        )
        val manager = AppUpdateManager(
            httpClient = OkHttpClient(),
            apiBaseUrl = server.url("").toString().trimEnd('/'),
        )
        val release = manager.checkLatestRelease(
            githubRepo = "taras-hamkalo/er605-monitor",
            currentVersion = "0.1.0",
        )
        assertFalse(release.isNewer)
    }
}
