package ai.agent44.model

import ai.agent44.core.boolean
import ai.agent44.core.integer
import ai.agent44.core.list
import ai.agent44.core.obj
import ai.agent44.core.str
import ai.agent44.core.strOr
import kotlinx.serialization.json.JsonObject

/** Which side of the screen the launcher sits on (Settings › Messenger). */
enum class LauncherPosition { LEFT, RIGHT }

/** A teammate shown in the chat's header. */
data class TeamMember(val name: String, val avatarUrl: String? = null) {
    companion object {
        fun fromJson(json: JsonObject) = str(json["name"])?.let { TeamMember(it, str(json["avatar_url"])) }
    }
}

/** How long the team usually takes to reply, as set in Settings › Inbox. */
enum class ReplyTime { MINUTES, HOUR, HOURS, DAY }

data class MessengerHelpCenter(val name: String, val url: String, val aiAnswers: Boolean, val searchPlaceholder: String)

/** The workspace's messenger: name, look and availability (`GET /v1/messenger`). */
data class MessengerSettings(
    val name: String,
    val logoUrl: String? = null,
    /** Lowercase hex such as `#2f6bff`, or null for the default. */
    val brandColor: String? = null,
    /** Someone is within office hours right now. */
    val teamOnline: Boolean = false,
    val replyTime: ReplyTime = ReplyTime.HOURS,
    /** A ready-made sentence such as "Usually replies in a few minutes". */
    val expectedReply: String = "",
    /** The AI agent's name when it answers first, else null. */
    val aiAgentName: String? = null,
    /** Closed conversations ask for a rating. */
    val csat: Boolean = false,
    val greeting: String = "",
    val intro: String = "",
    val showHelp: Boolean = true,
    /** Whether the messenger has an Updates tab (Design studio › Messenger); the newest update still shows on the home. True from a server that doesn't send it. */
    val showUpdates: Boolean = true,
    val helpCenter: MessengerHelpCenter? = null,
    /** Up to three teammates to show in the chat's header. */
    val team: List<TeamMember> = emptyList(),
    val position: LauncherPosition = LauncherPosition.RIGHT,
    /** Whether agent44 stores a message once per client id, so a send can be made again safely. */
    val idempotentSends: Boolean = false,
    /** What a new chat opens with: a workflow's greeting and a question with quick replies (AI agent › Workflows). Null when there's none for this app. */
    val starter: WorkflowStarter? = null,
) {
    /** Whether [intro] already says when the team replies, so a note with [expectedReply] would repeat it. */
    val introMentionsReplyTime: Boolean
        get() {
            val text = words(intro)
            if (text.isEmpty()) return false
            val expected = words(expectedReply)
            if (expected.isNotEmpty() && text.contains(expected)) return true
            return replyWords.containsMatchIn(text) && timeWords.containsMatchIn(text)
        }

    companion object {
        private fun words(text: String) = text.lowercase().replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()
        private val replyWords = Regex("\\b(repl(y|ies|ied)|respond(s|ed)?|response|answer(s|ed)?|get back)\\b")
        private val timeWords = Regex(
            "\\b(minutes?|mins?|hours?|days?|business day|soon|shortly|moment|instantly|right away|asap|within|same day|today)\\b",
        )

        fun fromJson(json: JsonObject): MessengerSettings {
            val team = obj(json["team"]) ?: JsonObject(emptyMap())
            val messenger = obj(json["messenger"]) ?: JsonObject(emptyMap())
            val help = obj(json["help_center"])
            return MessengerSettings(
                name = strOr(json["name"], ""),
                logoUrl = str(json["logo_url"]),
                brandColor = str(json["brand_color"]),
                teamOnline = boolean(team["online"]),
                replyTime = when (str(team["reply_time"])) {
                    "minutes" -> ReplyTime.MINUTES
                    "hour" -> ReplyTime.HOUR
                    "day" -> ReplyTime.DAY
                    else -> ReplyTime.HOURS
                },
                expectedReply = strOr(team["expected_reply"], ""),
                aiAgentName = str(obj(json["ai_agent"])?.get("name")),
                csat = boolean(json["csat"]),
                greeting = strOr(messenger["greeting"], ""),
                intro = strOr(messenger["intro"], ""),
                showHelp = boolean(messenger["show_help"], true),
                showUpdates = boolean(messenger["show_updates"], true),
                team = list(team["avatars"], TeamMember::fromJson).take(3),
                position = if (str(messenger["position"]) == "left") LauncherPosition.LEFT else LauncherPosition.RIGHT,
                idempotentSends = boolean(json["idempotent_sends"]),
                starter = obj(json["starter"])?.let(WorkflowStarter::fromJson),
                helpCenter = help?.let {
                    MessengerHelpCenter(
                        strOr(it["name"], ""), strOr(it["url"], ""), boolean(it["ai_answers"]), strOr(it["search_placeholder"], "Search for help"),
                    )
                },
            )
        }
    }
}

/**
 * What a new chat opens with (`starter` on `GET /v1/messenger`): a workflow's greeting, then a
 * question whose choices are quick replies. It's the same for every user of the app, and nothing
 * is stored until the user answers: send [answer] with the chat's first message
 * ([ai.agent44.api.ConversationsApi.create]'s `starter`), and agent44 writes the greeting, the
 * question and what the workflow says next into the new conversation.
 */
data class WorkflowStarter(
    /** The workflow's id (its slug). */
    val workflow: String,
    /** The published version shown, sent back so agent44 knows which one the user saw. */
    val version: Int,
    /** Who the messages are from: the AI agent's name, or the workspace's. */
    val senderName: String,
    val senderKind: SenderKind,
    /** The greeting's contents, then the question ([question]). */
    val messages: List<MessageContent>,
) {
    /** The last message: the question whose choices the chat offers as quick replies. */
    val question: PickerContent? get() = messages.lastOrNull() as? PickerContent

    /** What to send with the first message: [choice] is the tapped quick reply's value, or null when the user typed. */
    fun answer(choice: String? = null) = StarterAnswer(workflow, version, choice)

    companion object {
        fun fromJson(json: JsonObject): WorkflowStarter? {
            val workflow = str(json["workflow"]) ?: return null
            val version = integer(json["version"]) ?: return null
            val messages = list(json["messages"], MessageContent::fromJson)
            if (messages.isEmpty()) return null
            val sender = obj(json["sender"]) ?: JsonObject(emptyMap())
            return WorkflowStarter(workflow, version, strOr(sender["name"], ""), SenderKind.fromJson(sender["kind"]) ?: SenderKind.WORKFLOW, messages)
        }
    }
}

/** A [WorkflowStarter] the user answered, sent with the chat's first message. */
data class StarterAnswer(
    val workflow: String,
    val version: Int,
    /** The tapped quick reply's value, or null when the user typed their message. */
    val choice: String? = null,
) {
    fun toJson(): Map<String, Any?> = mapOf("workflow" to workflow, "version" to version, "choice" to choice)

    companion object {
        internal fun fromJson(json: JsonObject): StarterAnswer? {
            val workflow = str(json["workflow"]) ?: return null
            val version = integer(json["version"]) ?: return null
            return StarterAnswer(workflow, version, str(json["choice"]))
        }
    }
}
