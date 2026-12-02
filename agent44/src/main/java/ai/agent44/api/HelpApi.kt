package ai.agent44.api

import ai.agent44.core.Agent44ErrorContext
import ai.agent44.core.Agent44Exception
import ai.agent44.core.Agent44Http
import ai.agent44.core.DeviceContext
import ai.agent44.core.IdentityStore
import ai.agent44.core.boolean
import ai.agent44.core.list
import ai.agent44.core.sdkError
import ai.agent44.core.str
import ai.agent44.core.strOr
import ai.agent44.model.AskDelta
import ai.agent44.model.AskDone
import ai.agent44.model.AskEvent
import ai.agent44.model.AskFailed
import ai.agent44.model.AskFailure
import ai.agent44.model.AskSource
import ai.agent44.model.AskSources
import ai.agent44.model.HelpArticle
import ai.agent44.model.HelpArticleSummary
import ai.agent44.model.HelpCenterInfo
import ai.agent44.model.HelpCollection
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.transformWhile
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.coroutines.cancellation.CancellationException

/** The workspace's help center: published articles only, filtered to this device's platform and app version. */
class HelpApi internal constructor(
    private val http: Agent44Http,
    private val device: () -> DeviceContext,
    private val identity: IdentityStore,
) {
    /** Platform and app version go in the URL (and so the ETag cache key); no identifier ever does. */
    private fun reader(extra: Map<String, String?> = emptyMap()): Map<String, String?> = device().targeting() + extra

    /** Null when the workspace has no help center for the app (a 404). */
    suspend fun info(): HelpCenterInfo? = try {
        HelpCenterInfo.fromJson(http.getJson("/v1/help"))
    } catch (e: Agent44Exception) {
        if (e.isNotFound) null else throw e
    }

    /** All collections of a tab (default: the first), flat; nest them by `parentId`. */
    suspend fun collections(tabId: String? = null): List<HelpCollection> =
        list(http.getJson("/v1/help/collections", reader(mapOf("tab" to tabId)))["collections"], HelpCollection::fromJson)

    /** The articles of a tab or collection, or the featured ones. */
    suspend fun articles(tabId: String? = null, collectionId: String? = null, featured: Boolean = false): List<HelpArticleSummary> =
        list(
            http.getJson("/v1/help/articles", reader(mapOf("tab" to tabId, "collection" to collectionId, "featured" to if (featured) "1" else null)))["articles"],
            HelpArticleSummary::fromJson,
        )

    /** One article with its body; a 404 when it isn't for this device. */
    suspend fun article(id: String): HelpArticle =
        HelpArticle.fromJson(http.getJson("/v1/help/articles/${enc(id)}", reader())) ?: throw Agent44Exception("Article not found", statusCode = 404)

    /** Full-text search; up to 20 results. A query under 2 characters returns none without asking. */
    suspend fun search(query: String): List<HelpArticleSummary> {
        val q = query.trim()
        if (q.length < 2) return emptyList()
        return list(http.getJson("/v1/help/search", reader(mapOf("q" to q.take(200))), cache = false)["results"], HelpArticleSummary::fromJson)
    }

    /** "Was this helpful?": -1, 0 or 1. */
    suspend fun feedback(articleId: String, rating: Int, comment: String? = null) {
        http.postJson(
            "/v1/help/articles/${enc(articleId)}/feedback",
            body = buildMap {
                put("rating", rating.coerceIn(-1, 1))
                put("device_id", identity.anonymousId)
                if (!comment.isNullOrBlank()) put("comment", comment.trim())
            },
        )
    }

    /** Records that the article was read. Never throws. */
    suspend fun trackView(articleId: String) = event("article_view", articleId)

    /** Records a tap on "contact us". Never throws. */
    suspend fun trackContactClick(articleId: String? = null) = event("contact_click", articleId)

    private suspend fun event(type: String, articleId: String?) {
        try {
            http.postJson("/v1/help/events", body = buildMap { put("type", type); if (articleId != null) put("article_id", articleId) })
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            sdkError(Agent44ErrorContext.TRACKING, e, "agent44: recording $type failed: $e")
        }
    }

    /**
     * Ask AI: an answer from the help center, streamed. Always ends with exactly one
     * [AskDone] or [AskFailed], never with an error.
     */
    fun ask(question: String): Flow<AskEvent> = flow {
        val q = question.trim()
        if (q.length < 3) {
            emit(AskFailed(limited = false, message = "Ask a question of at least 3 characters"))
            return@flow
        }
        var finished = false
        emitAll(
            http.postNdjson("/v1/help/ask", body = mapOf("question" to q.take(300), "device_id" to identity.anonymousId), query = reader())
                // Null for lines the SDK doesn't know, such as the `{"status":"thinking"}` heartbeat.
                .mapNotNull { parseAskEvent(it) }
                .transformWhile { event ->
                    emit(event)
                    val end = event is AskDone || event is AskFailed
                    if (end) finished = true
                    !end
                }
                .catch { e ->
                    if (e is CancellationException) throw e
                    finished = true
                    emit(failure(e))
                }
                .onCompletion { cause ->
                    if (cause == null && !finished) {
                        // The server closed the stream without saying it was done: the answer is unfinished.
                        sdkError(Agent44ErrorContext.ASK_AI, Agent44Exception("The answer was cut off"), "agent44: an Ask AI answer was cut off")
                        emit(AskFailed(false, "The answer was cut off", AskFailure.INTERRUPTED))
                    }
                },
        )
    }

    private fun failure(e: Throwable): AskFailed = when (e) {
        is Agent44Exception -> {
            if (!e.isRateLimited) sdkError(Agent44ErrorContext.ASK_AI, e, "agent44: Ask AI failed: $e")
            AskFailed(e.isRateLimited, e.message, if (e.isNetworkError) AskFailure.NETWORK else AskFailure.REJECTED)
        }
        else -> {
            sdkError(Agent44ErrorContext.ASK_AI, e, "agent44: Ask AI failed: $e")
            AskFailed(false, "Something went wrong", AskFailure.UNEXPECTED)
        }
    }

    companion object {
        /** One NDJSON line of `/v1/help/ask` as an event, or null for one this SDK doesn't know. */
        @JvmStatic
        fun parseAskEvent(json: JsonObject): AskEvent? {
            if (json["sources"] is JsonArray) return AskSources(list(json["sources"], AskSource::fromJson))
            str(json["delta"])?.let { return AskDelta(it) }
            val done = json["done"] as? JsonPrimitive
            if (done != null && !done.isString && done.content == "true") {
                return AskDone(answered = boolean(json["answered"]), answerId = str(json["answerId"]))
            }
            str(json["error"])?.let { return AskFailed(limited = it == "limit", message = strOr(json["message"], "AI answers are unavailable right now")) }
            return null
        }
    }
}
