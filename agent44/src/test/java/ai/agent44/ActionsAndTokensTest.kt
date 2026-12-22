package ai.agent44

import ai.agent44.api.ConversationsApi
import ai.agent44.core.Agent44Exception
import ai.agent44.core.MemoryStorage
import ai.agent44.core.isoString
import ai.agent44.core.sdkJson
import ai.agent44.core.str
import ai.agent44.model.Agent44User
import ai.agent44.model.ConfirmContent
import ai.agent44.model.ConfirmStatus
import ai.agent44.model.MessageContent
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.util.Collections
import java.util.Date

class ActionsAndTokensTest {
    private lateinit var server: MockWebServer
    private val requests: MutableList<RecordedRequest> = Collections.synchronizedList(mutableListOf())

    @Before fun start() { server = MockWebServer().apply { start() } }

    @After fun stop() = server.shutdown()

    private fun answer(handler: (RecordedRequest, JsonObject) -> MockResponse) {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                requests.add(request)
                val text = request.body.clone().readUtf8()
                val body = if (text.isBlank()) JsonObject(emptyMap()) else sdkJson.parseToJsonElement(text) as JsonObject
                return handler(request, body)
            }
        }
    }

    private fun bodyOf(r: RecordedRequest) = sdkJson.parseToJsonElement(r.body.clone().readUtf8()) as JsonObject

    private fun called(method: String, path: String) = requests.toList().filter { it.method == method && it.path?.substringBefore('?') == path }

    private fun expired() = MockResponse().setResponseCode(401)
        .setBody("""{"error":"This user couldn't be verified","code":"identity_token_expired"}""")

    private fun ok(body: String = "{}") = MockResponse().setBody(body)

    private fun card(status: String = "waiting", expiresInMillis: Long = 600_000) =
        """{"type":"confirm","title":"Cancel my subscription","body":"Plan: Pro","confirm_label":"Confirm","cancel_label":"Cancel",""" +
            """"expires_at":"${isoString(Date(System.currentTimeMillis() + expiresInMillis))}","status":"$status"}"""

    private fun agentMessage(id: String, content: String) =
        """{"id":"$id","author":"agent","body":"x","created_at":"2026-11-25T10:00:02Z","content":$content}"""

    private val userMessage = """{"message":{"id":"m1","author":"user","body":"Hi","created_at":"2026-11-25T10:00:01Z"}}"""

    @Test fun identifySendsTheTokenKeepsItAndEveryRequestCarriesIt() = runBlocking {
        answer { r, _ -> if (r.path == "/v1/conversations") ok("""{"conversations":[]}""") else ok() }
        val client = testClient(server, this)
        client.identify(Agent44User("u1", token = " eyJ.a.b "))
        val identify = called("POST", "/v1/identify").last()
        assertEquals("eyJ.a.b", str(bodyOf(identify)["user_token"]))
        assertEquals("eyJ.a.b", identify.getHeader("X-A44-User-Token"))
        assertEquals("eyJ.a.b", client.identity.userToken)

        client.conversations.list()
        assertEquals("eyJ.a.b", called("GET", "/v1/conversations").last().getHeader("X-A44-User-Token"))

        client.updateUserToken("eyJ.c.d")
        client.conversations.list()
        assertEquals("eyJ.c.d", called("GET", "/v1/conversations").last().getHeader("X-A44-User-Token"))
    }

    @Test fun anonymousRequestsNeverCarryATokenAndLogoutForgetsIt() = runBlocking {
        answer { r, _ -> if (r.path == "/v1/conversations") ok("""{"conversations":[]}""") else ok() }
        val storage = MemoryStorage()
        val client = testClient(server, this, storage)
        client.updateUserToken("eyJ.a.b")
        assertNull("nobody is signed in", client.identity.userToken)
        client.identify(Agent44User("u1", token = "eyJ.a.b"))
        assertEquals("eyJ.a.b", storage.values["user_token"])
        client.logout()
        assertNull(client.identity.userToken)
        client.conversations.list()
        assertNull(called("GET", "/v1/conversations").last().getHeader("X-A44-User-Token"))
    }

    @Test fun anExpiredTokenAsksTheAppOnceThenSendsTheRequestAgain() = runBlocking {
        answer { r, _ ->
            when {
                r.path == "/v1/conversations/c1/messages" ->
                    if (r.getHeader("X-A44-User-Token") == "fresh") ok(userMessage) else expired()
                else -> ok()
            }
        }
        val client = testClient(server, this)
        client.identify(Agent44User("u1", token = "old"))
        var asked = 0
        client.onTokenExpired = { asked++; "fresh" }
        val sent = client.conversations.send("c1", body = "Hi", clientId = "id-1")
        assertEquals("m1", sent.id)
        assertEquals(1, asked)
        val sends = called("POST", "/v1/conversations/c1/messages")
        assertEquals(2, sends.size)
        assertEquals("the same message", listOf("id-1", "id-1"), sends.map { str(bodyOf(it)["client_id"]) })
        assertEquals("fresh", client.identity.userToken)
    }

    @Test fun theLaunchPingRecoversFromAnExpiredStoredToken() = runBlocking {
        // The server reads identify's body before the header, so a stale token left in the body
        // would refuse the retry too.
        var signedIn = false
        answer { r, body ->
            when {
                r.path != "/v1/identify" -> ok()
                !signedIn -> { signedIn = true; ok() }
                else -> if ((str(body["user_token"]) ?: r.getHeader("X-A44-User-Token")) == "fresh") ok() else expired()
            }
        }
        val client = testClient(server, this)
        client.identify(Agent44User("u1", token = "old"))
        var asked = 0
        client.onTokenExpired = { asked++; "fresh" }
        client.ping()
        assertEquals(1, asked)
        val pings = called("POST", "/v1/identify").drop(1)
        assertEquals(2, pings.size)
        pings.forEach { assertFalse("the stored token travels in the header only", bodyOf(it).containsKey("user_token")) }
        assertEquals("fresh", pings.last().getHeader("X-A44-User-Token"))
    }

    @Test fun concurrentRefusalsShareOneRefreshAndASecondRefusalIsFinal() = runBlocking {
        answer { r, _ -> if (r.path == "/v1/conversations") expired() else ok() }
        val client = testClient(server, this)
        client.identify(Agent44User("u1", token = "old"))
        var asked = 0
        client.onTokenExpired = {
            asked++
            delay(50)
            "still-expired"
        }
        val results = listOf(
            async { runCatching { client.conversations.list() }.exceptionOrNull() },
            async { runCatching { client.conversations.list() }.exceptionOrNull() },
        ).awaitAll()
        assertEquals(1, asked)
        results.forEach { assertTrue((it as Agent44Exception).isTokenExpired) }
        assertEquals("each request once more, never a third time", 4, called("GET", "/v1/conversations").size)
    }

    @Test fun noCallbackANullTokenOrAThrowingCallbackLeavesTheRequestRefused() = runBlocking {
        answer { r, _ -> if (r.path == "/v1/conversations") expired() else ok() }
        val client = testClient(server, this)
        client.identify(Agent44User("u1", token = "old"))
        suspend fun refused() {
            try {
                client.conversations.list()
                fail("should throw")
            } catch (e: Agent44Exception) {
                assertTrue(e.isTokenExpired)
            }
        }
        refused()
        client.onTokenExpired = { null }
        refused()
        client.onTokenExpired = { throw IllegalStateException("signed out") }
        refused()
        assertEquals(3, called("GET", "/v1/conversations").size)
        assertEquals("old", client.identity.userToken)
    }

    @Test fun confirmCardsParseAndUnknownStatusesReadAsExpired() {
        fun parse(text: String) = MessageContent.fromJson(sdkJson.parseToJsonElement(text) as JsonObject)
        val card = parse(card()) as ConfirmContent
        assertEquals("Cancel my subscription", card.title)
        assertTrue(card.isOpen())
        assertEquals(ConfirmStatus.EXPIRED, (parse(card(status = "exploded")) as ConfirmContent).status)
        assertFalse((parse(card(expiresInMillis = -60_000)) as ConfirmContent).isOpen())
        assertNull(parse("""{"type":"confirm"}"""))
        assertEquals(ConfirmStatus.WAITING, ConfirmContent.fromJson(sdkJson.parseToJsonElement(ai.agent44.core.toJsonElement(card.toJson()).toString()) as JsonObject)!!.status)
    }

    @Test fun messagesDeclareTheCapabilityOnlyWhenItIsSet() = runBlocking {
        answer { _, _ -> ok(userMessage) }
        val client = testClient(server, this)
        client.conversations.send("c1", body = "Hi")
        assertFalse(bodyOf(requests.last()).containsKey("capabilities"))
        client.conversations.capabilities = setOf("confirm_card")
        client.conversations.send("c1", body = "Hi")
        assertEquals(JsonArray(listOf(JsonPrimitive("confirm_card"))), bodyOf(requests.last())["capabilities"])
    }

    @Test fun confirmPostsTheDecisionAndA409HandsBackTheCard() = runBlocking {
        answer { _, body ->
            if (str(body["decision"]) == "confirm") ok("""{"message":${agentMessage("m2", card(status = "confirmed"))}}""")
            else MockResponse().setResponseCode(409).setBody("""{"error":"This request expired.","message":${agentMessage("m2", card(status = "expired"))}}""")
        }
        val client = testClient(server, this)
        val done = client.conversations.confirm("c1", "m2", confirm = true)
        assertEquals(ConfirmStatus.CONFIRMED, (done.content as ConfirmContent).status)
        assertEquals("/v1/conversations/c1/messages/m2/confirm", requests.last().path)
        try {
            client.conversations.confirm("c1", "m2", confirm = false)
            fail("should throw")
        } catch (e: Agent44Exception) {
            assertEquals(409, e.statusCode)
            assertEquals(ConfirmStatus.EXPIRED, (ConversationsApi.confirmRefusal(e)!!.content as ConfirmContent).status)
        }
        assertEquals("cancel", str(bodyOf(requests.last())["decision"]))
        assertNull(ConversationsApi.confirmRefusal(Agent44Exception("x", statusCode = 404)))
    }
}
