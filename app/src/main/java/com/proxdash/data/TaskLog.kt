package com.proxdash.data

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray

data class TaskLogState(val upid: String? = null, val lines: List<String>? = null, val loading: Boolean = false, val error: String? = null)

object TaskLogParser {
    fun parse(reply: JsonObject): List<String> = reply["data"]?.jsonArray?.mapNotNull { item ->
        val entry = item as? JsonObject ?: return@mapNotNull null
        (entry["t"] as? JsonPrimitive)?.content
    }?.takeLast(100) ?: emptyList()
}
