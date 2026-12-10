package com.proxdash.network

import com.proxdash.data.AddressMode
import com.proxdash.data.AuthMode
import com.proxdash.data.EndpointKind
import com.proxdash.data.ServerConfig
import com.proxdash.data.TlsMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

enum class ConnectionProblem { INPUT, DNS, TIMEOUT, TLS, UNREACHABLE, UNAUTHORIZED, FORBIDDEN, RESPONSE, UNKNOWN }

sealed interface ConnectionTestResult {
    data class Success(val endpoint: EndpointKind, val node: String, val address: String) : ConnectionTestResult
    data class Failure(val kind: ConnectionProblem, val message: String) : ConnectionTestResult
}

class ConnectionTester(
    private val secretProvider: suspend (ServerConfig) -> String?,
    private val activeRecorder: suspend (EndpointKind) -> Unit,
    private val clientFactory: (ServerConfig, EndpointKind) -> okhttp3.OkHttpClient = TlsPolicy::client,
) {
    suspend fun test(config: ServerConfig, suppliedSecret: String?): ConnectionTestResult = withContext(Dispatchers.IO) {
        val inputError = validate(config)
        if (inputError != null) return@withContext ConnectionTestResult.Failure(ConnectionProblem.INPUT, inputError)
        val secret = suppliedSecret?.takeIf { it.isNotBlank() } ?: secretProvider(config)
        if (secret.isNullOrBlank()) return@withContext ConnectionTestResult.Failure(
            ConnectionProblem.INPUT, "Enter the API token secret or password.",
        )
        val candidates = EndpointAddress.candidates(config)
        var lastFailure: ConnectionTestResult.Failure? = null
        for ((kind, address) in candidates) {
            val fingerprint = if (kind == EndpointKind.LOCAL) config.localFingerprint else config.remoteFingerprint
            if (config.tlsMode == TlsMode.PINNED && fingerprint.isBlank()) {
                return@withContext ConnectionTestResult.Failure(
                    ConnectionProblem.TLS, "Inspect and confirm the ${kind.name.lowercase()} certificate first.",
                )
            }
            try {
                val session = ProxmoxSession.create(clientFactory(config, kind), address, config, secret)
                val data = session.get("nodes")["data"]?.jsonArray
                    ?: throw ProxmoxReplyProblem("Proxmox returned no node list.")
                val nodeNames = data.mapNotNull { it.jsonObject["node"]?.jsonPrimitive?.content }
                if (nodeNames.isEmpty()) throw ProxmoxReplyProblem("Proxmox returned no nodes.")
                val node = config.nodeName.takeIf { it.isNotBlank() } ?: nodeNames.first()
                activeRecorder(kind)
                return@withContext ConnectionTestResult.Success(kind, node, address.host)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                val mapped = mapFailure(failure)
                lastFailure = mapped
                val transport = mapped.kind in setOf(ConnectionProblem.DNS, ConnectionProblem.TIMEOUT, ConnectionProblem.UNREACHABLE)
                if (config.addressMode != AddressMode.AUTOMATIC || kind == EndpointKind.REMOTE || !transport) {
                    return@withContext mapped
                }
            }
        }
        lastFailure ?: ConnectionTestResult.Failure(ConnectionProblem.INPUT, "Enter an address to test.")
    }

    suspend fun inspect(address: String): Result<String> {
        val parsed = EndpointAddress.parse(address)
            ?: return Result.failure(IllegalArgumentException("Enter a valid HTTPS host or address."))
        return try { Result.success(TlsPolicy.inspect(parsed)) }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) { Result.failure(failure) }
    }

    private fun validate(config: ServerConfig): String? {
        if (config.displayName.isBlank()) return "Enter a display name."
        if (EndpointAddress.parse(config.localAddress) == null) return "Enter a valid local HTTPS address."
        if (config.remoteAddress.isNotBlank() && EndpointAddress.parse(config.remoteAddress) == null) {
            return "Enter a valid remote HTTPS address."
        }
        if (config.addressMode == AddressMode.REMOTE && config.remoteAddress.isBlank()) return "Enter a remote address."
        return when (config.authMode) {
            AuthMode.TOKEN -> if (!Regex("^[^@!\\s]+@[^@!\\s]+![^@!\\s]+$").matches(config.tokenId.trim())) {
                "Use a token ID like user@realm!tokenid."
            } else null
            AuthMode.PASSWORD -> if (config.username.isBlank() || config.realm.isBlank()) {
                "Enter the username and realm."
            } else null
        }
    }

    companion object {
        fun mapFailure(failure: Throwable): ConnectionTestResult.Failure = when (failure) {
            is UnknownHostException -> ConnectionTestResult.Failure(ConnectionProblem.DNS, "Address not found. Check the hostname or VPN.")
            is SocketTimeoutException -> ConnectionTestResult.Failure(ConnectionProblem.TIMEOUT, "Connection timed out. Check the address and network.")
            is SSLException -> ConnectionTestResult.Failure(ConnectionProblem.TLS, "TLS verification failed. Inspect the certificate or trust settings.")
            is ConnectException, is NoRouteToHostException -> ConnectionTestResult.Failure(ConnectionProblem.UNREACHABLE, "Server unreachable. Check Proxmox and the network.")
            is HttpProblem -> when (failure.status) {
                401 -> ConnectionTestResult.Failure(ConnectionProblem.UNAUTHORIZED, "Authentication failed (401). Check the credential.")
                403 -> ConnectionTestResult.Failure(ConnectionProblem.FORBIDDEN, forbiddenMessage(failure))
                else -> ConnectionTestResult.Failure(ConnectionProblem.RESPONSE, "Proxmox returned HTTP ${failure.status}.")
            }
            is ProxmoxReplyProblem -> ConnectionTestResult.Failure(ConnectionProblem.RESPONSE, failure.message.orEmpty())
            is IllegalArgumentException -> ConnectionTestResult.Failure(ConnectionProblem.INPUT, failure.message.orEmpty())
            else -> ConnectionTestResult.Failure(ConnectionProblem.UNKNOWN, "Connection failed. Check the server and try again.")
        }

        private fun forbiddenMessage(failure: HttpProblem): String {
            val path = failure.path.trim('/')
            val parts = path.split('/')
            val node = parts.getOrNull(1).orEmpty()
            val guestId = parts.getOrNull(3).orEmpty()
            val permission = when {
                parts.firstOrNull() == "nodes" && parts.size >= 4 && parts[2] in setOf("qemu", "lxc") ->
                    if (failure.method == "POST") "VM.PowerMgmt on /vms/$guestId" else "VM.Audit on /vms/$guestId"
                parts.firstOrNull() == "nodes" && parts.getOrNull(2) == "status" && failure.method == "POST" ->
                    "Sys.PowerMgmt on /nodes/$node"
                parts.firstOrNull() == "nodes" -> "Sys.Audit on /nodes/${node.ifBlank { "<node>" }} (or inherited from /)"
                path == "cluster/resources" -> "Sys.Audit on /nodes/<node> and VM.Audit on /vms/<vmid> for the resources you need"
                else -> "the required ACL on this API path"
            }
            val location = if (path.isBlank()) "the request" else "/$path"
            return "Permission denied (403) for $location. Check $permission. For API tokens, also check Privilege Separation: a separated token needs its own ACL as well as the user's permissions."
        }
    }
}
