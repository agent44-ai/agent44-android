package ai.agent44

import ai.agent44.api.DevicesApi
import ai.agent44.core.integer
import ai.agent44.core.sdkJson
import ai.agent44.core.str
import ai.agent44.engagement.InAppMessageCoordinator
import ai.agent44.engagement.InAppMessagePresenter
import ai.agent44.engagement.pushImageUrl
import ai.agent44.model.InAppMessage
import ai.agent44.model.InAppMessageAction
import ai.agent44.model.InAppMessageEvent
import ai.agent44.model.InAppMessageKind
import ai.agent44.model.InAppSurvey
import ai.agent44.model.InAppSurveyKind
import ai.agent44.model.MediaResolver
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import kotlinx.serialization.json.JsonObject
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
import java.util.TimeZone
import java.util.concurrent.CopyOnWriteArrayList

class EngagementGapsTest {
    private lateinit var server: MockWebServer

    @Before fun start() { server = MockWebServer().apply { start() } }

    @After fun stop() = server.shutdown()

    private fun parse(text: String) = InAppMessage.fromJson(sdkJson.parseToJsonElement(text) as JsonObject, MediaResolver.NONE)

    private fun body(request: RecordedRequest) = sdkJson.parseToJsonElement(request.body.readUtf8()) as JsonObject

    @Test fun capabilitiesGoSortedAndPushOnlyOnceGranted() = runBlocking {
        val client = testClient(server, this)
        server.enqueue(MockResponse().setBody("""{"prompts":[]}"""))
        client.engagement.inAppMessages()
        val plain = server.takeRequest().requestUrl!!
        assertNull("a headless client declares nothing by itself", plain.queryParameter("caps"))
        assertNull(plain.queryParameter("push"))

        client.engagement.capabilities = setOf("triggers", "survey", "deep_link")
        client.engagement.pushGranted = { true }
        server.enqueue(MockResponse().setBody("""{"prompts":[]}"""))
        client.engagement.inAppMessages()
        val url = server.takeRequest().requestUrl!!
        assertEquals("deep_link,survey,triggers", url.queryParameter("caps"))
        assertEquals("granted", url.queryParameter("push"))
    }

    @Test fun aSurveyAnswerCarriesWhatWasGiven() = runBlocking {
        val client = testClient(server, this)
        server.enqueue(MockResponse().setResponseCode(204))
        client.engagement.respondToSurvey("p1", score = 9, comment = "  Love it ")
        val first = server.takeRequest()
        assertEquals("/v1/prompts/p1/response", first.path)
        val sent = body(first)
        assertEquals(setOf("score", "comment", "app_version"), sent.keys)
        assertEquals(9, integer(sent["score"]))
        assertEquals("Love it", str(sent["comment"]))
        assertEquals("4.2.0", str(sent["app_version"]))

        server.enqueue(MockResponse().setResponseCode(204))
        client.engagement.respondToSurvey("p1", choice = 0)
        val second = body(server.takeRequest())
        assertEquals(setOf("choice", "app_version"), second.keys)
        assertEquals(0, integer(second["choice"]))

        try {
            client.engagement.respondToSurvey("p1", comment = "  ")
            fail("an empty answer is refused")
        } catch (e: IllegalArgumentException) {
            // nothing was sent
        }
        assertEquals(2, server.requestCount)
    }

    @Test fun aDeviceRegistersWithItsTimeZone() = runBlocking {
        val http = testHttp(server)
        server.enqueue(MockResponse().setResponseCode(204))
        DevicesApi(http, { testDevice }, { TimeZone.getTimeZone("Australia/Sydney") }).register("fcm-token")
        val sydney = body(server.takeRequest())
        assertEquals("Australia/Sydney", str(sydney["timezone"]))
        assertTrue(integer(sydney["utc_offset_minutes"]) in setOf(600, 660))

        server.enqueue(MockResponse().setResponseCode(204))
        DevicesApi(http, { testDevice }, { TimeZone.getTimeZone("GMT-05:00") }).register("fcm-token")
        val fixed = body(server.takeRequest())
        assertNull("a fixed offset has no IANA name", fixed["timezone"])
        assertEquals(-300, integer(fixed["utc_offset_minutes"]))
    }

