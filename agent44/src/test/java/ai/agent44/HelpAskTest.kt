package ai.agent44

import ai.agent44.model.AskDelta
import ai.agent44.model.AskDone
import ai.agent44.model.AskFailed
import ai.agent44.model.AskFailure
import ai.agent44.model.AskSources
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class HelpAskTest {
    private lateinit var server: MockWebServer

    @Before fun start() { server = MockWebServer().apply { start() } }

    @After fun stop() = server.shutdown()

    @Test fun anAnswerStreamsAndSkipsHeartbeats() = runBlocking {
        val client = testClient(server, this)
        server.enqueue(
            MockResponse().setBody(
                """{"status":"thinking"}
{"sources":[{"n":1,"title":"Refunds","href":"https://acme.agent44.ai/help-center/articles/abc123def4-refunds"}]}
{"delta":"You can "}
{"delta":"get a refund [1]."}
{"done":true,"answered":true,"answerId":"a1"}
""",
            ),
        )
        val events = client.help.ask("How do refunds work?").toList()
        assertEquals(4, events.size)
        assertEquals("abc123def4", (events[0] as AskSources).sources[0].articleId)
        assertEquals("You can get a refund [1].", events.filterIsInstance<AskDelta>().joinToString("") { it.text })
        assertEquals(AskDone(true, "a1"), events.last())
        val request = server.takeRequest()
        assertTrue(request.path!!.startsWith("/v1/help/ask?platform=android&app_version=4.2.0"))
        assertTrue(request.body.readUtf8().contains("\"device_id\""))
    }

    @Test fun aStreamThatStopsEarlyIsInterrupted() = runBlocking {
        val client = testClient(server, this)
        server.enqueue(MockResponse().setBody("{\"delta\":\"Half\"}\n"))
        val events = client.help.ask("Question?").toList()
        assertEquals(AskFailure.INTERRUPTED, (events.last() as AskFailed).reason)
    }

    @Test fun overTheLimitIsLimitedNotAFailure() = runBlocking {
        val client = testClient(server, this)
        server.enqueue(MockResponse().setResponseCode(429).setBody("""{"error":"Too many questions"}"""))
        val failed = client.help.ask("Question?").toList().single() as AskFailed
        assertTrue(failed.limited)
        assertEquals(AskFailure.REJECTED, failed.reason)
        assertEquals("Too many questions", failed.message)
    }

    @Test fun shortQuestionsArentSent() = runBlocking {
        val client = testClient(server, this)
        val failed = client.help.ask(" a ").toList().single() as AskFailed
        assertTrue(failed.message.contains("3 characters"))
        assertEquals(0, server.requestCount)
    }
}
