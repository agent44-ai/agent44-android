package ai.agent44.api

import ai.agent44.core.Agent44Exception
import ai.agent44.core.Agent44Http
import ai.agent44.core.list
import ai.agent44.core.obj
import ai.agent44.model.ContentAnswer
import ai.agent44.model.Conversation
import ai.agent44.model.ConversationThread
import ai.agent44.model.Message
import ai.agent44.model.MessengerSettings
import ai.agent44.model.SavedEmail
import ai.agent44.model.StarterAnswer
import ai.agent44.model.UploadedAttachment
import kotlinx.serialization.json.JsonObject
import java.net.URLEncoder
import java.security.SecureRandom

internal fun enc(value: String): String = URLEncoder.encode(value, "UTF-8").replace("+", "%20")

/** The messenger: settings, conversations, messages and attachments. */
class ConversationsApi internal constructor(
    private val http: Agent44Http,
    private val onSettings: ((MessengerSettings) -> Unit)? = null,
) {
    /**
     * What the app's chat can draw, sent with every message the user writes so agent44 knows
     * what it may send back: `confirm_card` ([ai.agent44.model.ConfirmContent]) lets the AI
     * agent ask the user to confirm an action. Empty by default; `Agent44.configure` declares
     * what the SDK's own screens draw. A custom chat that draws confirm cards adds it.
     */
    @Volatile
    var capabilities: Set<String> = emptySet()

    /** The workspace's name, look and availability. */
    suspend fun settings(): MessengerSettings {
        val settings = MessengerSettings.fromJson(http.getJson("/v1/messenger"))
        onSettings?.invoke(settings)
        return settings
    }

    /** The user's 50 most recent conversations, newest first. */
    suspend fun list(): List<Conversation> = list(http.getJson("/v1/conversations", cache = false)["conversations"], Conversation::fromJson)

    /**
     * Opens a conversation with the user's first message. With a [clientId] ([newClientId])
     * the call is safe to make again when no answer came: agent44 opens one conversation per id.
     */
    suspend fun create(
        body: String,
        subject: String? = null,
        attachmentIds: List<String> = emptyList(),
        answer: ContentAnswer? = null,
        clientId: String? = null,
        /** The messenger's starter the user answered ([WorkflowStarter.answer]): agent44 opens the conversation from it. */
        starter: StarterAnswer? = null,
    ): ConversationThread {
        val json = http.postJson(
            "/v1/conversations",
            body = buildMap {
                put("body", body)
                if (subject != null) put("subject", subject)
                if (attachmentIds.isNotEmpty()) put("attachments", attachmentIds)
                putAll(answerFields(answer))
                if (clientId != null) put("client_id", clientId)
                if (starter != null) put("starter", starter.toJson())
                putCapabilities()
            },
        )
        return thread(json)
    }

    /**
     * A conversation and its latest [limit] messages (200 by default, at most 200), oldest first.
     * With [since], only newer messages (polling); with [before] and [beforeId], the page before them.
     */
    suspend fun get(id: String, since: String? = null, before: String? = null, beforeId: String? = null, limit: Int? = null): ConversationThread {
        require(since == null || before == null) { "Pass since or before, not both" }
        require(beforeId == null || before != null) { "beforeId needs before" }
        require(limit == null || limit in 1..200) { "limit must be 1 to 200" }
        val (body, headers) = http.getJsonWithHeaders(
            "/v1/conversations/${enc(id)}",
            mapOf("since" to since, "before" to before, "before_id" to beforeId, "limit" to limit?.toString()),
        )
        return thread(body, pollAfterHeader(headers[POLL_AFTER_HEADER]))
    }

    /** Sends a message. Never retried here; with a [clientId] it is safe to call again. */
    suspend fun send(
        conversationId: String,
        body: String,
        attachmentIds: List<String> = emptyList(),
        answer: ContentAnswer? = null,
        clientId: String? = null,
    ): Message {
        val json = http.postJson(
            "/v1/conversations/${enc(conversationId)}/messages",
            body = buildMap {
                put("body", body)
                if (attachmentIds.isNotEmpty()) put("attachments", attachmentIds)
                putAll(answerFields(answer))
                if (clientId != null) put("client_id", clientId)
                putCapabilities()
            },
        )
        return message(json)
    }

    /**
     * Answers a [ai.agent44.model.ConfirmContent] card: [confirm] true runs the action it
     * names, false cancels it. Returns the card's message as it now stands. Never retried, and
     * never call it again by itself: it's the user's tap that counts.
     *
     * Throws [Agent44Exception] when agent44 can't be reached or refuses: status 409 when the
     * card was already answered, expired, or a teammate took over, with the card as it now
     * stands in [Agent44Exception.body] (read it with [confirmRefusal]); 404 when there is no
     * such card in this user's conversations.
     */
    suspend fun confirm(conversationId: String, messageId: String, confirm: Boolean): Message = message(
        http.postJson(
            "/v1/conversations/${enc(conversationId)}/messages/${enc(messageId)}/confirm",
            body = mapOf("decision" to if (confirm) "confirm" else "cancel"),
        ),
    )

    private fun MutableMap<String, Any?>.putCapabilities() {
        val caps = capabilities
        if (caps.isNotEmpty()) put("capabilities", caps.sorted())
    }

    /** Marks everything in the conversation read. */
    suspend fun markRead(conversationId: String) {
        http.postJson("/v1/conversations/${enc(conversationId)}/read")
    }

    /** Rates a closed conversation 1–5. A later rating replaces the earlier one. */
    suspend fun rate(conversationId: String, rating: Int, comment: String? = null) {
        require(rating in 1..5) { "rating must be 1 to 5" }
        http.postJson(
            "/v1/conversations/${enc(conversationId)}/rating",
            body = buildMap {
                put("rating", rating)
                if (!comment.isNullOrBlank()) put("comment", comment.trim())
            },
        )
    }

    /**
     * Saves an email address for the user from the chat, so the team's reply reaches them by
     * email after they've left ([Conversation.askEmail]). agent44 emails it a link to confirm it.
     * Never retried.
     *
     * Throws [Agent44Exception]: 422 when agent44 doesn't take the address, 409 before the user's
     * first message, 404 for a conversation that isn't theirs, 429 when sent too often.
     */
    suspend fun saveEmail(conversationId: String, email: String): SavedEmail {
        val trimmed = email.trim()
        require(trimmed.isNotEmpty()) { "email must not be blank" }
        val json = http.postJson("/v1/conversations/${enc(conversationId)}/email", body = mapOf("email" to trimmed))
        return SavedEmail.fromJson(json, trimmed)
    }

    /**
     * Uploads a file to attach to the next message. Throws [Agent44Exception] for a type
     * outside [ALLOWED_TYPES] (415) or a file over [MAX_ATTACHMENT_BYTES] (413), checked first.
     */
    suspend fun upload(bytes: ByteArray, filename: String, contentType: String): UploadedAttachment {
        if (contentType !in ALLOWED_TYPES) throw Agent44Exception("Attach an image, a PDF or a text file", statusCode = 415)
        if (bytes.size > MAX_ATTACHMENT_BYTES) throw Agent44Exception("Files can be up to 10 MB", statusCode = 413)
        return UploadedAttachment.fromJson(http.upload("/v1/attachments", "file", bytes, filename, contentType))
    }

    private fun answerFields(answer: ContentAnswer?): Map<String, Any?> = if (answer == null) emptyMap() else buildMap {
        if (answer.messageId != null) put("reply_to", answer.messageId)
        put("choice", mapOf("id" to answer.id, "value" to answer.value))
    }

    companion object {
        /** Attachment types the server accepts (10 MB each, up to 10 per message). */
        @JvmField val ALLOWED_TYPES = setOf("image/png", "image/jpeg", "image/webp", "image/gif", "application/pdf", "text/plain")
        const val MAX_ATTACHMENT_BYTES = 10 * 1024 * 1024
        const val MAX_ATTACHMENTS = 10

        /** The header agent44 sends with a conversation: how many seconds to wait before polling again. */
        const val POLL_AFTER_HEADER = "x-a44-poll-after"
        private val random = SecureRandom()

        /** The header's value in milliseconds: whole seconds from 1 to 3600, else null. */
        @JvmStatic
        fun pollAfterHeader(value: String?): Long? {
            val seconds = value?.trim()?.toIntOrNull() ?: return null
            return if (seconds < 1 || seconds > 3600) null else seconds * 1000L
        }

        /** A new id for a message about to be sent: a random UUID. Keep it for every retry of that message. */
        @JvmStatic
        fun newClientId(): String {
            val bytes = ByteArray(16).also(random::nextBytes)
            bytes[6] = ((bytes[6].toInt() and 0x0f) or 0x40).toByte()
            bytes[8] = ((bytes[8].toInt() and 0x3f) or 0x80).toByte()
            val hex = bytes.joinToString("") { "%02x".format(it.toInt() and 0xff) }
            return "${hex.substring(0, 8)}-${hex.substring(8, 12)}-${hex.substring(12, 16)}-${hex.substring(16, 20)}-${hex.substring(20)}"
        }

        /** The content type for a file name, or null when it can't be attached. */
        @JvmStatic
        fun contentTypeFor(filename: String): String? = when (filename.substringAfterLast('.').lowercase()) {
            "png" -> "image/png"
            "jpg", "jpeg" -> "image/jpeg"
            "webp" -> "image/webp"
            "gif" -> "image/gif"
            "pdf" -> "application/pdf"
            "txt", "log" -> "text/plain"
            else -> null
        }

        /** The card as it now stands, from a 409 that [confirm] threw; null for any other error. */
        @JvmStatic
        fun confirmRefusal(error: Throwable): Message? {
            if (error !is Agent44Exception || error.statusCode != 409) return null
            return obj(error.body?.get("message"))?.let(Message::fromJson)
        }

        private fun message(json: JsonObject?): Message =
            obj(json?.get("message"))?.let(Message::fromJson) ?: throw Agent44Exception("Unexpected response")

        private fun thread(json: JsonObject?, pollAfter: Long? = null): ConversationThread =
            json?.let { ConversationThread.fromJson(it, pollAfter) } ?: throw Agent44Exception("Unexpected response")
    }
}
