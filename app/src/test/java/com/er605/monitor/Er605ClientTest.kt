package com.er605.monitor

import com.er605.monitor.data.api.Er605ApiClient
import com.er605.monitor.data.api.Er605Exception
import com.er605.monitor.data.api.Er605Json
import com.er605.monitor.data.api.Er605RsaCipher
import com.er605.monitor.data.api.SafeRedactor
import com.er605.monitor.data.api.decodeTolerantList
import com.er605.monitor.data.api.parseEr605Boolean
import com.er605.monitor.data.model.IpStatEntry
import com.er605.monitor.data.security.InMemoryCertificatePinStore
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.math.BigInteger
import java.net.URLDecoder

class Er605ClientTest {

    private lateinit var server: MockWebServer
    private lateinit var client: Er605ApiClient

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        val okHttp = OkHttpClient.Builder().build()
        client = Er605ApiClient(
            pinStore = InMemoryCertificatePinStore(),
            httpClientOverride = okHttp,
        )
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun rsaCipher_rightZeroPadsWithoutPkcs1_andPadsHexTo256() {
        // Small deterministic 1024-bit-length modulus (256 hex chars = 128 bytes)
        val nHex = "f".repeat(256)
        val eHex = "010001"
        val cipherHex = Er605RsaCipher.encryptPassword(
            password = "secret",
            uptime = "12345",
            modulusHex = nHex,
            exponentHex = eHex,
        )
        assertEquals(256, cipherHex.length)

        // Verify exact mathematical equation: (rightZeroPad("secret_12345", 128))^e mod n
        val expectedPlain = ByteArray(128)
        "secret_12345".toByteArray(Charsets.UTF_8).copyInto(expectedPlain)
        val expected = BigInteger(1, expectedPlain)
            .modPow(BigInteger(eHex, 16), BigInteger(nHex, 16))
            .toString(16)
            .lowercase()
            .padStart(256, '0')
        assertEquals(expected, cipherHex)
    }

    @Test
    fun tolerantJson_handlesEmptyObjectAsEmptyList_andAllFiveBooleanFormats() {
        val emptyObj = JsonObject(emptyMap())
        val decoded = decodeTolerantList(emptyObj, IpStatEntry.serializer())
        assertTrue(decoded.isEmpty())

        assertTrue(parseEr605Boolean(JsonPrimitive("on")))
        assertFalse(parseEr605Boolean(JsonPrimitive("off")))
        assertTrue(parseEr605Boolean(JsonPrimitive("1")))
        assertFalse(parseEr605Boolean(JsonPrimitive("0")))
        assertTrue(parseEr605Boolean(JsonPrimitive("enable")))
        assertFalse(parseEr605Boolean(JsonPrimitive("disable")))
        assertTrue(parseEr605Boolean(JsonPrimitive("yes")))
        assertFalse(parseEr605Boolean(JsonPrimitive("no")))
        assertTrue(parseEr605Boolean(JsonPrimitive(true)))
        assertFalse(parseEr605Boolean(JsonPrimitive(false)))
    }

    @Test
    fun redactor_stripsStokAndSensitiveJsonFields() {
        val url = "https://192.168.0.1/cgi-bin/luci/;stok=0123456789abcdef0123456789abcdef/admin/wireguard?form=wireguard"
        assertEquals(
            "https://192.168.0.1/cgi-bin/luci/;stok=<REDACTED>/admin/wireguard?form=wireguard",
            SafeRedactor.redactUrl(url),
        )
        val payload = """{"private_key":"SUPERSECRET","password":"pw123","public_key":"OK"}"""
        val redacted = SafeRedactor.redactPayload(payload)
        assertFalse(redacted.contains("SUPERSECRET"))
        assertFalse(redacted.contains("pw123"))
        assertTrue(redacted.contains("OK"))
    }

