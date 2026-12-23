package com.er605.monitor.data.api

import com.er605.monitor.data.model.ArpEntry
import com.er605.monitor.data.model.DhcpClient
import com.er605.monitor.data.model.DhcpReservation
import com.er605.monitor.data.model.DiagnosticPollResult
import com.er605.monitor.data.model.DiagnosticType
import com.er605.monitor.data.model.Er605Envelope
import com.er605.monitor.data.model.FirmwareInfo
import com.er605.monitor.data.model.IfStatEntry
import com.er605.monitor.data.model.InterfaceStatusItem
import com.er605.monitor.data.model.IpStatEntry
import com.er605.monitor.data.model.IpsecSaEntry
import com.er605.monitor.data.model.LineBackupRule
import com.er605.monitor.data.model.LocaleResult
import com.er605.monitor.data.model.LogEntry
import com.er605.monitor.data.model.LogPage
import com.er605.monitor.data.model.MacFilterEntry
import com.er605.monitor.data.model.MacFilterMode
import com.er605.monitor.data.model.MultiWanStatus
import com.er605.monitor.data.model.OnlineDetectionEntry
import com.er605.monitor.data.model.OpenVpnTunnelEntry
import com.er605.monitor.data.model.SwitchPortState
import com.er605.monitor.data.model.SystemUsage
import com.er605.monitor.data.model.TimeSettings
import com.er605.monitor.data.model.WanSummary
import com.er605.monitor.data.model.WireGuardInterface
import com.er605.monitor.data.model.WireGuardPeer
import com.er605.monitor.data.security.CertificateMismatchException
import com.er605.monitor.data.security.CertificatePinStore
import com.er605.monitor.data.security.TofuTrustManager
import com.er605.monitor.data.security.UntrustedCertificateException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

private class SessionCookieJar : CookieJar {
    private val store = ConcurrentHashMap<String, MutableMap<String, Cookie>>()

    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        if (cookies.isEmpty()) return
        val hostMap = store.getOrPut(url.host.lowercase()) { ConcurrentHashMap() }
        for (cookie in cookies) {
            hostMap[cookie.name] = cookie
        }
    }

    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        val now = System.currentTimeMillis()
        val hostMap = store[url.host.lowercase()] ?: return emptyList()
        return hostMap.values.filter { it.expiresAt >= now }
    }

    fun clear() = store.clear()
}

data class RouterCredentials(
    val baseUrl: String,
    val username: String,
    val password: String,
)

/**
 * Low-level HTTP/CGI client for TP-Link ER605 Standalone Web UI.
 *
 * Implements every constraint documented in `docs/er605-api-map.md`:
 * - POST `application/x-www-form-urlencoded` with `data=<JSON>` (and `operation=read` for locale)
 * - Dual session requirement: `;stok=<TOKEN>` in path + session Cookie
 * - Custom raw zero-padded RSA login with fresh `uptime` on every auth attempt
 * - JSON parsing regardless of `text/html` or `text/plain` Content-Type
 * - Non-JSON HTTP 500 Lua error handling
 * - Concurrency throttle (`Semaphore(2)`) to avoid starving ER605's single-threaded CGI
 * - Single-flight auto-relogin on `703`/`704`, NEVER auto-retrying `709`, `710`, or `711`
 * - Read-before-write on indexed tables (`wireguard`, `dhcps?form=reservation`, `mac_filter`)
 * - Strict isolation of `rebootRouter()` (never exposes `factory` reset)
 */
