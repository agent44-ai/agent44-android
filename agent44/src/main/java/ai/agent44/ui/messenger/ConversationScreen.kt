package ai.agent44.ui.messenger

import ai.agent44.model.ConfirmStatus
import ai.agent44.model.ConfirmContent
import ai.agent44.api.ConversationsApi
import ai.agent44.Agent44
import ai.agent44.R
import ai.agent44.messenger.OutboxSent
import ai.agent44.model.ChatClosed
import ai.agent44.model.ChatOpened
import ai.agent44.model.ContentAnswer
import ai.agent44.model.Conversation
import ai.agent44.model.FieldContent
import ai.agent44.model.FieldSubmitted
import ai.agent44.model.Message
import ai.agent44.model.MessageContent
import ai.agent44.model.MessageReceived
import ai.agent44.model.MessageSent
import ai.agent44.model.MessengerSettings
import ai.agent44.model.PickerAnswered
import ai.agent44.model.PickerChoice
import ai.agent44.model.PickerContent
import ai.agent44.ui.LocalPalette
import ai.agent44.ui.LocalScope
import ai.agent44.ui.OpenConversations
import ai.agent44.ui.Route
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Date

/** The chat polls about this often while it's on screen, unless agent44 suggests otherwise. */
private const val POLL_MILLIS = 4_000L
private const val MIN_POLL_MILLIS = 2_000L
private const val MAX_POLL_MILLIS = 60_000L

/** Thread order: when it was stored, then its id (as agent44 orders a page). */
private val byTime = compareBy<Message>({ it.createdAt }, { it.id })

private fun confirmRunning(m: Message) = (m.content as? ConfirmContent)?.status == ConfirmStatus.CONFIRMED

/**
 * One conversation, like agent44-flutter's `ConversationScreen`:
 *
 * * With [conversationId], that conversation; with [resumeLatest], the user's newest open
 *   one (or a new one); otherwise a new conversation, opened by the first message.
 * * Polls while on screen (every 4 s, or as agent44's `X-A44-Poll-After` says; backing off
 *   after failures), at once when a push for it arrives, and pages back through older messages.
 * * Messages appear the moment Send is pressed and go out through the outbox.
 */
