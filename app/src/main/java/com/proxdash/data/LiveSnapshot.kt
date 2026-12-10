package com.proxdash.data

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

data class Usage(val used: Long?, val total: Long?)

data class StorageSnapshot(val name: String, val type: String?, val content: String?, val active: Boolean?, val usage: Usage)
data class TaskSnapshot(val upid: String, val type: String?, val id: String?, val status: String?, val startSeconds: Long?)
data class DiskSnapshot(val name: String, val model: String?, val size: Long?, val health: String?, val wearout: Int?)
data class ClusterSnapshot(val name: String?, val quorate: Boolean?, val onlineNodes: Int?, val totalNodes: Int?)

data class HostSnapshot(
    val cpuFraction: Double?,
    val memory: Usage,
    val rootDisk: Usage,
    val uptimeSeconds: Long?,
    val swap: Usage,
    val loadAverage: List<Double?>,
    val pveVersion: String?,
    val kernelVersion: String?,
    val cpuModel: String?,
    val cpuThreads: Int?,
)

data class GuestSnapshot(
    val vmid: Int,
    val name: String,
    val type: String,
    val status: String,
    val node: String?,
    val cpuFraction: Double?,
    val allocatedCores: Int?,
    val memory: Usage,
    val uptimeSeconds: Long?,
    val networkInBytes: Long?,
    val networkOutBytes: Long?,
    val diskReadBytes: Long?,
    val diskWriteBytes: Long?,
    val networkInBytesPerSecond: Double? = null,
    val networkOutBytesPerSecond: Double? = null,
    val diskReadBytesPerSecond: Double? = null,
    val diskWriteBytesPerSecond: Double? = null,
    val tags: List<String> = emptyList(),
)

data class LiveSnapshot(
    val host: HostSnapshot,
    val guests: List<GuestSnapshot>,
    val endpoint: EndpointKind,
    val updatedAtMillis: Long,
    val storage: List<StorageSnapshot>? = null,
    val tasks: List<TaskSnapshot>? = null,
    val storageUpdatedAtMillis: Long? = null,
    val tasksUpdatedAtMillis: Long? = null,
    val hostRrd: RrdPoint? = null,
    val disks: List<DiskSnapshot>? = null,
    val cluster: ClusterSnapshot? = null,
) {
    val runningGuests: Int get() = guests.count { it.status == "running" }
    val stoppedGuests: Int get() = guests.count { it.status == "stopped" }
}

/** Missing API fields stay null; a blank, unreadable or incomplete reply never becomes a zero. */
object LiveSnapshotParser {
    fun disks(reply: JsonObject): List<DiskSnapshot> = reply["data"]?.jsonArray?.mapNotNull { item ->
        val entry = item as? JsonObject ?: return@mapNotNull null
        val name = entry.string("devpath") ?: entry.string("name") ?: return@mapNotNull null
        DiskSnapshot(name, entry.string("model"), entry.long("size"), entry.string("health"),
            entry.long("wearout")?.toInt())
    } ?: throw IllegalArgumentException("Proxmox returned no disk list.")

    fun cluster(reply: JsonObject): ClusterSnapshot {
        val entries = reply["data"]?.jsonArray?.mapNotNull { it as? JsonObject }
            ?: throw IllegalArgumentException("Proxmox returned no cluster status.")
        val cluster = entries.firstOrNull { it.string("type") == "cluster" }
        val nodes = entries.filter { it.string("type") == "node" }
        return ClusterSnapshot(cluster?.string("name"), cluster?.long("quorate")?.let { it != 0L },
            nodes.count { it.long("online") == 1L }.takeIf { nodes.isNotEmpty() },
            nodes.size.takeIf { nodes.isNotEmpty() })
    }

    fun storage(reply: JsonObject): List<StorageSnapshot> = reply["data"]?.jsonArray?.mapNotNull { item ->
        val entry = item as? JsonObject ?: return@mapNotNull null
        val name = entry.string("storage") ?: return@mapNotNull null
        StorageSnapshot(name, entry.string("type"), entry.string("content"),
            entry.long("active")?.let { it != 0L },
            Usage(entry.long("used")?.takeIf { it >= 0 }, entry.long("total")?.takeIf { it > 0 }))
    } ?: throw IllegalArgumentException("Proxmox returned no storage list.")

    fun tasks(reply: JsonObject): List<TaskSnapshot> = reply["data"]?.jsonArray?.mapNotNull { item ->
        val entry = item as? JsonObject ?: return@mapNotNull null
        val upid = entry.string("upid") ?: return@mapNotNull null
        TaskSnapshot(upid, entry.string("type"), entry.string("id"), entry.string("status"), entry.long("starttime"))
    }?.take(8) ?: throw IllegalArgumentException("Proxmox returned no task list.")

