package com.proxdash.network

import android.net.http.SslCertificate
import android.os.Build
import java.io.ByteArrayInputStream
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** The pin is confirmed by a separate unauthenticated TLS inspection in the app editor. */
object PinnedWebCertificate {
    fun matches(expected: String, baseAddress: String, requestAddress: String, certificate: X509Certificate?): Boolean {
        val base = baseAddress.toHttpUrlOrNull() ?: return false
        val request = requestAddress.toHttpUrlOrNull() ?: return false
        if (base.scheme != "https" || request.scheme != "https" || base.host != request.host || base.port != request.port) return false
        if (certificate == null || TlsPolicy.normalizedFingerprint(expected).length != 64) return false
        return runCatching {
            certificate.checkValidity()
            TlsPolicy.normalizedFingerprint(TlsPolicy.fingerprint(certificate)) == TlsPolicy.normalizedFingerprint(expected)
        }.getOrDefault(false)
    }

    fun x509(certificate: SslCertificate): X509Certificate? {
        if (Build.VERSION.SDK_INT >= 29) return certificate.x509Certificate
        val encoded = SslCertificate.saveState(certificate)?.getByteArray("x509-certificate") ?: return null
        return runCatching {
            CertificateFactory.getInstance("X.509").generateCertificate(ByteArrayInputStream(encoded)) as X509Certificate
        }.getOrNull()
    }
}
