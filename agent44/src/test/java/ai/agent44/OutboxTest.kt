package ai.agent44

import ai.agent44.core.MemoryStorage
import ai.agent44.core.sdkJson
import ai.agent44.core.str
import ai.agent44.messenger.MessageOutbox
import ai.agent44.messenger.OutboxSent
import ai.agent44.messenger.OutgoingStatus
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class OutboxTest {
    private lateinit var server: MockWebServer

    @Before fun start() { server = MockWebServer().apply { start() } }

    @After fun stop() = server.shutdown()

    private fun opened(id: String, clientId: String) =
        """{"conversation":{"id":"$id","status":"open"},"messages":[{"id":"m1","author":"user","body":"hi","created_at":"2026-11-25T10:00:00.123456Z","client_id":"$clientId"}]}"""

    private fun message(id: String, clientId: String) =
        """{"message":{"id":"$id","author":"user","body":"again","created_at":"2026-11-25T10:00:01.000000Z","client_id":"$clientId"}}"""

    private fun lastRequest(): okhttp3.mockwebserver.RecordedRequest {
        var last: okhttp3.mockwebserver.RecordedRequest? = null
        while (true) {
            val next = server.takeRequest(200, java.util.concurrent.TimeUnit.MILLISECONDS) ?: break
            last = next
        }
        return last!!
    }

    private suspend fun waitFor(condition: () -> Boolean) {
        repeat(200) { if (condition()) return; delay(20) }
        throw AssertionError("timed out")
    }

    @Test fun theFirstMessageOpensTheConversationAndTheNextGoesIntoIt() = runBlocking {
        val client = testClient(server, this)
        val outbox = client.outbox
        val sent = mutableListOf<OutboxSent>()
        outbox.addSentListener { sent.add(it) }
        val thread = outbox.newThread
        val first = outbox.add(thread, "hi")
        server.enqueue(MockResponse().setBody(opened("c1", first.clientId)))
        val second = outbox.add(thread, "again")
        server.enqueue(MockResponse().setBody(message("m2", second.clientId)))
        waitFor { sent.size == 2 }
        assertEquals("c1", outbox.resolve(thread))
        assertTrue(sent[0].started)
        assertEquals("c1", sent[1].thread)
        assertTrue(outbox.isEmpty)
        val create = server.takeRequest()
        assertEquals("/v1/conversations", create.path)
        assertEquals(first.clientId, str((sdkJson.parseToJsonElement(create.body.readUtf8()) as JsonObject)["client_id"]))
        assertEquals("/v1/conversations/c1/messages", server.takeRequest().path)
        // The next new chat starts empty.
        assertTrue(outbox.newThread != thread)
    }

    @Test fun aFailureIsKeptAndOnlyRetriedUnaskedOnceTheServerDedupes() = runBlocking {
        val storage = MemoryStorage()
        val client = testClient(server, this, storage)
        val outbox = client.outbox
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AT_START))
        val item = outbox.add("c1", "hello")
        waitFor { outbox.items("c1").firstOrNull()?.isFailed == true }
        assertTrue(outbox.items("c1").single().retryable)
        // Not until agent44 says a repeat is safe.
        outbox.retryFailed()
        delay(100)
        assertTrue(outbox.items("c1").single().isFailed)
        outbox.awaitSaved()
        assertNotNull(storage.values[MessageOutbox.STORAGE_KEY])

        server.enqueue(MockResponse().setBody(message("m9", item.clientId)))
        outbox.serverDedupes = true
        waitFor { outbox.isEmpty }
        assertEquals(item.clientId, str((sdkJson.parseToJsonElement(lastRequest().body.readUtf8()) as JsonObject)["client_id"]))
        outbox.awaitSaved()
        assertFalse(storage.values.containsKey(MessageOutbox.STORAGE_KEY))
    }

    @Test fun aRefusedMessageIsntRetryable() = runBlocking {
        val client = testClient(server, this)
        server.enqueue(MockResponse().setResponseCode(422).setBody("""{"error":"Too long"}"""))
        client.outbox.add("c1", "x")
        waitFor { client.outbox.items("c1").firstOrNull()?.isFailed == true }
        val failed = client.outbox.items("c1").single()
        assertFalse(failed.retryable)
        assertEquals("Too long", failed.error!!.message)
        client.outbox.discard("c1", failed.clientId)
        assertTrue(client.outbox.isEmpty)
    }

    @Test fun unsentMessagesComeBackAfterARestartAsFailed() = runBlocking {
        val storage = MemoryStorage()
        val first = testClient(server, this, storage)
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AT_START))
        first.outbox.add(first.outbox.newThread, "written offline")
        waitFor { first.outbox.items("new:1").firstOrNull()?.isFailed == true }
        first.outbox.awaitSaved()

        val second = testClient(server, this, storage)
        val restored = second.outbox.items(second.outbox.newThread)
        assertEquals(1, restored.size)
        assertEquals("written offline", restored.single().body)
        assertEquals(OutgoingStatus.FAILED, restored.single().status)
        assertFalse(restored.single().hasError)
    }

    @Test fun settleDropsWhatThePollBroughtBack() = runBlocking {
        val client = testClient(server, this)
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AT_START))
        val item = client.outbox.add("c1", "x")
        waitFor { client.outbox.items("c1").isNotEmpty() && client.outbox.items("c1").first().isFailed }
        client.outbox.settle("c1", listOf(item.clientId))
        assertTrue(client.outbox.isEmpty)
    }

    @Test fun aHeldThreadWaitsAndIsReleasedIntoTheConversationFound() = runBlocking {
        val client = testClient(server, this)
        val outbox = client.outbox
        val thread = outbox.newThread
        outbox.hold(thread)
        val item = outbox.add(thread, "waiting")
        delay(100)
        assertEquals(OutgoingStatus.SENDING, outbox.items(thread).single().status)
        server.enqueue(MockResponse().setBody(message("m1", item.clientId)))
        outbox.release(thread, into = "c7")
        waitFor { outbox.isEmpty }
        assertEquals("/v1/conversations/c7/messages", server.takeRequest().path)
    }

    @Test fun clientIdsAreVersion4Uuids() {
        val id = ai.agent44.api.ConversationsApi.newClientId()
        assertTrue(Regex("^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$").matches(id))
    }
}
