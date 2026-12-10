package com.proxdash.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import com.proxdash.network.TlsPolicy
import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.TimeUnit

data class ServiceStatus(val online: Boolean?, val summary: String, val metrics: List<String> = emptyList())
data class ServiceAction(val id: String, val label: String, val target: String = "", val destructive: Boolean = false)

interface ServiceProvider {
    val id: String
    suspend fun status(config: RegisteredApp): ServiceStatus
    suspend fun actions(config: RegisteredApp): List<ServiceAction>
    suspend fun perform(config: RegisteredApp, action: ServiceAction): Result<Unit>
}

class ServiceHttpException(val code: Int, path: String) : IOException("HTTP $code: $path. Check the app address and API permissions.")

/** All requests use a short-lived connection probe. The secret resolver returns decrypted text only in memory. */
class ServiceProviders(private val secretResolver: (RegisteredApp) -> String?, private val client: OkHttpClient =
    OkHttpClient.Builder().connectTimeout(5, TimeUnit.SECONDS).readTimeout(8, TimeUnit.SECONDS)
        .followRedirects(false).followSslRedirects(false).build(),
    private val pinnedClient: (RegisteredApp, String) -> OkHttpClient = { app, requestUrl ->
        val remote = app.remoteAddress.takeIf { it.isNotBlank() && requestUrl.startsWith(it) }
        val fingerprint = if (remote != null) app.remoteFingerprint else app.localFingerprint
        if (fingerprint.isBlank()) client else TlsPolicy.client(
            ServerConfig(tlsMode = TlsMode.PINNED, localFingerprint = fingerprint), EndpointKind.LOCAL)
    }) {
    fun forPreset(preset: AppPreset, address: String): ServiceProvider = when (preset) {
        AppPreset.CRAFTY -> Crafty(address)
        AppPreset.JELLYFIN -> Jellyfin(address)
        AppPreset.IMMICH -> Immich(address)
        AppPreset.NAVIDROME -> Navidrome(address)
        AppPreset.WEB -> Web(address)
    }

    suspend fun probe(app: RegisteredApp, mode: AddressMode): Pair<ServiceStatus, String> {
        val candidates = app.candidates(mode)
        require(candidates.isNotEmpty()) { "Enter an address for the selected mode." }
        var lastFailure: IOException? = null
        candidates.forEachIndexed { index, address ->
            try { return forPreset(app.preset, address).status(app) to address }
            catch (failure: IOException) {
                if (failure !is UnknownHostException && failure !is ConnectException &&
                    failure !is SocketTimeoutException && failure !is NoRouteToHostException ||
                    index == candidates.lastIndex) throw failure
                lastFailure = failure
            }
        }
        throw lastFailure ?: IOException("Service unavailable")
    }

    private fun url(address: String, path: String): HttpUrl {
        val base = address.toHttpUrlOrNull() ?: throw IllegalArgumentException("Enter a valid app address.")
        require(base.scheme in listOf("http", "https") && base.username.isEmpty() && base.password.isEmpty())
        return base.newBuilder().addPathSegments(path.trimStart('/')).build()
    }

    private suspend fun request(app: RegisteredApp, request: Request): String = withContext(Dispatchers.IO) {
        pinnedClient(app, request.url.toString()).newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw ServiceHttpException(response.code, request.url.encodedPath)
            response.body?.string() ?: ""
        }
    }

    private fun auth(app: RegisteredApp, url: HttpUrl, header: String, prefix: String = ""): Request.Builder =
        Request.Builder().url(url).apply {
            val secret = secretResolver(app)
            if (!secret.isNullOrBlank()) header(header, prefix + secret)
        }

    private inner class Web(private val address: String) : ServiceProvider {
        override val id = "web"
        override suspend fun status(config: RegisteredApp): ServiceStatus {
            if (!config.healthCheck) return ServiceStatus(null, "Web link · health check off")
            request(config, Request.Builder().url(url(address, "")).get().build())
            return ServiceStatus(true, "Reachable")
        }
        override suspend fun actions(config: RegisteredApp) = emptyList<ServiceAction>()
        override suspend fun perform(config: RegisteredApp, action: ServiceAction) = Result.failure<Unit>(UnsupportedOperationException("No API actions"))
    }

    private inner class Crafty(private val address: String) : ServiceProvider {
        override val id = "crafty"
        private suspend fun servers(app: RegisteredApp) = JSONObject(request(app, auth(app, url(address, "api/v2/servers"), "Authorization", "Bearer ").get().build())).getJSONArray("data")
        override suspend fun status(config: RegisteredApp): ServiceStatus {
            val list = servers(config)
            val details = (0 until list.length()).mapNotNull { index ->
                val server = list.getJSONObject(index)
                val serverId = server.optString("server_id").takeIf { it.matches(Regex("[A-Za-z0-9-]{1,64}")) } ?: return@mapNotNull null
                val stats = JSONObject(request(config, auth(config, url(address, "api/v2/servers/$serverId/stats"), "Authorization", "Bearer ").get().build()))
                val name = server.optString("server_name", serverId)
                "$name: ${if (stats.optBoolean("running")) "running" else "stopped"}" +
                    if (stats.has("online") && stats.has("max")) " · ${stats.optInt("online")}/${stats.optInt("max")} players" else ""
            }
            return ServiceStatus(true, "${list.length()} Minecraft servers", details)
        }
        override suspend fun actions(config: RegisteredApp): List<ServiceAction> {
            val list = servers(config)
            return (0 until list.length()).flatMap { index ->
                val item = list.getJSONObject(index)
                val serverId = item.optString("server_id")
                val name = item.optString("server_name", serverId)
                if (serverId.isBlank()) emptyList() else listOf("start_server", "stop_server", "restart_server", "kill_server").map { action ->
                    ServiceAction(action, "${action.removeSuffix("_server").replaceFirstChar { it.uppercase() }} $name", serverId,
                        destructive = action != "start_server")
                }
            }
        }
        override suspend fun perform(config: RegisteredApp, action: ServiceAction): Result<Unit> = runCatching {
            require(action.id in setOf("start_server", "stop_server", "restart_server", "kill_server"))
            require(action.target.matches(Regex("[A-Za-z0-9-]{1,64}")))
            request(config, auth(config, url(address, "api/v2/servers/${action.target}/action/${action.id}"), "Authorization", "Bearer ")
                .post(ByteArray(0).toRequestBody()).build())
            Unit
        }
    }

    private inner class Jellyfin(private val address: String) : ServiceProvider {
        override val id = "jellyfin"
        private fun call(app: RegisteredApp, path: String): Request {
            val token = secretResolver(app) ?: throw IllegalArgumentException("Enter a Jellyfin API key.")
            require(!token.contains('"') && !token.contains('\n')) { "Invalid API key." }
            return Request.Builder().url(url(address, path))
                .header("Authorization", "MediaBrowser Client=\"ProxDash\", Device=\"Android\", DeviceId=\"ProxDash\", Version=\"0.1\", Token=\"$token\"")
                .get().build()
        }
        override suspend fun status(config: RegisteredApp): ServiceStatus {
            val info = JSONObject(request(config, call(config, "System/Info")))
            val sessions = org.json.JSONArray(request(config, call(config, "Sessions")))
            val counts = JSONObject(request(config, call(config, "Items/Counts")))
            val now = (0 until sessions.length()).count { sessions.getJSONObject(it).optJSONObject("NowPlayingItem") != null }
            val metrics = mutableListOf("${sessions.length()} active sessions", "$now now playing")
            if (counts.has("MovieCount")) metrics += "${counts.getInt("MovieCount")} movies"
            if (counts.has("SeriesCount")) metrics += "${counts.getInt("SeriesCount")} series"
            return ServiceStatus(true, info.optString("ServerName", "Jellyfin"), metrics)
        }
        override suspend fun actions(config: RegisteredApp) = emptyList<ServiceAction>()
        override suspend fun perform(config: RegisteredApp, action: ServiceAction) = Result.failure<Unit>(UnsupportedOperationException("No API actions"))
    }

    private inner class Immich(private val address: String) : ServiceProvider {
        override val id = "immich"
        private fun call(app: RegisteredApp, path: String) = auth(app, url(address, "api/$path"), "x-api-key").get().build()
        override suspend fun status(config: RegisteredApp): ServiceStatus {
            val version = JSONObject(request(config, call(config, "server/version")))
            val stats = JSONObject(request(config, call(config, "server/statistics")))
            val versionText = listOf("major", "minor", "patch").joinToString(".") { key -> version.optString(key, "?") }
            val metrics = mutableListOf<String>()
            if (stats.has("photos")) metrics += "${stats.getLong("photos")} photos"
            if (stats.has("videos")) metrics += "${stats.getLong("videos")} videos"
            if (stats.has("usage")) metrics += "${stats.getLong("usage")} bytes used"
            return ServiceStatus(true, "Immich $versionText", metrics)
        }
        override suspend fun actions(config: RegisteredApp) = emptyList<ServiceAction>()
        override suspend fun perform(config: RegisteredApp, action: ServiceAction) = Result.failure<Unit>(UnsupportedOperationException("No API actions"))
    }

    private inner class Navidrome(private val address: String) : ServiceProvider {
        override val id = "navidrome"
        private suspend fun call(app: RegisteredApp, endpoint: String): JSONObject {
            val password = secretResolver(app) ?: throw IllegalArgumentException("Enter a Navidrome password.")
            val saltBytes = ByteArray(12).also(SecureRandom()::nextBytes)
            val salt = saltBytes.joinToString("") { "%02x".format(it) }
            val token = MessageDigest.getInstance("MD5").digest((password + salt).toByteArray()).joinToString("") { "%02x".format(it) }
            val body = FormBody.Builder().add("u", app.username).add("t", token).add("s", salt)
                .add("v", "1.16.1").add("c", "ProxDash").add("f", "json").build()
            val response = JSONObject(request(app, Request.Builder().url(url(address, "rest/$endpoint")).post(body).build()))
                .getJSONObject("subsonic-response")
            if (response.optString("status") != "ok") throw IOException(response.optJSONObject("error")?.optString("message") ?: "Navidrome API error")
            return response
        }
        override suspend fun status(config: RegisteredApp): ServiceStatus {
            val ping = call(config, "ping")
            val scan = call(config, "getScanStatus").optJSONObject("scanStatus")
            return ServiceStatus(true, "Navidrome ${ping.optString("serverVersion")}",
                listOf("Scanning: ${scan?.optBoolean("scanning") ?: false}"))
        }
        override suspend fun actions(config: RegisteredApp) = listOf(ServiceAction("startScan", "Scan library"))
        override suspend fun perform(config: RegisteredApp, action: ServiceAction): Result<Unit> = runCatching {
            require(action.id == "startScan")
            call(config, "startScan")
            Unit
        }
    }
}
