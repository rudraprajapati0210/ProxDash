package com.proxdash.data

import com.jcraft.jsch.ChannelExec
import com.jcraft.jsch.HostKey
import com.jcraft.jsch.HostKeyRepository
import com.jcraft.jsch.JSch
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.security.MessageDigest

data class LinuxDisk(val source: String, val mount: String, val size: Long, val used: Long)
data class LinuxDrive(val name: String, val type: String, val size: Long, val model: String?,
    val transport: String?, val rotational: Boolean?)
data class LinuxProcess(val pid: Int, val name: String, val cpu: Double, val memory: Double)
data class LinuxContainer(val id: String, val name: String, val image: String, val status: String,
    val ports: String, val cpu: String? = null, val memory: String? = null) {
    fun webUrl(sshAddress: String): String? {
        val published = Regex(":(\\d+)->\\d+/tcp").findAll(ports)
            .mapNotNull { it.groupValues[1].toIntOrNull() }.distinct().toList()
        val webPorts = setOf(80, 443, 3000, 5000, 8000, 8001, 8080, 8096, 8443, 8920, 9443, 2283)
        val nonWebPorts = setOf(21, 22, 25, 53, 110, 143, 1883, 3306, 5432, 6379, 27017)
        val port = published.firstOrNull { it in webPorts }
            ?: published.firstOrNull { it !in nonWebPorts } ?: return null
        val host = SshTarget.parse(sshAddress).host
        val scheme = if (port in setOf(443, 8443, 9443, 8920)) "https" else "http"
        return "$scheme://$host:$port"
    }
}
data class LinuxNetwork(val name: String, val received: Long, val sent: Long)
fun needsDockerSudo(error: String?): Boolean = error?.contains("permission denied", ignoreCase = true) == true
data class LinuxSample(val hostname: String, val kernel: String, val uptimeSeconds: Long,
    val cpuTotal: Long, val cpuIdle: Long, val memoryTotal: Long, val memoryAvailable: Long,
    val temperatureC: Double?, val disks: List<LinuxDisk>, val processes: List<LinuxProcess>,
    val containers: List<LinuxContainer>, val dockerError: String? = null,
    val cpuModel: String? = null, val cpuCores: Int? = null, val load: String? = null,
    val swapTotal: Long = 0, val swapFree: Long = 0,
    val network: List<LinuxNetwork> = emptyList(), val drives: List<LinuxDrive> = emptyList()) {
    fun cpuPercent(previous: LinuxSample?): Double? {
        if (previous == null) return null
        val total = cpuTotal - previous.cpuTotal
        val idle = cpuIdle - previous.cpuIdle
        return if (total > 0 && idle >= 0 && idle <= total) (100.0 * (total - idle) / total) else null
    }
    fun networkRates(previous: LinuxSample?, seconds: Double): List<Pair<String, Pair<Double, Double>>> {
        if (previous == null || seconds <= 0) return emptyList()
        val before = previous.network.associateBy { it.name }
        return network.mapNotNull { now ->
            val old = before[now.name] ?: return@mapNotNull null
            val rx = now.received - old.received
            val tx = now.sent - old.sent
            if (rx < 0 || tx < 0) null else now.name to (rx / seconds to tx / seconds)
        }
    }
}

data class SshTarget(val host: String, val port: Int) {
    companion object {
        fun parse(raw: String): SshTarget {
            val value = raw.trim().removePrefix("ssh://")
            require(value.isNotBlank() && !value.contains('/') && !value.contains('@')) { "Enter a host or host:port." }
            val host = value.substringBeforeLast(':')
            val port = if (value.contains(':')) value.substringAfterLast(':').toIntOrNull() else 22
            require(host.isNotBlank() && port != null && port in 1..65535) { "Enter a valid SSH host and port." }
            return SshTarget(host, port)
        }
    }
}

/** Fixed inventory and explicitly confirmed power commands use a pinned SSH host key. */
class LinuxSsh {
    suspend fun inspect(address: String): String = withContext(Dispatchers.IO) {
        val target = SshTarget.parse(address)
        val pin = FingerprintRepository(null)
        val session = JSch().apply { setHostKeyRepository(pin) }.getSession("proxdash-inspect", target.host, target.port)
        session.setConfig("StrictHostKeyChecking", "yes")
        try { session.connect(7000) } catch (_: Exception) { /* Host key rejection happens before auth. */ }
        finally { session.disconnect() }
        pin.seen ?: throw IllegalStateException("Could not read the SSH host key.")
    }

