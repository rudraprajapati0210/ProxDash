package com.proxdash.network

import com.proxdash.data.AuthMode
import com.proxdash.data.ServerConfig
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl
import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.http.Field
import retrofit2.http.FieldMap
import retrofit2.http.FormUrlEncoded
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.POST
import retrofit2.http.Url

interface ProxmoxApi {
    @GET
    suspend fun get(
        @Url url: String,
        @Header("Authorization") token: String? = null,
        @Header("Cookie") cookie: String? = null,
    ): Response<ResponseBody>

    @FormUrlEncoded
    @POST
    suspend fun ticket(
        @Url url: String,
        @Field("username") username: String,
        @Field("password") password: String,
    ): Response<ResponseBody>

    @FormUrlEncoded
    @POST
    suspend fun post(
        @Url url: String,
        @FieldMap fields: Map<String, String>,
        @Header("Authorization") token: String? = null,
        @Header("Cookie") cookie: String? = null,
        @Header("CSRFPreventionToken") csrf: String? = null,
    ): Response<ResponseBody>
}

class HttpProblem(val status: Int, val path: String = "", val method: String = "GET") : Exception("HTTP $status")
class ProxmoxReplyProblem(message: String) : Exception(message)

/** Retain one session per selected server endpoint so ticket renewal serves later API calls. */
class ProxmoxSession(
    private val api: ProxmoxApi,
    private val base: HttpUrl,
    private val config: ServerConfig,
    private val secret: String,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private data class Ticket(val value: String, val csrf: String, val renewAtMillis: Long)
    private val lock = Mutex()
    private var currentTicket: Ticket? = null

    suspend fun get(path: String, query: Map<String, String> = emptyMap()): JsonObject {
        val url = EndpointAddress.apiUrl(base, path, query)
        var response = authenticatedGet(url)
        if (config.authMode == AuthMode.PASSWORD && response.code() == 401) {
            response.errorBody()?.close()
            invalidateTicket()
            response = authenticatedGet(url)
        }
        return parseEnvelope(response)
    }

    suspend fun post(path: String, fields: Map<String, String>): JsonObject {
        val url = EndpointAddress.apiUrl(base, path)
        var response = authenticatedPost(url, fields)
        if (config.authMode == AuthMode.PASSWORD && response.code() == 401) {
            response.errorBody()?.close()
            invalidateTicket()
            response = authenticatedPost(url, fields)
        }
        return parseEnvelope(response)
    }

    private suspend fun authenticatedGet(url: String): Response<ResponseBody> = when (config.authMode) {
        AuthMode.TOKEN -> api.get(url, token = tokenHeader())
        AuthMode.PASSWORD -> api.get(url, cookie = "PVEAuthCookie=${ensureTicket().value}")
    }

    private suspend fun authenticatedPost(url: String, fields: Map<String, String>): Response<ResponseBody> =
        when (config.authMode) {
            AuthMode.TOKEN -> api.post(url, fields, token = tokenHeader())
            AuthMode.PASSWORD -> ensureTicket().let { session ->
                api.post(url, fields, cookie = "PVEAuthCookie=${session.value}", csrf = session.csrf)
            }
        }

    private fun tokenHeader(): String = "PVEAPIToken=${config.tokenId.trim()}=$secret"

    private suspend fun ensureTicket(): Ticket = lock.withLock {
        currentTicket?.takeIf { it.renewAtMillis > clock() }?.let { return@withLock it }
        val response = api.ticket(
            EndpointAddress.apiUrl(base, "access/ticket"),
            "${config.username.trim()}@${config.realm.trim()}",
            secret,
        )
        val data = parseEnvelope(response)["data"]?.jsonObject
            ?: throw ProxmoxReplyProblem("Ticket response has no data.")
        val value = data["ticket"]?.jsonPrimitive?.content.orEmpty()
        val csrf = data["CSRFPreventionToken"]?.jsonPrimitive?.content.orEmpty()
        if (value.isBlank() || csrf.isBlank()) throw ProxmoxReplyProblem("Ticket response is incomplete.")
        Ticket(value, csrf, clock() + 105 * 60_000L).also { currentTicket = it }
    }

    private suspend fun invalidateTicket() = lock.withLock { currentTicket = null }

    private fun parseEnvelope(response: Response<ResponseBody>): JsonObject {
        if (!response.isSuccessful) {
            response.errorBody()?.close()
            val request = response.raw().request
            throw HttpProblem(response.code(), request.url.encodedPath.substringAfter("/api2/json/", ""), request.method)
        }
        val body = response.body()?.use { it.string() }
            ?: throw ProxmoxReplyProblem("Proxmox returned an empty response.")
        return try {
            Json.parseToJsonElement(body).jsonObject
        } catch (_: Exception) {
            throw ProxmoxReplyProblem("Proxmox returned unreadable JSON.")
        }
    }

    companion object {
        fun create(client: okhttp3.OkHttpClient, base: HttpUrl, config: ServerConfig, secret: String): ProxmoxSession {
            val api = Retrofit.Builder().baseUrl("https://example.invalid/").client(client).build()
                .create(ProxmoxApi::class.java)
            return ProxmoxSession(api, base, config, secret)
        }
    }
}
