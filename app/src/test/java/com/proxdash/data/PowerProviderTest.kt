package com.proxdash.data

import com.proxdash.network.EndpointAddress
import com.proxdash.network.ProxmoxSession
import com.proxdash.network.TlsPolicy
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PowerProviderTest {
    @Test fun guestWriteReportsRunningUntilTaskFinishes() = runBlocking {
        val cert = HeldCertificate.Builder().commonName("localhost").addSubjectAlternativeName("localhost").build()
        val server = MockWebServer().apply {
            useHttps(HandshakeCertificates.Builder().heldCertificate(cert).build().sslSocketFactory(), false)
            start()
        }
        try {
            server.enqueue(MockResponse().setBody("""{"data":"UPID:node:123"}"""))
            server.enqueue(MockResponse().setBody("""{"data":{"status":"running"}}"""))
            server.enqueue(MockResponse().setBody("""{"data":{"status":"stopped","exitstatus":"OK"}}"""))
            val config = ServerConfig(displayName = "Test", localAddress = server.url("/").toString(),
                authMode = AuthMode.TOKEN, tokenId = "user@pve!dash", tlsMode = TlsMode.INSECURE)
            val session = ProxmoxSession.create(TlsPolicy.client(config, EndpointKind.LOCAL),
                EndpointAddress.parse(config.localAddress)!!, config, "secret")
            val events = mutableListOf<PowerProgress>()
            ProxmoxPowerProvider(session, pollDelay = {}).run(PowerTarget("node", "qemu", 101), PowerAction.SHUTDOWN, events::add)
            assertEquals(listOf("Running", "Complete"), events.map { it.state })
            val write = server.takeRequest()
            assertEquals("POST", write.method)
            assertEquals("/api2/json/nodes/node/qemu/101/status/shutdown", write.path)
            assertTrue(write.getHeader("Authorization")!!.startsWith("PVEAPIToken="))
            assertTrue(server.takeRequest().path!!.contains("tasks/UPID"))
            server.takeRequest()
        } finally { server.shutdown() }
        Unit
    }

    @Test fun hostWriteIncludesCommandAndTaskFailureIsVisible() = runBlocking {
        val cert = HeldCertificate.Builder().commonName("localhost").addSubjectAlternativeName("localhost").build()
        val server = MockWebServer().apply {
            useHttps(HandshakeCertificates.Builder().heldCertificate(cert).build().sslSocketFactory(), false)
            start()
        }
        try {
            server.enqueue(MockResponse().setBody("""{"data":"UPID:node:456"}"""))
            server.enqueue(MockResponse().setBody("""{"data":{"status":"stopped","exitstatus":"permission denied"}}"""))
            val config = ServerConfig(displayName = "Test", localAddress = server.url("/").toString(),
                authMode = AuthMode.TOKEN, tokenId = "user@pve!dash", tlsMode = TlsMode.INSECURE)
            val session = ProxmoxSession.create(TlsPolicy.client(config, EndpointKind.LOCAL),
                EndpointAddress.parse(config.localAddress)!!, config, "secret")
            val events = mutableListOf<PowerProgress>()
            ProxmoxPowerProvider(session, pollDelay = {}).run(PowerTarget("node"), PowerAction.REBOOT, events::add)
            assertEquals("Failed", events.last().state)
            assertEquals("permission denied", events.last().error)
            val write = server.takeRequest()
            assertEquals("/api2/json/nodes/node/status", write.path)
            assertTrue(write.body.readUtf8().contains("command=reboot"))
            server.takeRequest()
        } finally { server.shutdown() }
        Unit
    }
}
