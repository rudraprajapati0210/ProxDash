package com.proxdash.data

import com.proxdash.network.ProxmoxReplyProblem
import com.proxdash.network.ProxmoxSession
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

enum class PowerAction(val label: String, val command: String, val destructive: Boolean) {
    START("Start", "start", false),
    SHUTDOWN("Shutdown", "shutdown", true),
    REBOOT("Reboot", "reboot", true),
    STOP("Stop (force)", "stop", true),
    RESET("Reset", "reset", true),
}

data class PowerTarget(val node: String, val guestType: String? = null, val vmid: Int? = null) {
    val isHost: Boolean get() = guestType == null
}

data class PowerProgress(val action: PowerAction, val target: PowerTarget, val upid: String?, val state: String, val error: String? = null)

interface PowerProvider {
    suspend fun run(target: PowerTarget, action: PowerAction, onProgress: (PowerProgress) -> Unit)
}

/** POST returns a UPID; completion is read from the task endpoint, never assumed from the POST. */
class ProxmoxPowerProvider(private val session: ProxmoxSession, private val pollDelay: suspend () -> Unit = { delay(1_000) }) : PowerProvider {
    override suspend fun run(target: PowerTarget, action: PowerAction, onProgress: (PowerProgress) -> Unit) {
        require(!target.isHost || action in setOf(PowerAction.SHUTDOWN, PowerAction.REBOOT))
        val path = if (target.isHost) "nodes/${target.node}/status"
            else "nodes/${target.node}/${target.guestType}/${target.vmid}/status/${action.command}"
        val response = session.post(path, if (target.isHost) mapOf("command" to action.command) else emptyMap())
        val upid = (response["data"] as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() }
            ?: throw ProxmoxReplyProblem("Power action returned no task UPID.")
        onProgress(PowerProgress(action, target, upid, "Running"))
        repeat(120) {
            pollDelay()
            val data = session.get("nodes/${target.node}/tasks/$upid/status")["data"] as? JsonObject
                ?: throw ProxmoxReplyProblem("Task status is unavailable.")
            val status = (data["status"] as? JsonPrimitive)?.content
            if (status == "stopped") {
                val exit = (data["exitstatus"] as? JsonPrimitive)?.content
                onProgress(PowerProgress(action, target, upid, if (exit == "OK") "Complete" else "Failed", if (exit == "OK") null else exit ?: "Task failed"))
                return
            }
        }
        onProgress(PowerProgress(action, target, upid, "Still running", "Task status check timed out."))
    }
}
