package ai.agent44.ui.messenger

import ai.agent44.Agent44
import ai.agent44.R
import ai.agent44.model.ChangelogEntry
import ai.agent44.model.Conversation
import ai.agent44.model.HelpArticleSummary
import ai.agent44.model.InAppMessageEvent
import ai.agent44.model.MediaResolver
import ai.agent44.model.MessengerSettings
import ai.agent44.model.Post
import ai.agent44.ui.Avatar
import ai.agent44.ui.BrandBackdrop
import ai.agent44.ui.GreetingText
import ai.agent44.ui.CardRow
import ai.agent44.ui.CloseButton
import ai.agent44.ui.ContentColumn
import ai.agent44.ui.EnterKind
import ai.agent44.ui.ErrorView
import ai.agent44.ui.enter
import ai.agent44.ui.GlyphIcon
import ai.agent44.ui.Glyphs
import ai.agent44.ui.Gutter
import ai.agent44.ui.LoadingView
import ai.agent44.ui.LocalPalette
import ai.agent44.ui.LocalScope
import ai.agent44.ui.Pill
import ai.agent44.ui.PoweredBy
import ai.agent44.ui.RemoteImage
import ai.agent44.ui.Route
import ai.agent44.ui.SdkCard
import ai.agent44.ui.SectionLabel
import ai.agent44.ui.StrongButton
import ai.agent44.ui.LocalContentWidth
import ai.agent44.ui.RailBreakpoint
import ai.agent44.ui.Refreshable
import ai.agent44.ui.ScreenCache
import ai.agent44.ui.UnreadBadge
import ai.agent44.ui.WideContentWidth
import ai.agent44.ui.cacheOwner
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import ai.agent44.ui.engagement.ChangelogView
import ai.agent44.ui.help.HelpCenterView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

/** The messenger's tabs, along its bottom. */
internal enum class MessengerTab { HOME, MESSAGES, HELP, UPDATES }

private class Home(
    val settings: MessengerSettings,
    val conversations: List<Conversation>,
    val featured: List<HelpArticleSummary>,
    val posts: List<Post>,
    val changelog: List<ChangelogEntry>,
    val changelogMedia: MediaResolver,
) {
    val hasHelp get() = settings.showHelp && settings.helpCenter != null
    val hasUpdates get() = settings.showUpdates && changelog.isNotEmpty()
    val tabs get() = listOfNotNull(MessengerTab.HOME, MessengerTab.MESSAGES, MessengerTab.HELP.takeIf { hasHelp }, MessengerTab.UPDATES.takeIf { hasUpdates })
}

/** Where [ScreenCache] keeps the home, so the messenger opens on it next time. */
private const val HOME_KEY = "messenger-home"

/**
 * The messenger: tabs for the home (greeting, the latest conversation, popular articles,
 * news and the newest update), the conversations, the help center and the changelog.
 * The tabs run along the bottom on phones and down a rail at the side from
 * [RailBreakpoint] wide, where the home has two columns (Flutter's tablet layout).
 */
