package ai.agent44.ui.messenger

import ai.agent44.R
import ai.agent44.model.Conversation
import ai.agent44.model.MessageAuthor
import ai.agent44.model.MessengerSettings
import ai.agent44.ui.Avatar
import ai.agent44.ui.ContentColumn
import ai.agent44.ui.ListColumn
import ai.agent44.ui.EmptyView
import ai.agent44.ui.ErrorView
import ai.agent44.ui.Glyphs
import ai.agent44.ui.Gutter
import ai.agent44.ui.LoadingView
import ai.agent44.ui.LocalPalette
import ai.agent44.ui.LocalScope
import ai.agent44.ui.Route
import ai.agent44.ui.SdkCard
import ai.agent44.ui.SectionLabel
import ai.agent44.ui.StrongButton
import ai.agent44.ui.TitleBar
import ai.agent44.ui.Refreshable
import ai.agent44.ui.ScreenCache
import ai.agent44.ui.cacheOwner
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Calendar
import kotlinx.coroutines.CancellationException

private const val CONVERSATIONS_KEY = "conversations"

/** All the user's conversations, on a page of their own. */
@Composable
internal fun ConversationListScreen() {
    Box(Modifier.fillMaxSize().statusBarsPadding()) { ConversationListView(LocalScope.current.settings, revision = 0, onLoaded = {}) }
}

/** The messages tab: today's then earlier conversations, and "Ask a question". */
@Composable
internal fun ConversationListView(settings: MessengerSettings?, revision: Int, onLoaded: (List<Conversation>) -> Unit) {
    val scope = LocalScope.current
    // The list last seen opens at once and refreshes in the background, not a bare spinner.
    val owner = remember(scope.client) { scope.client.cacheOwner() }
    var conversations by remember { mutableStateOf(ScreenCache.get<List<Conversation>>(owner, CONVERSATIONS_KEY)) }
    var error by remember { mutableStateOf<Throwable?>(null) }
    var attempt by remember { mutableStateOf(0) }

    suspend fun load() {
        try {
            val list = scope.client.conversations.list()
            conversations = list
            ScreenCache.put(owner, CONVERSATIONS_KEY, list)
            error = null
            onLoaded(list)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (conversations == null) error = e
        }
    }
    LaunchedEffect(revision, attempt) { load() }
    Column(Modifier.fillMaxSize()) {
        // While the first list loads, only the spinner: a title over it looks broken.
        val loading = conversations == null && error == null
        if (!loading) ContentColumn { TitleBar(scope.strings.get(R.string.a44_messenger_title)) }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            val list = conversations
            when {
                list != null -> Refreshable(onRefresh = { load() }, modifier = Modifier.fillMaxSize()) {
                    ConversationGroups(list, settings) { scope.push(Route.Conversation(it.id)) }
                }
                error != null -> ErrorView(error!!) { attempt++ }
                else -> LoadingView()
            }
        }
        if (!loading) ContentColumn {
            StrongButton(
                scope.strings.get(R.string.a44_ask_question),
                Modifier.padding(horizontal = Gutter, vertical = 12.dp).navigationBarsPadding(),
            ) { scope.push(Route.NewConversation()) }
        }
    }
}

@Composable
private fun ConversationGroups(list: List<Conversation>, settings: MessengerSettings?, onOpen: (Conversation) -> Unit) {
    val scope = LocalScope.current
    if (list.isEmpty()) {
        // Scrollable, so pull to refresh reaches it.
        Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            EmptyView(scope.strings.get(R.string.a44_no_conversations), Glyphs.chat, Modifier.fillMaxWidth().padding(top = 48.dp))
        }
        return
    }
    val start = Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }.time
    val today = list.filter { !it.lastMessageAt.before(start) }
    val earlier = list.filter { it.lastMessageAt.before(start) }
    val groups = listOfNotNull(
        today.takeIf { it.isNotEmpty() }?.let { scope.strings.get(R.string.a44_today) to it },
        earlier.takeIf { it.isNotEmpty() }?.let { scope.strings.get(R.string.a44_earlier) to it },
    )
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = Gutter, end = Gutter, top = 16.dp, bottom = 16.dp)) {
        for ((label, items) in groups) {
            item(key = "label:$label") { ListColumn { SectionLabel(label) } }
            item(key = "group:$label") {
                ListColumn {
                    SdkCard(Modifier.padding(bottom = 20.dp), items.map { c -> { ConversationRow(c, settings) { onOpen(c) } } })
                }
            }
        }
    }
}

/** One conversation: who wrote last, the preview, when, and a dot while unread. */
@Composable
internal fun ConversationRow(c: Conversation, settings: MessengerSettings?, onClick: () -> Unit) {
    val palette = LocalPalette.current
    val scope = LocalScope.current
    val name = settings?.name.orEmpty()
    val preview = c.lastMessagePreview?.trim().orEmpty()
    val who = if (c.lastMessageAuthor == MessageAuthor.USER && preview.isNotEmpty()) "${scope.strings.get(R.string.a44_you)}: " else ""
    val title = c.subject ?: scope.strings.conversationWith(name)
    val avatar = settings?.team?.firstOrNull()?.avatarUrl ?: settings?.logoUrl
    val unreadLabel = if (c.unread) ", " + scope.strings.unreadConversations(1) else ""
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).padding(horizontal = 14.dp, vertical = 12.dp)
            .semantics(mergeDescendants = true) { contentDescription = "$title. $who$preview$unreadLabel" },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Avatar(avatar, name.ifEmpty { title }, 40.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    title, Modifier.weight(1f), color = palette.text, fontSize = 15.sp,
                    fontWeight = if (c.unread) FontWeight.Bold else FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.width(8.dp))
                Text(scope.strings.shortAgo(c.lastMessageAt), color = palette.muted, fontSize = 12.sp)
            }
            Spacer(Modifier.height(2.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    who + preview.ifEmpty { scope.strings.get(R.string.a44_messenger_title) }, Modifier.weight(1f),
                    color = if (c.unread) palette.text else palette.muted, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                if (c.unread) {
                    Spacer(Modifier.width(8.dp))
                    Box(Modifier.size(8.dp).clip(CircleShape).background(palette.brand))
                }
            }
        }
    }
}