    @Test fun parsesASurveyItsTriggerAndTheNewActions() {
        val survey = parse(
            """{"id":"p1","kind":"survey","trigger":{"event":"Order_Placed"},"survey":{"kind":"rating","options":[],"comment":true,"store_threshold":4}}""",
        )!!
        assertEquals(InAppMessageKind.SURVEY, survey.kind)
        assertEquals("Order_Placed", survey.triggerEvent)
        assertEquals(InAppSurvey(InAppSurveyKind.RATING, emptyList(), true, 4), survey.survey)

        assertEquals(
            InAppMessageAction.DEEP_LINK,
            parse("""{"id":"p","kind":"announcement","primary":{"label":"Go","action":"deep_link","url":"myapp://x"}}""")!!.primary.action,
        )
        val push = parse("""{"id":"p","kind":"announcement","primary":{"label":"Go","action":"request_push"}}""")!!
        assertEquals(InAppMessageAction.REQUEST_PUSH, push.primary.action)
        val chat = parse("""{"id":"p","kind":"announcement","primary":{"label":"Chat","action":"open_chat"}}""")!!
        assertEquals(InAppMessageAction.OPEN_CHAT, chat.primary.action)
        assertNull(push.triggerEvent)
    }

    @Test fun aSurveyThisVersionCannotAskIsSkipped() {
        assertNull(parse("""{"id":"p","kind":"survey"}"""))
        assertNull(parse("""{"id":"p","kind":"survey","survey":{"kind":"matrix"}}"""))
        assertNull(parse("""{"id":"p","kind":"survey","survey":{"kind":"choice","options":[]}}"""))
        // A threshold only means something for stars.
        assertNull(parse("""{"id":"p","kind":"survey","survey":{"kind":"nps","store_threshold":5}}""")!!.survey!!.storeThreshold)
    }

    @Test fun aCampaignImageMustBeHttps() {
        assertEquals("https://cdn.test/a.png", pushImageUrl(mapOf("a44_image" to " https://cdn.test/a.png ")))
        assertNull(pushImageUrl(mapOf("a44_image" to "http://cdn.test/a.png")))
        assertNull(pushImageUrl(mapOf("a44_image" to "file:///etc/passwd")))
        assertNull(pushImageUrl(emptyMap()))
    }

    /** Shows nothing; records what it was asked to show, and closes it when told. */
    private class FakePresenter : InAppMessagePresenter {
        val shown = ArrayList<String>()
        var events: ((InAppMessageEvent) -> Unit)? = null
        var close: (() -> Unit)? = null

        override fun isReady() = true

        override fun present(message: InAppMessage, storeLink: String?, onEvent: (InAppMessageEvent) -> Unit, onClosed: () -> Unit): Boolean {
            shown.add(message.id)
            events = onEvent
            close = onClosed
            return true
        }
    }

    private fun serve(prompts: String): CopyOnWriteArrayList<String> {
        val paths = CopyOnWriteArrayList<String>()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                paths.add("${request.method} ${request.requestUrl!!.encodedPath}")
                return if (request.requestUrl!!.encodedPath == "/v1/prompts") MockResponse().setBody(prompts) else MockResponse().setResponseCode(204)
            }
        }
        return paths
    }

    @Test fun aTriggeredMessageWaitsForItsEventAndShowsOnce() = runBlocking {
        val paths = serve("""{"prompts":[{"id":"t","kind":"announcement","trigger":{"event":"Order_Placed"}},{"id":"n","kind":"announcement"}]}""")
        val client = testClient(server, this)
        val presenter = FakePresenter()
        val coordinator = InAppMessageCoordinator(client, presenter)
        assertEquals("the triggered one isn't for launch", "n", coordinator.check()?.id)
        assertNull(coordinator.onEvent("something_else"))
        // While the launch message is up, the event's message doesn't cover it...
        assertNull(coordinator.onEvent(" order_placed "))
        assertEquals(listOf("n"), presenter.shown)
        // ...and shows once it closes.
        presenter.close!!()
        repeat(200) { if (presenter.shown.size < 2) delay(5) }
        assertEquals(listOf("n", "t"), presenter.shown)
        presenter.close!!()
        assertNull("once per launch", coordinator.onEvent("order_placed"))
        assertEquals(listOf("n", "t"), presenter.shown)
        assertEquals("an event asks the server nothing", 1, paths.count { it == "GET /v1/prompts" })
    }

    @Test fun aSurveysClickIsNotTrackedTwice() = runBlocking {
        val paths = serve("""{"prompts":[{"id":"s","kind":"survey","survey":{"kind":"nps"}}]}""")
        val client = testClient(server, this)
        val presenter = FakePresenter()
        val coordinator = InAppMessageCoordinator(client, presenter)
        assertEquals("s", coordinator.check()?.id)
        presenter.events!!(InAppMessageEvent.SHOWN)
        presenter.events!!(InAppMessageEvent.CLICKED)
        // The recording runs on the client's scope: let it finish.
        repeat(200) { if ("s" !in client.identity.readSet("in_app.clicked")) { yield(); Thread.sleep(5) } }
        assertTrue("s" in client.identity.readSet("in_app.clicked"))
        assertEquals("shown only: the server counts the answer as the click", 1, paths.count { it == "POST /v1/prompts/s/events" })
        assertFalse(paths.any { it.endsWith("/response") })
    }
}
