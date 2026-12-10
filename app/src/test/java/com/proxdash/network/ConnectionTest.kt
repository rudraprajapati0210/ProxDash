package com.proxdash.network

import com.proxdash.data.AddressMode
import com.proxdash.data.AuthMode
import com.proxdash.data.EndpointKind
import com.proxdash.data.ServerConfig
import com.proxdash.data.TlsMode
import kotlinx.coroutines.runBlocking
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

class ConnectionTest {
    private fun server(): Pair<MockWebServer, HeldCertificate> {
        val certificate = HeldCertificate.Builder().commonName("localhost")
            .addSubjectAlternativeName("localhost").build()
        val certificates = HandshakeCertificates.Builder().heldCertificate(certificate).build()
        return MockWebServer().apply {
            useHttps(certificates.sslSocketFactory(), false)
            start()
        } to certificate
    }

    private fun config(server: MockWebServer, tls: TlsMode = TlsMode.INSECURE): ServerConfig = ServerConfig(
        displayName = "Lab", localAddress = server.url("/").toString(), authMode = AuthMode.TOKEN,
        tokenId = "reader@pve!dash", tlsMode = tls,
    )

    @Test fun tokenHeaderAndNodeDetection() = runBlocking {
        val (server, _) = server()
        try {
            server.enqueue(MockResponse().setBody("""{"data":[{"node":"pve-a"}]}"""))
            var active: EndpointKind? = null
            val result = ConnectionTester({ null }, { active = it }).test(config(server), "secret-value")
            assertEquals(ConnectionTestResult.Success(EndpointKind.LOCAL, "pve-a", server.url("/").host), result)
            assertEquals(EndpointKind.LOCAL, active)
            val request = server.takeRequest()
            assertEquals("/api2/json/nodes", request.path)
            assertEquals("PVEAPIToken=reader@pve!dash=secret-value", request.getHeader("Authorization"))
        } finally { server.shutdown() }
    }

    @Test fun automaticFallsBackOnlyForTransportFailure() = runBlocking {
        val (remote, _) = server()
        try {
            remote.enqueue(MockResponse().setBody("""{"data":[{"node":"pve-remote"}]}"""))
            val draft = config(remote).copy(localAddress = "127.0.0.1:1",
                remoteAddress = remote.url("/").toString(), addressMode = AddressMode.AUTOMATIC)
            val result = ConnectionTester({ null }, {}).test(draft, "secret")
            assertTrue(result is ConnectionTestResult.Success)
            assertEquals(EndpointKind.REMOTE, (result as ConnectionTestResult.Success).endpoint)
            assertEquals(1, remote.requestCount)
        } finally { remote.shutdown() }

        val (local, _) = server()
        val (fallback, _) = server()
        try {
            local.enqueue(MockResponse().setResponseCode(401))
            fallback.enqueue(MockResponse().setBody("""{"data":[{"node":"other"}]}"""))
            val draft = config(local).copy(remoteAddress = fallback.url("/").toString())
            val result = ConnectionTester({ null }, {}).test(draft, "wrong")
            assertEquals(ConnectionProblem.UNAUTHORIZED, (result as ConnectionTestResult.Failure).kind)
            assertEquals(0, fallback.requestCount)
        } finally { local.shutdown(); fallback.shutdown() }
    }

    @Test fun manualRemoteDoesNotRequestLocal() = runBlocking {
        val (local, _) = server()
        val (remote, _) = server()
        try {
            remote.enqueue(MockResponse().setBody("""{"data":[{"node":"remote"}]}"""))
            val draft = config(local).copy(remoteAddress = remote.url("/").toString(), addressMode = AddressMode.REMOTE)
            val result = ConnectionTester({ null }, {}).test(draft, "secret")
            assertEquals(EndpointKind.REMOTE, (result as ConnectionTestResult.Success).endpoint)
            assertEquals(0, local.requestCount)
        } finally { local.shutdown(); remote.shutdown() }
    }

    @Test fun passwordTicketRenewsOnUnauthorizedAndWritesWithCsrf() = runBlocking {
        val (server, _) = server()
        try {
            val ticket1 = """{"data":{"ticket":"ticket-1","CSRFPreventionToken":"csrf-1"}}"""
            val ticket2 = """{"data":{"ticket":"ticket-2","CSRFPreventionToken":"csrf-2"}}"""
            server.enqueue(MockResponse().setBody(ticket1))
            server.enqueue(MockResponse().setResponseCode(401))
            server.enqueue(MockResponse().setBody(ticket2))
            server.enqueue(MockResponse().setBody("""{"data":[{"node":"pve"}]}"""))
            server.enqueue(MockResponse().setBody("""{"data":"UPID:test"}"""))
            val draft = config(server).copy(authMode = AuthMode.PASSWORD, username = "admin", realm = "pam")
            val session = ProxmoxSession.create(TlsPolicy.client(draft, EndpointKind.LOCAL),
                EndpointAddress.parse(draft.localAddress)!!, draft, "password-value")
            session.get("nodes")
            session.post("nodes/pve/status", mapOf("command" to "reboot"))
            val login1 = server.takeRequest()
            assertEquals("/api2/json/access/ticket", login1.path)
            assertTrue(login1.body.readUtf8().contains("username=admin%40pam"))
            val firstRead = server.takeRequest()
            assertEquals("PVEAuthCookie=ticket-1", firstRead.getHeader("Cookie"))
            server.takeRequest() // renewed login
            val secondRead = server.takeRequest()
            assertEquals("PVEAuthCookie=ticket-2", secondRead.getHeader("Cookie"))
            val write = server.takeRequest()
            assertEquals("PVEAuthCookie=ticket-2", write.getHeader("Cookie"))
            assertEquals("csrf-2", write.getHeader("CSRFPreventionToken"))
        } finally { server.shutdown() }
    }

