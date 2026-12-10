package com.proxdash

import com.proxdash.data.EndpointKind
import com.proxdash.data.GuestRateCalculator
import com.proxdash.data.LiveSnapshotParser
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LiveSnapshotParserTest {
    @Test fun realFieldsAndGuestCounts() {
        val host = Json.parseToJsonElement("""{"data":{"cpu":0.375,"memory":{"used":1073741824,"total":2147483648},"rootfs":{"used":3221225472,"total":4294967296},"uptime":90000,"loadavg":["0.50","0.30","0.10"],"cpuinfo":{"model":"Test CPU","cpus":8}}}""").jsonObject
        val resources = Json.parseToJsonElement("""{"data":[{"type":"qemu","vmid":101,"name":"Media","status":"running"},{"type":"lxc","vmid":102,"status":"stopped"},{"type":"node","node":"pve"}]}""").jsonObject
        val snapshot = LiveSnapshotParser.parse(host, resources, EndpointKind.LOCAL, 1234)
        assertEquals(0.375, snapshot.host.cpuFraction!!, 0.0001)
        assertEquals(1073741824L, snapshot.host.memory.used)
        assertEquals(90000L, snapshot.host.uptimeSeconds)
        assertEquals(0.5, snapshot.host.loadAverage.first()!!, 0.0001)
        assertEquals("Test CPU", snapshot.host.cpuModel)
        assertEquals(1, snapshot.runningGuests)
        assertEquals(1, snapshot.stoppedGuests)
        assertEquals(2, snapshot.guests.size)
        assertEquals(1234L, snapshot.updatedAtMillis)
    }

    @Test fun missingMetricsStayMissing() {
        val host = Json.parseToJsonElement("""{"data":{"uptime":null}}""").jsonObject
        val resources = Json.parseToJsonElement("""{"data":[]}""").jsonObject
        val snapshot = LiveSnapshotParser.parse(host, resources, EndpointKind.REMOTE, 5)
        assertNull(snapshot.host.cpuFraction)
        assertNull(snapshot.host.memory.used)
        assertNull(snapshot.host.rootDisk.total)
        assertNull(snapshot.host.uptimeSeconds)
    }

    @Test fun counterRatesUseRealElapsedTimeAndRejectReset() {
        fun sample(inBytes: Long, uptime: Long) = LiveSnapshotParser.parse(
            Json.parseToJsonElement("""{"data":{}}""").jsonObject,
            Json.parseToJsonElement("""{"data":[{"type":"qemu","vmid":101,"status":"running","uptime":$uptime,"netin":$inBytes,"netout":400,"diskread":100,"diskwrite":100}]}""").jsonObject,
            EndpointKind.LOCAL, 1,
        )
        val first = sample(1000, 100)
        val next = GuestRateCalculator.addRates(sample(1500, 102), first, 2500).guests.single()
        assertEquals(200.0, next.networkInBytesPerSecond!!, 0.0001)
        assertEquals(0.0, next.networkOutBytesPerSecond!!, 0.0001)
        assertNull(GuestRateCalculator.addRates(sample(20, 103), first, 1000).guests.single().networkInBytesPerSecond)
        assertNull(GuestRateCalculator.addRates(sample(2000, 1), first, 1000).guests.single().networkInBytesPerSecond)
        assertNull(GuestRateCalculator.addRates(sample(2000, 103), first, 0).guests.single().networkInBytesPerSecond)
    }

    @Test fun storageAndTasksPreserveReportedValues() {
        val storage = LiveSnapshotParser.storage(Json.parseToJsonElement("""{"data":[{"storage":"local","type":"dir","content":"iso,backup","active":1,"used":1024,"total":4096}]}""").jsonObject)
        val tasks = LiveSnapshotParser.tasks(Json.parseToJsonElement("""{"data":[{"upid":"UPID:node:task","type":"vzdump","id":"101","status":"OK","starttime":123}]}""").jsonObject)
        assertEquals("local", storage.single().name)
        assertEquals(1024L, storage.single().usage.used)
        assertEquals(true, storage.single().active)
        assertEquals("UPID:node:task", tasks.single().upid)
        assertEquals("OK", tasks.single().status)
    }

    @Test fun disksAndClusterKeepUnavailableFieldsMissing() {
        val disks = LiveSnapshotParser.disks(Json.parseToJsonElement("""{"data":[{"devpath":"/dev/sda","model":"Disk A","size":1000,"health":"PASSED"},{"devpath":"/dev/sdb"}]}""").jsonObject)
        assertEquals("PASSED", disks.first().health)
        assertNull(disks.last().health)
        val cluster = LiveSnapshotParser.cluster(Json.parseToJsonElement("""{"data":[
            {"type":"cluster","name":"lab","quorate":1},
            {"type":"node","name":"a","online":1},
            {"type":"node","name":"b","online":0}
        ]}""").jsonObject)
        assertEquals("lab", cluster.name)
        assertEquals(true, cluster.quorate)
        assertEquals(1, cluster.onlineNodes)
        assertEquals(2, cluster.totalNodes)
    }

    @Test fun guestTagsAreParsedWithoutEmptyEntries() {
        val host = Json.parseToJsonElement("""{"data":{}}""").jsonObject
        val resources = Json.parseToJsonElement("""{"data":[{"type":"qemu","vmid":101,"tags":"media;  home  ;;"}]}""").jsonObject
        val guest = LiveSnapshotParser.parse(host, resources, EndpointKind.LOCAL, 1).guests.single()
        assertEquals(listOf("media", "home"), guest.tags)
    }
}
