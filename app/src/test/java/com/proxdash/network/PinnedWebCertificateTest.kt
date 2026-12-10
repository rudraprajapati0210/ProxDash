package com.proxdash.network

import okhttp3.tls.HeldCertificate
import org.junit.Assert.*
import org.junit.Test

class PinnedWebCertificateTest {
    @Test fun exactConfirmedCertificateAndOriginAreRequired() {
        val cert = HeldCertificate.Builder().commonName("localhost").addSubjectAlternativeName("localhost").build().certificate
        val pin = TlsPolicy.fingerprint(cert)
        assertTrue(PinnedWebCertificate.matches(pin, "https://localhost:8443/", "https://localhost:8443/login", cert))
        assertFalse(PinnedWebCertificate.matches(pin, "https://localhost:8443/", "https://other.example/login", cert))
        assertFalse(PinnedWebCertificate.matches(pin, "https://localhost:8443/", "https://localhost:9443/login", cert))
        assertFalse(PinnedWebCertificate.matches("00".repeat(32), "https://localhost:8443/", "https://localhost:8443/", cert))
        assertFalse(PinnedWebCertificate.matches("", "https://localhost:8443/", "https://localhost:8443/", cert))
    }
}
