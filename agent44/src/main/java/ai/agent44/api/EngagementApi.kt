package ai.agent44.api

import ai.agent44.core.Agent44ErrorContext
import ai.agent44.core.Agent44Exception
import ai.agent44.core.Agent44Http
import ai.agent44.core.DeviceContext
import ai.agent44.core.IdentityStore
import ai.agent44.core.list
import ai.agent44.core.sdkError
import ai.agent44.model.ChangelogEntry
import ai.agent44.model.ChangelogPage
import ai.agent44.model.ConversationThread
import ai.agent44.model.InAppMessage
import ai.agent44.model.InAppMessageEvent
import ai.agent44.model.MediaResolver
import ai.agent44.model.Post
import kotlin.coroutines.cancellation.CancellationException

/** Changelog, posts and in-app messages (force updates, What's New, announcements, chats). */
class EngagementApi internal constructor(
    private val http: Agent44Http,
    private val device: () -> DeviceContext,
    private val identity: IdentityStore,
) {
    /**
     * What this app can show beyond the basics, sent to `/v1/prompts` as `caps`: agent44
     * leaves out a message that needs one that isn't here. `Agent44.configure` sets the
     * ones its screens handle (`survey`, `triggers`, `deep_link` with deep link schemes,
     * `push_prompt` when the app can ask for the permission). Drawing messages yourself?
     * Add what you handle.
     */
    var capabilities: Set<String> = emptySet()

    /** Whether this device already allows notifications: messages whose button asks for that are then left out. */
    var pushGranted: () -> Boolean = { false }

    /** Newest first. Pass [ChangelogPage.nextBefore] as [before] for the next page. */
    suspend fun changelog(before: String? = null, limit: Int = 10, withDoc: Boolean = true): ChangelogPage =
        ChangelogPage.fromJson(
            http.getJson(
                "/v1/changelog",
                device().targeting() + mapOf("before" to before, "limit" to limit.coerceIn(1, 30).toString(), "doc" to if (withDoc) null else "0"),
            ),
        )

    /** One changelog entry; a 404 when it isn't for this device. */
    suspend fun changelogEntry(id: String): Pair<ChangelogEntry, MediaResolver> {
        val json = http.getJson("/v1/changelog/${enc(id)}", device().targeting())
        val entry = ChangelogEntry.fromJson(json) ?: throw Agent44Exception("Entry not found", statusCode = 404)
        return entry to MediaResolver.fromJson(json)
    }

    /** The posts for this device. */
    suspend fun posts(withDoc: Boolean = false): Pair<List<Post>, MediaResolver> {
        val json = http.getJson("/v1/posts", device().targeting() + mapOf("doc" to if (withDoc) null else "0"))
        return list(json["posts"], Post::fromJson) to MediaResolver.fromJson(json)
    }

    /** One post; a 404 when it isn't for this device. */
    suspend fun post(id: String): Pair<Post, MediaResolver> {
        val json = http.getJson("/v1/posts/${enc(id)}", device().targeting())
        val post = Post.fromJson(json) ?: throw Agent44Exception("Post not found", statusCode = 404)
        return post to MediaResolver.fromJson(json)
    }

    /**
     * The in-app messages to show now, most important first (show only the first). Sends
     * the device's system (`os_version`, `os_api_level`) so the server leaves out an
     * update this device can't install.
     */
    suspend fun inAppMessages(): List<InAppMessage> {
        val d = device()
        val json = http.getJson(
            "/v1/prompts",
            mapOf(
                "platform" to d.platform,
                "app_version" to d.appVersion,
                "previous_version" to identity.previousVersion,
                "os_version" to d.osVersion,
                "os_api_level" to d.osApiLevel?.toString(),
                "caps" to capabilities.sorted().joinToString(",").ifEmpty { null },
                "push" to if (pushGranted()) "granted" else null,
            ),
        )
        val media = MediaResolver.fromJson(json)
        return list(json["prompts"]) { InAppMessage.fromJson(it, media) }
    }

    /** Records what the viewer did. Never throws. */
    suspend fun track(messageId: String, event: InAppMessageEvent) {
        try {
            http.postJson(
                "/v1/prompts/${enc(messageId)}/events",
                body = buildMap { put("type", event.wireName); device().appVersion?.let { put("app_version", it) } },
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            sdkError(Agent44ErrorContext.TRACKING, e, "agent44: recording ${event.wireName} for in-app message $messageId failed: $e")
        }
    }

    /**
     * Sends the viewer's answer to a survey message: [score] for an NPS (0–10) or a rating
     * (1–5), [choice] the index of the option picked, [comment] what they wrote. At least
     * one of them. agent44 counts it as the message's click, so don't [track] one too.
     *
     * Throws [IllegalArgumentException] with nothing to send, and [Agent44Exception] when
     * agent44 can't be reached or refuses the answer (422 when it doesn't fit the survey).
     */
    suspend fun respondToSurvey(messageId: String, score: Int? = null, choice: Int? = null, comment: String? = null) {
        val text = comment?.trim().orEmpty()
        require(score != null || choice != null || text.isNotEmpty()) { "Give a score, a choice or a comment." }
        http.postJson(
            "/v1/prompts/${enc(messageId)}/response",
            body = buildMap<String, Any> {
                if (score != null) put("score", score)
                if (choice != null) put("choice", choice)
                if (text.isNotEmpty()) put("comment", text)
                device().appVersion?.let { put("app_version", it) }
            },
        )
    }

    /** What this session has already reported for analytics (`<kind>:<id>:<event>`). Main thread only, like the client. */
    private val reported = HashSet<String>()

    /**
     * Counts a changelog update for the dashboard's analytics: [InAppMessageEvent.SHOWN] when it's
     * on screen (in the list, or as the home's card), [InAppMessageEvent.CLICKED] when the user
     * opens it. Each is sent once per update and session. Never throws.
     */
    suspend fun trackChangelog(entryId: String, event: InAppMessageEvent) {
        if (event == InAppMessageEvent.DISMISSED || !reported.add("changelog:$entryId:${event.wireName}")) return
        try {
            http.postJson(
                "/v1/changelog/${enc(entryId)}/events",
                body = buildMap { put("type", event.wireName); device().appVersion?.let { put("app_version", it) } },
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // A workspace whose server doesn't count changelog views yet: not a failure.
            if (e is Agent44Exception && e.statusCode == 404) return
            sdkError(Agent44ErrorContext.TRACKING, e, "agent44: recording ${event.wireName} for changelog update $entryId failed: $e")
        }
    }

    /** Counts a post the same way: shown when its card is on screen, clicked when it's opened. Once per post and session. */
    suspend fun trackPost(postId: String, event: InAppMessageEvent) {
        if (reported.add("post:$postId:${event.wireName}")) track(postId, event)
    }

    /** Replies to a chat message: opens a conversation (the teammate's message, then this). */
    suspend fun replyToChat(messageId: String, body: String): ConversationThread {
        val json = http.postJson("/v1/prompts/${enc(messageId)}/reply", body = mapOf("body" to body))
        return json?.let { ConversationThread.fromJson(it) } ?: throw Agent44Exception("Unexpected response")
    }
}
