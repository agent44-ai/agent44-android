package ai.agent44

import ai.agent44.core.sdkJson
import ai.agent44.core.str
import ai.agent44.messenger.OutboxSent
import ai.agent44.model.Message
import ai.agent44.model.MessageAuthor
import ai.agent44.model.MessageContent
import ai.agent44.model.MessengerSettings
import ai.agent44.model.PickerContent
import ai.agent44.model.PickerStyle
import ai.agent44.model.SenderKind
import ai.agent44.ui.messenger.ChatEntry
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Date

class WorkflowsTest {
    private lateinit var server: MockWebServer

    @Before fun start() { server = MockWebServer().apply { start() } }

    @After fun stop() = server.shutdown()

    private fun json(text: String) = sdkJson.parseToJsonElement(text) as JsonObject

    private val settingsJson = """{"name":"Acme","starter":{"workflow":"welcome","version":3,"sender":{"name":"Acme","kind":"workflow"},
        "messages":[{"type":"text","text":"Hi there"},{"type":"picker","id":"q1","text":"What brings you here?","style":"quick_replies",
        "choices":[{"value":"billing","label":"Billing"},{"value":"bug","label":"A bug"}]}]}}"""

    @Test fun theStarterIsReadFromTheMessenger() {
        val starter = MessengerSettings.fromJson(json(settingsJson)).starter!!
        assertEquals("welcome", starter.workflow)
        assertEquals(3, starter.version)
        assertEquals(SenderKind.WORKFLOW, starter.senderKind)
        assertEquals("What brings you here?", starter.question?.text)
        assertTrue(starter.question!!.isQuickReplies)
        assertEquals(mapOf("workflow" to "welcome", "version" to 3, "choice" to "bug"), starter.answer("bug").toJson())
        // A starter with no messages, or none at all, is no starter.
        assertNull(MessengerSettings.fromJson(json("""{"name":"Acme","starter":{"workflow":"w","version":1,"messages":[]}}""")).starter)
        assertNull(MessengerSettings.fromJson(json("""{"name":"Acme"}""")).starter)
    }

    @Test fun senderKindIsReadForAgentMessagesOnly() {
        fun message(author: String, kind: String?) = Message.fromJson(
            json("""{"id":"m","author":"$author","body":"hi","created_at":"2026-11-25T10:00:00Z"${kind?.let { ",\"sender_kind\":\"$it\"" } ?: ""}}"""),
        )!!
        assertEquals(SenderKind.WORKFLOW, message("agent", "workflow").senderKind)
        assertFalse(message("agent", "workflow").isFromAiAgent)
        assertTrue(message("agent", "ai_agent").isFromAiAgent)
        // An older server sends none: an agent message is the AI agent.
        assertTrue(message("agent", null).isFromAiAgent)
        assertNull(message("teammate", "workflow").senderKind)
        assertFalse(message("teammate", null).isFromAiAgent)
    }

    @Test fun pickerStyleRoundTrips() {
        val picker = MessageContent.fromJson(
            json("""{"type":"picker","id":"q","text":"Pick","style":"quick_replies","choices":[{"value":"a","label":"A"}]}"""),
        ) as PickerContent
        assertEquals(PickerStyle.QUICK_REPLIES, picker.style)
        assertEquals("quick_replies", picker.toJson()["style"])
        val buttons = MessageContent.fromJson(json("""{"type":"picker","id":"q","text":"Pick","choices":[{"value":"a"}]}""")) as PickerContent
        assertEquals(PickerStyle.BUTTONS, buttons.style)
        assertFalse(buttons.toJson().containsKey("style"))
    }

    @Test fun starterEntriesAndQuickReplies() {
        val starter = MessengerSettings.fromJson(json(settingsJson)).starter!!
        val entries = ChatEntry.starter(starter, Date())
        assertEquals(listOf("Hi there", "What brings you here?"), entries.map { it.body })
        assertTrue(entries.all { it.isStarter && !it.isAiAgent })
        assertEquals("q1", ChatEntry.quickReplies(entries)?.id)
        // A stored question shows its text alone (its body also lists the choices).
        val stored = Message.fromJson(
            json("""{"id":"m1","author":"agent","sender_kind":"workflow","body":"Pick one\n• A","created_at":"2026-11-25T10:00:00Z",
                "content":{"type":"picker","id":"q","text":"Pick one","style":"quick_replies","choices":[{"value":"a","label":"A"}]}}"""),
        )!!
        val entry = ChatEntry.fromMessage(stored, null, emptyMap())
        assertEquals("Pick one", entry.body)
        assertNotNull(ChatEntry.quickReplies(listOf(entry)))
        // Gone once answered, or once the user's message comes after it.
        val answered = (entry.content as PickerContent).let { p -> p.copy(choices = p.choices.map { it.copy(selected = true) }) }
        assertNull(ChatEntry.quickReplies(listOf(ChatEntry.fromMessage(stored, answered, emptyMap()))))
        val mine = ChatEntry("u", MessageAuthor.USER, null, null, "A", createdAt = Date())
        assertNull(ChatEntry.quickReplies(listOf(entry, mine)))
    }

    @Test fun theFirstMessageCarriesTheStarter() = runBlocking {
        val client = testClient(server, this)
        val outbox = client.outbox
        val sent = mutableListOf<OutboxSent>()
        outbox.addSentListener { sent.add(it) }
        server.enqueue(MockResponse().setBody("""{"conversation":{"id":"c1","status":"open"},"messages":[]}"""))
        val starter = MessengerSettings.fromJson(json(settingsJson)).starter!!
        outbox.add(outbox.newThread, "Billing", starter = starter.answer("billing"))
        var waited = 0
        while (sent.isEmpty() && waited++ < 200) delay(20)
        assertEquals("c1", sent.single().opened?.conversation?.id)
        val body = sdkJson.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject
        val sentStarter = body["starter"]!!.jsonObject
        assertEquals("welcome", str(sentStarter["workflow"]))
        assertEquals("billing", str(sentStarter["choice"]))
        // Typed: the starter goes without a choice.
        assertNull(starter.answer().choice)
    }
}
