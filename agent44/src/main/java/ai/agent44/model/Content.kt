package ai.agent44.model

import ai.agent44.core.boolean
import ai.agent44.core.date
import ai.agent44.core.isoString
import ai.agent44.core.integer
import ai.agent44.core.list
import ai.agent44.core.str
import ai.agent44.core.strOr
import kotlinx.serialization.json.JsonObject

/**
 * Rich content in a chat message: what a workflow sends, or what the app shows
 * locally with `Agent44.showMessage`. On the wire it's the message's `content` object,
 * with a `type` key.
 */
sealed class MessageContent {
    abstract val type: String

    /** A plain-text version, for previews and screen readers. */
    abstract val summary: String
    abstract fun toJson(): Map<String, Any?>

    companion object {
        /** Null for an unknown or malformed type, so newer servers never crash older apps. */
        @JvmStatic
        fun fromJson(json: JsonObject): MessageContent? = when (str(json["type"])) {
            "text" -> TextContent.fromJson(json)
            "file" -> FileContent.fromJson(json)
            "animation" -> AnimationContent.fromJson(json)
            "audio" -> AudioContent.fromJson(json)
            "picker" -> PickerContent.fromJson(json)
            "field" -> FieldContent.fromJson(json)
            "carousel" -> CarouselContent.fromJson(json)
            "confirm" -> ConfirmContent.fromJson(json)
            else -> null
        }
    }
}

data class TextContent(val text: String) : MessageContent() {
    override val type get() = "text"
    override val summary get() = text
    override fun toJson() = mapOf("type" to type, "text" to text)

    companion object {
        fun fromJson(json: JsonObject) = str(json["text"])?.let(::TextContent)
    }
}

data class FileContent(val name: String, val url: String, val mimeType: String) : MessageContent() {
    override val type get() = "file"
    override val summary get() = name
    override fun toJson() = mapOf("type" to type, "name" to name, "url" to url, "mime_type" to mimeType)

    companion object {
        fun fromJson(json: JsonObject): FileContent? {
            val url = str(json["url"]) ?: return null
            return FileContent(strOr(json["name"], "file"), url, strOr(json["mime_type"], "application/octet-stream"))
        }
    }
}

/** A GIF or other animated image. */
data class AnimationContent(val url: String, val mimeType: String = "image/gif") : MessageContent() {
    override val type get() = "animation"
    override val summary get() = "GIF"
    override fun toJson() = mapOf("type" to type, "url" to url, "mime_type" to mimeType)

    companion object {
        fun fromJson(json: JsonObject) = str(json["url"])?.let { AnimationContent(it, strOr(json["mime_type"], "image/gif")) }
    }
}

/** An audio clip; [duration] in seconds. */
data class AudioContent(val url: String, val mimeType: String, val duration: Int) : MessageContent() {
    override val type get() = "audio"
    override val summary get() = "Audio"
    override fun toJson() = mapOf("type" to type, "url" to url, "mime_type" to mimeType, "duration" to duration)

    companion object {
        fun fromJson(json: JsonObject): AudioContent? {
            val url = str(json["url"]) ?: return null
            return AudioContent(url, strOr(json["mime_type"], "audio/mpeg"), integer(json["duration"]) ?: 0)
        }
    }
}

/** How a picker is drawn. */
enum class PickerStyle {
    /** Buttons inside the message (the default). */
    BUTTONS,

    /** Chips over the message box, for the newest message only, gone once answered. */
    QUICK_REPLIES,
}

/** A question with buttons to choose from. The user's choice is sent as their reply. */
data class PickerContent(
    /** Your id for the question, reported back in [PickerAnswered]. */
    val id: String,
    val text: String,
    val choices: List<PickerChoice>,
    val required: Boolean = false,
    /** Buttons in the message, or quick replies over the message box (`style`). */
    val style: PickerStyle = PickerStyle.BUTTONS,
) : MessageContent() {
    /** The choice already made, if any. */
    val selected: PickerChoice? get() = choices.firstOrNull { it.selected }
    val isQuickReplies: Boolean get() = style == PickerStyle.QUICK_REPLIES
    override val type get() = "picker"
    override val summary get() = text
    override fun toJson(): Map<String, Any?> = buildMap {
        put("type", type); put("id", id); put("text", text); put("required", required); put("choices", choices.map { it.toJson() })
        if (isQuickReplies) put("style", "quick_replies")
    }

    companion object {
        fun fromJson(json: JsonObject): PickerContent? {
            val id = str(json["id"]) ?: return null
            val choices = list(json["choices"], PickerChoice::fromJson)
            if (choices.isEmpty()) return null
            val style = if (str(json["style"]) == "quick_replies") PickerStyle.QUICK_REPLIES else PickerStyle.BUTTONS
            return PickerContent(id, strOr(json["text"], ""), choices, boolean(json["required"]), style)
        }
    }
}

data class PickerChoice(
    val value: String,
    val label: String,
    val selected: Boolean = false,
    /** An emoji shown before the label. */
    val icon: String? = null,
) {
    fun toJson(): Map<String, Any?> = buildMap {
        put("value", value); put("label", label); put("selected", selected)
        if (icon != null) put("icon", icon)
    }

    companion object {
        fun fromJson(json: JsonObject): PickerChoice? {
            val value = str(json["value"]) ?: return null
            return PickerChoice(value, strOr(json["label"], value), boolean(json["selected"]), str(json["icon"]))
        }
    }
}

