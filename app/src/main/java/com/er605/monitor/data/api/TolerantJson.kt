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
 * Escapes raw unescaped control characters (such as literal `\n`, `\r`, `\t`) that ER605's Lua CGI
 * embeds directly inside JSON string literals (notably in `diagnostic?form=diag` `my_result`).
 */
fun sanitizeJsonControlChars(raw: String): String {
    val sb = StringBuilder(raw.length + 32)
    var inString = false
    var escaped = false
    for (ch in raw) {
        if (inString) {
            if (escaped) {
                sb.append(ch)
                escaped = false
            } else {
                when (ch) {
                    '\\' -> {
                        sb.append(ch)
                        escaped = true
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
            }
        } else {
            if (ch == '"') inString = true
            sb.append(ch)
        }
    }
    return sb.toString()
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
