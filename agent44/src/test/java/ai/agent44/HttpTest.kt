package ai.agent44

import ai.agent44.core.Agent44Exception
import ai.agent44.core.IdentityStore
import ai.agent44.core.MemoryStorage
import ai.agent44.core.SDK_VERSION
import ai.agent44.core.str
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.util.Date

class HttpTest {
    private lateinit var server: MockWebServer

    @Before fun start() { server = MockWebServer().apply { start() } }

    @After fun stop() = server.shutdown()

    @Test fun sendsTheKeyIdentityAndUserAgent() = runBlocking {
        val identity = IdentityStore(MemoryStorage()).also { it.load(); it.setUserId("u_1", "AB".repeat(32)) }
        val http = testHttp(server, identity)
        server.enqueue(MockResponse().setBody("""{"ok":true}"""))
        http.getJson("/v1/messenger", mapOf("platform" to "android", "empty" to "", "none" to null))
        val request = server.takeRequest()
        assertEquals("Bearer $KEY", request.getHeader("Authorization"))
        assertEquals("agent44-android/$SDK_VERSION", request.getHeader("User-Agent"))
        assertEquals("android", request.getHeader("X-A44-SDK"))
        assertEquals(SDK_VERSION, request.getHeader("X-A44-SDK-Version"))
        assertEquals("android", request.getHeader("X-A44-Platform"))
        assertEquals(identity.anonymousId, request.getHeader("X-A44-Anonymous-Id"))
        assertEquals("u_1", request.getHeader("X-A44-User-Id"))
        assertEquals("ab".repeat(32), request.getHeader("X-A44-User-Hash"))
        assertEquals("/v1/messenger?platform=android", request.path)
    }

    @Test fun anonymousRequestsCarryNoUserHeaders() = runBlocking {
        val http = testHttp(server)
        server.enqueue(MockResponse().setBody("{}"))
        http.getJson("/v1/help")
        val request = server.takeRequest()
        assertNull(request.getHeader("X-A44-User-Id"))
        assertNull(request.getHeader("X-A44-User-Hash"))
    }

    @Test fun aNotModifiedAnswerReturnsTheRememberedBody() = runBlocking {
        val http = testHttp(server)
        server.enqueue(MockResponse().setBody("""{"name":"Acme"}""").setHeader("ETag", "\"v1\""))
        server.enqueue(MockResponse().setResponseCode(304))
        assertEquals("Acme", str(http.getJson("/v1/messenger")["name"]))
        assertEquals("Acme", str(http.getJson("/v1/messenger")["name"]))
        server.takeRequest()
        assertEquals("\"v1\"", server.takeRequest().getHeader("If-None-Match"))
    }

    @Test fun getsRetryServerErrorsAndRateLimits() = runBlocking {
        val http = testHttp(server)
        server.enqueue(MockResponse().setResponseCode(503))
        server.enqueue(MockResponse().setResponseCode(429).setHeader("Retry-After", "1"))
        server.enqueue(MockResponse().setBody("""{"ok":"yes"}"""))
        assertEquals("yes", str(http.getJson("/v1/conversations", cache = false)["ok"]))
        assertEquals(3, server.requestCount)
    }

    @Test fun getsRetryNetworkErrorsThenGiveUp() = runBlocking {
        val http = testHttp(server)
        repeat(3) { server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AT_START)) }
        try {
            http.getJson("/v1/help")
            fail()
        } catch (e: Agent44Exception) {
            assertTrue(e.isNetworkError)
        }
    }

    @Test fun writesAreNeverRetried() = runBlocking {
        val http = testHttp(server)
        server.enqueue(MockResponse().setResponseCode(503).setBody("""{"error":"Try later"}"""))
        try {
            http.postJson("/v1/conversations", mapOf("body" to "hi"))
            fail()
        } catch (e: Agent44Exception) {
            assertEquals(503, e.statusCode)
            assertEquals("Try later", e.message)
        }
        assertEquals(1, server.requestCount)
    }

    @Test fun aPageThatIsntJsonIsAnUnexpectedResponse() = runBlocking {
        val http = testHttp(server)
        server.enqueue(MockResponse().setBody("<html>Log in to the Wi-Fi</html>"))
        try {
            http.getJson("/v1/messenger")
            fail()
        } catch (e: Agent44Exception) {
            assertEquals("Unexpected response", e.message)
            assertEquals(200, e.statusCode)
            assertTrue(!e.isNetworkError)
        }
    }

    @Test fun aBodyThatCantBeJsonIsAnArgumentErrorAndNothingIsSent() = runBlocking {
        val http = testHttp(server)
        try {
            http.postJson("/v1/identify", mapOf("attributes" to mapOf("when" to Date())))
            fail()
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("JSON"))
        }
        assertEquals(0, server.requestCount)
    }

    @Test fun deleteSendsItsBodyAsJson() = runBlocking {
        val http = testHttp(server)
        server.enqueue(MockResponse().setResponseCode(204))
        http.delete("/v1/push/devices", mapOf("token" to "abc:def"))
        val request = server.takeRequest()
        assertEquals("DELETE", request.method)
        assertEquals("/v1/push/devices", request.path)
        assertEquals("""{"token":"abc:def"}""", request.body.readUtf8())
        assertTrue(request.getHeader("Content-Type")!!.startsWith("application/json"))
    }

    @Test fun noContentIsNull() = runBlocking {
        val http = testHttp(server)
        server.enqueue(MockResponse().setResponseCode(204))
        assertNull(http.postJson("/v1/conversations/c/read"))
    }

    @Test fun ndjsonSkipsLinesThatArentObjects() = runBlocking {
        val http = testHttp(server)
        server.enqueue(MockResponse().setBody("{\"a\":1}\nnot json\n[1]\n\n{\"b\":2}\n"))
        val lines = mutableListOf<String>()
        http.postNdjson("/v1/help/ask", mapOf("question" to "hi")).collect { lines.add(it.keys.first()) }
        assertEquals(listOf("a", "b"), lines)
        assertEquals("application/x-ndjson", server.takeRequest().getHeader("Accept"))
    }
}
