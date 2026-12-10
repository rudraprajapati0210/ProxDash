package com.proxdash.network

import com.proxdash.data.AddressMode
import com.proxdash.data.EndpointKind
import com.proxdash.data.ServerConfig
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

object EndpointAddress {
    fun parse(input: String): HttpUrl? {
        val raw = input.trim()
        if (raw.isEmpty()) return null
        val suppliedScheme = raw.contains("://")
        val url = (if (suppliedScheme) raw else "https://$raw").toHttpUrlOrNull() ?: return null
        if (url.scheme != "https" || url.username.isNotEmpty() || url.password.isNotEmpty()) return null
        if (url.encodedPath != "/" || url.query != null || url.fragment != null) return null
        return if (!suppliedScheme && url.port == 443 && !hasExplicitPort(raw)) {
            url.newBuilder().port(8006).build()
        } else url
    }

    fun candidates(config: ServerConfig): List<Pair<EndpointKind, HttpUrl>> {
        val local = parse(config.localAddress)?.let { EndpointKind.LOCAL to it }
        val remote = parse(config.remoteAddress)?.let { EndpointKind.REMOTE to it }
        return when (config.addressMode) {
            AddressMode.AUTOMATIC -> listOfNotNull(local, remote)
            AddressMode.LOCAL -> listOfNotNull(local)
            AddressMode.REMOTE -> listOfNotNull(remote)
        }
    }

    fun apiUrl(base: HttpUrl, path: String, query: Map<String, String> = emptyMap()): String =
        base.newBuilder().addPathSegments("api2/json/$path").apply {
            query.forEach { (key, value) -> addQueryParameter(key, value) }
        }.build().toString()

    private fun hasExplicitPort(raw: String): Boolean {
        val authority = raw.substringBefore('/')
        return if (authority.startsWith('[')) authority.substringAfter(']', "").startsWith(':')
        else authority.count { it == ':' } == 1
    }
}