@Composable
internal fun MessengerScreen(initialTab: String) {
    val scope = LocalScope.current
    // The home last seen opens at once, and refreshes in the background.
    var home by remember { mutableStateOf(ScreenCache.get<Home>(scope.client.cacheOwner(), HOME_KEY)) }
    var error by remember { mutableStateOf<Throwable?>(null) }
    var generation by remember { mutableIntStateOf(0) }
    var tab by rememberSaveable {
        mutableStateOf(MessengerTab.entries.firstOrNull { it.name.equals(initialTab, ignoreCase = true) } ?: MessengerTab.HOME)
    }
    var revision by remember { mutableIntStateOf(0) }

    suspend fun reload() {
        try {
            val loaded = loadHome(scope.client, home)
            home = loaded
            error = null
            ScreenCache.put(scope.client.cacheOwner(), HOME_KEY, loaded)
            Agent44.updateSettings(loaded.settings)
            Agent44.setUnreadCount(loaded.conversations.count { it.unread })
            // For the dashboard's analytics: what the home puts on screen (once each per session).
            loaded.posts.take(3).forEach { scope.client.engagement.trackPost(it.id, InAppMessageEvent.SHOWN) }
            loaded.changelog.firstOrNull()?.let { scope.client.engagement.trackChangelog(it.id, InAppMessageEvent.SHOWN) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (home == null) error = e
        }
    }
    LaunchedEffect(generation) { reload() }
    LaunchedEffect(Unit) { scope.client.identityChanges.collect { generation++; revision++ } }

    val current = home
    if (current == null) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = Gutter, vertical = 12.dp), horizontalArrangement = Arrangement.End) {
                scope.closeAction()?.let { CloseButton(onClick = it) }
            }
            Box(Modifier.weight(1f)) { error?.let { ErrorView(it) { error = null; generation++ } } ?: LoadingView() }
        }
        return
    }
    val tabs = current.tabs
    val shown = if (tab in tabs) tab else MessengerTab.HOME
    val unread by Agent44.unreadCount.collectAsState()
    val holder = rememberSaveableStateHolder()
    // The first page shows at once; a page picked from the tabs fades in and rises 4dp (M3).
    var switched by remember { mutableStateOf(false) }
    fun select(selected: MessengerTab) {
        if (selected == tab) return
        switched = true
        tab = selected
        // Back home, it shows what changed meanwhile.
        if (selected == MessengerTab.HOME) generation++
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= RailBreakpoint
        val page: @Composable (Modifier) -> Unit = { modifier ->
            Box(modifier) {
                key(shown) {
                    Box(Modifier.fillMaxSize().enter(EnterKind.TAB, animate = switched)) {
                        holder.SaveableStateProvider(shown.name) {
                            when (shown) {
                                MessengerTab.HOME -> HomeTab(
                                    current, wide,
                                    onStart = { scope.push(Route.NewConversation()) },
                                    onRefresh = { reload() },
                                )
                                MessengerTab.MESSAGES -> Box(Modifier.statusBarsPadding()) {
                                    ConversationListView(current.settings, revision) { list -> Agent44.setUnreadCount(list.count { it.unread }) }
                                }
                                MessengerTab.HELP -> Box(Modifier.statusBarsPadding()) { HelpCenterView(tabId = null, showFeatured = false, inMessenger = true) }
                                MessengerTab.UPDATES -> Box(Modifier.statusBarsPadding()) { ChangelogView(inMessenger = true) }
                            }
                        }
                    }
                }
            }
        }
        if (wide) {
            Row(Modifier.fillMaxSize()) {
                SideRail(current.settings, tabs, shown, unread, ::select)
                // The rail takes the start inset; the page keeps clear of the navigation bar itself.
                CompositionLocalProvider(LocalContentWidth provides WideContentWidth) {
                    page(Modifier.weight(1f).fillMaxHeight().navigationBarsPadding())
                }
            }
        } else {
            Column(Modifier.fillMaxSize()) {
                page(Modifier.weight(1f).fillMaxWidth())
                BottomBar(tabs, shown, unread, ::select)
            }
        }
    }
}

private suspend fun loadHome(client: ai.agent44.Agent44Client, previous: Home?): Home = coroutineScope {
    // Help, news and the changelog are extras: the home still opens when they fail.
    val settings = async { client.conversations.settings() }
    val conversations = async { client.conversations.list() }
    val posts = async { runCatching { client.engagement.posts().first }.getOrDefault(emptyList()) }
    val changelog = async { runCatching { client.engagement.changelog(limit = 1) }.getOrNull() }
    val s = settings.await()
    val featured = if (s.showHelp && s.helpCenter != null) runCatching { client.help.articles(featured = true) }.getOrDefault(emptyList()) else emptyList()
    val page = changelog.await()
    Home(
        s, conversations.await(), featured, posts.await(),
        // A changelog that fails to load keeps the last one known, so the updates tab doesn't come and go.
        page?.entries ?: previous?.changelog.orEmpty(), page?.media ?: previous?.changelogMedia ?: MediaResolver.NONE,
    )
}

