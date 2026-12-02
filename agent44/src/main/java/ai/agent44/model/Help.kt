package ai.agent44.model

import ai.agent44.core.boolean
import ai.agent44.core.date
import ai.agent44.core.integer
import ai.agent44.core.list
import ai.agent44.core.obj
import ai.agent44.core.str
import ai.agent44.core.strOr
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.util.Date

/** The help center's name and look (`GET /v1/help`). */
data class HelpCenterInfo(
    val name: String,
    val locale: String,
    val url: String,
    val brandColor: String?,
    val heroTitle: String,
    val searchPlaceholder: String,
    /** Ask AI is on for this help center. */
    val aiAnswers: Boolean,
    val aiIntro: String,
    val contactUrl: String?,
    val contactLabel: String,
    /** Sections of the help center; the first is home. One tab means no tab bar. */
    val tabs: List<HelpTab>,
) {
    companion object {
        fun fromJson(json: JsonObject) = HelpCenterInfo(
            name = strOr(json["name"], "Help"),
            locale = strOr(json["locale"], "en"),
            url = strOr(json["url"], ""),
            brandColor = str(json["brand_color"]),
            heroTitle = strOr(json["hero_title"], "How can we help?"),
            searchPlaceholder = strOr(json["search_placeholder"], "Search for articles"),
            aiAnswers = boolean(json["ai_answers"]),
            aiIntro = strOr(json["ai_intro"], ""),
            contactUrl = str(json["contact_url"]),
            contactLabel = strOr(json["contact_label"], "Contact us"),
            tabs = list(json["tabs"], HelpTab::fromJson),
        )
    }
}

data class HelpTab(val id: String, val name: String) {
    companion object {
        fun fromJson(json: JsonObject) = str(json["id"])?.let { HelpTab(it, strOr(json["name"], "")) }
    }
}

data class HelpCollection(
    val id: String,
    val tabId: String?,
    /** The parent collection for a sub-collection (up to three levels). */
    val parentId: String?,
    val name: String,
    val description: String?,
    val icon: String?,
    val articleCount: Int,
) {
    companion object {
        fun fromJson(json: JsonObject): HelpCollection? {
            val id = str(json["id"]) ?: return null
            return HelpCollection(id, str(json["tab_id"]), str(json["parent_id"]), strOr(json["name"], ""), str(json["description"]), str(json["icon"]), integer(json["article_count"]) ?: 0)
        }
    }
}

/** An article in a list or search result. */
data class HelpArticleSummary(
    /** The article's public id (10 characters). */
    val id: String,
    val title: String,
    val excerpt: String? = null,
    val tabId: String? = null,
    val collectionId: String? = null,
    val featured: Boolean = false,
    val updatedAt: Date? = null,
    /** The article's web page. */
    val url: String = "",
    /** Search results only: text around the match, with matches between « and ». */
    val snippet: String? = null,
) {
    companion object {
        fun fromJson(json: JsonObject): HelpArticleSummary? {
            val id = str(json["id"]) ?: return null
            return HelpArticleSummary(
                id, strOr(json["title"], ""), str(json["excerpt"]), str(json["tab_id"]), str(json["collection_id"]),
                boolean(json["featured"]), date(json["updated_at"]), strOr(json["url"], ""), str(json["snippet"]),
            )
        }
    }
}

data class HelpHeading(val id: String, val text: String, val level: Int) {
    companion object {
        fun fromJson(json: JsonObject) = str(json["id"])?.let { HelpHeading(it, strOr(json["text"], ""), integer(json["level"]) ?: 2) }
    }
}

/** A whole article. */
data class HelpArticle(
    val summary: HelpArticleSummary,
    val author: String?,
    val headings: List<HelpHeading>,
    val doc: Doc,
    val media: MediaResolver,
) {
    val id: String get() = summary.id
    val title: String get() = summary.title

    companion object {
        fun fromJson(json: JsonObject): HelpArticle? {
            val summary = HelpArticleSummary.fromJson(json) ?: return null
            val author = json["author"]
            return HelpArticle(
                summary,
                if (author is JsonPrimitive && author.isString) author.content else str(obj(author)?.get("name")),
                list(json["headings"], HelpHeading::fromJson),
                Doc.fromJson(json["doc"]),
                MediaResolver.fromJson(json),
            )
        }
    }
}

/** One event of an Ask AI answer, as it streams in. */
sealed class AskEvent

/** The articles the answer is drawn from. A second, empty one after text means the model declined: clear what was shown. */
data class AskSources(val sources: List<AskSource>) : AskEvent()

/** More answer text. Cites sources as `[n]`. */
data class AskDelta(val text: String) : AskEvent()

/** [answered] is false when nothing in the help center answers the question: offer to contact the team. */
data class AskDone(val answered: Boolean, val answerId: String? = null) : AskEvent()

/** The answer couldn't be given. Ends the stream, like [AskDone]. */
data class AskFailed(
    /** The reader asked too many questions (try again later), rather than a failure. */
    val limited: Boolean,
    /** For [AskFailure.REJECTED] the server's own sentence, safe to show. */
    val message: String,
    val reason: AskFailure = AskFailure.REJECTED,
) : AskEvent()

/** Why an Ask AI answer ended in [AskFailed]. */
enum class AskFailure { REJECTED, NETWORK, INTERRUPTED, UNEXPECTED }

data class AskSource(
    val n: Int,
    val title: String,
    val href: String,
    val heading: String? = null,
    /** The article's public id, to open it with `Agent44.showArticle`. */
    val articleId: String? = null,
) {
    companion object {
        fun fromJson(json: JsonObject): AskSource? {
            val n = integer(json["n"]) ?: return null
            val href = str(json["href"]) ?: return null
            return AskSource(n, strOr(json["title"], ""), href, str(json["heading"]), str(json["publicId"]) ?: publicArticleId(href))
        }
    }
}

private val articlePath = Regex("""/help-center/articles/([0-9a-z]{10})(?:-[^/?#]*)?(?:[?#].*)?$""")

/** The public id in a help center article URL (`…/help-center/articles/<id>-<slug>`). */
fun publicArticleId(href: String): String? = articlePath.find(href)?.groupValues?.get(1)