    @Test
    fun loginAndAutoReloginOn704_parsesHtmlContentType() = runTest {
        val baseUrl = server.url("").toString().trimEnd('/')
        val nHex = "f".repeat(256)

        // Initial login (3 requests: locale, login get, login auth)
        enqueueLoginSequence(nHex, "stok_initial_12345678901234567890")

        // First call returns 704 (expired) with text/html header
        server.enqueue(
            MockResponse()
                .setHeader("Content-Type", "text/html")
                .setBody("""{"error_code":"704"}""")
        )

        // Auto re-login sequence
        enqueueLoginSequence(nHex, "stok_refreshed_123456789012345678")

        // Retried call succeeds with text/plain header
        server.enqueue(
            MockResponse()
                .setHeader("Content-Type", "text/plain")
                .setBody("""{"error_code":"0","result":{"cpu_usage":{"core1":20,"core2":10},"mem_usage":{"mem":41}}}""")
        )

        client.login(baseUrl, "admin", "pass")
        val usage = client.getSystemUsage()
        assertEquals(15.0, usage.averageCpuPercent, 0.01)
        assertEquals(41.0, usage.memUsagePercent, 0.01)
    }

    @Test
    fun error709Lockout_neverAutoRetries() = runTest {
        val baseUrl = server.url("").toString().trimEnd('/')
        val nHex = "f".repeat(256)
        enqueueLoginSequence(nHex, "stok_ok_123456789012345678901234")
        client.login(baseUrl, "admin", "pass")

        // Clear recorded count
        val before = server.requestCount
        server.enqueue(MockResponse().setBody("""{"error_code":"709"}"""))

        var caughtLockout = false
        try {
            client.getFirmwareInfo()
        } catch (_: Er605Exception.LoginLockedOut) {
            caughtLockout = true
        }
        assertTrue(caughtLockout)
        // Must have made ONLY 1 request, zero retry!
        assertEquals(before + 1, server.requestCount)
    }

    @Test
    fun http500LuaError_throwsServerLuaErrorCleanly() = runTest {
        val baseUrl = server.url("").toString().trimEnd('/')
        enqueueLoginSequence("f".repeat(256), "stok_ok_123456789012345678901234")
        client.login(baseUrl, "admin", "pass")

        server.enqueue(
            MockResponse()
                .setResponseCode(500)
                .setBody("Lua runtime error: attempt to index local 'wan_id' (a nil value)")
        )

        var caughtLua = false
        try {
            client.getIpStatsList()
        } catch (e: Er605Exception.ServerLuaError) {
            caughtLua = e.httpCode == 500 && e.bodySnippet.contains("Lua runtime error")
        }
        assertTrue(caughtLua)
    }

    @Test
    fun wireGuardPeerToggle_performsReadBeforeWriteWithFreshIndex() = runTest {
        val baseUrl = server.url("").toString().trimEnd('/')
        enqueueLoginSequence("f".repeat(256), "stok_ok_123456789012345678901234")
        client.login(baseUrl, "admin", "pass")
        repeat(3) { server.takeRequest() }

        // Read response before write
        server.enqueue(
            MockResponse().setBody(
                """{"error_code":"0","result":[
                    {".name":"peer_a","id":"1","status":"on","public_key":"pk1","interface":"1"},
                    {".name":"peer_b","id":"2","status":"off","public_key":"pk2","interface":"1"}
                ]}"""
            )
        )
        // Write response
        server.enqueue(MockResponse().setBody("""{"error_code":"0","result":{}}"""))

        client.setWireGuardPeerEnabled(peerId = "2", enabled = true)

        val readReq = server.takeRequest()
        assertTrue(readReq.path!!.contains("wireguard?form=peers"))
        val writeReq = server.takeRequest()
        val rawBody = URLDecoder.decode(writeReq.body.readUtf8().removePrefix("data="), "UTF-8")
        val json = Er605Json.parseToJsonElement(rawBody).jsonObject
        assertEquals("set", json["method"]?.jsonPrimitive?.content)
        val params = json["params"]!!.jsonObject
        assertEquals("1", params["index"]?.jsonPrimitive?.content)
        assertEquals("peer_b", params["key"]?.jsonPrimitive?.content)
        assertEquals("off", params["old"]!!.jsonObject["status"]?.jsonPrimitive?.content)
        assertEquals("on", params["new"]!!.jsonObject["status"]?.jsonPrimitive?.content)
    }

