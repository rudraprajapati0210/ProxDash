package com.proxdash.data

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonArray

data class GuestFilesystem(val mountpoint: String, val usedBytes: Long?, val totalBytes: Long?)
data class GuestAgentInfo(val os: String?, val addresses: List<String>, val filesystems: List<GuestFilesystem>)

data class GuestDetail(
    val status: String?,
    val lock: String?,
    val cpuFraction: Double?,
    val memory: Usage,
    val uptimeSeconds: Long?,
    val cores: Int?,
    val osType: String?,
    val snapshots: List<String>?,
    val tasks: List<TaskSnapshot>? = null,
    val agent: GuestAgentInfo? = null,
)

data class GuestDetailState(val guestKey: String? = null, val detail: GuestDetail? = null, val loading: Boolean = false, val error: String? = null)

object GuestDetailParser {
    fun parse(currentReply: JsonObject, configReply: JsonObject?, snapshotsReply: JsonObject?,
              tasksReply: JsonObject? = null, agentNetwork: JsonObject? = null,
              agentOs: JsonObject? = null, agentFs: JsonObject? = null): GuestDetail {
        val current = currentReply["data"] as? JsonObject
            ?: throw IllegalArgumentException("Proxmox returned no guest status.")
        val config = configReply?.get("data") as? JsonObject
        val snapshots = (snapshotsReply?.get("data") as? kotlinx.serialization.json.JsonArray)
            ?.mapNotNull { (it as? JsonObject)?.text("name") }
            ?.filter { it != "current" }
        return GuestDetail(
            status = current.text("status"),
            lock = current.text("lock") ?: config?.text("lock"),
            cpuFraction = current.double("cpu")?.takeIf { it.isFinite() && it >= 0 },
            memory = Usage(current.long("mem")?.takeIf { it >= 0 }, current.long("maxmem")?.takeIf { it > 0 }),
            uptimeSeconds = current.long("uptime")?.takeIf { it >= 0 },
            cores = config?.long("cores")?.toInt(),
            osType = config?.text("ostype"),
            snapshots = snapshots,
            tasks = tasksReply?.let { LiveSnapshotParser.tasks(it) },
            agent = agentInfo(agentNetwork, agentOs, agentFs),
        )
    }

    private fun agentInfo(network: JsonObject?, os: JsonObject?, fs: JsonObject?): GuestAgentInfo? {
        val interfaces = (network?.get("data") as? JsonObject)?.get("result") as? kotlinx.serialization.json.JsonArray
        val osResult = (os?.get("data") as? JsonObject)?.get("result") as? JsonObject
        val filesystems = (fs?.get("data") as? JsonObject)?.get("result") as? kotlinx.serialization.json.JsonArray
        if (interfaces == null && osResult == null && filesystems == null) return null
        val addresses = interfaces?.flatMap { item ->
            val entry = item as? JsonObject ?: return@flatMap emptyList()
            (entry["ip-addresses"] as? kotlinx.serialization.json.JsonArray)?.mapNotNull { ip ->
                (ip as? JsonObject)?.text("ip-address")?.takeUnless { it == "127.0.0.1" || it == "::1" }
            } ?: emptyList()
        }?.distinct() ?: emptyList()
        val parsedFs = filesystems?.mapNotNull { item ->
            val entry = item as? JsonObject ?: return@mapNotNull null
            val mount = entry.text("mountpoint") ?: return@mapNotNull null
            GuestFilesystem(mount, entry.long("used-bytes"), entry.long("total-bytes"))
        } ?: emptyList()
        return GuestAgentInfo(osResult?.text("pretty-name") ?: osResult?.text("name"), addresses, parsedFs)
    }

    private fun JsonObject.text(key: String): String? = (this[key] as? JsonPrimitive)?.content
    private fun JsonObject.long(key: String): Long? = text(key)?.toLongOrNull()
    private fun JsonObject.double(key: String): Double? = text(key)?.toDoubleOrNull()
}
