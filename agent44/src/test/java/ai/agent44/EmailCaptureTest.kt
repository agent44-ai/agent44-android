package ai.agent44

import ai.agent44.core.Agent44Exception
import ai.agent44.core.sdkJson
import ai.agent44.core.str
import ai.agent44.messenger.EmailCapture
import ai.agent44.model.Conversation
import ai.agent44.model.FieldContent
import ai.agent44.model.MessageContent
import ai.agent44.model.SavedEmail
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

class EmailCaptureTest {
    private lateinit var server: MockWebServer

    @Before fun start() {
        server = MockWebServer().apply { start() }
        EmailCapture.reset()
    }

    @After fun stop() = server.shutdown()

    private fun conversation(json: String) = Conversation.fromJson(sdkJson.parseToJsonElement(json) as JsonObject)!!

    @Test fun conversationsCarryAskEmail() {
        assertTrue(conversation("""{"id":"c1","status":"open","ask_email":true}""").askEmail)
        assertFalse(conversation("""{"id":"c1","status":"open"}""").askEmail)
        assertFalse(conversation("""{"id":"c1","status":"open","ask_email":"yes"}""").askEmail)
    }

    @Test fun saveEmailPostsTheTrimmedAddress() = runBlocking {
        val client = testClient(server, this)
        server.enqueue(MockResponse().setBody("""{"email":"ana@example.com","confirmed":false}"""))
        val saved = client.conversations.saveEmail("c 1", "  ana@example.com ")
        assertEquals(SavedEmail("ana@example.com", false), saved)
        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/v1/conversations/c%201/email", request.path)
        val body = sdkJson.parseToJsonElement(request.body.readUtf8()) as JsonObject
        assertEquals("ana@example.com", str(body["email"]))
        try {
            client.conversations.saveEmail("c1", "  ")
            fail()
        } catch (_: IllegalArgumentException) {
        }
    }

    @Test fun aRefusedAddressIsA422() = runBlocking {
        val client = testClient(server, this)
        server.enqueue(MockResponse().setResponseCode(422).setBody("""{"error":"That doesn't look like an email address.","field":"email"}"""))
        try {
            client.conversations.saveEmail("c1", "nope@x")
            fail()
        } catch (e: Agent44Exception) {
            assertEquals(422, e.statusCode)
        }
        assertEquals(1, server.requestCount)
    }

    @Test fun theCardShowsWhileAskedAndAfterSavingButNotAfterNoThanks() {
        val asked = conversation("""{"id":"c1","status":"open","ask_email":true}""")
        val notAsked = conversation("""{"id":"c1","status":"open","ask_email":false}""")
        val closed = conversation("""{"id":"c1","status":"closed","ask_email":true}""")
        assertTrue(EmailCapture.showsCard(asked))
        assertFalse(EmailCapture.showsCard(notAsked))
        assertFalse(EmailCapture.showsCard(closed))
        assertFalse(EmailCapture.showsCard(null))

        EmailCapture.remember("c1", SavedEmail("ana@example.com", true))
        assertTrue(EmailCapture.showsCard(notAsked))
        assertEquals(true, EmailCapture.saved("c1")?.confirmed)

        EmailCapture.reset()
        EmailCapture.dismiss("c1")
        assertFalse(EmailCapture.showsCard(asked))
        assertNull(EmailCapture.saved("c1"))

        assertTrue(EmailCapture.looksLikeEmail(" ana@example.com "))
        assertFalse(EmailCapture.looksLikeEmail("ana@example"))
        assertFalse(EmailCapture.looksLikeEmail("ana example.com"))
    }

    @Test fun emailFieldsKeepTheirFormat() {
        val json = sdkJson.parseToJsonElement("""{"type":"field","id":"email","text":"Your email?","explain":"","format":"email"}""") as JsonObject
        val field = MessageContent.fromJson(json) as FieldContent
        assertTrue(field.isEmail)
        val answered = field.copy(value = "ana@example.com")
        assertEquals("email", answered.toJson()["format"])
        assertTrue(answered.isEmail)
        val other = MessageContent.fromJson(sdkJson.parseToJsonElement("""{"type":"field","id":"x","text":"?","format":"phone"}""") as JsonObject) as FieldContent
        assertFalse(other.isEmail)
        assertNull(other.toJson()["format"])
    }
}