@Composable
internal fun ConversationScreen(conversationId: String?, resumeLatest: Boolean, initialMessage: String?) {
    val scope = LocalScope.current
    val view = LocalView.current
    val client = scope.client
    val outbox = client.outbox
    val palette = LocalPalette.current
    val coroutines = rememberCoroutineScope()

    var id by remember { mutableStateOf(conversationId) }
    var conversation by remember { mutableStateOf<Conversation?>(null) }
    val messages = remember { mutableStateListOf<Message>() }
    var loading by remember { mutableStateOf(conversationId != null || resumeLatest) }
    var loadError by remember { mutableStateOf<Throwable?>(null) }
    var loadedOnce by remember { mutableStateOf(false) }
    var startedNew by remember { mutableStateOf(conversationId == null && !resumeLatest) }
    var hasOlder by remember { mutableStateOf(false) }
    var loadingOlder by remember { mutableStateOf(false) }
    var olderError by remember { mutableStateOf<Throwable?>(null) }
    var settings by remember { mutableStateOf(scope.settings) }
    val answered = remember { mutableStateMapOf<String, MessageContent>() }
    val localImages = remember { mutableStateMapOf<String, ByteArray>() }
    val sentHere = remember { HashSet<String>() }
    var busyEntry by remember { mutableStateOf<String?>(null) }
    var answerError by remember { mutableStateOf<String?>(null) }
    var resolving by remember { mutableStateOf(resumeLatest && conversationId == null) }
    val thread = remember { conversationId ?: outbox.newThread }
    /** When the screen opened: the time the messenger's starter is drawn at. */
    val openedAt = remember { Date() }
    var cursor by remember { mutableStateOf<String?>(null) }
    var failures by remember { mutableIntStateOf(0) }
    val requests = remember { Channel<Boolean>(Channel.CONFLATED) }
    var nextPollOverride by remember { mutableStateOf<Long?>(null) }
    val listState = rememberLazyListState()

    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val lifecycleState by lifecycle.currentStateFlow.collectAsState()
    val visible = lifecycleState.isAtLeast(Lifecycle.State.RESUMED)
    val outboxVersion by outbox.version.collectAsState()
    val localMessages by client.localMessages.collectAsState()
    val welcomeMessages by client.welcomeMessages.collectAsState()

    fun nextPoll(suggested: Long?): Long {
        if (failures > 0) return (POLL_MILLIS * (1L shl failures.coerceIn(0, 6))).coerceAtMost(MAX_POLL_MILLIS)
        return suggested?.coerceIn(MIN_POLL_MILLIS, MAX_POLL_MILLIS) ?: POLL_MILLIS
    }

    /** The messages above [page] (the latest page) already loaded: everything before the first one it shares. */
    fun olderThan(page: List<Message>): List<Message> {
        val ids = page.map { it.id }.toSet()
        val first = messages.indexOfFirst { it.id in ids }
        return if (first <= 0) emptyList() else messages.subList(0, first).toList()
    }

    /** Reads out the newest reply that came in while the chat is open, for TalkBack (never the first load or the user's own). */
    fun announceIncoming(fresh: List<Message>) {
        val m = fresh.lastOrNull { !it.isFromUser } ?: return
        val name = m.authorName ?: scope.strings.get(R.string.a44_support)
        val who = if (m.isFromAiAgent) "$name (${scope.strings.get(R.string.a44_ai_label)})" else name
        val text = m.body.trim().ifEmpty { if (m.attachments.isNotEmpty()) scope.strings.get(R.string.a44_sent_a_file) else "" }
        if (text.isEmpty()) return
        @Suppress("DEPRECATION") // Still the way to read out an event that has no view of its own on API 36.
        view.announceForAccessibility(scope.strings.get(R.string.a44_incoming_message, who, text))
    }

    /** One check for new messages ([full]: the latest page). Returns how long to wait before the next one. */
    suspend fun check(full: Boolean): Long {
        val current = id ?: return POLL_MILLIS
        return try {
            val since = if (full) null else cursor
            val page = client.conversations.get(current, since = since)
            val recovered = failures > 0
            failures = 0
            page.messages.lastOrNull()?.let { cursor = it.createdAtRaw }
            val known = messages.map { it.id }.toSet()
            val fresh = page.messages.filter { it.id !in known }
            val announce = loadedOnce
            val kept = if (since == null) olderThan(page.messages) else emptyList()
            loadError = null
            loading = false
            loadedOnce = true
            if (full) {
                // Just sent from here, and newer than this page: the page was read before it was stored.
                val inPage = page.messages.map { it.id }.toSet()
                val newest = page.messages.lastOrNull()?.createdAt
                val justSent = messages.filter { it.id in sentHere && it.id !in inPage && (newest == null || it.createdAt.after(newest)) }
                messages.clear()
                messages.addAll(kept + page.messages + justSent)
            } else {
                messages.addAll(fresh)
                messages.sortWith(byTime)
            }
            if (since == null && kept.isEmpty()) hasOlder = page.hasMore
            conversation = page.conversation
            // agent44 has these: their "sending" bubbles go.
            outbox.settle(thread, page.messages.mapNotNull { it.clientId })
            if (recovered) outbox.retryFailed(thread)
            // A confirm card's action finished when the AI agent writes again: a poll only
            // brings new messages, so reload the page for the card's own new status.
            if (since != null && fresh.any { !it.isFromUser } && messages.any(::confirmRunning)) requests.trySend(true)
            if (announce) {
                fresh.filter { !it.isFromUser }.forEach { client.emit(MessageReceived(current, it)) }
                announceIncoming(fresh)
            }
            if (page.conversation.unread || fresh.any { !it.isFromUser }) {
                coroutines.launch { runCatching { client.conversations.markRead(current) } }
            }
            // A full page of news means more came than fit: fetch the rest straight away.
            if (since != null && page.hasMore && fresh.isNotEmpty()) 0L else nextPoll(page.pollAfterMillis)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failures++
            if (loading) loadError = e
            nextPoll(null)
        }
    }

    suspend fun loadOlder() {
        val current = id ?: return
        if (!hasOlder || loadingOlder || messages.isEmpty()) return
        val oldest = messages.first()
        loadingOlder = true
        olderError = null
        try {
            val page = client.conversations.get(current, before = oldest.createdAtRaw, beforeId = oldest.id)
            if (id != current || messages.firstOrNull()?.id != oldest.id) return
            val known = messages.map { it.id }.toSet()
            val older = page.messages.filter { it.id !in known }
            messages.addAll(0, older)
            // A page with nothing new can't move the cursor, so asking again would loop.
            hasOlder = page.hasMore && older.isNotEmpty()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            olderError = e
        } finally {
            loadingOlder = false
        }
    }

    // Settings for the header and names.
    LaunchedEffect(Unit) { runCatching { client.conversations.settings() }.getOrNull()?.let { settings = it; Agent44.updateSettings(it) } }

    // The newest open conversation, for "openChat": written meanwhile goes to the one found.
    LaunchedEffect(Unit) {
        if (!resolving) return@LaunchedEffect
        outbox.hold(thread)
        var found: String? = null
        try {
            found = withTimeoutOrNull(10_000) { client.conversations.list() }?.firstOrNull { !it.isClosed }?.id
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Offline or too slow: start a new one; sending tells the user what's wrong.
        }
        outbox.release(thread, into = found)
        outbox.retryFailed(thread)
        id = found
        startedNew = found == null
        loading = found != null
        resolving = false
    }

    // ChatOpened once the screen knows which conversation it shows; ChatClosed when it goes.
    var openedReported by remember { mutableStateOf(false) }
    LaunchedEffect(resolving) {
        if (!resolving && !openedReported) {
            openedReported = true
            client.emit(ChatOpened(id))
            if (!resumeLatest) outbox.retryFailed(thread)
        }
    }
    val currentId by rememberUpdatedState(id)
    DisposableEffect(Unit) {
        onDispose {
            client.emit(ChatClosed(currentId))
            Agent44.launch { Agent44.refreshUnreadCount() }
        }
    }

    // Counted as open (no banner for its replies) only while visible.
    DisposableEffect(id, visible) {
        val current = id
        if (current != null && visible) OpenConversations.add(current)
        onDispose { if (current != null && visible) OpenConversations.remove(current) }
    }

    // A push for this conversation: check now.
    LaunchedEffect(Unit) { client.conversationActivity.collect { if (it == id) requests.trySend(false) } }

    // Back on screen: what couldn't be sent goes out again.
    LaunchedEffect(visible) { if (visible) outbox.retryFailed(thread) }

    // Polling while visible.
    LaunchedEffect(id, visible) {
        if (id == null || !visible) return@LaunchedEffect
        var full = !loadedOnce
        while (true) {
            var wait = check(full)
            nextPollOverride?.let { wait = minOf(wait, it); nextPollOverride = null }
            val request = withTimeoutOrNull(wait.coerceAtLeast(1)) { requests.receive() }
            full = request ?: false
        }
    }

    // Older pages when scrolled to the top (the list is reversed: the top is its end).
    LaunchedEffect(listState) {
        snapshotFlow { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index to listState.layoutInfo.totalItemsCount }
            .collect { (last, total) -> if (last != null && total > 0 && last >= total - 3 && olderError == null) loadOlder() }
    }

    // A message went in: the stored one takes the place of the "sending" one.
    DisposableEffect(Unit) {
        val remove = outbox.addSentListener { sent: OutboxSent ->
            if (sent.thread != outbox.resolve(thread)) return@addSentListener
            val message = sent.message
            if (message != null) sentHere.add(message.id)
            val opened = sent.opened
            if (sent.started && opened != null) {
                id = opened.conversation.id
                conversation = opened.conversation
                loadedOnce = true
                val known = messages.map { it.id }.toMutableSet()
                messages.addAll(opened.messages.filter { known.add(it.id) }.map { if (it.id == message?.id) message else it })
                messages.sortWith(byTime)
                hasOlder = opened.hasMore
                olderError = null
                nextPollOverride = 1_000
                if (message == null) requests.trySend(true)
                return@addSentListener
            }
            if (message == null) return@addSentListener
            if (messages.none { it.id == message.id }) {
                messages.add(message)
                messages.sortWith(byTime)
            }
            // Sending reopens a closed conversation: pick up its new status. Else check soon.
            if (conversation?.isClosed == true) requests.trySend(true) else { nextPollOverride = 1_000; requests.trySend(false) }
        }
        onDispose { remove() }
    }

    /** Sends an answer to a picker or field and waits for agent44. */
    suspend fun sendAnswer(body: String, answer: ContentAnswer) {
        val current = id
        if (current == null) {
            val opened = client.conversations.create(body = body, answer = answer)
            id = opened.conversation.id
            conversation = opened.conversation
            loadedOnce = true
            messages.clear()
            messages.addAll(opened.messages)
            hasOlder = opened.hasMore
            val sent = opened.messages.lastOrNull { it.isFromUser } ?: opened.messages.lastOrNull()
            if (sent != null) client.emit(MessageSent(opened.conversation.id, sent)) else requests.trySend(true)
        } else {
            val message = client.conversations.send(current, body = body, answer = answer)
            if (messages.none { it.id == message.id }) messages.add(message)
            client.emit(MessageSent(current, message))
            if (conversation?.isClosed == true) requests.trySend(true)
        }
    }

    fun answer(entry: ChatEntry, label: String, value: ContentAnswer, updated: MessageContent, event: ai.agent44.model.Agent44Event) {
        coroutines.launch {
            busyEntry = entry.id
            answerError = null
            try {
                sendAnswer(label, value)
                if (entry.isLocal) client.updateLocalMessage(entry.id, updated) else answered[entry.id] = updated
                client.emit(event)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                answerError = scope.describe(e)
            } finally {
                busyEntry = null
            }
        }
    }

    // The messenger's starter, while this is a new chat that hasn't opened its conversation yet:
    // drawn as its sender's messages, its question's choices as quick replies. Once the first
    // message opens the conversation, agent44 has written the same messages, and the thread shows them.
    val opening = if (startedNew && id == null && messages.isEmpty()) settings?.starter else null

    val handlers = ThreadHandlers(
        onChoose = choose@{ entry, picker, choice ->
            // The starter's question: the choice opens the conversation, sent like a typed message.
            if (entry.isStarter) {
                val starter = opening ?: return@choose
                outbox.add(thread, choice.label, starter = starter.answer(choice.value))
                client.emit(PickerAnswered(picker.id, choice.value, choice.label))
                coroutines.launch { listState.scrollToItem(0) }
                return@choose
            }
            answer(
                entry, choice.label, ContentAnswer(picker.id, choice.value, if (entry.isLocal) null else entry.id),
                picker.copy(choices = picker.choices.map { it.copy(selected = it.value == choice.value) }),
                PickerAnswered(picker.id, choice.value, choice.label),
            )
        },
        onSubmitField = { entry, field, value ->
            answer(entry, value, ContentAnswer(field.id, value, if (entry.isLocal) null else entry.id), field.copy(value = value), FieldSubmitted(field.id, value))
        },
        onConfirm = confirm@{ entry, _, yes ->
            // The tap is never repeated by itself: a refusal (answered, expired, taken over) shows the card as it now stands.
            val current = id ?: return@confirm
            if (entry.isLocal) return@confirm
            coroutines.launch {
                busyEntry = entry.id
                answerError = null
                var updated: Message? = null
                try {
                    updated = client.conversations.confirm(current, entry.id, yes)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    updated = ConversationsApi.confirmRefusal(e)
                    answerError = scope.describe(e)
                } finally {
                    busyEntry = null
                }
                val i = messages.indexOfFirst { it.id == entry.id }
                if (updated != null && i >= 0) messages[i] = updated
                // The AI agent writes how it went next.
                if (id == current) nextPollOverride = 1_000
            }
        },
        onRetry = { entry -> entry.clientId?.let { outbox.retry(thread, it) } },
        onDiscard = { entry -> entry.clientId?.let { outbox.discard(thread, it) } },
        onRetryOlder = { olderError = null; coroutines.launch { loadOlder() } },
    )

    // The thread's entries: stored, welcome and local messages by time, then those on their way.
    val closed = conversation?.isClosed == true
    val name = settings?.aiAgentName ?: settings?.name?.ifEmpty { null }
    val avatar = settings?.team?.firstOrNull()?.avatarUrl ?: settings?.logoUrl
    @Suppress("UNUSED_EXPRESSION") outboxVersion
    val entries = buildList {
        messages.forEach { add(ChatEntry.fromMessage(it, answered[it.id], localImages)) }
        if (startedNew) welcomeMessages.forEach { add(ChatEntry.fromLocal(it, name, avatar)) }
        if (opening != null) addAll(ChatEntry.starter(opening, openedAt))
        if (!closed) localMessages.forEach { add(ChatEntry.fromLocal(it, name, avatar)) }
        sortBy { it.createdAt }
        val stored = messages.mapNotNull { it.clientId }.toSet()
        outbox.items(thread).filter { it.clientId !in stored }.forEach { add(ChatEntry.fromOutgoing(it)) }
    }

    Column(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
        val s = settings
        ChatHeader(
            s,
            onHistory = { scope.push(Route.Conversations) },
            // Search the help center without leaving the chat ("Send us a message" there starts a new one).
            onSearchHelp = if (s != null && s.showHelp && s.helpCenter != null) ({ scope.push(Route.Search()) }) else null,
        )
        ThreadView(
            modifier = Modifier.weight(1f),
            listState = listState,
            entries = entries,
            settings = settings,
            conversation = conversation,
            loading = loading && messages.isEmpty(),
            loadError = loadError?.takeIf { messages.isEmpty() },
            onRetryLoad = { loadError = null; loading = true; requests.trySend(true) },
            hasOlder = hasOlder,
            loadingOlder = loadingOlder,
            olderError = olderError,
            showIntro = id == null && entries.isEmpty() && !resolving,
            busyEntry = busyEntry,
            answerError = answerError,
            handlers = handlers,
        )
        val quickReplies = if (closed) null else ChatEntry.quickReplies(entries)
        if (quickReplies != null) {
            val asked = entries.last()
            QuickReplies(quickReplies, enabled = busyEntry == null) { choice -> handlers.onChoose(asked, quickReplies, choice) }
        }
        Composer(
            initialMessage = initialMessage,
            onSend = { body, attachments ->
                attachments.forEach { a -> a.bytes?.let { localImages[a.id] = it } }
                // A new chat that shows the messenger's starter opens its conversation from it
                // (agent44 matches typed text to a choice's label).
                outbox.add(thread, body, attachments, starter = opening?.answer())
                coroutines.launch { listState.scrollToItem(0) }
            },
        )
    }
}

/** What the thread's bubbles can do. */
internal class ThreadHandlers(
    val onChoose: (ChatEntry, PickerContent, PickerChoice) -> Unit,
    val onSubmitField: (ChatEntry, FieldContent, String) -> Unit,
    val onConfirm: (ChatEntry, ConfirmContent, Boolean) -> Unit,
    val onRetry: (ChatEntry) -> Unit,
    val onDiscard: (ChatEntry) -> Unit,
    val onRetryOlder: () -> Unit,
)