    suspend fun sample(address: String, username: String, password: String, fingerprint: String): LinuxSample =
        withContext(Dispatchers.IO) {
            require(fingerprint.isNotBlank()) { "Inspect and confirm the SSH host key first." }
            val target = SshTarget.parse(address)
            val pin = FingerprintRepository(fingerprint)
            val session = JSch().apply { setHostKeyRepository(pin) }.getSession(username, target.host, target.port)
            session.setPassword(password)
            session.timeout = 15000
            session.setConfig("StrictHostKeyChecking", "yes")
            session.setConfig("PreferredAuthentications", "password")
            try {
                session.connect(7000)
                val channel = session.openChannel("exec") as ChannelExec
                channel.setCommand(INVENTORY)
                channel.inputStream.use { input ->
                    channel.connect(7000)
                    val output = input.bufferedReader().readText()
                    channel.disconnect()
                    val first = LinuxParser.parse(output)
                    if (!needsDockerSudo(first.dockerError)) first
                    else {
                        val retry = session.openChannel("exec") as ChannelExec
                        retry.setCommand(SUDO_DOCKER)
                        retry.inputStream.use { sudoOutput ->
                            retry.connect(7000)
                            retry.outputStream.use { stdin ->
                                stdin.write((password + "\n").toByteArray(Charsets.UTF_8))
                                stdin.flush()
                                val elevated = sudoOutput.bufferedReader().readText()
                                retry.disconnect()
                                LinuxParser.parse(output.substringBefore("@@DOCKER") + elevated)
                            }
                        }
                    }
                }
            } finally { session.disconnect() }
        }

    suspend fun shutdown(address: String, username: String, password: String, fingerprint: String) =
        withContext(Dispatchers.IO) {
            require(fingerprint.isNotBlank()) { "Inspect and confirm the SSH host key first." }
            val target = SshTarget.parse(address)
            val session = JSch().apply { setHostKeyRepository(FingerprintRepository(fingerprint)) }
                .getSession(username, target.host, target.port)
            session.setPassword(password)
            session.timeout = 15000
            session.setConfig("StrictHostKeyChecking", "yes")
            session.setConfig("PreferredAuthentications", "password")
            try {
                session.connect(7000)
                val channel = session.openChannel("exec") as ChannelExec
                channel.setCommand("sudo -S -p '' systemctl poweroff 2>&1")
                channel.inputStream.use { output ->
                    channel.connect(7000)
                    channel.outputStream.use { stdin ->
                        stdin.write((password + "\n").toByteArray(Charsets.UTF_8))
                        stdin.flush()
                        val response = output.bufferedReader().readText()
                        if (channel.exitStatus > 0 || response.contains("password is required", true) ||
                            response.contains("permission denied", true) || response.contains("not in the sudoers", true)) {
                            throw IllegalStateException("Shutdown was rejected. Check sudo permission for systemctl poweroff.")
                        }
                    }
                    channel.disconnect()
                }
            } finally { session.disconnect() }
        }

    private class FingerprintRepository(private val expected: String?) : HostKeyRepository {
        var seen: String? = null
        override fun check(host: String?, key: ByteArray?): Int {
            if (key == null) return HostKeyRepository.NOT_INCLUDED
            seen = "SHA256:" + Base64.encodeToString(MessageDigest.getInstance("SHA-256").digest(key),
                Base64.NO_WRAP or Base64.NO_PADDING)
            return if (expected == seen) HostKeyRepository.OK else HostKeyRepository.NOT_INCLUDED
        }
        override fun add(hostkey: HostKey?, ui: com.jcraft.jsch.UserInfo?) = Unit
        override fun remove(host: String?, type: String?) = Unit
        override fun remove(host: String?, type: String?, key: ByteArray?) = Unit
        override fun getKnownHostsRepositoryID(): String = "ProxDash pinned host key"
        override fun getHostKey(): Array<HostKey> = emptyArray()
        override fun getHostKey(host: String?, type: String?): Array<HostKey> = emptyArray()
    }

    private companion object {
        const val SUDO_DOCKER = "sudo -S -p '' sh -c 'printf \"@@DOCKER\\n\"; " +
            "docker ps --format \"{{json .}}\" 2>&1; printf \"@@STATS\\n\"; " +
            "docker stats --no-stream --format \"{{json .}}\" 2>&1'"
        const val INVENTORY = "LC_ALL=C; printf '@@HOST\\n'; hostname; uname -r; cat /proc/uptime; " +
            "printf '@@CPU\\n'; head -n 1 /proc/stat; " +
            "printf '@@MEM\\n'; grep -E '^(MemTotal|MemAvailable|SwapTotal|SwapFree):' /proc/meminfo; " +
            "printf '@@EXTRA\\n'; grep -m1 '^model name' /proc/cpuinfo; getconf _NPROCESSORS_ONLN; cat /proc/loadavg; " +
            "printf '@@TEMP\\n'; for f in /sys/class/thermal/thermal_zone*/temp; do test -r \"\$f\" && cat \"\$f\"; done; " +
            "printf '@@NET\\n'; cat /proc/net/dev; " +
            "printf '@@DISK\\n'; df -B1 --output=source,size,used,target -x tmpfs -x devtmpfs 2>/dev/null | tail -n +2; " +
            "printf '@@DRIVES\\n'; lsblk -J -b -o NAME,TYPE,SIZE,MODEL,ROTA,TRAN 2>/dev/null; " +
            "printf '@@PROCESS\\n'; ps -eo pid,comm,pcpu,pmem --sort=-pcpu; " +
            "printf '@@DOCKER\\n'; docker ps --format '{{json .}}' 2>&1; " +
            "printf '@@STATS\\n'; docker stats --no-stream --format '{{json .}}' 2>&1"
    }
}