@Composable
private fun HomeTab(home: Home, wide: Boolean, onStart: () -> Unit, onRefresh: suspend () -> Unit) {
    val scope = LocalScope.current
    val palette = LocalPalette.current
    val recent: (@Composable () -> Unit)? = if (home.conversations.isEmpty()) null else ({
        val c = home.conversations.firstOrNull { it.unread } ?: home.conversations.first()
        Section(scope.strings.get(R.string.a44_recent_message)) {
            SdkCard(rows = listOf({ ConversationRow(c, home.settings) { scope.push(Route.Conversation(c.id)) } }))
        }
    })
    val articles: (@Composable () -> Unit)? = if (!home.hasHelp || home.featured.isEmpty()) null else ({
        Section(scope.strings.get(R.string.a44_featured)) {
            SdkCard(rows = home.featured.take(3).map { a -> { CardRow(a.title, icon = Glyphs.document) { scope.push(Route.Article(a.id, a.title, a.url)) } } })
        }
    })
    val news: (@Composable () -> Unit)? = if (home.posts.isEmpty()) null else ({
        Section(scope.strings.get(R.string.a44_latest_news)) {
            SdkCard(rows = home.posts.take(3).map { p -> { CardRow(p.title, p.excerpt) { scope.push(Route.Post(p.id, p.title)) } } })
        }
    })
    val newest = home.changelog.firstOrNull()
    val update: (@Composable () -> Unit)? = if (newest == null) null else ({
        Section(scope.strings.get(R.string.a44_latest_updates)) {
            UpdateCard(newest, home.changelogMedia) { scope.push(Route.ChangelogEntry(newest.id, newest.title)) }
        }
    })
    Refreshable(onRefresh = onRefresh, modifier = Modifier.fillMaxSize()) {
        // Covers the screen's fixed backdrop: the home's own scrolls with it.
        Box(Modifier.fillMaxSize().background(palette.page).verticalScroll(rememberScrollState())) {
            BrandBackdrop(Modifier.fillMaxWidth(), fill = false)
            Column(Modifier.fillMaxWidth()) {
                ContentColumn {
                    Column(Modifier.statusBarsPadding().padding(start = Gutter, end = Gutter, top = if (wide) 28.dp else 12.dp)) {
                        if (wide) {
                            // The logo is on the rail: the name alone, clear of the close button.
                            Text(
                                home.settings.name.trim(), Modifier.heightIn(min = 44.dp).padding(end = 56.dp).wrapContentHeight(),
                                color = palette.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.height(16.dp))
                        } else {
                            Brand(home.settings)
                            Spacer(Modifier.height(32.dp))
                        }
                        Greeting(home.settings)
                        Spacer(Modifier.height(24.dp))
                        if (wide) {
                            Columns(
                                start = listOf<@Composable () -> Unit>({
                                    StrongButton(scope.strings.get(R.string.a44_new_conversation), onClick = onStart)
                                    Availability(home.settings)
                                }),
                                end = emptyList(),
                            )
                            // Conversations and news on the start side, help and updates on the end side;
                            // when one side would be empty, the sections take turns.
                            var first = listOfNotNull(recent, news)
                            var second = listOfNotNull(articles, update)
                            if (first.isEmpty() || second.isEmpty()) {
                                val all = first + second
                                first = all.filterIndexed { i, _ -> i % 2 == 0 }
                                second = all.filterIndexed { i, _ -> i % 2 == 1 }
                            }
                            Spacer(Modifier.height(8.dp))
                            Columns(first, second)
                        } else {
                            StrongButton(scope.strings.get(R.string.a44_new_conversation), onClick = onStart)
                            Availability(home.settings)
                            listOfNotNull(recent, articles, news, update).forEach { it() }
                        }
                        Spacer(Modifier.height(18.dp))
                        PoweredBy()
                        Spacer(Modifier.height(2.dp))
                    }
                }
            }
            scope.closeAction()?.let {
                // At the column's end, as in the other tabs' titles.
                ContentColumn {
                    Box(Modifier.fillMaxWidth().statusBarsPadding().padding(top = if (wide) 28.dp else 12.dp, end = Gutter), contentAlignment = Alignment.TopEnd) {
                        CloseButton(onClick = it)
                    }
                }
            }
        }
    }
}

/** Two equal columns side by side, each a stack of [start] and [end]. */
@Composable
private fun Columns(start: List<@Composable () -> Unit>, end: List<@Composable () -> Unit>) {
    Row(Modifier.fillMaxWidth()) {
        Column(Modifier.weight(1f)) { start.forEach { it() } }
        Spacer(Modifier.width(20.dp))
        Column(Modifier.weight(1f)) { end.forEach { it() } }
    }
}

@Composable
private fun Section(label: String, content: @Composable () -> Unit) {
    Column(Modifier.padding(top = 24.dp)) {
        SectionLabel(label)
        content()
    }
}

