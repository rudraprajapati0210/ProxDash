package com.proxdash

import com.proxdash.data.GuestDetailParser
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GuestDetailParserTest {
    @Test fun currentConfigAndSnapshots() {
        val current = Json.parseToJsonElement("""{"data":{"status":"running","cpu":0.125,"mem":1024,"maxmem":4096}}""").jsonObject
        val config = Json.parseToJsonElement("""{"data":{"cores":4,"ostype":"l26"}}""").jsonObject
        val snapshots = Json.parseToJsonElement("""{"data":[{"name":"current"},{"name":"before-upgrade"}]}""").jsonObject
        val detail = GuestDetailParser.parse(current, config, snapshots)
        assertEquals("running", detail.status)
        assertEquals(0.125, detail.cpuFraction!!, 0.0001)
        assertEquals(1024L, detail.memory.used)
        assertEquals(4, detail.cores)
        assertEquals(listOf("before-upgrade"), detail.snapshots)
    }

    @Test fun optionalEndpointsMayBeUnavailable() {
        val current = Json.parseToJsonElement("""{"data":{"status":"stopped"}}""").jsonObject
        val detail = GuestDetailParser.parse(current, null, null)
        assertNull(detail.memory.used)
        assertNull(detail.cores)
        assertNull(detail.snapshots)
    }

    @Test fun guestAgentAndFilteredTasksKeepReportedValues() {
        fun json(value: String) = Json.parseToJsonElement(value).jsonObject
        val detail = GuestDetailParser.parse(
            json("""{"data":{"status":"running"}}"""), null, null,
            json("""{"data":[{"upid":"UPID:vm","type":"qmstart","status":"OK"}]}"""),
            json("""{"data":{"result":[{"name":"eth0","ip-addresses":[{"ip-address":"127.0.0.1"},{"ip-address":"192.0.2.5"}]}]}}"""),
            json("""{"data":{"result":{"pretty-name":"Debian 13"}}}"""),
            json("""{"data":{"result":[{"mountpoint":"/","used-bytes":1024,"total-bytes":4096}]}}"""),
        )
        assertEquals("qmstart", detail.tasks?.single()?.type)
        assertEquals("Debian 13", detail.agent?.os)
        assertEquals(listOf("192.0.2.5"), detail.agent?.addresses)
        assertEquals(1024L, detail.agent?.filesystems?.single()?.usedBytes)
    }
}
