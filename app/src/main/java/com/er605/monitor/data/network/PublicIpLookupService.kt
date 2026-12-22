package com.er605.monitor.data.network

import com.er605.monitor.data.api.Er605Json
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request

data class PublicIpInfo(
    val ip: String,
    val isp: String,
    val asn: String = "",
    val countryCode: String = "",
    val city: String = "",
    val source: String = "",
    val fetchedAtMs: Long = System.currentTimeMillis(),
) {
    val displayProvider: String
        get() = isp.ifBlank { "Невідомий провайдер" }

    val displayLocation: String
        get() = listOf(countryCode, city).filter { it.isNotBlank() }.joinToString(" · ")

    val displayProviderWithAsn: String
        get() = listOf(displayProvider, asn).filter { it.isNotBlank() }.joinToString(" · ")
}

/**
 * Resolves the active public IP & ISP (2IP-style) and caches per-IP ISP lookups for public WAN IPs.
 *
 * Uses `ipwho.is` as primary HTTPS GeoIP/ASN source with automatic fallback to `ipinfo.io/json`.
 * Never uses the router's TOFU trust manager — relies on standard system TLS validation.
 */
class PublicIpLookupService(
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(6, TimeUnit.SECONDS)
        .callTimeout(8, TimeUnit.SECONDS)
        .followRedirects(true)
        .build(),
    private val ipWhoIsBaseUrl: String = "https://ipwho.is",
    private val ipInfoBaseUrl: String = "https://ipinfo.io",
    private val cacheTtlMs: Long = 30L * 60L * 1_000L,
) {
    private val ipCache = ConcurrentHashMap<String, PublicIpInfo>()

    /**
     * Fetches the current device's external IP and ISP (as seen from the internet, like 2IP).
     * Always performs a fresh network check so WAN failover / VPN switches show up immediately.
     */
    suspend fun fetchCurrentExitIp(): PublicIpInfo = withContext(Dispatchers.IO) {
        val info = queryWithFallback(targetIp = null)
        if (info.ip.isNotBlank()) {
            ipCache[info.ip] = info
        }
        info
    }

    /**
     * Looks up ISP metadata for a specific public IPv4 address (e.g. a router WAN interface IP),
     * using an in-memory cache (TTL 30 min) to avoid redundant API calls.
     * Returns null for non-public / private / CGNAT addresses or if lookup fails.
     */
    suspend fun lookupPublicIpCached(ip: String): PublicIpInfo? = withContext(Dispatchers.IO) {
        val cleanIp = ip.trim()
        if (!isPublicIpv4(cleanIp)) return@withContext null

        val cached = ipCache[cleanIp]
        if (cached != null && (System.currentTimeMillis() - cached.fetchedAtMs) < cacheTtlMs) {
            return@withContext cached
        }

        runCatching {
            val fresh = queryWithFallback(targetIp = cleanIp)
            ipCache[cleanIp] = fresh
            fresh
        }.getOrNull()
    }

    fun clearCache() {
        ipCache.clear()
    }

    private fun queryWithFallback(targetIp: String?): PublicIpInfo {
        val primaryError = runCatching { queryIpWhoIs(targetIp) }
            .onSuccess { return it }
            .exceptionOrNull()

        val fallbackError = runCatching { queryIpInfo(targetIp) }
            .onSuccess { return it }
            .exceptionOrNull()

        val detail = primaryError?.message ?: fallbackError?.message ?: "сервіс недоступний"
        throw IOException("Не вдалося визначити провайдера ($detail)")
    }

    private fun queryIpWhoIs(targetIp: String?): PublicIpInfo {
        val base = ipWhoIsBaseUrl.trimEnd('/')
        val url = if (targetIp.isNullOrBlank()) "$base/" else "$base/$targetIp"
        val json = executeJsonGet(url)

        val success = json["success"]?.jsonPrimitive?.booleanOrNull ?: true
        if (!success) {
            val msg = json["message"]?.jsonPrimitive?.contentOrNull ?: "ipwho.is повернув помилку"
            throw IOException(msg)
        }

        val ip = json["ip"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        if (ip.isBlank()) throw IOException("Порожній IP у відповіді ipwho.is")

        val conn = runCatching { json["connection"]?.jsonObject }.getOrNull()
        val isp = conn?.get("isp")?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            .ifBlank { conn?.get("org")?.jsonPrimitive?.contentOrNull?.trim().orEmpty() }
            .ifBlank { json["isp"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty() }
        val asnRaw = conn?.get("asn")?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        val asn = formatAsn(asnRaw)
        val countryCode = json["country_code"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        val city = json["city"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()

        return PublicIpInfo(
            ip = ip,
            isp = isp,
            asn = asn,
            countryCode = countryCode,
            city = city,
            source = "ipwho.is",
        )
    }

    private fun queryIpInfo(targetIp: String?): PublicIpInfo {
        val base = ipInfoBaseUrl.trimEnd('/')
        val url = if (targetIp.isNullOrBlank()) "$base/json" else "$base/$targetIp/json"
        val json = executeJsonGet(url)

        val ip = json["ip"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        if (ip.isBlank()) throw IOException("Порожній IP у відповіді ipinfo.io")

        val rawOrg = json["org"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        val (asn, isp) = parseIpInfoOrg(rawOrg)
        val countryCode = json["country"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        val city = json["city"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()

        return PublicIpInfo(
            ip = ip,
            isp = isp,
            asn = asn,
            countryCode = countryCode,
            city = city,
            source = "ipinfo.io",
        )
    }

    private fun executeJsonGet(url: String): JsonObject {
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .header("User-Agent", "ER605-Monitor-Android")
            .get()
            .build()

        httpClient.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw IOException("HTTP ${response.code}")
            }
            return try {
                Er605Json.parseToJsonElement(body).jsonObject
            } catch (e: Exception) {
                throw IOException("Некоректний JSON від сервісу визначення IP", e)
            }
        }
    }

    companion object {
        private val IPV4_REGEX = Regex("""^(\d{1,3})\.(\d{1,3})\.(\d{1,3})\.(\d{1,3})$""")
        private val ASN_ORG_REGEX = Regex("""^(AS\d+)\s+(.+)$""", RegexOption.IGNORE_CASE)

        fun isPublicIpv4(ip: String): Boolean {
            val parts = parseIpv4Octets(ip) ?: return false
            val (a, b, _, _) = parts
            if (a == 0) return false                           // 0.0.0.0/8
            if (a == 10) return false                          // 10.0.0.0/8 (RFC1918)
            if (a == 100 && b in 64..127) return false         // 100.64.0.0/10 (CGNAT)
            if (a == 127) return false                         // 127.0.0.0/8 (loopback)
            if (a == 169 && b == 254) return false             // 169.254.0.0/16 (link-local)
            if (a == 172 && b in 16..31) return false          // 172.16.0.0/12 (RFC1918)
            if (a == 192 && b == 168) return false             // 192.168.0.0/16 (RFC1918)
            if (a >= 224) return false                         // multicast / reserved
            return true
        }

        fun isCgnatIpv4(ip: String): Boolean {
            val parts = parseIpv4Octets(ip) ?: return false
            return parts[0] == 100 && parts[1] in 64..127
        }

        internal fun parseIpInfoOrg(rawOrg: String): Pair<String, String> {
            val trimmed = rawOrg.trim()
            if (trimmed.isBlank()) return "" to ""
            val match = ASN_ORG_REGEX.matchEntire(trimmed)
            return if (match != null) {
                match.groupValues[1].uppercase() to match.groupValues[2].trim()
            } else {
                "" to trimmed
            }
        }

        private fun formatAsn(raw: String): String {
            val clean = raw.trim()
            if (clean.isBlank() || clean == "0") return ""
            return if (clean.startsWith("AS", ignoreCase = true)) {
                clean.uppercase()
            } else if (clean.all(Char::isDigit)) {
                "AS$clean"
            } else {
                clean
            }
        }

        private fun parseIpv4Octets(ip: String): List<Int>? {
            val match = IPV4_REGEX.matchEntire(ip.trim()) ?: return null
            val octets = match.groupValues.drop(1).map { it.toIntOrNull() ?: return null }
            if (octets.any { it !in 0..255 }) return null
            return octets
        }
    }
}
