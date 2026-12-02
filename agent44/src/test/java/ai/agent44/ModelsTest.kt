package ai.agent44

import ai.agent44.api.ConversationsApi
import ai.agent44.core.parseIsoDate
import ai.agent44.core.sdkJson
import ai.agent44.model.CarouselContent
import ai.agent44.model.ConversationThread
import ai.agent44.model.Doc
import ai.agent44.model.FieldContent
import ai.agent44.model.InAppMessage
import ai.agent44.model.InAppMessageAction
import ai.agent44.model.InAppMessageFrequency
import ai.agent44.model.InAppMessageKind
import ai.agent44.model.InAppMessageStyle
import ai.agent44.model.LauncherPosition
import ai.agent44.model.MediaResolver
import ai.agent44.model.MessageAuthor
import ai.agent44.model.MessageContent
import ai.agent44.model.MessengerSettings
import ai.agent44.model.PickerContent
import ai.agent44.model.publicArticleId
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TimeZone

class ModelsTest {
    private fun json(text: String) = sdkJson.parseToJsonElement(text) as JsonObject

    @Test fun everyNodeOfTheContentContractParses() {
        val text = javaClass.classLoader!!.getResource("every_node.json")!!.readText()
        val doc = Doc.fromJson(sdkJson.parseToJsonElement(text))
        val types = doc.content.map { it.type }.toSet()
        assertTrue(types.containsAll(listOf("heading", "paragraph", "orderedList", "blockquote", "codeBlock")))
        val marks = doc.content[1].content.flatMap { n -> n.marks.map { it.type } }.toSet()
        assertEquals(setOf("bold", "italic", "underline", "strike", "code", "link"), marks)
        assertEquals(3, doc.content.first { it.type == "orderedList" }.intAttr("start"))
        assertTrue(doc.plainText.contains("Getting started"))
    }

    @Test fun unknownContentIsSkipped() {
        assertNull(MessageContent.fromJson(json("""{"type":"hologram"}""")))
        assertNull(MessageContent.fromJson(json("""{"type":"picker","id":"x","choices":[]}""")))
        val picker = MessageContent.fromJson(json("""{"type":"picker","id":"topic","text":"About?","choices":[{"value":"a","label":"A","selected":true,"icon":"💳"},{"value":"b"}]}""")) as PickerContent
        assertEquals("a", picker.selected?.value)
        assertEquals("b", picker.choices[1].label)
        val field = MessageContent.fromJson(json("""{"type":"field","id":"email","text":"Email?","explain":"you@x.com"}""")) as FieldContent
        assertNull(field.value)
        val carousel = MessageContent.fromJson(json("""{"type":"carousel","text":"Pick","targets":[{"title":"One","actions":[{"url":"https://x.io"}]}]}""")) as CarouselContent
        assertEquals("https://x.io", carousel.targets[0].actions[0].label)
    }

    @Test fun aThreadKeepsTheRawTimestampsAndClientIds() {
        val thread = ConversationThread.fromJson(
            json(
                """{"conversation":{"id":"c1","status":"closed","rating_requested":true,"typing":{"author":"agent","name":"Ana"}},
                "messages":[{"id":"m1","author":"agent","author_name":"Ana","body":"Hi [1]","created_at":"2026-11-25T10:00:00.123456Z",
                "sources":[{"n":1,"title":"Refunds","url":"https://acme.agent44.ai/help-center/articles/abc123def4-refunds"}],"client_id":"ABC"},
                {"id":"m2","author":"robot","created_at":"2026-11-25T10:00:00Z"}],"has_more":true}""",
            ),
            pollAfterMillis = 2000,
        )!!
        assertTrue(thread.conversation.isClosed)
        assertTrue(thread.conversation.ratingRequested)
        assertTrue(thread.conversation.typing!!.isAgent)
        assertEquals(1, thread.messages.size)
        assertEquals("2026-11-25T10:00:00.123456Z", thread.messages[0].createdAtRaw)
        assertEquals("abc", thread.messages[0].clientId)
        assertEquals(MessageAuthor.AGENT, thread.messages[0].author)
        assertTrue(thread.hasMore)
        assertEquals(2000L, thread.pollAfterMillis)
    }

