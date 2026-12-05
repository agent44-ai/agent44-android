package ai.agent44.ui.messenger

import ai.agent44.LocalMessage
import ai.agent44.messenger.OutgoingMessage
import ai.agent44.model.Attachment
import ai.agent44.model.ConfirmContent
import ai.agent44.model.Message
import ai.agent44.model.MessageAuthor
import ai.agent44.model.MessageContent
import ai.agent44.model.MessageSource
import ai.agent44.model.PickerContent
import ai.agent44.model.SenderKind
import ai.agent44.model.TextContent
import ai.agent44.model.WorkflowStarter
import java.util.Date

/** One bubble in the thread: a stored message, a local one (`showMessage`, welcome), or one on its way. */
internal data class ChatEntry(
    val id: String,
    val author: MessageAuthor,
    val authorName: String?,
    val authorAvatarUrl: String?,
    val body: String,
    val attachments: List<Attachment> = emptyList(),
    val sources: List<MessageSource> = emptyList(),
    val content: MessageContent? = null,
    val createdAt: Date,
    val isLocal: Boolean = false,
    val outgoing: OutgoingMessage? = null,
    val localImages: Map<String, ByteArray> = emptyMap(),
    /** For the team's side: the AI agent or a workflow ([Message.senderKind]). */
    val senderKind: SenderKind? = null,
    /** The thread's key for this bubble: a sent message keeps its outgoing one, so it isn't drawn again when the stored copy arrives. */
    val key: String = id,
) {
    val isFromUser get() = author == MessageAuthor.USER
    val clientId get() = outgoing?.clientId

    /** Written by the AI agent: drawn with its face and the AI label. A workflow's messages speak as the workspace. */
    val isAiAgent get() = author == MessageAuthor.AGENT && senderKind != SenderKind.WORKFLOW

    /** From the messenger's starter, drawn before the conversation exists. */
    val isStarter get() = id.startsWith(STARTER_PREFIX)

    /** Whether [other] is the same speaker, for grouping bubbles. */
    fun sameSpeaker(other: ChatEntry) = author == other.author && authorName == other.authorName && senderKind == other.senderKind

    companion object {
        const val STARTER_PREFIX = "starter_"
        const val OUT_PREFIX = "out:"

        fun fromMessage(m: Message, content: MessageContent?, localImages: Map<String, ByteArray>): ChatEntry {
            val c = content ?: m.content
            // A quick-reply question's body also lists its choices, for apps that can't draw
            // them: the chips do that here, so the bubble shows the question alone.
            // A confirm card draws its own title and words.
            val body = when {
                c is PickerContent && c.isQuickReplies -> c.text
                c is ConfirmContent -> ""
                else -> m.body
            }
            return ChatEntry(
                m.id, m.author, m.authorName, m.authorAvatarUrl, body, m.attachments, m.sources, c, m.createdAt,
                localImages = localImages, senderKind = m.senderKind,
                key = m.clientId?.let { "$OUT_PREFIX$it" } ?: m.id,
            )
        }

        /** The messenger starter's messages, drawn as if its sender wrote them [at], until the first message opens the conversation. */
        fun starter(starter: WorkflowStarter, at: Date) = starter.messages.mapIndexed { i, content ->
            ChatEntry(
                "$STARTER_PREFIX$i", MessageAuthor.AGENT, starter.senderName.ifEmpty { null }, null, content.summary,
                content = if (content is TextContent) null else content, createdAt = at, senderKind = starter.senderKind,
            )
        }

        /** The newest entry's question, when its choices are quick replies still waiting for an answer. */
        fun quickReplies(entries: List<ChatEntry>): PickerContent? {
            val last = entries.lastOrNull() ?: return null
            val content = last.content as? PickerContent ?: return null
            return if (last.isFromUser || !content.isQuickReplies || content.selected != null) null else content
        }

        fun fromLocal(m: LocalMessage, name: String?, avatarUrl: String?) = ChatEntry(
            m.id, MessageAuthor.TEAMMATE, name, avatarUrl, m.content.summary, content = m.content, createdAt = m.createdAt, isLocal = true,
        )

        fun fromOutgoing(o: OutgoingMessage) = ChatEntry(
            "$OUT_PREFIX${o.clientId}", MessageAuthor.USER, null, null, o.body,
            attachments = o.attachments.map { Attachment(it.id, it.name, it.type, it.size, "") },
            createdAt = o.createdAt, outgoing = o,
            localImages = o.attachments.mapNotNull { a -> a.bytes?.let { a.id to it } }.toMap(),
        )
    }
}
