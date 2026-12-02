package ai.agent44.model

import ai.agent44.core.boolean
import ai.agent44.core.date
import ai.agent44.core.integer
import ai.agent44.core.list
import ai.agent44.core.obj
import ai.agent44.core.str
import ai.agent44.core.strOr
import ai.agent44.core.strings
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import java.util.Date

/** A changelog update (`/v1/changelog`). */
data class ChangelogEntry(
    val id: String,
    val title: String,
    val excerpt: String?,
    /** `new`, `improved` and/or `fixed`. */
    val labels: List<String>,
    val version: String?,
    val publishedAt: Date,
    /** The web page, when the public changelog is on. */
    val url: String?,
    /** The body; null when listed without it. */
    val doc: Doc?,
    /** The update's main image, shown above its title: an absolute URL, or null. */
    val image: String? = null,
) {
    companion object {
        fun fromJson(json: JsonObject): ChangelogEntry? {
            val id = str(json["id"]) ?: return null
            val doc = json["doc"]
            return ChangelogEntry(
                id, strOr(json["title"], ""), str(json["excerpt"]), strings(json["labels"]), str(json["version"]),
                date(json["published_at"]) ?: Date(), str(json["url"]), if (doc == null || doc is JsonNull) null else Doc.fromJson(doc),
                str(json["image"]),
            )
        }
    }
}

data class ChangelogPage(
    val entries: List<ChangelogEntry>,
    /** Pass as `before` for the next page; null when there's no more. */
    val nextBefore: String?,
    val media: MediaResolver,
) {
    companion object {
        fun fromJson(json: JsonObject) = ChangelogPage(list(json["entries"], ChangelogEntry::fromJson), str(json["next_before"]), MediaResolver.fromJson(json))
    }
}

enum class PostDisplay { SNIPPET, FULL }

/** News shown on the messenger's home (`/v1/posts`). */
data class Post(
    val id: String,
    val title: String,
    val excerpt: String?,
    val display: PostDisplay,
    val publishedAt: Date,
    val doc: Doc?,
    /** The post's main image, shown above its title: an absolute URL, or null. */
    val image: String? = null,
) {
    companion object {
        fun fromJson(json: JsonObject): Post? {
            val id = str(json["id"]) ?: return null
            val doc = json["doc"]
            return Post(
                id, strOr(json["title"], ""), str(json["excerpt"]), if (str(json["display"]) == "full") PostDisplay.FULL else PostDisplay.SNIPPET,
                date(json["published_at"]) ?: Date(), if (doc == null || doc is JsonNull) null else Doc.fromJson(doc), str(json["image"]),
            )
        }
    }
}

/** What an in-app message is. On the wire these come from `/v1/prompts`. */
enum class InAppMessageKind { FORCE_UPDATE, RECOMMENDED_UPDATE, WHATS_NEW, ANNOUNCEMENT, CHAT, SURVEY }

/** How it's drawn. */
enum class InAppMessageStyle { MODAL, SHEET, BANNER }

/** How often it may show: the server already filters by the viewer's history. */
enum class InAppMessageFrequency { ONCE, EVERY_LAUNCH, UNTIL_CLICKED }

/**
 * What the primary button does. [DEEP_LINK] opens `url` with the app's own scheme;
 * [REQUEST_PUSH] asks the system for notification permission; [OPEN_CHAT] opens a new chat, where
 * the workspace's AI agent answers first when it's on.
 */
enum class InAppMessageAction { DISMISS, OPEN_STORE, URL, OPEN_CHANGELOG, DEEP_LINK, REQUEST_PUSH, OPEN_CHAT }

/** What a survey asks for: a 0–10 score, 1–5 stars, one of its options, or words. */
enum class InAppSurveyKind { NPS, RATING, CHOICE, TEXT }

/** The question a survey message asks (its `title` is the question). */
data class InAppSurvey(
    val kind: InAppSurveyKind,
    /** The choices of a [InAppSurveyKind.CHOICE] survey; an answer is the index of one. */
    val options: List<String> = emptyList(),
    /** Whether to offer an optional written follow-up. */
    val comment: Boolean = false,
    /** A [InAppSurveyKind.RATING] at or above this (4 or 5) is offered the store page afterwards. */
    val storeThreshold: Int? = null,
) {
    companion object {
        fun fromJson(value: JsonElement?): InAppSurvey? {
            val json = obj(value) ?: return null
            val kind = when (str(json["kind"])) {
                "nps" -> InAppSurveyKind.NPS
                "rating" -> InAppSurveyKind.RATING
                "choice" -> InAppSurveyKind.CHOICE
                "text" -> InAppSurveyKind.TEXT
                else -> return null
            }
            val options = strings(json["options"])
            // A choice with nothing to choose from can't be answered.
            if (kind == InAppSurveyKind.CHOICE && options.isEmpty()) return null
            val threshold = integer(json["store_threshold"])
            return InAppSurvey(
                kind, options, boolean(json["comment"], false),
                if (kind == InAppSurveyKind.RATING && (threshold == 4 || threshold == 5)) threshold else null,
            )
        }
    }
}