    @Test fun messengerSettings() {
        val s = MessengerSettings.fromJson(
            json(
                """{"name":"Acme","brand_color":"#2f6bff","team":{"online":true,"reply_time":"minutes","expected_reply":"Usually replies in a few minutes",
                "avatars":[{"name":"A"},{"name":"B"},{"name":"C"},{"name":"D"}]},"messenger":{"position":"left","intro":"We usually reply within minutes"},
                "ai_agent":{"name":"Ana"},"idempotent_sends":true}""",
            ),
        )
        assertEquals(3, s.team.size)
        assertEquals(LauncherPosition.LEFT, s.position)
        assertEquals("Ana", s.aiAgentName)
        assertTrue(s.idempotentSends)
        assertTrue(s.showHelp)
        assertTrue(s.showUpdates)
        assertFalse(MessengerSettings.fromJson(json("""{"name":"x","messenger":{"show_updates":false}}""")).showUpdates)
        assertTrue(s.introMentionsReplyTime)
    }

    @Test fun inAppMessages() {
        val media = MediaResolver("https://acme.agent44.ai/m", "/media/x")
        val force = InAppMessage.fromJson(json("""{"id":"p1","kind":"force_update","title":"Update","primary":{"label":"Update now","action":"open_store"}}"""), media)!!
        assertEquals(InAppMessageKind.FORCE_UPDATE, force.kind)
        assertFalse(force.dismissible)
        assertEquals(InAppMessageAction.OPEN_STORE, force.primary.action)
        val banner = InAppMessage.fromJson(json("""{"id":"p2","kind":"announcement","style":"banner","frequency":"until_clicked","secondary":{}}"""), media)!!
        assertEquals(InAppMessageStyle.BANNER, banner.style)
        assertEquals(InAppMessageFrequency.UNTIL_CLICKED, banner.frequency)
        assertEquals("Not now", banner.secondary!!.label)
        assertTrue(banner.dismissible)
        assertNull(InAppMessage.fromJson(json("""{"id":"p3","kind":"survey"}"""), media))
    }

    @Test fun mediaPathsResolveAndSize() {
        val media = MediaResolver("https://acme.agent44.ai/help-center/media", "/media/help/c1")
        assertEquals("https://acme.agent44.ai/help-center/media/f?w=512", media.resolve("/media/help/c1/f", 400))
        assertEquals("https://elsewhere.io/x.png", media.resolve("https://elsewhere.io/x.png", 400))
        assertNull(media.resolve("/other/f"))
    }

    @Test fun isoDatesKeepMilliseconds() {
        val date = parseIsoDate("2026-11-25T10:00:00.123456Z")!!
        val cal = java.util.Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { time = date }
        assertEquals(123, cal.get(java.util.Calendar.MILLISECOND))
        assertEquals(10, cal.get(java.util.Calendar.HOUR_OF_DAY))
        assertEquals(parseIsoDate("2026-11-25T12:00:00+02:00"), parseIsoDate("2026-11-25T10:00:00Z"))
        assertNull(parseIsoDate("yesterday"))
    }

    @Test fun articleIdsInUrls() {
        assertEquals("abc123def4", publicArticleId("https://acme.agent44.ai/help-center/articles/abc123def4-refunds?x=1"))
        assertNull(publicArticleId("https://acme.agent44.ai/blog/abc123def4"))
    }

    @Test fun pollAfterAndAttachmentTypes() {
        assertEquals(5000L, ConversationsApi.pollAfterHeader(" 5 "))
        assertNull(ConversationsApi.pollAfterHeader("0"))
        assertNull(ConversationsApi.pollAfterHeader("3601"))
        assertEquals("image/jpeg", ConversationsApi.contentTypeFor("Photo.JPG"))
        assertEquals("text/plain", ConversationsApi.contentTypeFor("app.log"))
        assertNull(ConversationsApi.contentTypeFor("setup.exe"))
        assertNotNull(ConversationsApi.ALLOWED_TYPES)
    }
}