/** A question with a text box. The answer is sent as the user's reply. */
data class FieldContent(
    /** Your id for the question, reported back in [FieldSubmitted]. */
    val id: String,
    val text: String,
    /** The text box's placeholder. */
    val explain: String,
    /** The answer already given, if any. */
    val value: String? = null,
    val required: Boolean = false,
    /** `email` for a workflow's Email question; null for plain text. */
    val format: String? = null,
) : MessageContent() {
    /** A workflow's Email question: the email keyboard, and the answer is checked before sending. */
    val isEmail: Boolean get() = format == "email"
    override val type get() = "field"
    override val summary get() = text
    override fun toJson(): Map<String, Any?> = buildMap {
        put("type", type); put("id", id); put("text", text); put("explain", explain); put("required", required)
        if (value != null) put("value", value)
        if (format != null) put("format", format)
    }

    companion object {
        fun fromJson(json: JsonObject): FieldContent? {
            val id = str(json["id"]) ?: return null
            return FieldContent(id, strOr(json["text"], ""), strOr(json["explain"], ""), str(json["value"]), boolean(json["required"]), str(json["format"])?.takeIf { it == "email" })
        }
    }
}

/** Cards the user swipes through, each with links. */
data class CarouselContent(val text: String, val targets: List<CarouselTarget>) : MessageContent() {
    override val type get() = "carousel"
    override val summary get() = text
    override fun toJson() = mapOf("type" to type, "text" to text, "targets" to targets.map { it.toJson() })

    companion object {
        fun fromJson(json: JsonObject): CarouselContent? {
            val targets = list(json["targets"], CarouselTarget::fromJson)
            return if (targets.isEmpty()) null else CarouselContent(strOr(json["text"], ""), targets)
        }
    }
}

data class CarouselTarget(
    val title: String,
    val description: String,
    /** An image URL for the top of the card. */
    val image: String? = null,
    val actions: List<CarouselAction> = emptyList(),
) {
    fun toJson(): Map<String, Any?> = buildMap {
        put("title", title); put("description", description)
        if (image != null) put("image", image)
        put("actions", actions.map { it.toJson() })
    }

    companion object {
        fun fromJson(json: JsonObject): CarouselTarget? {
            val title = str(json["title"]) ?: return null
            return CarouselTarget(title, strOr(json["description"], ""), str(json["image"]), list(json["actions"], CarouselAction::fromJson))
        }
    }
}

data class CarouselAction(val label: String, val url: String) {
    fun toJson() = mapOf("label" to label, "url" to url)

    companion object {
        fun fromJson(json: JsonObject) = str(json["url"])?.let { CarouselAction(strOr(json["label"], it), it) }
    }
}

/** Where a [ConfirmContent] card stands. */
enum class ConfirmStatus(val wire: String) {
    /** Waiting for the user's tap, until [ConfirmContent.expiresAt]. */
    WAITING("waiting"),

    /** The user confirmed; the action is running. */
    CONFIRMED("confirmed"),

    /** The action ran. */
    DONE("done"),

    /** The action failed; the team follows up. */
    FAILED("failed"),

    /** The user cancelled. */
    CANCELLED("cancelled"),

    /** Nobody answered in time (also any status this version doesn't know). */
    EXPIRED("expired"),
}

/**
 * The AI agent asking the user to confirm an action that changes something for them
 * (cancel a subscription, change a booking). Nothing happens until they tap
 * [confirmLabel]; typing "yes" doesn't count. Answer with `ConversationsApi.confirm`,
 * which returns the card as it then stands.
 */
data class ConfirmContent(
    val title: String,
    val body: String = "",
    val confirmLabel: String,
    val cancelLabel: String,
    /** When the card stops taking an answer; null when agent44 didn't say. */
    val expiresAt: java.util.Date? = null,
    val status: ConfirmStatus = ConfirmStatus.WAITING,
) : MessageContent() {
    override val type get() = "confirm"
    override val summary get() = if (body.isEmpty()) title else "$title\n$body"

    /** Whether the buttons still do something at [now]. */
    @JvmOverloads
    fun isOpen(now: java.util.Date = java.util.Date()): Boolean =
        status == ConfirmStatus.WAITING && (expiresAt == null || now.before(expiresAt))

    override fun toJson(): Map<String, Any?> = buildMap {
        put("type", type); put("title", title); put("body", body); put("confirm_label", confirmLabel); put("cancel_label", cancelLabel)
        if (expiresAt != null) put("expires_at", isoString(expiresAt))
        put("status", status.wire)
    }

    companion object {
        fun fromJson(json: JsonObject): ConfirmContent? {
            val title = str(json["title"]) ?: return null
            val status = str(json["status"])
            return ConfirmContent(
                title = title,
                body = strOr(json["body"], ""),
                confirmLabel = strOr(json["confirm_label"], "Confirm"),
                cancelLabel = strOr(json["cancel_label"], "Cancel"),
                expiresAt = date(json["expires_at"]),
                status = ConfirmStatus.entries.firstOrNull { it.wire == status } ?: ConfirmStatus.EXPIRED,
            )
        }
    }
}

/** The user's answer to a picker or field, sent with their reply message. */
data class ContentAnswer(
    /** The picker's or field's id. */
    val id: String,
    /** The choice's value, or the text typed. */
    val value: String,
    /** The server message that asked, when it came from the server (a workflow). */
    val messageId: String? = null,
)