    @Test fun pinRequiresConfirmationAndInspectSendsNoHttp() = runBlocking {
        val (server, certificate) = server()
        try {
            val draft = config(server, TlsMode.PINNED)
            val tester = ConnectionTester({ null }, {})
            val rejected = tester.test(draft, "secret") as ConnectionTestResult.Failure
            assertEquals(ConnectionProblem.TLS, rejected.kind)
            assertEquals(0, server.requestCount)
            val preview = tester.inspect(draft.localAddress).getOrThrow()
            assertEquals(TlsPolicy.fingerprint(certificate.certificate), preview)
            assertEquals(0, server.requestCount)
            server.enqueue(MockResponse().setBody("""{"data":[{"node":"pve"}]}"""))
            val accepted = tester.test(draft.copy(localFingerprint = preview), "secret")
            assertTrue(accepted is ConnectionTestResult.Success)
        } finally { server.shutdown() }
    }

    @Test fun systemStoreRejectsSelfSignedServer() = runBlocking {
        val (server, _) = server()
        try {
            val result = ConnectionTester({ null }, {}).test(config(server, TlsMode.SYSTEM), "secret")
            assertEquals(ConnectionProblem.TLS, (result as ConnectionTestResult.Failure).kind)
            assertEquals(0, server.requestCount)
        } finally { server.shutdown() }
    }

    @Test fun errorsHaveDistinctPlainLanguageCategories() {
        assertEquals(ConnectionProblem.DNS, ConnectionTester.mapFailure(UnknownHostException()).kind)
        assertEquals(ConnectionProblem.TIMEOUT, ConnectionTester.mapFailure(SocketTimeoutException()).kind)
        assertEquals(ConnectionProblem.TLS, ConnectionTester.mapFailure(SSLException("bad certificate")).kind)
        assertEquals(ConnectionProblem.UNAUTHORIZED, ConnectionTester.mapFailure(HttpProblem(401)).kind)
        assertEquals(ConnectionProblem.FORBIDDEN, ConnectionTester.mapFailure(HttpProblem(403)).kind)
        assertEquals(ConnectionProblem.RESPONSE, ConnectionTester.mapFailure(HttpProblem(500)).kind)
    }

    @Test fun forbiddenGuidanceNamesPathPrivilegeAndTokenSeparation() = runBlocking {
        val cases = listOf(
            HttpProblem(403, "nodes") to "Sys.Audit",
            HttpProblem(403, "nodes/pve/status", "POST") to "Sys.PowerMgmt",
            HttpProblem(403, "nodes/pve/qemu/101/status/current") to "VM.Audit",
            HttpProblem(403, "nodes/pve/lxc/102/status/shutdown", "POST") to "VM.PowerMgmt",
        )
        for ((failure, privilege) in cases) {
            val message = ConnectionTester.mapFailure(failure).message
            assertTrue(message, message.contains(privilege))
            assertTrue(message, message.contains("/${failure.path}"))
            assertTrue(message, message.contains("Privilege Separation"))
        }

        val (server, _) = server()
        try {
            server.enqueue(MockResponse().setResponseCode(403))
            val result = ConnectionTester({ null }, {}).test(config(server), "secret") as ConnectionTestResult.Failure
            assertTrue(result.message.contains("/nodes"))
            assertTrue(result.message.contains("Sys.Audit"))
            assertTrue(result.message.contains("Privilege Separation"))
        } finally { server.shutdown() }
    }

    @Test fun addressValidationRejectsPlaintextAndEmbeddedCredentials() {
        assertEquals("https://192.0.2.10:8006/", EndpointAddress.parse("192.0.2.10")?.toString())
        assertEquals(null, EndpointAddress.parse("http://example.com:8006"))
        assertEquals(null, EndpointAddress.parse("https://u:p@example.com:8006"))
        assertEquals(null, EndpointAddress.parse("https://example.com:8006/other"))
    }

    @Test fun rrdTimeframeUsesQueryParameters() = runBlocking {
        val (server, _) = server()
        try {
            server.enqueue(MockResponse().setBody("""{"data":[]}"""))
            val draft = config(server)
            val session = ProxmoxSession.create(TlsPolicy.client(draft, EndpointKind.LOCAL),
                EndpointAddress.parse(draft.localAddress)!!, draft, "secret")
            session.get("nodes/pve/rrddata", mapOf("timeframe" to "hour", "cf" to "AVERAGE"))
            val path = server.takeRequest().path.orEmpty()
            assertTrue(path.startsWith("/api2/json/nodes/pve/rrddata?"))
            assertTrue(path.contains("timeframe=hour"))
            assertTrue(path.contains("cf=AVERAGE"))
        } finally { server.shutdown() }
        Unit
    }
}
