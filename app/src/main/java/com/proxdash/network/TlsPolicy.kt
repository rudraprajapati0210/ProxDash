package com.proxdash.network

import com.proxdash.data.EndpointKind
import com.proxdash.data.ServerConfig
import com.proxdash.data.TlsMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import java.net.InetSocketAddress
import java.net.Socket
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.X509TrustManager

object TlsPolicy {
    fun fingerprint(certificate: X509Certificate): String =
        MessageDigest.getInstance("SHA-256").digest(certificate.encoded)
            .joinToString(":") { "%02X".format(it) }

    fun normalizedFingerprint(value: String): String = value.filter { it.isLetterOrDigit() }.uppercase()

    fun client(config: ServerConfig, kind: EndpointKind): OkHttpClient {
        val builder = OkHttpClient.Builder()
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .callTimeout(10, TimeUnit.SECONDS)
            .retryOnConnectionFailure(false)
            .followRedirects(false)
        when (config.tlsMode) {
            TlsMode.SYSTEM -> Unit
            TlsMode.PINNED -> {
                val expected = normalizedFingerprint(
                    if (kind == EndpointKind.LOCAL) config.localFingerprint else config.remoteFingerprint,
                )
                require(expected.length == 64 && expected.all { it in "0123456789ABCDEF" }) {
                    "Inspect and confirm this address's certificate first."
                }
                val manager = trustManager { chain ->
                    if (chain.isEmpty() || normalizedFingerprint(fingerprint(chain[0])) != expected) {
                        throw CertificateException("Certificate fingerprint changed.")
                    }
                }
                builder.sslSocketFactory(context(manager).socketFactory, manager)
                builder.hostnameVerifier { _, session ->
                    val leaf = session.peerCertificates.firstOrNull() as? X509Certificate
                    leaf != null && normalizedFingerprint(fingerprint(leaf)) == expected
                }
            }
            TlsMode.INSECURE -> {
                val manager = trustManager { _ -> }
                builder.sslSocketFactory(context(manager).socketFactory, manager)
                builder.hostnameVerifier { _, _ -> true }
            }
        }
        return builder.build()
    }

    /** A TLS handshake only: no HTTP request, cookie, token, or password is sent. */
    suspend fun inspect(address: HttpUrl): String = withContext(Dispatchers.IO) {
        val manager = trustManager { _ -> }
        val factory = context(manager).socketFactory
        Socket().use { plain ->
            plain.connect(InetSocketAddress(address.host, address.port), 4_000)
            plain.soTimeout = 6_000
            (factory.createSocket(plain, address.host, address.port, true) as SSLSocket).use { tls ->
                tls.soTimeout = 6_000
                tls.startHandshake()
                val leaf = tls.session.peerCertificates.first() as X509Certificate
                fingerprint(leaf)
            }
        }
    }

    private fun context(manager: X509TrustManager): SSLContext =
        SSLContext.getInstance("TLS").apply { init(null, arrayOf(manager), null) }

    private fun trustManager(check: (Array<out X509Certificate>) -> Unit): X509TrustManager =
        object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<out X509Certificate>, authType: String) = Unit
            override fun checkServerTrusted(chain: Array<out X509Certificate>, authType: String) = check(chain)
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }
}