    fun parse(hostReply: JsonObject, resourcesReply: JsonObject, endpoint: EndpointKind, now: Long): LiveSnapshot {
        val host = hostReply["data"]?.jsonObject
            ?: throw IllegalArgumentException("Proxmox returned no node status.")
        val resources = resourcesReply["data"]?.jsonArray
            ?: throw IllegalArgumentException("Proxmox returned no resources.")
        return LiveSnapshot(
            host = HostSnapshot(
                cpuFraction = host.number("cpu")?.takeIf { it.isFinite() && it >= 0.0 },
                memory = host.usage("memory"),
                rootDisk = host.usage("rootfs"),
                uptimeSeconds = host.long("uptime")?.takeIf { it >= 0 },
                swap = host.usage("swap"),
                loadAverage = (host["loadavg"] as? kotlinx.serialization.json.JsonArray)
                    ?.map { (it as? JsonPrimitive)?.content?.toDoubleOrNull() } ?: emptyList(),
                pveVersion = host.string("pveversion"),
                kernelVersion = host.string("kversion"),
                cpuModel = (host["cpuinfo"] as? JsonObject)?.string("model"),
                cpuThreads = (host["cpuinfo"] as? JsonObject)?.long("cpus")?.toInt(),
            ),
            guests = resources.mapNotNull { item ->
                val entry = item as? JsonObject ?: return@mapNotNull null
                val type = entry.string("type") ?: return@mapNotNull null
                if (type != "qemu" && type != "lxc") return@mapNotNull null
                val id = entry.long("vmid")?.toInt() ?: return@mapNotNull null
                GuestSnapshot(
                    vmid = id,
                    name = entry.string("name")?.takeIf { it.isNotBlank() } ?: "VM $id",
                    type = type,
                    status = entry.string("status") ?: "unknown",
                    node = entry.string("node"),
                    cpuFraction = entry.number("cpu")?.takeIf { it.isFinite() && it >= 0 },
                    allocatedCores = entry.long("maxcpu")?.toInt()?.takeIf { it > 0 },
                    memory = Usage(entry.long("mem")?.takeIf { it >= 0 }, entry.long("maxmem")?.takeIf { it > 0 }),
                    uptimeSeconds = entry.long("uptime")?.takeIf { it >= 0 },
                    networkInBytes = entry.long("netin")?.takeIf { it >= 0 },
                    networkOutBytes = entry.long("netout")?.takeIf { it >= 0 },
                    diskReadBytes = entry.long("diskread")?.takeIf { it >= 0 },
                    diskWriteBytes = entry.long("diskwrite")?.takeIf { it >= 0 },
                    tags = entry.string("tags")?.split(';')?.map { it.trim() }?.filter { it.isNotEmpty() } ?: emptyList(),
                )
            },
            endpoint = endpoint,
            updatedAtMillis = now,
        )
    }

    private fun JsonObject.usage(key: String): Usage {
        val value = this[key] as? JsonObject ?: return Usage(null, null)
        return Usage(value.long("used")?.takeIf { it >= 0 }, value.long("total")?.takeIf { it > 0 })
    }

    private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.content
    private fun JsonObject.number(key: String): Double? = (this[key] as? JsonPrimitive)?.content?.toDoubleOrNull()
    private fun JsonObject.long(key: String): Long? = (this[key] as? JsonPrimitive)?.content?.toLongOrNull()
}

object GuestRateCalculator {
    fun addRates(current: LiveSnapshot, previous: LiveSnapshot?, elapsedMillis: Long): LiveSnapshot {
        if (previous == null || previous.endpoint != current.endpoint || elapsedMillis <= 0) return current
        val old = previous.guests.associateBy { it.type to it.vmid }
        return current.copy(guests = current.guests.map { guest ->
            val before = old[guest.type to guest.vmid]
            if (before == null || guest.status != "running" || before.status != "running" ||
                (guest.uptimeSeconds != null && before.uptimeSeconds != null && guest.uptimeSeconds < before.uptimeSeconds)) {
                guest
            } else guest.copy(
                networkInBytesPerSecond = rate(guest.networkInBytes, before.networkInBytes, elapsedMillis),
                networkOutBytesPerSecond = rate(guest.networkOutBytes, before.networkOutBytes, elapsedMillis),
                diskReadBytesPerSecond = rate(guest.diskReadBytes, before.diskReadBytes, elapsedMillis),
                diskWriteBytesPerSecond = rate(guest.diskWriteBytes, before.diskWriteBytes, elapsedMillis),
            )
        })
    }

    fun rate(current: Long?, previous: Long?, elapsedMillis: Long): Double? {
        if (current == null || previous == null || current < previous || elapsedMillis <= 0) return null
        return (current - previous).toDouble() / (elapsedMillis / 1000.0)
    }
}
