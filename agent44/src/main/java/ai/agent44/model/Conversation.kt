package ai.agent44.model

import ai.agent44.core.boolean
import ai.agent44.core.date
import ai.agent44.core.integer
import ai.agent44.core.list
import ai.agent44.core.obj
import ai.agent44.core.parseIsoDate
import ai.agent44.core.str
import ai.agent44.core.strOr
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import java.util.Date

enum class ConversationStatus { OPEN, CLOSED }

/** Who wrote a message: the app's user, the AI agent, or a teammate. */
enum class MessageAuthor { USER, AGENT, TEAMMATE }

internal fun author(value: JsonElement?): MessageAuthor? = when (str(value)) {
    "user" -> MessageAuthor.USER
    "agent" -> MessageAuthor.AGENT
    "teammate" -> MessageAuthor.TEAMMATE
    else -> null
}

/** Who is writing a reply right now ([Conversation.typing]). */
data class ConversationTyping(val author: MessageAuthor, val name: String) {
    val isAgent: Boolean get() = author == MessageAuthor.AGENT

    companion object {
        fun fromJson(value: JsonElement?): ConversationTyping? {
            val json = obj(value) ?: return null
            val name = str(json["name"])?.trim()
            if (name.isNullOrEmpty()) return null
            val a = author(json["author"])
            return ConversationTyping(if (a == MessageAuthor.AGENT) MessageAuthor.AGENT else MessageAuthor.TEAMMATE, name)
        }
    }
}

data class Conversation(
    val id: String,
    val subject: String?,
    val status: ConversationStatus,
    /** `sdk`, `web` or `email`. */
    val channel: String,
    val createdAt: Date,
    val lastMessageAt: Date,
    val lastMessagePreview: String?,
    val lastMessageAuthor: MessageAuthor?,
    /** The last message is from the team and the user hasn't read it. */
    val unread: Boolean,
    /** The user's 1–5 rating, once given. */
    val rating: Int?,
    /** Closed, the workspace asks for ratings, and there's none yet. */
    val ratingRequested: Boolean,
    /** Who is writing a reply right now, as of the last load. */
    val typing: ConversationTyping? = null,
    /**
     * agent44 asks the user for an email address here: the conversation waits on the team and
     * agent44 has none for them. Draw the "Get the reply by email" card while it's true.
     */
    val askEmail: Boolean = false,
) {
    val isClosed: Boolean get() = status == ConversationStatus.CLOSED

    companion object {
        fun fromJson(json: JsonObject): Conversation? {
            val id = str(json["id"]) ?: return null
            val created = date(json["created_at"]) ?: Date()
            return Conversation(
                id = id,
                subject = str(json["subject"]),
                status = if (str(json["status"]) == "closed") ConversationStatus.CLOSED else ConversationStatus.OPEN,
                channel = strOr(json["channel"], "sdk"),
                createdAt = created,
                lastMessageAt = date(json["last_message_at"]) ?: created,
                lastMessagePreview = str(json["last_message_preview"]),
                lastMessageAuthor = author(json["last_message_author"]),
                unread = boolean(json["unread"]),
                rating = integer(json["rating"]),
                ratingRequested = boolean(json["rating_requested"]),
                typing = ConversationTyping.fromJson(json["typing"]),
                askEmail = boolean(json["ask_email"]),
            )
        }
    }
}

/**
 * Who a message from [MessageAuthor.AGENT] is (`sender_kind`): the AI agent, or the
 * workspace speaking through a scripted workflow. People's messages have none.
 */
enum class SenderKind {
    /** The AI agent: its own answers, and a workflow set to speak as it. Drawn with its face and the AI label. */
    AI_AGENT,

    /** A workflow speaking under the workspace's name: an initials tile, never the AI agent's face or the AI label. */
    WORKFLOW,
    ;

    companion object {
        internal fun fromJson(value: JsonElement?): SenderKind? = when (str(value)) {
            "ai_agent" -> AI_AGENT
            "workflow" -> WORKFLOW
            else -> null
        }
    }
}

