package com.proxdash.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Test

class TaskLogParserTest {
    @Test fun skipsMalformedEntriesAndBoundsDisplayedLog() {
        val entries = (1..110).joinToString(",") { """{"n":$it,"t":"line $it"}""" }
        val reply = Json.parseToJsonElement("""{"data":[null,{},$entries]}""").jsonObject
        val lines = TaskLogParser.parse(reply)
        assertEquals(100, lines.size)
        assertEquals("line 11", lines.first())
        assertEquals("line 110", lines.last())
    }
}