    @Test
    fun rebootRouter_sendsRebootMethodOnly() = runTest {
        val baseUrl = server.url("").toString().trimEnd('/')
        enqueueLoginSequence("f".repeat(256), "stok_ok_123456789012345678901234")
        client.login(baseUrl, "admin", "pass")
        repeat(3) { server.takeRequest() }

        server.enqueue(MockResponse().setBody("""{"error_code":"0"}"""))
        client.rebootRouter()

        val req = server.takeRequest()
        assertTrue(req.path!!.contains("firmware?form=config"))
        val rawBody = URLDecoder.decode(req.body.readUtf8().removePrefix("data="), "UTF-8")
        val json = Er605Json.parseToJsonElement(rawBody).jsonObject
        assertEquals("reboot", json["method"]?.jsonPrimitive?.content)
    }

    @Test
    fun normalizeBaseUrl_stripsWebpagesPathAndKeepsNonDefaultPort() {
        assertEquals(
            "https://192.168.68.1",
            client.normalizeBaseUrl("https://192.168.68.1/webpages/login.html"),
        )
        assertEquals(
            "https://192.168.68.1:8443",
            client.normalizeBaseUrl("https://192.168.68.1:8443/webpages/index.html"),
        )
        assertEquals(
            "https://192.168.68.1",
            client.normalizeBaseUrl("192.168.68.1"),
        )
    }

    @Test
    fun login_fallsBackToNoSlashStokPrefixOn404() = runTest {
        val baseUrl = server.url("").toString().trimEnd('/')
        val nHex = "f".repeat(256)

        // Primary `/cgi-bin/luci/;stok=/locale?form=lang` returns 404
        server.enqueue(MockResponse().setResponseCode(404).setBody("<h1>Not Found</h1>"))
        // Fallback `/cgi-bin/luci;stok=/locale?form=lang` succeeds
        server.enqueue(MockResponse().setBody("""{"error_code":"0","result":{"uptime":"1111","model":"ER605"}}"""))
        // Subsequent login requests automatically use the discovered fallback prefix
        server.enqueue(MockResponse().setBody("""{"error_code":"0","result":{"password":["$nHex","010001"]}}"""))
        server.enqueue(
            MockResponse()
                .setHeader("Set-Cookie", "sysauth=ok; path=/")
                .setBody("""{"error_code":"0","result":{"stok":"0123456789abcdef0123456789abcdef"}}""")
        )

        client.login(baseUrl, "admin", "pass")
        assertTrue(client.isAuthenticated)

        val r1 = server.takeRequest()
        val r2 = server.takeRequest()
        val r3 = server.takeRequest()
        assertEquals("/cgi-bin/luci/;stok=/locale?form=lang", r1.path)
        assertEquals("/cgi-bin/luci;stok=/locale?form=lang", r2.path)
        assertEquals("/cgi-bin/luci;stok=/login?form=login", r3.path)
        assertTrue(r3.getHeader("Referer")!!.endsWith("/webpages/login.html"))
    }

    private fun enqueueLoginSequence(nHex: String, stok: String) {
        server.enqueue(
            MockResponse()
                .setHeader("Content-Type", "text/html")
                .setBody("""{"error_code":"0","result":{"uptime":"98765","model":"ER605"}}""")
        )
        server.enqueue(
            MockResponse()
                .setBody("""{"error_code":"0","result":{"password":["$nHex","010001"]}}""")
        )
        server.enqueue(
            MockResponse()
                .setHeader("Set-Cookie", "sysauth=sessioncookie123; path=/")
                .setBody("""{"error_code":"0","result":{"stok":"$stok"}}""")
        )
    }
}
