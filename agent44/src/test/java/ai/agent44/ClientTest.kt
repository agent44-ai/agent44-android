package ai.agent44

import ai.agent44.core.Agent44Exception
import ai.agent44.core.MemoryStorage
import ai.agent44.core.obj
import ai.agent44.core.sdkJson
import ai.agent44.core.str
import ai.agent44.model.Agent44Company
import ai.agent44.model.Agent44User
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.util.concurrent.TimeUnit

class ClientTest {
    private lateinit var server: MockWebServer

    @Before fun start() { server = MockWebServer().apply { start() } }

    @After fun stop() = server.shutdown()

    private val hash = "9f86d081884c7d659a2feaa0c55ad015a3bf4f1b2b0b822cd15d6c15b0f00a08"

    @Test fun identifySendsTheNewUserAndKeepsItOnlyAfterSuccess() = runBlocking {
        val client = testClient(server, this)
        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"error":"This user couldn't be verified","code":"identity_hash_invalid"}"""))
        try {
            client.identify(Agent44User(userId = " u_1 ", email = "ada@example.com", signature = hash.uppercase()))
            fail()
        } catch (e: Agent44Exception) {
            assertEquals(401, e.statusCode)
        }
        val refused = server.takeRequest()
        assertEquals("u_1", refused.getHeader("X-A44-User-Id"))
        assertEquals(hash, refused.getHeader("X-A44-User-Hash"))
        assertNull(client.identity.userId)

        server.enqueue(MockResponse().setResponseCode(204))
        client.identify(Agent44User(userId = "u_1", email = "ada@example.com", company = Agent44Company(name = "Acme"), signature = hash, attributes = mapOf("plan" to "pro")))
        val body = sdkJson.parseToJsonElement(server.takeRequest().body.readUtf8()) as JsonObject
        assertEquals("u_1", str(body["external_user_id"]))
        assertEquals(hash, str(body["user_hash"]))
        assertEquals(client.identity.anonymousId, str(body["anonymous_id"]))
        assertEquals("ada@example.com", str(body["email"]))
        assertEquals("Acme", str(obj(body["company"])!!["name"]))
        val attributes = obj(body["attributes"])!!
        assertEquals("pro", str(attributes["plan"]))
        assertEquals("android", str(attributes["sdk"]))
        assertEquals("android", str(attributes["platform"]))
        assertEquals("4.2.0", str(attributes["app_version"]))
        assertEquals("Google Pixel 8", str(attributes["device_model"]))
        assertEquals("u_1", client.identity.userId)
        assertEquals(hash, client.identity.userHash)
    }

    @Test fun aLogoutDuringIdentifyWins() = runBlocking {
        val client = testClient(server, this)
        server.enqueue(MockResponse().setResponseCode(204).setHeadersDelay(300, TimeUnit.MILLISECONDS))
        server.enqueue(MockResponse().setResponseCode(204)) // the logout's ping
        val signIn = async { client.identify(Agent44User(userId = "u_1")) }
        kotlinx.coroutines.delay(50)
        client.logout()
        signIn.await()
        assertNull(client.identity.userId)
    }

    @Test fun malformedProfilesAreRefusedBeforeSending() = runBlocking {
        val client = testClient(server, this)
        for (user in listOf(Agent44User(""), Agent44User("u", email = "nope"), Agent44User("u", avatarUrl = "ftp://x"), Agent44User("u", signature = "abc"))) {
            try {
                client.identify(user)
                fail("$user")
            } catch (_: IllegalArgumentException) {
            }
        }
        assertEquals(0, server.requestCount)
    }

    @Test fun logoutStartsANewAnonymousIdAndNeverThrows() = runBlocking {
        val storage = MemoryStorage()
        val client = testClient(server, this, storage)
        val before = client.identity.anonymousId
        server.enqueue(MockResponse().setResponseCode(500))
        client.logout()
        assertNotEquals(before, client.identity.anonymousId)
        assertEquals(client.identity.anonymousId, storage.values["anonymous_id"])
    }

    @Test fun theLaunchRecordsThePreviousVersion() = runBlocking {
        val storage = MemoryStorage(mapOf("last_app_version" to "4.1.0"))
        val client = testClient(server, this, storage)
        assertEquals("4.1.0", client.identity.previousVersion)
        assertEquals("4.2.0", storage.values["last_app_version"])
    }

    @Test fun publicKeysAreCheckedLoosely() {
        assertTrue(Agent44Client.publicKeyProblem("")!!.contains("empty"))
        assertTrue(Agent44Client.publicKeyProblem("a44_sec_0123456789abcdefgh")!!.contains("secret"))
        assertTrue(Agent44Client.publicKeyProblem("a44_pub_short") != null)
        assertTrue(Agent44Client.publicKeyProblem("a44_pub_0123456789abcdef!") != null)
        assertNull(Agent44Client.publicKeyProblem(KEY))
    }

    @Test fun workflowsRunInTheirConversation() = runBlocking {
        val client = testClient(server, this)
        server.enqueue(MockResponse().setBody("""{"conversation":{"id":"c1","status":"open"},"messages":[]}"""))
        val thread = client.runWorkflow(" onboarding ")
        assertEquals("c1", thread.conversation.id)
        assertEquals("/v1/workflows/onboarding/run", server.takeRequest().path)
        try {
            client.runWorkflow("  ")
            fail()
        } catch (_: IllegalArgumentException) {
        }
    }

    @Test fun changelogAndPostsCarryTheirMainImageAndAreCountedOncePerSession() = runBlocking {
        val client = testClient(server, this)
        server.enqueue(MockResponse().setBody("""{"entries":[{"id":"e1","title":"Dark mode","published_at":"2026-11-20T00:00:00Z","image":"https://acme.agent44.ai/changelog/media/abc"},{"id":"e2","title":"Old","published_at":"2026-11-19T00:00:00Z","image":null}]}"""))
        val page = client.engagement.changelog()
        assertEquals("https://acme.agent44.ai/changelog/media/abc", page.entries[0].image)
        assertNull(page.entries[1].image)
        server.takeRequest()

        server.enqueue(MockResponse().setBody("""{"posts":[{"id":"p1","title":"Big news","published_at":"2026-11-20T00:00:00Z","image":"https://acme.agent44.ai/changelog/media/def"}]}"""))
        assertEquals("https://acme.agent44.ai/changelog/media/def", client.engagement.posts().first[0].image)
        server.takeRequest()

        // Each update and event is reported once; an older server's 404 is not an error.
        server.enqueue(MockResponse().setResponseCode(204))
        server.enqueue(MockResponse().setResponseCode(404).setBody("""{"error":"Not found"}"""))
        server.enqueue(MockResponse().setResponseCode(204))
        client.engagement.trackChangelog("e1", ai.agent44.model.InAppMessageEvent.SHOWN)
        client.engagement.trackChangelog("e1", ai.agent44.model.InAppMessageEvent.SHOWN)
        client.engagement.trackChangelog("e1", ai.agent44.model.InAppMessageEvent.CLICKED)
        client.engagement.trackPost("p1", ai.agent44.model.InAppMessageEvent.SHOWN)
        client.engagement.trackPost("p1", ai.agent44.model.InAppMessageEvent.SHOWN)
        val shown = server.takeRequest()
        assertEquals("POST", shown.method)
        assertEquals("/v1/changelog/e1/events", shown.path)
        assertEquals("shown", str((sdkJson.parseToJsonElement(shown.body.readUtf8()) as JsonObject)["type"]))
        assertEquals("/v1/changelog/e1/events", server.takeRequest().path)
        assertEquals("/v1/prompts/p1/events", server.takeRequest().path)
        assertEquals(5, server.requestCount)
    }
}
