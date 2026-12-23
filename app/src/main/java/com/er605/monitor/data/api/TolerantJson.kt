package com.er605.monitor.data.api

import kotlinx.serialization.KSerializer
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull

val Er605Json: Json = Json {
    ignoreUnknownKeys = true
    isLenient = true
    coerceInputValues = true
    explicitNulls = false
}

/**
 * Decodes ER605's 5+ boolean representations:
 * `"on"/"off"`, `"1"/"0"`, `"enable"/"disable"`, `"yes"/"no"`, `"true"/"false"`, `true/false`, `1/0`.
 */
object Er605BoolSerializer : KSerializer<Boolean> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("Er605Bool", PrimitiveKind.BOOLEAN)

    override fun deserialize(decoder: Decoder): Boolean {
        val jsonDecoder = decoder as? JsonDecoder
            ?: return decoder.decodeBoolean()
        val element = jsonDecoder.decodeJsonElement()
        return parseEr605Boolean(element)
    }

    override fun serialize(encoder: Encoder, value: Boolean) {
        encoder.encodeBoolean(value)
    }
}

fun parseEr605Boolean(element: JsonElement?): Boolean {
    val prim = element as? JsonPrimitive ?: return false
    prim.booleanOrNull?.let { return it }
    prim.intOrNull?.let { return it != 0 }
    return when (prim.contentOrNull?.trim()?.lowercase()) {
        "on", "1", "enable", "enabled", "yes", "true", "up", "connected" -> true
        else -> false
    }
}

object Er605IntSerializer : KSerializer<Int> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("Er605Int", PrimitiveKind.INT)

    override fun deserialize(decoder: Decoder): Int {
        val jsonDecoder = decoder as? JsonDecoder ?: return decoder.decodeInt()
        val prim = jsonDecoder.decodeJsonElement() as? JsonPrimitive ?: return 0
        return prim.intOrNull ?: prim.contentOrNull?.trim()?.toIntOrNull() ?: 0
    }

    override fun serialize(encoder: Encoder, value: Int) {
        encoder.encodeInt(value)
    }
}

object Er605LongSerializer : KSerializer<Long> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("Er605Long", PrimitiveKind.LONG)

    override fun deserialize(decoder: Decoder): Long {
        val jsonDecoder = decoder as? JsonDecoder ?: return decoder.decodeLong()
        val prim = jsonDecoder.decodeJsonElement() as? JsonPrimitive ?: return 0L
        return prim.longOrNull ?: prim.contentOrNull?.trim()?.toLongOrNull() ?: 0L
    }

    override fun serialize(encoder: Encoder, value: Long) {
        encoder.encodeLong(value)
    }
}

object Er605DoubleSerializer : KSerializer<Double> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("Er605Double", PrimitiveKind.DOUBLE)

    override fun deserialize(decoder: Decoder): Double {
        val jsonDecoder = decoder as? JsonDecoder ?: return decoder.decodeDouble()
        val prim = jsonDecoder.decodeJsonElement() as? JsonPrimitive ?: return 0.0
        return prim.doubleOrNull ?: prim.contentOrNull?.trim()?.toDoubleOrNull() ?: 0.0
    }

    override fun serialize(encoder: Encoder, value: Double) {
        encoder.encodeDouble(value)
    }
}

object Er605StringSerializer : KSerializer<String> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("Er605String", PrimitiveKind.STRING)

    override fun deserialize(decoder: Decoder): String {
        val jsonDecoder = decoder as? JsonDecoder ?: return decoder.decodeString()
        val element = jsonDecoder.decodeJsonElement()
        return when (element) {
            is JsonNull -> ""
            is JsonPrimitive -> element.contentOrNull ?: ""
            else -> element.toString()
        }
    }

    override fun serialize(encoder: Encoder, value: String) {
        encoder.encodeString(value)
    }
}

/**
 * ER605 encodes empty arrays as `{}` (empty JsonObject) or omits `result` completely.
 * This helper safely returns `emptyList()` in all those cases and decodes arrays cleanly.
 */
fun <T> decodeTolerantList(
    element: JsonElement?,
    itemSerializer: KSerializer<T>,
    json: Json = Er605Json,
): List<T> {
    if (element == null || element is JsonNull) return emptyList()
    return when (element) {
        is JsonArray -> element.mapNotNull { item ->
            runCatching { json.decodeFromJsonElement(itemSerializer, item) }.getOrNull()
        }
        is JsonObject -> {
            if (element.isEmpty()) emptyList()
            else runCatching { listOf(json.decodeFromJsonElement(itemSerializer, element)) }
                .getOrDefault(emptyList())
        }
        else -> emptyList()
    }
}

