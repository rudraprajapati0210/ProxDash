package com.proxdash

import com.proxdash.data.LinuxParser
import com.proxdash.data.SshTarget
import com.proxdash.data.needsDockerSudo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LinuxParserTest {
    private val first = """@@HOST
labbox
6.8.0-generic
7200.01 0.00
@@CPU
cpu  100 0 50 800 50 0 0 0 0 0
@@MEM
MemTotal:       16384 kB
MemAvailable:    8192 kB
SwapTotal:       4096 kB
SwapFree:        2048 kB
@@EXTRA
model name : Test CPU
4
0.10 0.20 0.30 1/100 123
@@TEMP
42000
@@NET
Inter-|   Receive                                                |  Transmit
 face |bytes    packets errs drop fifo frame compressed multicast|bytes packets errs drop fifo colls carrier compressed
 eth0: 1000 1 0 0 0 0 0 0 2000 1 0 0 0 0 0 0
@@DISK
/dev/sda1 1000000 400000 /
@@DRIVES
{"blockdevices":[{"name":"sda","type":"disk","size":1000000,"model":"Test SSD","rota":false,"tran":"sata"}]}
@@PROCESS
  PID COMMAND %CPU %MEM
  123 dockerd 3.2 1.4
@@DOCKER
{"ID":"a1","Names":"jellyfin","Image":"jellyfin:latest","Status":"Up 2 hours","Ports":"8096/tcp"}
@@STATS
{"ID":"a1","CPUPerc":"2.5%","MemUsage":"100MiB / 1GiB"}
"""

    @Test fun parsesRealHostFieldsAndDocker() {
        val sample = LinuxParser.parse(first)
        assertEquals("labbox", sample.hostname)
        assertEquals(42.0, sample.temperatureC!!, 0.001)
        assertEquals(8_388_608, sample.memoryAvailable)
        assertEquals(1, sample.disks.size)
        assertEquals(false, sample.drives.single().rotational)
        assertEquals("jellyfin", sample.containers.single().name)
        assertEquals("2.5%", sample.containers.single().cpu)
        assertEquals("http://labbox:8096", sample.containers.single().copy(
            ports = "0.0.0.0:8096->8096/tcp").webUrl("labbox:22"))
        assertEquals(null, sample.containers.single().copy(
            ports = "0.0.0.0:5432->5432/tcp").webUrl("labbox:22"))
        assertEquals(4, sample.cpuCores)
        assertEquals(1, sample.network.size)
        assertNull(sample.cpuPercent(null))
    }

    @Test fun networkRatesUseElapsedTimeAndDropCounterReset() {
        val a = LinuxParser.parse(first)
        val b = a.copy(network = listOf(a.network.single().copy(received = 3000, sent = 5000)))
        assertEquals(1000.0, b.networkRates(a, 2.0).single().second.first, 0.001)
        assertEquals(1500.0, b.networkRates(a, 2.0).single().second.second, 0.001)
        assertEquals(0, a.networkRates(b, 2.0).size)
    }

    @Test fun cpuRateUsesCounterDeltaAndDropsReset() {
        val a = LinuxParser.parse(first)
        val b = a.copy(cpuTotal = a.cpuTotal + 100, cpuIdle = a.cpuIdle + 80)
        assertEquals(20.0, b.cpuPercent(a)!!, 0.001)
        assertNull(a.cpuPercent(b))
    }

    @Test fun sshAddressRejectsUrlPathsAndAccounts() {
        assertEquals(22, SshTarget.parse("labbox").port)
        assertEquals(2222, SshTarget.parse("labbox:2222").port)
        for (bad in listOf("user@labbox", "labbox/path", "labbox:0")) {
            runCatching { SshTarget.parse(bad) }.onSuccess { throw AssertionError("Accepted $bad") }
        }
    }

    @Test fun sudoRetryOnlyForDockerPermissionError() {
        assertEquals(true, needsDockerSudo("permission denied while trying to connect to the Docker daemon"))
        assertEquals(false, needsDockerSudo("docker: command not found"))
    }
}
