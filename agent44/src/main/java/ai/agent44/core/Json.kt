package ai.agent44.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull
import java.util.Calendar
import java.util.Date
import java.util.TimeZone

// Small, forgiving readers for API JSON: a missing or wrongly typed field becomes null
// (or the given fallback) instead of an exception, so a server that adds or changes a
// field never crashes an app. Mirrors agent44-flutter's lib/src/core/json.dart.

internal val sdkJson = Json { ignoreUnknownKeys = true; isLenient = false }

internal fun str(value: JsonElement?): String? = (value as? JsonPrimitive)?.takeIf { it.isString }?.content

internal fun strOr(value: JsonElement?, fallback: String): String = str(value) ?: fallback

internal fun integer(value: JsonElement?): Int? {
    val p = value as? JsonPrimitive ?: return null
    if (p.isString) return null
    return p.longOrNull?.toInt() ?: p.doubleOrNull?.toInt()
}

internal fun boolean(value: JsonElement?, fallback: Boolean = false): Boolean {
    val p = value as? JsonPrimitive ?: return fallback
    if (p.isString) return fallback
    return p.booleanOrNull ?: fallback
}

internal fun obj(value: JsonElement?): JsonObject? = value as? JsonObject

internal fun <T> list(value: JsonElement?, read: (JsonObject) -> T?): List<T> {
    val array = value as? JsonArray ?: return emptyList()
    return array.mapNotNull { item -> (item as? JsonObject)?.let(read) }
}

internal fun strings(value: JsonElement?): List<String> =
    (value as? JsonArray)?.mapNotNull { str(it) } ?: emptyList()

internal fun date(value: JsonElement?): Date? = str(value)?.let(::parseIsoDate)

private val isoPattern = Regex(
    """^(\d{4})-(\d{2})-(\d{2})(?:[Tt ](\d{2}):(\d{2})(?::(\d{2})(?:\.(\d{1,9}))?)?)?\s*(Z|z|[+-]\d{2}(?::?\d{2})?)?$""",
)

/** An ISO 8601 date (as the API sends them), or null. java.time needs API 26. */
internal fun parseIsoDate(text: String): Date? {
    val m = isoPattern.matchEntire(text.trim()) ?: return null
    val g = m.groupValues
    val zone = g[8]
    val tz = when {
        zone.isEmpty() || zone.equals("z", ignoreCase = true) -> TimeZone.getTimeZone("UTC")
        else -> {
            val digits = zone.substring(1).replace(":", "")
            val hours = digits.take(2).toInt()
            val minutes = if (digits.length >= 4) digits.substring(2, 4).toInt() else 0
            val sign = if (zone[0] == '-') -1 else 1
            TimeZone.getTimeZone("UTC").also { it.rawOffset = sign * (hours * 3_600_000 + minutes * 60_000) }
        }
    }
    val cal = Calendar.getInstance(tz)
    cal.clear()
    cal.set(g[1].toInt(), g[2].toInt() - 1, g[3].toInt(), g[4].ifEmpty { "0" }.toInt(), g[5].ifEmpty { "0" }.toInt(), g[6].ifEmpty { "0" }.toInt())
    val fraction = g[7]
    if (fraction.isNotEmpty()) cal.set(Calendar.MILLISECOND, fraction.padEnd(3, '0').take(3).toInt())
    return cal.time
}

/** [date] as UTC ISO 8601 with milliseconds (`2026-11-25T10:00:00.000Z`). */
internal fun isoString(date: Date): String {
    val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC"))
    cal.time = date
    return String.format(
        java.util.Locale.ROOT,
        "%04d-%02d-%02dT%02d:%02d:%02d.%03dZ",
        cal.get(Calendar.YEAR), cal.get(Calendar.MONTH) + 1, cal.get(Calendar.DAY_OF_MONTH),
        cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE), cal.get(Calendar.SECOND), cal.get(Calendar.MILLISECOND),
    )
}

/**
 * [value] as JSON: strings, numbers, booleans, null, maps with string keys, lists and
 * arrays. Anything else (a Date, a custom object) throws [IllegalArgumentException],
 * so a mistake in the call is never sent and never taken for a network error.
 */
fun toJsonElement(value: Any?): JsonElement = when (value) {
    null -> JsonNull
    is JsonElement -> value
    is String -> JsonPrimitive(value)
    is Boolean -> JsonPrimitive(value)
    is Number -> {
        if ((value is Double && !value.isFinite()) || (value is Float && !value.isFinite())) {
            throw IllegalArgumentException("$value can't be encoded as JSON")
        }
        JsonPrimitive(value)
    }
    is Map<*, *> -> JsonObject(
        value.entries.associate { (k, v) ->
            if (k !is String) throw IllegalArgumentException("Map keys must be strings to be encoded as JSON, not $k")
            k to toJsonElement(v)
        },
    )
    is Iterable<*> -> JsonArray(value.map(::toJsonElement))
    is Array<*> -> JsonArray(value.map(::toJsonElement))
    else -> throw IllegalArgumentException(
        "${value::class.java.simpleName} can't be encoded as JSON (use strings, numbers, booleans, null, lists and maps; send a Date as an ISO 8601 string)",
    )
}

/** A JSON object from [pairs], leaving out null values (Dart's `'key': ?value`). */
internal fun jsonOf(vararg pairs: Pair<String, Any?>): JsonObject =
    JsonObject(pairs.filter { it.second != null }.associate { it.first to toJsonElement(it.second) })