data class InAppMessageButton(val label: String, val action: InAppMessageAction = InAppMessageAction.DISMISS, val url: String? = null)

data class InAppMessageSender(val name: String, val avatarUrl: String?)

/** The changelog update a What's New message shows. */
data class InAppMessageEntry(val id: String, val title: String, val version: String?, val labels: List<String>, val doc: Doc, val url: String?)

/** An in-app message. Text is plain, never HTML. */
data class InAppMessage(
    val id: String,
    val kind: InAppMessageKind,
    val style: InAppMessageStyle,
    val title: String,
    val body: String,
    val imageUrl: String?,
    val primary: InAppMessageButton,
    val secondary: InAppMessageButton?,
    /** False only for force updates: no close button, no back gesture. */
    val dismissible: Boolean,
    val frequency: InAppMessageFrequency,
    val latestVersion: String?,
    val storeUrl: String?,
    val sender: InAppMessageSender?,
    val entry: InAppMessageEntry?,
    val media: MediaResolver,
    /**
     * When set, the message isn't for launch: it shows when the app tracks an event with
     * this name (`Agent44.trackEvent`), compared without case.
     */
    val triggerEvent: String? = null,
    /** The question, for [InAppMessageKind.SURVEY]. */
    val survey: InAppSurvey? = null,
) {
    companion object {
        fun fromJson(json: JsonObject, media: MediaResolver): InAppMessage? {
            val id = str(json["id"])
            val kind = when (str(json["kind"])) {
                "force_update" -> InAppMessageKind.FORCE_UPDATE
                "recommended_update" -> InAppMessageKind.RECOMMENDED_UPDATE
                "whats_new" -> InAppMessageKind.WHATS_NEW
                "announcement" -> InAppMessageKind.ANNOUNCEMENT
                "chat" -> InAppMessageKind.CHAT
                "survey" -> InAppMessageKind.SURVEY
                else -> null
            }
            // A kind this SDK version doesn't know is skipped rather than drawn wrong.
            if (id == null || kind == null) return null
            val survey = if (kind == InAppMessageKind.SURVEY) InAppSurvey.fromJson(json["survey"]) else null
            // A survey whose question this SDK version can't ask is skipped too.
            if (kind == InAppMessageKind.SURVEY && survey == null) return null
            val primary = obj(json["primary"]) ?: JsonObject(emptyMap())
            val secondary = obj(json["secondary"])
            val sender = obj(json["sender"])
            val entry = obj(json["entry"])
            val entryId = entry?.let { str(it["id"]) }
            return InAppMessage(
                id = id,
                kind = kind,
                style = when (str(json["style"])) {
                    "sheet" -> InAppMessageStyle.SHEET
                    "banner" -> InAppMessageStyle.BANNER
                    else -> InAppMessageStyle.MODAL
                },
                title = strOr(json["title"], ""),
                body = strOr(json["body"], ""),
                imageUrl = str(json["image_url"]),
                primary = InAppMessageButton(
                    strOr(primary["label"], "OK"),
                    when (str(primary["action"])) {
                        "open_store" -> InAppMessageAction.OPEN_STORE
                        "url" -> InAppMessageAction.URL
                        "open_changelog" -> InAppMessageAction.OPEN_CHANGELOG
                        "deep_link" -> InAppMessageAction.DEEP_LINK
                        "request_push" -> InAppMessageAction.REQUEST_PUSH
                        "open_chat" -> InAppMessageAction.OPEN_CHAT
                        else -> InAppMessageAction.DISMISS
                    },
                    str(primary["url"]),
                ),
                secondary = secondary?.let { InAppMessageButton(strOr(it["label"], "Not now")) },
                dismissible = boolean(json["dismissible"], kind != InAppMessageKind.FORCE_UPDATE),
                frequency = when (str(json["frequency"])) {
                    "every_launch" -> InAppMessageFrequency.EVERY_LAUNCH
                    "until_clicked" -> InAppMessageFrequency.UNTIL_CLICKED
                    else -> InAppMessageFrequency.ONCE
                },
                latestVersion = str(json["latest_version"]),
                storeUrl = str(json["store_url"]),
                sender = sender?.let { InAppMessageSender(strOr(it["name"], ""), str(it["avatar_url"])) },
                entry = if (entry == null || entryId == null) null else InAppMessageEntry(
                    entryId, strOr(entry["title"], ""), str(entry["version"]), strings(entry["labels"]), Doc.fromJson(entry["doc"]), str(entry["url"]),
                ),
                media = media,
                triggerEvent = obj(json["trigger"])?.let { str(it["event"]) },
                survey = survey,
            )
        }
    }
}

/** What a viewer did with an in-app message or post. */
enum class InAppMessageEvent { SHOWN, CLICKED, DISMISSED;

    val wireName: String get() = name.lowercase()
}