object LinuxParser {
    fun parse(raw: String): LinuxSample {
        val sections = mutableMapOf<String, MutableList<String>>()
        var section = ""
        raw.lineSequence().forEach { line ->
            if (line.startsWith("@@")) section = line.removePrefix("@@")
            else sections.getOrPut(section) { mutableListOf() }.add(line)
        }
        fun lines(name: String) = sections[name].orEmpty()
        val host = lines("HOST")
        val cpu = lines("CPU").firstOrNull().orEmpty().trim().split(Regex("\\s+")).drop(1).mapNotNull { it.toLongOrNull() }
        require(host.size >= 3 && cpu.size >= 5) { "Linux host returned incomplete metrics." }
        fun mem(label: String) = lines("MEM").firstOrNull { it.startsWith(label) }
            ?.substringAfter(':')?.trim()?.substringBefore(' ')?.toLongOrNull()?.times(1024) ?: 0L
        val disks = lines("DISK").mapNotNull { line ->
            val bits = line.trim().split(Regex("\\s+"), limit = 4)
            if (bits.size < 4) null else LinuxDisk(bits[0], bits[3], bits[1].toLongOrNull() ?: 0,
                bits[2].toLongOrNull() ?: 0)
        }
        val processes = lines("PROCESS").drop(1).mapNotNull { line ->
            val bits = line.trim().split(Regex("\\s+"))
            if (bits.size < 4) null else LinuxProcess(bits[0].toIntOrNull() ?: return@mapNotNull null,
                bits[1], bits[2].toDoubleOrNull() ?: 0.0, bits[3].toDoubleOrNull() ?: 0.0)
        }
        val stats = lines("STATS").mapNotNull { line -> runCatching { JSONObject(line) }.getOrNull() }
            .associateBy { it.optString("ID") }
        val containers = lines("DOCKER").mapNotNull { line ->
            val item = runCatching { JSONObject(line) }.getOrNull() ?: return@mapNotNull null
            val id = item.optString("ID")
            val stat = stats[id]
            LinuxContainer(id, item.optString("Names"), item.optString("Image"), item.optString("Status"),
                item.optString("Ports"), stat?.optString("CPUPerc"), stat?.optString("MemUsage"))
        }
        val temps = lines("TEMP").mapNotNull { it.trim().toDoubleOrNull() }
            .map { if (it > 1000) it / 1000 else it }.filter { it in -20.0..130.0 }
        val extra = lines("EXTRA")
        val network = lines("NET").drop(2).mapNotNull { line ->
            val parts = line.trim().split(Regex("\\s+"))
            if (parts.size < 10) null else LinuxNetwork(parts[0].removeSuffix(":"),
                parts[1].toLongOrNull() ?: return@mapNotNull null,
                parts[9].toLongOrNull() ?: return@mapNotNull null)
        }.filter { it.name != "lo" }
        val drives = runCatching { JSONObject(lines("DRIVES").joinToString("")) }.getOrNull()
            ?.optJSONArray("blockdevices")?.let { array ->
                (0 until array.length()).mapNotNull { index ->
                    val item = array.optJSONObject(index) ?: return@mapNotNull null
                    if (item.optString("type") != "disk") return@mapNotNull null
                    LinuxDrive(item.optString("name"), item.optString("type"), item.optLong("size"),
                        item.optString("model").takeIf { it.isNotBlank() && it != "null" },
                        item.optString("tran").takeIf { it.isNotBlank() && it != "null" },
                        if (item.isNull("rota")) null else item.optBoolean("rota"))
                }
            }.orEmpty()
        return LinuxSample(host[0], host[1], host[2].substringBefore(' ').toDoubleOrNull()?.toLong() ?: 0,
            cpu.take(8).sum(), cpu[3] + cpu[4], mem("MemTotal"), mem("MemAvailable"), temps.maxOrNull(),
            disks, processes, containers,
            lines("DOCKER").firstOrNull { !it.startsWith('{') && it.isNotBlank() },
            extra.firstOrNull()?.substringAfter(':')?.trim(), extra.getOrNull(1)?.toIntOrNull(),
            extra.getOrNull(2)?.split(' ')?.take(3)?.joinToString(" "),
            mem("SwapTotal"), mem("SwapFree"), network, drives)
    }
}
