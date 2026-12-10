package com.proxdash.data

import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import com.proxdash.network.TlsPolicy
import org.junit.Assert.*
import org.junit.Test

class ServiceProviderTest {
    @Test fun pinnedSelfSignedApiWorksAndTlsMismatchDoesNotFallBack() = runBlocking {
        val cert = HeldCertificate.Builder().commonName("localhost").addSubjectAlternativeName("localhost").build()
        val handshake = HandshakeCertificates.Builder().heldCertificate(cert).build()
        MockWebServer().use { local ->
            local.useHttps(handshake.sslSocketFactory(), false)
            local.start()
            MockWebServer().use { remote ->
                remote.start()
                local.enqueue(MockResponse().setBody("ready"))
                val app = RegisteredApp(preset = AppPreset.WEB, name = "Pinned", localAddress = local.url("/").toString(),
                    remoteAddress = remote.url("/").toString(), healthCheck = true,
                    localFingerprint = TlsPolicy.fingerprint(cert.certificate))
                assertEquals(app.localAddress, ServiceProviders({ null }).probe(app, AddressMode.AUTOMATIC).second)
                val wrongPin = app.copy(localFingerprint = "00".repeat(32))
                assertTrue(runCatching { ServiceProviders({ null }).probe(wrongPin, AddressMode.AUTOMATIC) }.isFailure)
                assertEquals(0, remote.requestCount)
            }
        }
    }

    @Test fun automaticAddressFallsBackOnlyAfterTransportFailure() = runBlocking {
        MockWebServer().use { remote ->
            remote.start()
            remote.enqueue(MockResponse().setBody("online"))
            val app = RegisteredApp(preset = AppPreset.WEB, name = "Status", localAddress = "http://127.0.0.1:1/",
                remoteAddress = remote.url("/").toString(), healthCheck = true)
            val result = ServiceProviders({ null }).probe(app, AddressMode.AUTOMATIC)
            assertEquals(app.remoteAddress, result.second)
            assertEquals(1, remote.requestCount)
        }
        MockWebServer().use { local ->
            local.start()
            MockWebServer().use { remote ->
                remote.start()
                local.enqueue(MockResponse().setResponseCode(401))
                val app = RegisteredApp(preset = AppPreset.WEB, name = "Status", localAddress = local.url("/").toString(),
                    remoteAddress = remote.url("/").toString(), healthCheck = true)
                val result = runCatching { ServiceProviders({ null }).probe(app, AddressMode.AUTOMATIC) }
                assertTrue(result.exceptionOrNull() is ServiceHttpException)
                assertEquals(0, remote.requestCount)
            }
        }
    }

    @Test fun craftyListStatsAndActionUseBearerToken() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(MockResponse().setBody("""{"data":[{"server_id":"abc-123","server_name":"Survival"}]}"""))
            server.enqueue(MockResponse().setBody("""{"running":true,"online":2,"max":20}"""))
            server.enqueue(MockResponse().setBody("""{"data":[{"server_id":"abc-123","server_name":"Survival"}]}"""))
            server.enqueue(MockResponse().setBody("""{"status":"ok"}"""))
            val app = RegisteredApp(preset = AppPreset.CRAFTY, name = "Crafty", localAddress = server.url("/").toString())
            val provider = ServiceProviders({ "secret" }).forPreset(app.preset, app.localAddress)
            assertTrue(provider.status(app).metrics.single().contains("2/20 players"))
            val actions = provider.actions(app)
            assertEquals(4, actions.size)
            assertTrue(provider.perform(app, actions.first { it.id == "stop_server" }).isSuccess)
            repeat(4) { index ->
                val request = server.takeRequest()
                assertEquals("Bearer secret", request.getHeader("Authorization"))
                if (index == 3) {
                    assertEquals("POST", request.method)
                    assertEquals("/api/v2/servers/abc-123/action/stop_server", request.path)
                }
            }
        }
    }

    @Test fun jellyfinUsesCurrentAuthorizationHeader() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(MockResponse().setBody("""{"ServerName":"Media"}"""))
            server.enqueue(MockResponse().setBody("""[{"NowPlayingItem":{"Name":"Song"}}]"""))
            server.enqueue(MockResponse().setBody("""{"MovieCount":5}"""))
            val app = RegisteredApp(preset = AppPreset.JELLYFIN, name = "Jellyfin", localAddress = server.url("/").toString())
            val status = ServiceProviders({ "key" }).forPreset(app.preset, app.localAddress).status(app)
            assertEquals("Media", status.summary)
            assertTrue(status.metrics.contains("1 now playing"))
            assertFalse(status.metrics.any { it.contains("series") })
            repeat(3) { assertTrue(server.takeRequest().getHeader("Authorization")!!.contains("Token=\"key\"")) }
        }
    }

    @Test fun immichAndNavidromeUseDocumentedRoutesWithoutRawSecretsInUrls() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(MockResponse().setBody("""{"major":3,"minor":1,"patch":0}"""))
            server.enqueue(MockResponse().setBody("""{"photos":7,"videos":2,"usage":1024}"""))
            val immich = RegisteredApp(preset = AppPreset.IMMICH, name = "Photos", localAddress = server.url("/").toString())
            val status = ServiceProviders({ "immich-key" }).forPreset(immich.preset, immich.localAddress).status(immich)
            assertTrue(status.metrics.contains("7 photos"))
            assertEquals("/api/server/version", server.takeRequest().path)
            assertEquals("immich-key", server.takeRequest().getHeader("x-api-key"))

            server.enqueue(MockResponse().setBody("""{"subsonic-response":{"status":"ok","serverVersion":"1.0"}}"""))
            server.enqueue(MockResponse().setBody("""{"subsonic-response":{"status":"ok","scanStatus":{"scanning":false}}}"""))
            server.enqueue(MockResponse().setBody("""{"subsonic-response":{"status":"ok"}}"""))
            val navidrome = RegisteredApp(preset = AppPreset.NAVIDROME, name = "Music", localAddress = server.url("/").toString(), username = "reader")
            val provider = ServiceProviders({ "password" }).forPreset(navidrome.preset, navidrome.localAddress)
            assertEquals(true, provider.status(navidrome).online)
            assertTrue(provider.perform(navidrome, provider.actions(navidrome).single()).isSuccess)
            repeat(3) {
                val request = server.takeRequest()
                assertEquals("POST", request.method)
                assertFalse(request.path!!.contains("password"))
                assertFalse(request.body.readUtf8().contains("password"))
            }
        }
    }
}