data class Message(
    val id: String,
    val author: MessageAuthor,
    /** The AI agent's name, a teammate's first name, or null for the user. */
    val authorName: String? = null,
    val authorAvatarUrl: String? = null,
    /** For [MessageAuthor.AGENT]: the AI agent or a workflow. Null for people, and from a server that doesn't say (then it's the AI agent). */
    val senderKind: SenderKind? = null,
    /** Plain text, may contain newlines. */
    val body: String,
    val attachments: List<Attachment> = emptyList(),
    /** Help articles the AI agent cited as `[n]`. */
    val sources: List<MessageSource> = emptyList(),
    /** Rich content (a picker, a field, a carousel…), from a workflow. */
    val content: MessageContent? = null,
    /** For the user's own messages, the client id it was sent with, lowercase. */
    val clientId: String? = null,
    val createdAt: Date,
    /** `created_at` exactly as the server sent it (microseconds), for `?since=` and `?before=`. */
    val createdAtRaw: String,
) {
    val isFromUser: Boolean get() = author == MessageAuthor.USER

    /** Written by the AI agent: label it as AI and give it the AI agent's face. False for a workflow's messages. */
    val isFromAiAgent: Boolean get() = author == MessageAuthor.AGENT && senderKind != SenderKind.WORKFLOW

    /** This message under [clientId], when the server didn't say which send it was. */
    fun withClientId(clientId: String): Message = if (this.clientId != null) this else copy(clientId = clientId)

    companion object {
        fun fromJson(json: JsonObject): Message? {
            val id = str(json["id"]) ?: return null
            val author = author(json["author"]) ?: return null
            val created = str(json["created_at"]) ?: return null
            return Message(
                id = id,
                author = author,
                authorName = str(json["author_name"]),
                authorAvatarUrl = str(json["author_avatar_url"]),
                senderKind = if (author == MessageAuthor.AGENT) SenderKind.fromJson(json["sender_kind"]) else null,
                body = strOr(json["body"], ""),
                attachments = list(json["attachments"], Attachment::fromJson),
                sources = list(json["sources"], MessageSource::fromJson),
                content = obj(json["content"])?.let(MessageContent::fromJson),
                clientId = str(json["client_id"])?.lowercase(),
                createdAt = parseIsoDate(created) ?: Date(),
                createdAtRaw = created,
            )
        }
    }
}

data class Attachment(
    val id: String,
    val name: String,
    /** The content type, e.g. `image/png`. */
    val type: String,
    val size: Int,
    /** A signed link that expires within two hours; reload the conversation for a fresh one. */
    val url: String,
) {
    val isImage: Boolean get() = type.startsWith("image/")

    companion object {
        fun fromJson(json: JsonObject): Attachment? {
            val id = str(json["id"]) ?: return null
            val url = str(json["url"]) ?: return null
            return Attachment(id, strOr(json["name"], "file"), strOr(json["type"], "application/octet-stream"), integer(json["size"]) ?: 0, url)
        }
    }
}

data class MessageSource(val n: Int, val title: String, val url: String) {
    companion object {
        fun fromJson(json: JsonObject): MessageSource? {
            val n = integer(json["n"]) ?: return null
            val url = str(json["url"]) ?: return null
            return MessageSource(n, strOr(json["title"], ""), url)
        }
    }
}

/** A file uploaded with `POST /v1/attachments`, to send with a message. */
data class UploadedAttachment(val id: String, val name: String, val type: String, val size: Int) {
    companion object {
        fun fromJson(json: JsonObject) = UploadedAttachment(
            strOr(json["id"], ""), strOr(json["name"], "file"), strOr(json["type"], "application/octet-stream"), integer(json["size"]) ?: 0,
        )
    }
}

/** A conversation with a page of its messages (oldest first). */
data class ConversationThread(
    val conversation: Conversation,
    val messages: List<Message>,
    /** The page left messages out: older ones for the latest or a `before` page, newer ones for a `since` poll. */
    val hasMore: Boolean = false,
    /** How soon agent44 suggests polling again (its `X-A44-Poll-After` header), in milliseconds. */
    val pollAfterMillis: Long? = null,
) {
    companion object {
        fun fromJson(json: JsonObject, pollAfterMillis: Long? = null): ConversationThread? {
            val conversation = obj(json["conversation"])?.let(Conversation::fromJson) ?: return null
            return ConversationThread(conversation, list(json["messages"], Message::fromJson), boolean(json["has_more"]), pollAfterMillis)
        }
    }
}

/** An email address saved for the user from the chat ([ai.agent44.api.ConversationsApi.saveEmail]). */
data class SavedEmail(
    val email: String,
    /** The user already confirmed it; false until they open the link agent44 emails them. */
    val confirmed: Boolean,
) {
    companion object {
        fun fromJson(json: JsonObject?, fallback: String): SavedEmail =
            SavedEmail(str(json?.get("email")) ?: fallback, boolean(json?.get("confirmed")))
    }
}