class Er605ApiClient(
    private val pinStore: CertificatePinStore,
    private val httpClientOverride: OkHttpClient? = null,
) {
    private val cookieJar = SessionCookieJar()
    private val authMutex = Mutex()
    private val requestThrottle = Semaphore(permits = 2)

    @Volatile
    private var activeCredentials: RouterCredentials? = null

    @Volatile
    private var currentStok: String? = null

    @Volatile
    private var targetHost: String = "192.168.0.1"

    @Volatile
    private var luciPrefix: String = "/cgi-bin/luci/;stok="

    private val tofuTrustManager = TofuTrustManager(
        targetHostProvider = { targetHost },
        pinStore = pinStore,
    )

    private val httpClient: OkHttpClient by lazy {
        httpClientOverride ?: OkHttpClient.Builder()
            .protocols(listOf(okhttp3.Protocol.HTTP_1_1))
            .cookieJar(cookieJar)
            .sslSocketFactory(tofuTrustManager.createSslSocketFactory(), tofuTrustManager)
            .hostnameVerifier(tofuTrustManager.createHostnameVerifier())
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .build()
    }

    val isAuthenticated: Boolean
        get() = !currentStok.isNullOrEmpty() && activeCredentials != null

    val currentBaseUrl: String
        get() = activeCredentials?.baseUrl ?: ""

    fun normalizeBaseUrl(raw: String): String {
        val trimmed = raw.trim().trimEnd('/')
        val withScheme = if (trimmed.startsWith("http://", true) || trimmed.startsWith("https://", true)) {
            trimmed
        } else {
            "https://$trimmed"
        }
        val parsed = withScheme.toHttpUrlOrNull()
            ?: throw Er605Exception.NetworkError("Некоректний URL роутера: $raw")
        targetHost = parsed.host
        val isDefaultPort = (parsed.scheme == "https" && parsed.port == 443) ||
            (parsed.scheme == "http" && parsed.port == 80)
        return if (isDefaultPort) {
            "${parsed.scheme}://${parsed.host}"
        } else {
            "${parsed.scheme}://${parsed.host}:${parsed.port}"
        }
    }

    suspend fun login(rawUrl: String, username: String, password: String) {
        val baseUrl = normalizeBaseUrl(rawUrl)
        val creds = RouterCredentials(baseUrl = baseUrl, username = username.trim(), password = password)
        authMutex.withLock {
            performLoginLocked(creds)
            activeCredentials = creds
        }
    }

    /**
     * Read-only diagnostic probe (no credentials sent) to pinpoint exact HTTP status and URL
     * behavior on the user's router when troubleshooting 404/connection issues.
     */
    suspend fun runConnectionDiagnostics(rawUrl: String): String {
        val baseUrl = normalizeBaseUrl(rawUrl)
        val lines = mutableListOf<String>()
        lines += "Target: $baseUrl"

        val probes: List<Triple<String, String, FormBody?>> = listOf(
            Triple("GET /webpages/login.html", "$baseUrl/webpages/login.html", null),
            Triple(
                "POST /cgi-bin/luci/;stok=/locale?form=lang",
                "$baseUrl/cgi-bin/luci/;stok=/locale?form=lang",
                FormBody.Builder().add("operation", "read").build(),
            ),
            Triple(
                "POST /cgi-bin/luci;stok=/locale?form=lang",
                "$baseUrl/cgi-bin/luci;stok=/locale?form=lang",
                FormBody.Builder().add("operation", "read").build(),
            ),
            Triple(
                "POST /cgi-bin/luci/;stok=/login?form=login (get)",
                "$baseUrl/cgi-bin/luci/;stok=/login?form=login",
                FormBody.Builder().add("data", """{"method":"get"}""").build(),
            ),
            Triple(
                "POST /cgi-bin/luci;stok=/login?form=login (get)",
                "$baseUrl/cgi-bin/luci;stok=/login?form=login",
                FormBody.Builder().add("data", """{"method":"get"}""").build(),
            ),
        )

        for ((label, url, formBody) in probes) {
            val resultLine = withContext(Dispatchers.IO) {
                try {
                    val reqBuilder = Request.Builder()
                        .url(url)
                        .header("Accept", "application/json, text/plain, */*")
                        .header("Origin", baseUrl)
                        .header("Referer", "$baseUrl/webpages/login.html")
                        .header("X-Requested-With", "XMLHttpRequest")
                    if (formBody != null) reqBuilder.post(formBody) else reqBuilder.get()

                    httpClient.newCall(reqBuilder.build()).execute().use { resp ->
                        val ct = resp.header("Content-Type").orEmpty()
                        val body = SafeRedactor.redactPayload(resp.body?.string().orEmpty())
                            .replace("\n", " ")
                            .take(120)
                        "$label -> HTTP ${resp.code} ($ct) $body"
                    }
                } catch (e: Throwable) {
                    val mapped = mapTransportException(e)
                    if (mapped is Er605Exception.UntrustedCertificate || mapped is Er605Exception.CertificateMismatch) {
                        throw mapped
                    }
                    "$label -> ERROR: ${mapped.message}"
                }
            }
            lines += resultLine
        }
        return lines.joinToString("\n")
    }

    suspend fun logout() {
        val stok = currentStok
        val creds = activeCredentials
        try {
            if (!stok.isNullOrEmpty() && creds != null) {
                executeRawAdminCall(
                    baseUrl = creds.baseUrl,
                    stok = stok,
                    module = "system",
                    form = "logout",
                    payload = buildJsonObject {
                        put("method", "set")
                        put("params", buildJsonObject {})
                    },
                )
            }
        } catch (_: Exception) {
            // Always clear local session even if router already expired or closed connection
        } finally {
            clearLocalSession()
        }
    }

    fun clearLocalSession() {
        currentStok = null
        activeCredentials = null
        cookieJar.clear()
    }

    private suspend fun performLoginLocked(creds: RouterCredentials) {
        cookieJar.clear()
        currentStok = null

        val loginReferer = "${creds.baseUrl}/webpages/login.html"

        // Step 1: Fetch fresh uptime (legacy `operation=read` body), with automatic `;stok=` prefix fallback
        val localeEnvelope = postWithPrefixFallback(
            baseUrl = creds.baseUrl,
            suffix = "/locale?form=lang",
            formBody = FormBody.Builder().add("operation", "read").build(),
            referer = loginReferer,
        )
        checkEnvelopeError(localeEnvelope)
        val locale = localeEnvelope.result?.let {
            runCatching { Er605Json.decodeFromJsonElement(LocaleResult.serializer(), it) }.getOrNull()
        } ?: throw Er605Exception.GenericApiError("404", "Не вдалося отримати uptime з /locale")

        if (locale.uptime.isBlank()) {
            throw Er605Exception.GenericApiError("404", "Порожній uptime у відповіді /locale")
        }

        // Step 2: Fetch RSA public key [n, e]
        val keyEnvelope = postWithPrefixFallback(
            baseUrl = creds.baseUrl,
            suffix = "/login?form=login",
            formBody = FormBody.Builder()
                .add("data", """{"method":"get"}""")
                .build(),
            referer = loginReferer,
        )
        checkEnvelopeError(keyEnvelope)
        val keyArray = keyEnvelope.result?.jsonObject?.get("password")?.jsonArray
            ?: throw Er605Exception.GenericApiError("404", "Не вдалося отримати RSA-ключ [n, e]")
        if (keyArray.size < 2) {
            throw Er605Exception.GenericApiError("404", "Неповний RSA-ключ у відповіді /login")
        }
        val modulusHex = keyArray[0].jsonPrimitive.content
        val exponentHex = keyArray[1].jsonPrimitive.content

        // Step 3: Encrypt `password + "_" + uptime` with ER605 zero-padded raw RSA
        val encryptedPassword = Er605RsaCipher.encryptPassword(
            password = creds.password,
            uptime = locale.uptime,
            modulusHex = modulusHex,
            exponentHex = exponentHex,
        )

        // Step 4: Authenticate and capture `stok` + session Cookie
        val loginPayload = buildJsonObject {
            put("method", "login")
            put(
                "params",
                buildJsonObject {
                    put("username", creds.username)
                    put("password", encryptedPassword)
                },
            )
        }
        val loginEnvelope = postForm(
            url = "${creds.baseUrl}${luciPrefix}/login?form=login",
            formBody = FormBody.Builder()
                .add("data", loginPayload.toString())
                .build(),
            origin = creds.baseUrl,
            referer = loginReferer,
        )
        checkEnvelopeError(loginEnvelope)

        val stok = loginEnvelope.result?.jsonObject?.get("stok")?.jsonPrimitive?.contentOrNull
        if (stok.isNullOrBlank()) {
            throw Er605Exception.GenericApiError("404", "Роутер не повернув токен сесії (stok)")
        }
        currentStok = stok
    }

    private suspend fun postWithPrefixFallback(
        baseUrl: String,
        suffix: String,
        formBody: FormBody,
        referer: String,
    ): Er605Envelope {
        val primary = luciPrefix
        val alt = if (primary == "/cgi-bin/luci/;stok=") "/cgi-bin/luci;stok=" else "/cgi-bin/luci/;stok="
        return try {
            postForm("$baseUrl$primary$suffix", formBody, origin = baseUrl, referer = referer)
        } catch (e: Er605Exception.ServerLuaError) {
            if (e.httpCode != 404) throw e
            val fallbackResult = postForm("$baseUrl$alt$suffix", formBody, origin = baseUrl, referer = referer)
            luciPrefix = alt
            fallbackResult
        }
    }

    // ---- Authenticated Admin Call Helper (with single-flight auto-relogin on 703/704) ----

    internal suspend fun adminCall(
        module: String,
        form: String,
        method: String = "get",
        params: JsonObject? = buildJsonObject {},
        allowRetryOnSessionExpired: Boolean = true,
    ): Er605Envelope {
        val creds = activeCredentials ?: throw Er605Exception.SessionExpired("704")
        val stokBefore = currentStok ?: throw Er605Exception.SessionExpired("704")
        val payload = buildJsonObject {
            put("method", method)
            if (params != null) {
                put("params", params)
            }
        }

        return try {
            val env = executeRawAdminCall(creds.baseUrl, stokBefore, module, form, payload)
            checkEnvelopeError(env, allowNoChange = true)
            env
        } catch (expired: Er605Exception.SessionExpired) {
            if (!allowRetryOnSessionExpired) throw expired
            // Single-flight re-login: only one coroutine re-authenticates; never retries 709/710/711.
            val freshStok = authMutex.withLock {
                if (currentStok == stokBefore || currentStok.isNullOrEmpty()) {
                    performLoginLocked(creds)
                }
                currentStok ?: throw expired
            }
            val retryEnv = executeRawAdminCall(creds.baseUrl, freshStok, module, form, payload)
            checkEnvelopeError(retryEnv, allowNoChange = true)
            retryEnv
        }
    }

    private suspend fun executeRawAdminCall(
        baseUrl: String,
        stok: String,
        module: String,
        form: String,
        payload: JsonObject,
    ): Er605Envelope {
        val url = "$baseUrl${luciPrefix}$stok/admin/$module?form=$form"
        val body = FormBody.Builder()
            .add("data", payload.toString())
            .build()
        return postForm(
            url = url,
            formBody = body,
            origin = baseUrl,
            referer = "$baseUrl/webpages/index.html",
        )
    }

    private suspend fun postForm(
        url: String,
        formBody: FormBody,
        origin: String? = null,
        referer: String? = null,
    ): Er605Envelope {
        val redactedPath = SafeRedactor.redactUrl(
            url.toHttpUrlOrNull()?.let { u ->
                buildString {
                    append(u.encodedPath)
                    u.encodedQuery?.let { append("?").append(it) }
                }
            } ?: url
        )

        return requestThrottle.withPermit {
            withContext(Dispatchers.IO) {
                val requestBuilder = Request.Builder()
                    .url(url)
                    .post(formBody)
                    .header("Accept", "application/json, text/plain, */*")
                    .header("X-Requested-With", "XMLHttpRequest")
                if (!origin.isNullOrBlank()) requestBuilder.header("Origin", origin)
                if (!referer.isNullOrBlank()) requestBuilder.header("Referer", referer)

                val response = try {
                    httpClient.newCall(requestBuilder.build()).execute()
                } catch (e: Throwable) {
                    throw mapTransportException(e)
                }

                response.use { resp ->
                    val rawBody = resp.body?.string().orEmpty()
                    if (resp.code >= 500) {
                        throw Er605Exception.ServerLuaError(
                            httpCode = resp.code,
                            bodySnippet = SafeRedactor.redactPayload(rawBody),
                            endpointPath = redactedPath,
                        )
                    }
                    if (!resp.isSuccessful && rawBody.isBlank()) {
                        throw Er605Exception.NetworkError("HTTP ${resp.code} [$redactedPath]")
                    }
                    // Parse JSON regardless of Content-Type (ER605 sends text/html or text/plain).
                    // Fallback repairs malformed Lua JSON and extracts diagnostic my_result directly if needed.
                    val trimmed = rawBody.trim()
                    try {
                        Er605Json.decodeFromString(Er605Envelope.serializer(), trimmed)
                    } catch (_: Exception) {
                        try {
                            Er605Json.decodeFromString(
                                Er605Envelope.serializer(),
                                sanitizeJsonControlChars(trimmed),
                            )
                        } catch (sanitizedErr: Exception) {
                            if (redactedPath.contains("diagnostic?form=diag")) {
                                tryExtractDiagnosticEnvelope(trimmed)?.let { return@withContext it }
                            }
                            val errHint = sanitizedErr.message?.take(100).orEmpty()
                            throw Er605Exception.ServerLuaError(
                                httpCode = resp.code,
                                bodySnippet = if (errHint.isNotBlank()) {
                                    "($errHint) ${SafeRedactor.redactPayload(rawBody)}"
                                } else {
                                    SafeRedactor.redactPayload(rawBody)
                                },
                                endpointPath = redactedPath,
                            )
                        }
                    }
                }
            }
        }
    }

    private fun checkEnvelopeError(envelope: Er605Envelope, allowNoChange: Boolean = false) {
        val code = envelope.errorCode.trim()
        if (code == "0") return
        if (allowNoChange && code == "705") return

        val resultObj = envelope.result as? JsonObject
        when (code) {
            "700" -> throw Er605Exception.InvalidCredentials(
                errorCode = code,
                failureCount = resultObj?.get("failureCount")?.jsonPrimitive?.intOrNull,
                attemptsAllowed = resultObj?.get("attemptsAllowed")?.jsonPrimitive?.intOrNull,
            )
            "701", "702" -> throw Er605Exception.InvalidCredentials(errorCode = code)
            "703", "704" -> throw Er605Exception.SessionExpired(code)
            "709" -> throw Er605Exception.LoginLockedOut()
            "710" -> throw Er605Exception.SessionConflict(
                loggedInUser = resultObj?.get("logined_user")?.jsonPrimitive?.contentOrNull,
                loggedInIp = resultObj?.get("logined_ip")?.jsonPrimitive?.contentOrNull,
                loggedInMac = resultObj?.get("logined_mac")?.jsonPrimitive?.contentOrNull,
            )
            "711" -> throw Er605Exception.KickedByAnotherUser()
            "1001" -> throw Er605Exception.EntryError(code, "Такий запис уже існує")
            "1002" -> throw Er605Exception.EntryError(code, "Запис не знайдено")
            "1003" -> throw Er605Exception.EntryError(code, "Не вдалося додати запис")
            "1014" -> throw Er605Exception.InvalidOperation()
            else -> throw Er605Exception.GenericApiError(code)
        }
    }

    private fun mapTransportException(error: Throwable): Er605Exception {
        var cur: Throwable? = error
        while (cur != null) {
            when (cur) {
                is Er605Exception -> return cur
                is UntrustedCertificateException -> return Er605Exception.UntrustedCertificate(cur.certInfo)
                is CertificateMismatchException -> return Er605Exception.CertificateMismatch(
                    expectedSha256 = cur.expectedSha256,
                    certInfo = cur.certInfo,
                )
            }
            cur = cur.cause
        }
        val msg = SafeRedactor.redactPayload(error.message ?: error.javaClass.simpleName)
        return Er605Exception.NetworkError(msg, error)
    }

    // ==================== READ ENDPOINTS (OBSERVED) ====================

    suspend fun getSystemUsage(): SystemUsage {
        val env = adminCall("sys_status", "all_usage")
        val obj = env.result as? JsonObject ?: return SystemUsage()

        val cpuUsage = (obj["cpu_usage"] as? JsonObject)?.mapValues { (_, v) ->
            v.jsonPrimitive.doubleOrNull ?: 0.0
        }.orEmpty().toSortedMap()

        val cpuLog = (obj["cpu_log"] as? JsonObject)?.mapValues { (_, v) ->
            (v as? JsonArray)?.mapNotNull { it.jsonPrimitive.doubleOrNull }.orEmpty()
        }.orEmpty().toSortedMap()

        val mem = (obj["mem_usage"] as? JsonObject)?.get("mem")?.jsonPrimitive?.doubleOrNull ?: 0.0
        return SystemUsage(
            coreUsage = cpuUsage,
            coreHistory = cpuLog,
            memUsagePercent = mem,
        )
    }

    suspend fun getFirmwareInfo(): FirmwareInfo {
        val env = adminCall("firmware", "upgrade")
        val obj = env.result as? JsonObject ?: return FirmwareInfo()
        return Er605Json.decodeFromJsonElement(FirmwareInfo.serializer(), obj)
    }

    suspend fun getTimeSettings(): TimeSettings {
        val env = adminCall("time", "settings")
        val obj = env.result as? JsonObject ?: return TimeSettings()
        return Er605Json.decodeFromJsonElement(TimeSettings.serializer(), obj)
    }

    suspend fun getInterfacesStatus2(): List<InterfaceStatusItem> {
        val env = adminCall("interface", "status2")
        val obj = env.result as? JsonObject ?: return emptyList()
        return decodeTolerantList(obj["normal"], InterfaceStatusItem.serializer())
    }

    suspend fun getOnlineDetection(): List<OnlineDetectionEntry> {
        val env = adminCall("online", "online")
        val rawObjects = decodeTolerantRawObjects(env.result)
        return rawObjects.map { item ->
            OnlineDetectionEntry(
                label = item["t_label"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                interfaceName = item["interface"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                state = item["state"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                mode = item["mode"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                gateway = item["gateway"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                dns = item["dns"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                index = item["index"]?.jsonPrimitive?.intOrNull ?: 0,
            )
        }
    }

    suspend fun getWanSummaries(): List<WanSummary> {
        val interfaces = getInterfacesStatus2()
        val onlineList = runCatching { getOnlineDetection() }.getOrDefault(emptyList())
        val onlineByLabel = onlineList.associateBy { it.label.uppercase() }
        val onlineByIface = onlineList.associateBy { it.interfaceName.uppercase() }

        val wanIfaces = interfaces.filter { iface ->
            iface.name.startsWith("WAN", ignoreCase = true) ||
                iface.label.startsWith("WAN", ignoreCase = true) ||
                iface.type.equals("wan", ignoreCase = true)
        }

        return wanIfaces.mapIndexed { idx, iface ->
            val digits = Regex("\\d+").find(iface.label)?.value
                ?: Regex("\\d+").find(iface.name)?.value
            val wanId = digits?.toIntOrNull() ?: (idx + 1)
            val online = onlineByLabel[iface.label.uppercase()]
                ?: onlineByIface[iface.name.uppercase()]
            WanSummary(
                wanId = wanId,
                label = iface.label.ifBlank { iface.name.ifBlank { "WAN$wanId" } },
                proto = iface.proto,
                isUp = iface.isUp,
                ipaddr = iface.ipaddr,
                netmask = iface.netmask,
                gateway = iface.gateway,
                dns1 = iface.dns1,
                dns2 = iface.dns2,
                macaddr = iface.macaddr,
                onlineState = online?.state?.ifBlank { null },
                interfaceName = online?.interfaceName?.ifBlank { null }
                    ?: iface.name.ifBlank { "WAN$wanId" },
                onlineMode = online?.mode.orEmpty(),
                onlineTarget = listOf(online?.dns.orEmpty(), online?.gateway.orEmpty())
                    .firstOrNull { it.isNotBlank() && it != "0.0.0.0" }
                    .orEmpty(),
            )
        }
    }

    suspend fun getMultiWanStatus(): MultiWanStatus {
        val globalObj = runCatching { adminCall("balance", "balance_global").result as? JsonObject }.getOrNull()
        val basicObj = runCatching { adminCall("balance", "balance_basic").result as? JsonObject }.getOrNull()
        val backupRows = runCatching {
            decodeTolerantRawObjects(adminCall("balance", "line_backup").result)
        }.getOrDefault(emptyList())

        val rules = backupRows.map { row ->
            val masterLabels = extractStringList(row["t_master_label"])
                .ifEmpty { extractStringList(row["master_iface"]) }
            val slaveLabel = row["t_slave_label"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                .ifBlank { row["slave_iface"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty() }
            LineBackupRule(
                masterLabels = masterLabels,
                slaveLabel = slaveLabel,
                mode = row["mode"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty(),
                submode = row["submode"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty(),
                enabled = parseEr605Boolean(row["state"]),
            )
        }

        return MultiWanStatus(
            loadBalanceGlobal = parseEr605Boolean(globalObj?.get("global_state")),
            applicationOptimized = parseEr605Boolean(basicObj?.get("special_state")),
            bandwidthBased = parseEr605Boolean(basicObj?.get("balance_state")),
            lineBackups = rules,
        )
    }

    /**
     * Starts a router-side Ping or Traceroute diagnostic via `/admin/diagnostic?form=diag`.
     * ER605's `diagnostic.lua` expects `iface` (exact zone name like `WAN1`, `WAN2`, `LAN`),
     * `ipaddr`, `type`, and `type_hidden`, alongside the form fields (`ipaddr_ping`/`iface_ping`).
     */
    suspend fun startDiagnostic(
        type: DiagnosticType,
        target: String,
        iface: String,
        count: Int = 4,
        pktSize: Int = 64,
        maxTtl: Int = 20,
    ): DiagnosticPollResult {
        val cleanTarget = target.trim()
        val cleanIface = iface.trim().ifBlank { "WAN1" }
        val params = buildJsonObject {
            put("type", type.apiCode)
            put("type_hidden", type.apiCode)
            put("ipaddr", cleanTarget)
            put("iface", cleanIface)
            if (type == DiagnosticType.PING) {
                put("ipaddr_ping", cleanTarget)
                put("iface_ping", cleanIface)
                put("count", count.coerceIn(1, 20).toString())
                put("pktsize", pktSize.coerceIn(32, 1400).toString())
            } else {
                put("ipaddr_trace", cleanTarget)
                put("iface_trace", cleanIface)
                put("ttl", maxTtl.coerceIn(1, 30).toString())
            }
        }

        val env = try {
            adminCall("diagnostic", "diag", method = "start", params = params)
        } catch (e: Er605Exception.InvalidOperation) {
            adminCall("diagnostic", "diag", method = "set", params = params)
        }
        return parseDiagnosticEnvelope(env)
    }

    suspend fun pollDiagnostic(
        type: DiagnosticType,
        target: String,
        iface: String,
    ): DiagnosticPollResult {
        val cleanTarget = target.trim()
        val cleanIface = iface.trim().ifBlank { "WAN1" }
        val params = buildJsonObject {
            put("type", type.apiCode)
            put("type_hidden", type.apiCode)
            put("ipaddr", cleanTarget)
            put("iface", cleanIface)
            if (type == DiagnosticType.PING) {
                put("ipaddr_ping", cleanTarget)
                put("iface_ping", cleanIface)
            } else {
                put("ipaddr_trace", cleanTarget)
                put("iface_trace", cleanIface)
            }
        }
        val env = try {
            adminCall("diagnostic", "diag", method = "continue", params = params)
        } catch (e: Er605Exception.InvalidOperation) {
            adminCall("diagnostic", "diag", method = "get", params = params)
        }
        return parseDiagnosticEnvelope(env)
    }

    suspend fun stopDiagnostic() {
        runCatching {
            adminCall("diagnostic", "diag", method = "stop", params = buildJsonObject {})
        }
    }

    private fun parseDiagnosticEnvelope(env: Er605Envelope): DiagnosticPollResult {
        val obj = env.result as? JsonObject ?: return DiagnosticPollResult("", finished = false)
        val output = obj["my_result"]?.jsonPrimitive?.contentOrNull
            ?: obj["result"]?.jsonPrimitive?.contentOrNull
            ?: ""
        val finished = parseEr605Boolean(obj["finish"])
        return DiagnosticPollResult(output = output, finished = finished)
    }

    private fun extractStringList(el: JsonElement?): List<String> = when (el) {
        is JsonArray -> el.mapNotNull { runCatching { it.jsonPrimitive.contentOrNull }.getOrNull()?.trim() }
            .filter { it.isNotBlank() }
        is JsonPrimitive -> el.contentOrNull?.split(',')?.map { it.trim() }?.filter { it.isNotBlank() }.orEmpty()
        else -> emptyList()
    }

    suspend fun getSwitchState(): List<SwitchPortState> {
        val env = adminCall("switch", "state")
        return decodeTolerantList(env.result, SwitchPortState.serializer())
    }

    suspend fun getIfStatSwitch(): Boolean {
        val env = adminCall("ifstat", "switch")
        val obj = env.result as? JsonObject ?: return false
        return parseEr605Boolean(obj["status"])
    }

    suspend fun getIfStatList(): List<IfStatEntry> {
        val env = adminCall("ifstat", "list")
        return decodeTolerantList(env.result, IfStatEntry.serializer())
    }

    suspend fun getIpStatsSetting(): Boolean {
        val env = adminCall("ipstats", "setting")
        val obj = env.result as? JsonObject ?: return false
        return parseEr605Boolean(obj["status"])
    }

    suspend fun getIpStatsList(): List<IpStatEntry> {
        val env = adminCall("ipstats", "list")
        return decodeTolerantList(env.result, IpStatEntry.serializer())
    }

    suspend fun getDhcpClients(): List<DhcpClient> {
        val env = adminCall("dhcps", "client")
        return decodeTolerantList(env.result, DhcpClient.serializer())
    }

    suspend fun getArpList(): List<ArpEntry> {
        val env = adminCall("arplist", "getlist")
        return decodeTolerantList(env.result, ArpEntry.serializer())
    }

    suspend fun getDhcpReservations(): List<DhcpReservation> {
        val env = adminCall("dhcps", "reservation")
        return decodeTolerantList(env.result, DhcpReservation.serializer())
    }

    suspend fun getMacFilterMode(): MacFilterMode {
        val env = adminCall("mac_filter", "mode")
        val obj = env.result as? JsonObject ?: return MacFilterMode()
        val ifaces = (obj["interfaces"] as? JsonArray)?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty()
        return MacFilterMode(
            enable = parseEr605Boolean(obj["enable"]),
            filterMode = obj["filter_mode"]?.jsonPrimitive?.contentOrNull ?: "black",
            interfaces = ifaces,
            hostMac = obj["host_mac"]?.jsonPrimitive?.contentOrNull.orEmpty(),
        )
    }

    suspend fun getMacFilterBlackList(): List<MacFilterEntry> {
        val env = adminCall("mac_filter", "black_list")
        return decodeTolerantList(env.result, MacFilterEntry.serializer())
    }

    suspend fun getWireGuardInterfaces(): List<WireGuardInterface> {
        val env = adminCall("wireguard", "wireguard")
        // Note: `private_key` is intentionally ignored by WireGuardInterface model
        return decodeTolerantList(env.result, WireGuardInterface.serializer())
    }

    suspend fun getWireGuardPeers(): List<WireGuardPeer> {
        val env = adminCall("wireguard", "peers")
        return decodeTolerantList(env.result, WireGuardPeer.serializer())
    }

    suspend fun getIpsecSa(): List<IpsecSaEntry> {
        val env = adminCall("ipsec", "ipsec_sa")
        return decodeTolerantList(env.result, IpsecSaEntry.serializer())
    }

    suspend fun getOpenVpnTunnels(): List<OpenVpnTunnelEntry> {
        val env = adminCall("openvpn", "openvpn_tunnel")
        return decodeTolerantList(env.result, OpenVpnTunnelEntry.serializer())
    }

    suspend fun getLogs(pageNum: Int = 1, pageSize: Int = 50): LogPage {
        val env = adminCall(
            module = "logger",
            form = "loglist",
            method = "get",
            params = buildJsonObject {
                put("page_num", pageNum)
                put("page_size", pageSize)
            },
        )
        val entries = decodeTolerantList(env.result, LogEntry.serializer())
        val othersObj = env.others as? JsonObject
        val total = othersObj?.get("total_log")?.jsonPrimitive?.intOrNull ?: entries.size
        return LogPage(
            entries = entries,
            pageNum = pageNum,
            pageSize = pageSize,
            totalLogs = total,
        )
    }

    // ==================== WRITE ENDPOINTS (DESIGN-ONLY, READ-BEFORE-WRITE) ====================

    suspend fun connectWan(wanId: Int) {
        adminCall(
            module = "interface_wan",
            form = "connect",
            method = "set",
            params = buildJsonObject { put("wan_id", wanId) },
        )
    }

    suspend fun disconnectWan(wanId: Int) {
        adminCall(
            module = "interface_wan",
            form = "disconnect",
            method = "set",
            params = buildJsonObject { put("wan_id", wanId) },
        )
    }

    /**
     * Read-before-write toggle of a WireGuard peer to avoid stale index corruption (§4).
     */
    suspend fun setWireGuardPeerEnabled(peerId: String, enabled: Boolean) {
        val env = adminCall("wireguard", "peers")
        val rows = decodeTolerantRawObjects(env.result)
        val index = rows.indexOfFirst { row ->
            row["id"]?.jsonPrimitive?.contentOrNull == peerId ||
                row[".name"]?.jsonPrimitive?.contentOrNull == peerId
        }
        if (index < 0) {
            throw Er605Exception.EntryError("1002", "WireGuard peer '$peerId' не знайдено")
        }
        val oldRow = rows[index]
        val newRow = JsonObject(
            oldRow.toMutableMap().apply {
                put("status", JsonPrimitive(if (enabled) "on" else "off"))
            }
        )
        val rowKey = oldRow[".name"]?.jsonPrimitive?.contentOrNull
            ?: oldRow["id"]?.jsonPrimitive?.contentOrNull
            ?: "key-$index"

        adminCall(
            module = "wireguard",
            form = "peers",
            method = "set",
            params = buildJsonObject {
                put("index", index)
                put("key", rowKey)
                put("old", oldRow)
                put("new", newRow)
            },
        )
    }

    /**
     * Read-before-write toggle of a WireGuard interface.
     * Note: `oldRow` stays strictly in memory for the single request and is never logged.
     */
    suspend fun setWireGuardInterfaceEnabled(interfaceId: String, enabled: Boolean) {
        val env = adminCall("wireguard", "wireguard")
        val rows = decodeTolerantRawObjects(env.result)
        val index = rows.indexOfFirst { row ->
            row["id"]?.jsonPrimitive?.contentOrNull == interfaceId ||
                row[".name"]?.jsonPrimitive?.contentOrNull == interfaceId
        }
        if (index < 0) {
            throw Er605Exception.EntryError("1002", "WireGuard інтерфейс '$interfaceId' не знайдено")
        }
        val oldRow = rows[index]
        val newRow = JsonObject(
            oldRow.toMutableMap().apply {
                put("status", JsonPrimitive(if (enabled) "on" else "off"))
            }
        )
        val rowKey = oldRow[".name"]?.jsonPrimitive?.contentOrNull
            ?: oldRow["id"]?.jsonPrimitive?.contentOrNull
            ?: "key-$index"

        adminCall(
            module = "wireguard",
            form = "wireguard",
            method = "set",
            params = buildJsonObject {
                put("index", index)
                put("key", rowKey)
                put("old", oldRow)
                put("new", newRow)
            },
        )
    }

    suspend fun addDhcpReservation(
        ip: String,
        mac: String,
        interfaceName: String = "LAN",
        note: String = "",
    ) {
        val normalizedMac = mac.trim().uppercase().replace(':', '-')
        adminCall(
            module = "dhcps",
            form = "reservation",
            method = "add",
            params = buildJsonObject {
                put("index", 0)
                put("old", "add")
                put("key", "add")
                put(
                    "new",
                    buildJsonObject {
                        put("interface", interfaceName.ifBlank { "LAN" })
                        put("mac", normalizedMac)
                        put("ip", ip.trim())
                        put("ip_bind", "on")
                        put("dhcp_option_bind", "off")
                        put("note", note.trim())
                        put("enable", "on")
                    },
                )
            },
        )
    }

    suspend fun setDhcpReservationEnabled(mac: String, enabled: Boolean) {
        val normalizedTarget = normalizeMac(mac)
        val env = adminCall("dhcps", "reservation")
        val rows = decodeTolerantRawObjects(env.result)
        val index = rows.indexOfFirst { row ->
            normalizeMac(row["mac"]?.jsonPrimitive?.contentOrNull.orEmpty()) == normalizedTarget
        }
        if (index < 0) {
            throw Er605Exception.EntryError("1002", "DHCP-резервацію для $mac не знайдено")
        }
        val oldRow = rows[index]
        val newRow = JsonObject(
            oldRow.toMutableMap().apply {
                put("enable", JsonPrimitive(if (enabled) "on" else "off"))
            }
        )
        val rowKey = oldRow["id"]?.jsonPrimitive?.contentOrNull ?: "key-$index"
        adminCall(
            module = "dhcps",
            form = "reservation",
            method = "set",
            params = buildJsonObject {
                put("index", index)
                put("key", rowKey)
                put("old", oldRow)
                put("new", newRow)
            },
        )
    }

    suspend fun deleteDhcpReservation(mac: String) {
        val normalizedTarget = normalizeMac(mac)
        val env = adminCall("dhcps", "reservation")
        val rows = decodeTolerantRawObjects(env.result)
        val index = rows.indexOfFirst { row ->
            normalizeMac(row["mac"]?.jsonPrimitive?.contentOrNull.orEmpty()) == normalizedTarget
        }
        if (index < 0) {
            throw Er605Exception.EntryError("1002", "DHCP-резервацію для $mac не знайдено")
        }
        val rowKey = rows[index]["id"]?.jsonPrimitive?.contentOrNull ?: "key-$index"
        adminCall(
            module = "dhcps",
            form = "reservation",
            method = "delete",
            params = buildJsonObject {
                put("key", rowKey)
                put("index", index.toString())
            },
        )
    }

    suspend fun setMacFilterEnabled(enabled: Boolean, filterMode: String = "black", interfaces: List<String> = listOf("LAN")) {
        adminCall(
            module = "mac_filter",
            form = "mode",
            method = "set",
            params = buildJsonObject {
                put("enable", if (enabled) "on" else "off")
                put("filter_mode", filterMode)
                put(
                    "interfaces",
                    buildJsonArray {
                        interfaces.ifEmpty { listOf("LAN") }.forEach { add(JsonPrimitive(it)) }
                    },
                )
            },
        )
    }

    suspend fun blockMacAddress(mac: String, deviceName: String) {
        val normalizedMac = mac.trim().uppercase().replace(':', '-')
        adminCall(
            module = "mac_filter",
            form = "black_list",
            method = "add",
            params = buildJsonObject {
                put("index", 0)
                put("old", "add")
                put("key", "add")
                put(
                    "new",
                    buildJsonObject {
                        put("name", deviceName.ifBlank { normalizedMac })
                        put("mac", normalizedMac)
                    },
                )
            },
        )
    }

    suspend fun unblockMacAddress(mac: String) {
        val normalizedTarget = normalizeMac(mac)
        val env = adminCall("mac_filter", "black_list")
        val rows = decodeTolerantRawObjects(env.result)
        val index = rows.indexOfFirst { row ->
            normalizeMac(row["mac"]?.jsonPrimitive?.contentOrNull.orEmpty()) == normalizedTarget
        }
        if (index < 0) {
            throw Er605Exception.EntryError("1002", "MAC $mac не знайдено у чорному списку")
        }
        val rowKey = rows[index]["name"]?.jsonPrimitive?.contentOrNull ?: "key-$index"
        adminCall(
            module = "mac_filter",
            form = "black_list",
            method = "delete",
            params = buildJsonObject {
                put("key", rowKey)
                put("index", index.toString())
            },
        )
    }

    suspend fun clearInterfaceStats() {
        adminCall(module = "ifstat", form = "list", method = "clear", params = null)
    }

    suspend fun clearIpStats() {
        adminCall(module = "ipstats", form = "list", method = "clear", params = null)
    }

    /**
     * Dedicated destructive method for rebooting the router.
     * Intentionally NEVER exposes `factory` reset on `firmware?form=config`.
     */
    suspend fun rebootRouter() {
        adminCall(
            module = "firmware",
            form = "config",
            method = "reboot",
            params = null,
            allowRetryOnSessionExpired = false,
        )
    }

    companion object {
        fun normalizeMac(mac: String): String =
            mac.trim().uppercase().replace(':', '-')
    }
}
