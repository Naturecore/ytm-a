package com.ytma.app.innertube

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** One shared parser. InnerTube returns huge JSON, so we only walk the tree instead of mapping models. */
internal val json = Json { ignoreUnknownKeys = true }

/** Follow a path: strings are object keys, numbers are array indices. Returns null if the path breaks. */
internal fun JsonElement?.at(vararg path: Any): JsonElement? {
    var cur: JsonElement? = this
    for (p in path) {
        cur = when (p) {
            is String -> (cur as? JsonObject)?.get(p)
            is Int -> (cur as? JsonArray)?.getOrNull(p)
            else -> null
        } ?: return null
    }
    return cur
}

internal val JsonElement?.str: String? get() = (this as? JsonPrimitive)?.takeIf { it.isString }?.content
internal val JsonElement?.long: Long? get() = (this as? JsonPrimitive)?.content?.toLongOrNull()
internal val JsonElement?.double: Double? get() = (this as? JsonPrimitive)?.content?.toDoubleOrNull()
internal val JsonElement?.arr: List<JsonElement> get() = (this as? JsonArray) ?: emptyList()

/** Join `runs[].text` into one string (InnerTube's standard text format). */
internal fun JsonElement?.runsText(): String? =
    at("runs").arr.mapNotNull { it.at("text").str }.joinToString("").ifEmpty { at("simpleText").str }

/** Collect every object under [key] at any depth. Keeps parsing robust when YouTube reshuffles layouts. */
internal fun JsonElement.collect(key: String, out: MutableList<JsonElement> = mutableListOf()): List<JsonElement> {
    when (this) {
        is JsonObject -> for ((k, v) in this) {
            if (k == key) out += v else v.collect(key, out)
        }
        is JsonArray -> forEach { it.collect(key, out) }
        else -> {}
    }
    return out
}