fun decodeTolerantRawObjects(element: JsonElement?): List<JsonObject> {
    if (element == null || element is JsonNull) return emptyList()
    return when (element) {
        is JsonArray -> element.mapNotNull { it as? JsonObject }
        is JsonObject -> if (element.isEmpty()) emptyList() else listOf(element)
        else -> emptyList()
    }
}

/**
 * Repairs common malformed JSON quirks produced by ER605's Lua CGI serializer:
 * - raw unescaped control chars (`\n`, `\r`, `\t`, `< 0x20`) inside string literals
 * - invalid backslash escape sequences (e.g. `\` followed by literal newline or non-JSON escape)
 * - trailing commas before `}` or `]`
 */
fun sanitizeJsonControlChars(raw: String): String {
    val sb = StringBuilder(raw.length + 32)
    var inString = false
    var i = 0
    while (i < raw.length) {
        val ch = raw[i]
        if (inString) {
            when (ch) {
                '\\' -> {
                    if (i + 1 < raw.length) {
                        val next = raw[i + 1]
                        val validEscape = next == '"' || next == '\\' || next == '/' ||
                            next == 'b' || next == 'f' || next == 'n' ||
                            next == 'r' || next == 't' || next == 'u'
                        if (validEscape) {
                            sb.append('\\').append(next)
                            i += 2
                            continue
                        } else {
                            // Escape lone/invalid backslash; let next char be processed normally
                            sb.append("\\\\")
                            i++
                            continue
                        }
                    } else {
                        sb.append("\\\\")
                    }
                }
                '"' -> {
                    sb.append(ch)
                    inString = false
                }
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> if (ch.code < 0x20) {
                    sb.append("\\u%04x".format(ch.code))
                } else {
                    sb.append(ch)
                }
            }
        } else {
            if (ch == '"') inString = true
            sb.append(ch)
        }
        i++
    }
    return sb.toString().replace(Regex(""",(\s*[}\]])"""), "$1")
}

/**
 * Last-resort extractor for `/admin/diagnostic?form=diag` when ER605's Lua embeds unescaped quotes
 * or otherwise malformed JSON around `"my_result"`.
 */
fun tryExtractDiagnosticEnvelope(raw: String): com.er605.monitor.data.model.Er605Envelope? {
    val marker = Regex(""""my_result"\s*:\s*"""").find(raw) ?: return null
    val contentStart = marker.range.last + 1
    val tail = raw.substring(contentStart)

    // Find the closing boundary of my_result before the next JSON key or closing object brace
    val endMatch = Regex(""""\s*,\s*"(?:finish|error_code|type|ipaddr|iface|count|pktsize|ttl)"|"\s*\}\s*,\s*"error_code"|"\s*\}\s*\}""").find(tail)
    val rawOutput = if (endMatch != null) {
        tail.substring(0, endMatch.range.first)
    } else {
        tail.substringBeforeLast('"')
    }

    val unicodeDecoded = Regex("""\\u([0-9a-fA-F]{4})""").replace(rawOutput) { m ->
        m.groupValues[1].toInt(16).toChar().toString()
    }
    val cleanedOutput = unicodeDecoded
        .replace("\\r\\n", "\n")
        .replace("\\n", "\n")
        .replace("\\r", "")
        .replace("\\t", "\t")
        .replace("\\\"", "\"")
        .replace("\\\\", "\\")
        .replace("\r\n", "\n")
        .replace("\r", "")
        .trimEnd('\n')

    val finishMatch = Regex(""""finish"\s*:\s*"?([a-zA-Z0-9]+)"?""").find(raw)
    val finishRaw = finishMatch?.groupValues?.getOrNull(1)?.lowercase()
    val finished = finishRaw in setOf("1", "true", "on", "yes")

    val errorMatch = Regex(""""error_code"\s*:\s*"?([0-9]+)"?""").find(raw)
    val errorCode = errorMatch?.groupValues?.getOrNull(1) ?: "0"

    val resultObj = JsonObject(
        mapOf(
            "my_result" to JsonPrimitive(cleanedOutput),
            "finish" to JsonPrimitive(if (finished) "1" else "0"),
        )
    )
    return com.er605.monitor.data.model.Er605Envelope(
        id = 1,
        result = resultObj,
        errorCode = errorCode,
    )
}

/**
 * Scrubs `stok` tokens from URLs and sensitive credentials/keys from diagnostic messages.
 */
object SafeRedactor {
    private val stokRegex = Regex(";stok=[^/?&\\s]+")
    private val secretKeyRegex = Regex(
        """("(?:private_key|password|passwd|psk|preshared_key|new_pwd|old_pwd|cfm_pwd|share_key)"\s*:\s*)"[^"]*""""
    )

    fun redactUrl(url: String): String = stokRegex.replace(url, ";stok=<REDACTED>")

    fun redactPayload(text: String): String {
        val noStok = redactUrl(text)
        return secretKeyRegex.replace(noStok, """$1"<REDACTED>"""")
    }
}
