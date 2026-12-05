package ai.agent44

import ai.agent44.core.MemoryStorage
import ai.agent44.ui.Agent44Strings
import ai.agent44.ui.Agent44Theme
import ai.agent44.ui.LocalScope
import ai.agent44.ui.Navigator
import ai.agent44.ui.Route
import ai.agent44.ui.RouteScreen
import ai.agent44.ui.SdkTheme
import ai.agent44.ui.UiScope
import ai.agent44.model.PickerChoice
import ai.agent44.model.PickerContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Renders the SDK's screens against a fake agent44, to catch crashes and wiring mistakes. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w400dp-h2000dp")
class ScreensSmokeTest {
    @get:Rule val compose = androidx.compose.ui.test.junit4.createAndroidComposeRule<androidx.activity.ComponentActivity>()
    private lateinit var server: MockWebServer
    private lateinit var client: Agent44Client
    private val requests = java.util.concurrent.CopyOnWriteArrayList<String>()

    private val settings = """{"name":"Acme","brand_color":"#2f6bff","team":{"online":true,"expected_reply":"Usually replies in a few minutes","avatars":[{"name":"Priya"}]},
        "messenger":{"greeting":"Hi Ada","intro":"Ask us anything"},"ai_agent":{"name":"Ana"},"csat":true,"idempotent_sends":true,
        "help_center":{"name":"Acme help","url":"https://acme.agent44.ai/help-center","ai_answers":true}}"""

    @Before fun start() {
        ai.agent44.ui.brandDotsAnimate = false
        ai.agent44.ui.horizonAnimates = false
        ai.agent44.ui.Agent44Motion.animate = false
        server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path!!.substringBefore('?')
                requests.add("${request.method} $path")
                return when {
                    path == "/v1/messenger" -> json(settings)
                    path == "/v1/conversations" && request.method == "GET" -> json(
                        """{"conversations":[{"id":"c1","status":"open","last_message_preview":"We fixed it","last_message_author":"teammate","unread":true,"created_at":"2026-11-25T09:00:00Z","last_message_at":"2026-11-25T10:00:00Z"}]}""",
                    )
                    path == "/v1/conversations/c1" -> json(
                        """{"conversation":{"id":"c1","status":"closed","rating_requested":true},"messages":[
                        {"id":"m1","author":"user","body":"It crashes","created_at":"2026-11-25T09:00:00.000001Z","client_id":"x"},
                        {"id":"m2","author":"agent","author_name":"Ana","body":"Try this [1]","created_at":"2026-11-25T09:00:01Z","sources":[{"n":1,"title":"Fixing crashes","url":"https://acme.agent44.ai/help-center/articles/abc123def4-crashes"}]},
                        {"id":"m3","author":"teammate","author_name":"Priya","body":"Pick one","created_at":"2026-11-25T09:00:02Z","content":{"type":"picker","id":"topic","text":"Which?","choices":[{"value":"a","label":"Option A"}]}}
                        ],"has_more":false}""",
                    ).setHeader("X-A44-Poll-After", "30")
                    path == "/v1/posts" -> json("""{"posts":[{"id":"p1","title":"Big news","excerpt":"Read on","published_at":"2026-11-20T00:00:00Z"}]}""")
                    path == "/v1/changelog" -> json("""{"entries":[{"id":"e1","title":"Dark mode","labels":["new"],"published_at":"2026-11-20T00:00:00Z","doc":{"type":"doc","content":[{"type":"paragraph","content":[{"type":"text","text":"It's here"}]}]}}]}""")
                    path == "/v1/help" -> json("""{"name":"Acme help","tabs":[{"id":"t1","name":"Docs"},{"id":"t2","name":"API"}],"search_placeholder":"Search Acme"}""")
                    path == "/v1/help/collections" -> json("""{"collections":[{"id":"col1","name":"Getting started","article_count":3}]}""")
                    path == "/v1/help/articles" -> json("""{"articles":[{"id":"abc123def4","title":"Install the app","url":"https://acme.agent44.ai/help-center/articles/abc123def4-install"}]}""")
                    else -> MockResponse().setResponseCode(204)
                }
            }
        }
        server.start()
        runBlocking {
            client = Agent44Client.create(
                KEY, MemoryStorage(), testDevice, CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
                apiBaseUrl = server.url("/").toString().trimEnd('/'),
            )
        }
    }

    @After fun stop() = server.shutdown()

    private fun json(body: String) = MockResponse().setBody(body).setHeader("Content-Type", "application/json")

    private fun show(route: Route) {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        compose.setContent {
            SdkTheme(Agent44Theme(), "#2f6bff") {
                val scope = UiScope(context, client, Agent44Strings(context), null, Agent44Theme(), emptySet(), Navigator(route) {})
                CompositionLocalProvider(LocalScope provides scope) { RouteScreen(route) }
            }
        }
    }

    private fun waitForText(text: String) = compose.waitUntil(5_000) { compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }

    @Test fun theMessengerHomeLoads() {
        show(Route.Messenger())
        waitForText("Hi Ada")
        compose.onNodeWithText("Send us a message").assertExists()
        compose.onNodeWithText("We fixed it", substring = true).assertExists()
        compose.onNodeWithText("Big news").assertExists()
        compose.onNodeWithText("Dark mode").assertExists()
        compose.onNodeWithText("Messages").performClick()
        waitForText("Ask a question")
    }

    @Config(qualifiers = "w1280dp-h800dp")
    @Test fun onATabletTheCloseButtonStaysPutBetweenTabs() {
        show(Route.Messenger())
        waitForText("Hi Ada")
        fun close() = compose.onNodeWithContentDescription("Close").fetchSemanticsNode().boundsInRoot
        val home = close()
        compose.onNodeWithText("Messages").performClick()
        waitForText("Ask a question")
        assertEquals(home, close())
    }

    @Test fun aConversationShowsItsMessagesRichContentAndRating() {
        show(Route.Conversation("c1"))
        waitForText("It crashes")
        compose.onNodeWithText("Try this", substring = true).assertExists()
        compose.onNodeWithText("Option A").assertExists()
        compose.onNodeWithText("How did we do?").assertExists()
        compose.onNodeWithText("Fixing crashes", substring = true).assertExists()
    }

    @Test fun aNewConversationShowsWelcomeAndLocalMessages() {
        client.setWelcomeMessages(listOf(ai.agent44.model.TextContent("Welcome!")))
        client.showMessage(PickerContent("q", "What about?", listOf(PickerChoice("b", "Billing"))))
        show(Route.NewConversation("Prefilled"))
        waitForText("Welcome!")
        compose.onNodeWithText("Billing").assertExists()
        compose.onNodeWithText("Prefilled").assertExists()
    }

    @Test fun theHelpCenterShowsTabsCollectionsAndArticles() {
        show(Route.HelpCenter())
        waitForText("Getting started")
        compose.onNodeWithText("API").assertExists()
        compose.onAllNodesWithText("Install the app").onFirst().assertExists()
        compose.onNodeWithText("Search Acme").assertExists()
    }

    @Test fun theChangelogListsUpdates() {
        show(Route.Changelog)
        waitForText("Dark mode")
    }
}