/** The logo (or name) and up to three teammates' faces. */
@Composable
private fun Brand(settings: MessengerSettings) {
    val palette = LocalPalette.current
    Row(Modifier.height(44.dp).padding(end = 56.dp), verticalAlignment = Alignment.CenterVertically) {
        val name = settings.name.trim()
        if (!settings.logoUrl.isNullOrEmpty()) {
            // The logo, then the name beside it, as in the Flutter SDK and on the web.
            RemoteImage(settings.logoUrl, null, Modifier.size(40.dp).clip(RoundedCornerShape(10.dp)), ContentScale.Crop, 160)
            if (name.isNotEmpty()) {
                Spacer(Modifier.width(12.dp))
                Text(name, Modifier.weight(1f, fill = false), color = palette.text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        } else if (name.isNotEmpty()) {
            Text(name, Modifier.weight(1f, fill = false), color = palette.text, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.weight(1f))
        Box {
            settings.team.take(3).forEachIndexed { i, member ->
                Avatar(member.avatarUrl, member.name, 32.dp, Modifier.offset(x = (i * 22).dp))
            }
        }
        Spacer(Modifier.width((settings.team.take(3).size.coerceAtLeast(1) * 22).dp))
    }
}

@Composable
private fun Greeting(settings: MessengerSettings) {
    val palette = LocalPalette.current
    val scope = LocalScope.current
    Column(Modifier.semantics(mergeDescendants = true) { heading() }) {
        GreetingText(settings.greeting, color = palette.text, fontSize = 30.sp, lineHeight = 36.sp)
        Text(scope.strings.get(R.string.a44_start_card_title), color = palette.muted, fontSize = 30.sp, lineHeight = 36.sp, fontWeight = FontWeight.Medium)
    }
}

/** When the team replies (or that the AI agent answers now), with a dot. */
@Composable
private fun Availability(s: MessengerSettings) {
    val palette = LocalPalette.current
    val scope = LocalScope.current
    val status = if (s.aiAgentName != null && !s.teamOnline) scope.strings.get(R.string.a44_ai_answers_right_away, s.aiAgentName) else s.expectedReply
    if (status.isEmpty()) return
    val available = s.teamOnline || s.aiAgentName != null
    Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.Top) {
        Box(
            Modifier.padding(top = 5.dp, start = 2.dp, end = 2.dp).size(8.dp).clip(CircleShape)
                .background(if (available) Color(0xFF2FD072) else Color(0xFFF5B82E)),
        )
        Spacer(Modifier.width(6.dp))
        Text(status, color = palette.muted, fontSize = 13.sp, lineHeight = 18.sp)
    }
}

@Composable
private fun UpdateCard(entry: ChangelogEntry, media: MediaResolver, onClick: () -> Unit) {
    val palette = LocalPalette.current
    val scope = LocalScope.current
    // The update's main image, else the first image in its text.
    val image = (entry.image ?: entry.doc?.content?.firstOrNull { it.type == "image" }?.attr("src"))?.let { media.resolve(it, 1024) }
    Surface(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        color = palette.card,
        border = BorderStroke(1.dp, palette.border),
    ) {
        Column {
            if (image != null) RemoteImage(image, null, Modifier.fillMaxWidth().height(160.dp), ContentScale.Crop, 1024)
            Column(Modifier.padding(14.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    entry.labels.forEach {
                        // "New" in the brand colour, the others grey, as in the changelog.
                        if (it == "new") Pill(scope.strings.changelogLabel(it)) else Pill(scope.strings.changelogLabel(it), palette.chip, palette.text)
                    }
                    Text(scope.strings.shortDate(entry.publishedAt), color = palette.muted, fontSize = 12.sp)
                }
                Spacer(Modifier.height(6.dp))
                Text(entry.title, color = palette.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                entry.excerpt?.takeIf { it.isNotBlank() }?.let {
                    Spacer(Modifier.height(4.dp))
                    Text(it, color = palette.muted, fontSize = 14.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/** A tab's icon and label: outlined icons, like the Flutter SDK's. */
@Composable
private fun tabLook(t: MessengerTab): Pair<ImageVector, String> {
    val scope = LocalScope.current
    return when (t) {
        MessengerTab.HOME -> Glyphs.homeOutline to scope.strings.get(R.string.a44_home_tab)
        MessengerTab.MESSAGES -> Glyphs.chatOutline to scope.strings.get(R.string.a44_messenger_title)
        MessengerTab.HELP -> Glyphs.helpOutline to scope.strings.get(R.string.a44_help_title)
        MessengerTab.UPDATES -> Glyphs.megaphoneOutline to scope.strings.get(R.string.a44_updates_tab)
    }
}

/**
 * A tab's icon; the messages tab's carries the unread count. The badge takes no room of its
 * own (it overlaps the icon's top end corner), so a wide count never moves the icon, and
 * screen readers get the count from the tab's label.
 */
@Composable
private fun TabIcon(tab: MessengerTab, glyph: ImageVector, size: Dp, color: Color, unread: Int) {
    Box {
        GlyphIcon(glyph, size, color)
        if (tab == MessengerTab.MESSAGES && unread > 0) {
            Box(
                Modifier.align(Alignment.TopStart).clearAndSetSemantics {}.layout { measurable, _ ->
                    val badge = measurable.measure(Constraints())
                    layout(0, 0) { badge.placeRelative((size * 0.6f).roundToPx(), (-6).dp.roundToPx()) }
                },
            ) { UnreadBadge(unread, Modifier.enter(EnterKind.BADGE), size = 16.dp) }
        }
    }
}

private fun tabDescription(t: MessengerTab, label: String, unread: Int, scope: ai.agent44.ui.UiScope) =
    if (t == MessengerTab.MESSAGES && unread > 0) scope.strings.get(R.string.a44_message_label, label, scope.strings.unreadConversations(unread)) else label

/** The bottom navigation: home, messages (with the unread count), help and updates. */
@Composable
private fun BottomBar(tabs: List<MessengerTab>, current: MessengerTab, unread: Int, onSelect: (MessengerTab) -> Unit) {
    val palette = LocalPalette.current
    val scope = LocalScope.current
    Surface(color = palette.card) {
        Column {
            HorizontalDivider(thickness = 1.dp, color = palette.border)
            Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(vertical = 6.dp)) {
                for (t in tabs) {
                    val (glyph, label) = tabLook(t)
                    val selected = t == current
                    val color = if (selected) palette.brandText else palette.muted
                    val description = tabDescription(t, label, unread, scope)
                    Column(
                        Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).clickable(role = Role.Tab) { onSelect(t) }.padding(vertical = 6.dp)
                            .semantics(mergeDescendants = true) { this.selected = selected; contentDescription = description },
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        TabIcon(t, glyph, 24.dp, color, unread)
                        Spacer(Modifier.height(2.dp))
                        Text(label, color = color, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

/**
 * The messenger's side navigation on tablets (Flutter's `_NavigationRail`): the workspace's
 * logo, then an icon and a label per tab, the current one on a faint brand-colour block.
 */
@Composable
private fun SideRail(settings: MessengerSettings, tabs: List<MessengerTab>, current: MessengerTab, unread: Int, onSelect: (MessengerTab) -> Unit) {
    val palette = LocalPalette.current
    val scope = LocalScope.current
    Row(Modifier.fillMaxHeight().background(palette.card)) {
        Column(
            Modifier.fillMaxHeight()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Vertical + WindowInsetsSides.Start))
                .width(88.dp)
                .verticalScroll(rememberScrollState())
                .padding(start = 8.dp, end = 8.dp, top = 20.dp, bottom = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            LogoTile(settings, 34.dp)
            Spacer(Modifier.height(24.dp))
            for (t in tabs) {
                val (glyph, label) = tabLook(t)
                val selected = t == current
                val color = if (selected) palette.onBrandTint else palette.muted
                val description = tabDescription(t, label, unread, scope)
                Column(
                    // At least 58dp high; large text makes it taller.
                    Modifier.width(72.dp).defaultMinSize(minHeight = 58.dp).clip(RoundedCornerShape(14.dp))
                        .background(if (selected) palette.brandTint else Color.Transparent)
                        .clickable(role = Role.Tab) { onSelect(t) }
                        .semantics(mergeDescendants = true) { this.selected = selected; contentDescription = description }
                        .padding(vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    TabIcon(t, glyph, 22.dp, color, unread)
                    Spacer(Modifier.height(4.dp))
                    Text(label, color = color, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.height(6.dp))
            }
        }
        Box(Modifier.fillMaxHeight().width(1.dp).background(palette.border))
    }
}

/** The workspace's logo, else its initial on the brand colour. */
@Composable
private fun LogoTile(settings: MessengerSettings, size: Dp) {
    val palette = LocalPalette.current
    val shape = RoundedCornerShape(size * 0.28f)
    if (!settings.logoUrl.isNullOrEmpty()) {
        RemoteImage(settings.logoUrl, settings.name, Modifier.size(size).clip(shape), ContentScale.Crop, (size.value * 4).toInt())
    } else {
        Box(Modifier.size(size).clip(shape).background(palette.brand), contentAlignment = Alignment.Center) {
            Text(settings.name.trim().firstOrNull()?.uppercase() ?: "", color = palette.onBrand, fontSize = (size.value * 0.45f).sp, fontWeight = FontWeight.Bold)
        }
    }
}
