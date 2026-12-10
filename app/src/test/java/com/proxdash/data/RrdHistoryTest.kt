package com.proxdash.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RrdHistoryTest {
    @Test fun preservesNullGapsAndOrdersRealTimestamps() {
        val reply = Json.parseToJsonElement("""{"data":[
            {"time":200,"cpu":null,"netin":1024},
            {"time":100,"cpu":0.25,"netin":null},
            {"time":300,"cpu":0.5,"netin":2048}
        ]}""").jsonObject
        val points = RrdHistoryParser.parse(reply)
        assertEquals(listOf(100_000L, 200_000L, 300_000L), points.map { it.timeMillis })
        assertEquals(0.25, points[0].value("cpu")!!, 0.0001)
        assertNull(points[1].value("cpu"))
        assertNull(points[0].value("netin"))
        assertEquals(2048.0, points[2].value("netin")!!, 0.0001)
    }

    @Test fun stitchAppendsOnlyNewerSamplesAndKeepsLongGap() {
        val rrd = listOf(100_000L to 0.2, 200_000L to null)
        val live = listOf(150_000L to 0.3, 400_000L to 0.4, 405_000L to 0.5)
        val result = stitchHistory(rrd, live)
        assertEquals(listOf(100_000L, 200_000L, 200_001L, 400_000L, 405_000L), result.map { it.first })
        assertNull(result[2].second)
        assertEquals(0.4, result[3].second!!, 0.0001)
    }
}
