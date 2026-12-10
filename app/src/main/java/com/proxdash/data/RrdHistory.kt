package com.proxdash.data

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray

enum class HistoryRange(val label: String, val apiValue: String?) {
    LIVE("Live", null), HOUR("Hour", "hour"), DAY("Day", "day"),
    WEEK("Week", "week"), MONTH("Month", "month"), YEAR("Year", "year"),
}

data class RrdPoint(val timeMillis: Long, val values: Map<String, Double?>) {
    fun value(key: String): Double? = values[key]
}

data class RrdState(val path: String? = null, val range: HistoryRange? = null,
                    val points: List<RrdPoint>? = null, val loading: Boolean = false, val error: String? = null)

object RrdHistoryParser {
    fun parse(reply: JsonObject): List<RrdPoint> = reply["data"]?.jsonArray?.mapNotNull { item ->
        val entry = item as? JsonObject ?: return@mapNotNull null
        val seconds = (entry["time"] as? JsonPrimitive)?.content?.toLongOrNull() ?: return@mapNotNull null
        if (seconds <= 0 || seconds > Long.MAX_VALUE / 1000) return@mapNotNull null
        RrdPoint(seconds * 1000, entry.keys.filter { it != "time" }.associateWith { key ->
            (entry[key] as? JsonPrimitive)?.content?.toDoubleOrNull()?.takeIf { it.isFinite() }
        })
    }?.sortedBy { it.timeMillis }?.takeLast(1000) ?: emptyList()
}

/** Append newer live samples without inventing points across a long RRD-to-live gap. */
fun stitchHistory(rrd: List<Pair<Long, Double?>>, live: List<Pair<Long, Double?>>): List<Pair<Long, Double?>> {
    if (rrd.isEmpty()) return live
    val newestRrd = rrd.maxOf { it.first }
    val tail = live.filter { it.first > newestRrd }.sortedBy { it.first }
    if (tail.isEmpty()) return rrd
    val gap = if (tail.first().first - newestRrd > 90_000L) listOf((newestRrd + 1) to null) else emptyList()
    return rrd + gap + tail
}
