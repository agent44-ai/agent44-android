package ai.agent44

import ai.agent44.engagement.InAppMessageCoordinator
import ai.agent44.engagement.InAppMessagePresenter
import ai.agent44.model.InAppMessage
import ai.agent44.model.InAppMessageEvent
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit

/**
 * An event tracked early in a session must still show its message (found in the Lingoroo
 * app: a survey triggered by `checkout_done` was lost in both of these cases).
 */
class TriggerRaceTest {
    private lateinit var server: MockWebServer

    @Before fun start() {
        server = MockWebServer().apply { start() }
    }

    @After fun stop() = server.shutdown()

    private class Presenter : InAppMessagePresenter {
        val shown = ArrayList<String>()
        var close: (() -> Unit)? = null
        override fun isReady() = true
        override fun present(message: InAppMessage, storeLink: String?, onEvent: (InAppMessageEvent) -> Unit, onClosed: () -> Unit): Boolean {
            shown.add(message.id)
            close = onClosed
            return true
        }
    }

    private val survey = """{"id":"s","kind":"survey","trigger":{"event":"checkout_done"},"survey":{"kind":"rating"}}"""
    private val launch = """{"id":"n","kind":"announcement"}"""

    private fun serve(prompts: String, delayMs: Long = 0): CopyOnWriteArrayList<String> {
        val paths = CopyOnWriteArrayList<String>()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                paths.add("${request.method} ${request.requestUrl!!.encodedPath}")
                if (request.requestUrl!!.encodedPath != "/v1/prompts") return MockResponse().setResponseCode(204)
                return MockResponse().setBody(prompts).setHeadersDelay(delayMs, TimeUnit.MILLISECONDS)
            }
        }
        return paths
    }

    @Test fun anEventDuringTheLaunchFetchShowsItsMessageWhenTheFetchLands() = runBlocking {
        val paths = serve("""{"prompts":[$survey]}""", delayMs = 300)
        val presenter = Presenter()
        val coordinator = InAppMessageCoordinator(testClient(server, this), presenter)
        val checking = async { coordinator.check() }
        repeat(200) { if ("GET /v1/prompts" !in paths) delay(5) }
        assertEquals("fetch in flight", 1, paths.count { it == "GET /v1/prompts" })
        assertNull(coordinator.onEvent("Checkout_Done"))
        assertEquals("s", checking.await()?.id)
        assertEquals(listOf("s"), presenter.shown)
    }

    @Test fun anEventWhileALaunchMessageIsUpShowsItsMessageAfterItCloses() = runBlocking {
        serve("""{"prompts":[$survey,$launch]}""")
        val presenter = Presenter()
        val coordinator = InAppMessageCoordinator(testClient(server, this), presenter)
        assertEquals("n", coordinator.check()?.id)
        assertNull(coordinator.onEvent("checkout_done")) // launch message still up
        assertEquals(listOf("n"), presenter.shown)
        presenter.close!!()
        repeat(200) { if (presenter.shown.size < 2) delay(5) }
        assertEquals(listOf("n", "s"), presenter.shown)
    }

    @Test fun anEventAfterTheLaunchMessageClosesShowsItsMessage() = runBlocking {
        serve("""{"prompts":[$survey,$launch]}""")
        val presenter = Presenter()
        val coordinator = InAppMessageCoordinator(testClient(server, this), presenter)
        coordinator.check()
        presenter.close!!()
        assertEquals("s", coordinator.onEvent("checkout_done")?.id)
        assertEquals(listOf("n", "s"), presenter.shown)
    }

    @Test fun anEventThatWaitedLongerThanAMinuteIsForgotten() = runBlocking {
        serve("""{"prompts":[$survey]}""")
        val presenter = Presenter()
        val coordinator = InAppMessageCoordinator(testClient(server, this), presenter)
        var clock = 1_800_000_000_000L
        coordinator.now = { clock }
        assertNull(coordinator.onEvent("checkout_done")) // nothing fetched yet
        clock += InAppMessageCoordinator.PENDING_EVENT_MILLIS + 1
        assertNull(coordinator.check())
        assertEquals(emptyList<String>(), presenter.shown)
    }
}
