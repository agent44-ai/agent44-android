package ai.agent44.ui

import android.content.Context
import android.os.Bundle
import ai.agent44.Agent44Client
import ai.agent44.R
import ai.agent44.core.Agent44Exception
import ai.agent44.core.openContentLink
import ai.agent44.model.MessengerSettings
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.staticCompositionLocalOf

/** A screen the SDK can show. [key] names what was asked for (a double tap on the same one does nothing). */
sealed class Route {
    abstract val key: String

    data class Messenger(val tab: String = "home") : Route() { override val key get() = "messenger" }
    data class Chat(val message: String? = null) : Route() { override val key get() = "chat" }
    data class NewConversation(val message: String? = null) : Route() { override val key get() = "new-conversation" }
    data class Conversation(val id: String) : Route() { override val key get() = "conversation:$id" }
    data object Conversations : Route() { override val key get() = "conversations" }
    data class HelpCenter(val tabId: String? = null) : Route() { override val key get() = "help:$tabId" }
    data class Collection(val id: String, val title: String, val tabId: String?, val description: String? = null) : Route() { override val key get() = "collection:$id" }
    data class Article(val id: String, val title: String? = null, val url: String? = null) : Route() { override val key get() = "article:$id" }
    data class Search(val query: String = "") : Route() { override val key get() = "help-search" }
    data class AskAi(val question: String? = null) : Route() { override val key get() = "ask-ai" }
    data object Changelog : Route() { override val key get() = "changelog" }
    data class ChangelogEntry(val id: String, val title: String? = null) : Route() { override val key get() = "changelog:$id" }
    data class Post(val id: String, val title: String? = null) : Route() { override val key get() = "post:$id" }

    internal fun toBundle(): Bundle = Bundle().apply {
        when (val r = this@Route) {
            is Messenger -> { putString("type", "messenger"); putString("tab", r.tab) }
            is Chat -> { putString("type", "chat"); putString("message", r.message) }
            is NewConversation -> { putString("type", "new"); putString("message", r.message) }
            is Conversation -> { putString("type", "conversation"); putString("id", r.id) }
            Conversations -> putString("type", "conversations")
            is HelpCenter -> { putString("type", "help"); putString("tab", r.tabId) }
            is Collection -> { putString("type", "collection"); putString("id", r.id); putString("title", r.title); putString("tab", r.tabId); putString("description", r.description) }
            is Article -> { putString("type", "article"); putString("id", r.id); putString("title", r.title); putString("url", r.url) }
            is Search -> { putString("type", "search"); putString("query", r.query) }
            is AskAi -> { putString("type", "ask"); putString("question", r.question) }
            Changelog -> putString("type", "changelog")
            is ChangelogEntry -> { putString("type", "changelog-entry"); putString("id", r.id); putString("title", r.title) }
            is Post -> { putString("type", "post"); putString("id", r.id); putString("title", r.title) }
        }
    }

    internal companion object {
        fun fromBundle(b: Bundle?): Route? {
            b ?: return null
            fun s(k: String) = b.getString(k)
            return when (s("type")) {
                "messenger" -> Messenger(s("tab") ?: "home")
                "chat" -> Chat(s("message"))
                "new" -> NewConversation(s("message"))
                "conversation" -> s("id")?.let(::Conversation)
                "conversations" -> Conversations
                "help" -> HelpCenter(s("tab"))
                "collection" -> s("id")?.let { Collection(it, s("title").orEmpty(), s("tab"), s("description")) }
                "article" -> s("id")?.let { Article(it, s("title"), s("url")) }
                "search" -> Search(s("query").orEmpty())
                "ask" -> AskAi(s("question"))
                "changelog" -> Changelog
                "changelog-entry" -> s("id")?.let { ChangelogEntry(it, s("title")) }
                "post" -> s("id")?.let { Post(it, s("title")) }
                else -> null
            }
        }
    }
}

/** One screen on the SDK activity's stack. */
internal data class StackEntry(val route: Route, val id: Long)

/** The screens open in one SDK activity, newest last. Closing the last one finishes it. */
@Stable
internal class Navigator(initial: Route, private val finish: () -> Unit) {
    private var nextId = 1L
    val stack = mutableStateListOf(StackEntry(initial, 0))
    var lastWasPush = true
        private set

    val top: StackEntry get() = stack.last()

    fun push(route: Route) {
        if (stack.last().route == route) return
        lastWasPush = true
        stack.add(StackEntry(route, nextId++))
    }

    fun pop() {
        if (stack.size <= 1) {
            finish()
            return
        }
        lastWasPush = false
        stack.removeAt(stack.lastIndex)
    }

    fun close() = finish()
}

/** What the SDK's screens share: the client, text, settings, links and navigation. */
@Stable
internal class UiScope(
    val context: Context,
    val client: Agent44Client,
    val strings: Agent44Strings,
    val settings: MessengerSettings?,
    val theme: Agent44Theme,
    val deepLinkSchemes: Set<String>,
    val navigator: Navigator?,
) {
    fun describe(error: Throwable): String =
        if (error is Agent44Exception) (if (error.isNetworkError) strings.get(R.string.a44_offline) else error.message)
        else strings.get(R.string.a44_something_went_wrong)

    fun openLink(url: String): Boolean = openContentLink(context, url, deepLinkSchemes)

    fun push(route: Route) {
        val nav = navigator
        if (nav != null) nav.push(route) else ai.agent44.Agent44.open(context, route)
    }

    /** "Talk to the team": straight to the chat. */
    fun contactTeam() = push(Route.Chat())

    fun openConversation(id: String) = push(Route.Conversation(id))

    fun canGoBack(): Boolean = (navigator?.stack?.size ?: 1) > 1

    /** What the header's close button does, or null when there's nothing to close. */
    fun closeAction(): (() -> Unit)? = navigator?.let { nav -> { nav.pop() } }
}

internal val LocalScope = staticCompositionLocalOf<UiScope> { error("Agent44 screens must be shown by the SDK (Agent44.open…) or inside Agent44Screen") }
