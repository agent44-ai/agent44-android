package ai.agent44.ui.help

import ai.agent44.R
import ai.agent44.model.HelpArticleSummary
import ai.agent44.model.HelpCenterInfo
import ai.agent44.model.HelpCollection
import ai.agent44.ui.CardRow
import ai.agent44.ui.ContentColumn
import ai.agent44.ui.EmptyView
import ai.agent44.ui.ErrorView
import ai.agent44.ui.GlyphIcon
import ai.agent44.ui.Glyphs
import ai.agent44.ui.PoweredBy
import ai.agent44.ui.Gutter
import ai.agent44.ui.LoadingView
import ai.agent44.ui.LocalPalette
import ai.agent44.ui.LocalScope
import ai.agent44.ui.Route
import ai.agent44.ui.SdkCard
import ai.agent44.ui.SectionLabel
import ai.agent44.ui.StrongButton
import ai.agent44.ui.TitleBar
import ai.agent44.ui.SmallTopBar
import ai.agent44.ui.Refreshable
import ai.agent44.ui.ScreenCache
import ai.agent44.ui.cacheOwner
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

private class HelpHome(
    val info: HelpCenterInfo,
    val collections: List<HelpCollection>,
    val featured: List<HelpArticleSummary>,
    val articles: List<HelpArticleSummary>,
) {
    val uncollected get() = articles.filter { it.collectionId == null }
}

/** The help center on a screen of its own. */
@Composable
internal fun HelpCenterScreen(tabId: String?) {
    Box(Modifier.fillMaxSize().statusBarsPadding()) { HelpCenterView(tabId, showFeatured = true, inMessenger = false) }
}

/** The help center: search, tabs, featured articles, collections and articles, and "Talk to the team". */
@Composable
internal fun HelpCenterView(tabId: String?, showFeatured: Boolean, inMessenger: Boolean) {
    val scope = LocalScope.current
    var tab by rememberSaveable { mutableStateOf(tabId) }
    // What this tab showed last time opens at once, and refreshes in the background.
    val owner = remember(scope.client) { scope.client.cacheOwner() }
    fun cacheKey(t: String?) = "help:$t:$showFeatured"
    var home by remember { mutableStateOf(ScreenCache.get<HelpHome>(owner, cacheKey(tab))) }
    var missing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<Throwable?>(null) }
    var attempt by remember { mutableIntStateOf(0) }

    suspend fun load() {
        try {
            val info = scope.client.help.info()
            if (info == null) {
                missing = true
                return
            }
            val selected = tab ?: info.tabs.firstOrNull()?.id
            val loaded = coroutineScope {
                val collections = async { scope.client.help.collections(selected) }
                val featured = async { if (showFeatured) scope.client.help.articles(tabId = selected, featured = true) else emptyList() }
                val articles = async { scope.client.help.articles(tabId = selected) }
                HelpHome(info, collections.await(), featured.await(), articles.await())
            }
            home = loaded
            ScreenCache.put(owner, cacheKey(tab), loaded)
            error = null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (home == null) error = e
        }
    }
    LaunchedEffect(tab, attempt) { load() }
    Column(Modifier.fillMaxSize()) {
        val current = home
        // While the help center loads, only the spinner: a title over it looks broken.
        if (missing || current != null || error != null) {
            ContentColumn { TitleBar(scope.strings.get(R.string.a44_help_title), onClose = if (inMessenger) scope.closeAction() else scope.closeAction()) }
        }
        when {
            missing -> EmptyView(scope.strings.get(R.string.a44_no_results), Glyphs.document, Modifier.fillMaxSize().padding(top = 48.dp))
            current != null -> Refreshable(onRefresh = { load() }, modifier = Modifier.fillMaxSize()) {
                HelpHomeContent(current, tab ?: current.info.tabs.firstOrNull()?.id) { selected ->
                    tab = selected
                    ScreenCache.get<HelpHome>(owner, cacheKey(selected))?.let { home = it }
                }
            }
            error != null -> ErrorView(error!!) { error = null; attempt++ }
            else -> LoadingView()
        }
    }
}

@Composable
private fun HelpHomeContent(home: HelpHome, selectedTab: String?, onTab: (String) -> Unit) {
    val scope = LocalScope.current
    val palette = LocalPalette.current
    val topLevel = home.collections.filter { it.parentId == null }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(top = 16.dp, bottom = 24.dp)) {
        ContentColumn {
            Column(Modifier.padding(horizontal = Gutter)) {
                SearchField(home.info.searchPlaceholder) { scope.push(Route.Search()) }
            }
        }
        if (home.info.tabs.size > 1) {
            // In the content column like everything else, so on a tablet the chips line up with the cards.
            ContentColumn {
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(start = Gutter, end = Gutter, top = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (t in home.info.tabs) TabChip(t.name, t.id == selectedTab) { if (t.id != selectedTab) onTab(t.id) }
                }
            }
        }
        ContentColumn {
            Column(Modifier.padding(horizontal = Gutter)) {
                var any = false
                if (home.featured.isNotEmpty()) {
                    any = true
                    Spacer(Modifier.height(20.dp))
                    SectionLabel(scope.strings.get(R.string.a44_featured))
                    ArticleCard(home.featured)
                }
                if (topLevel.isNotEmpty()) {
                    any = true
                    Spacer(Modifier.height(20.dp))
                    Spacer(Modifier.height(4.dp))
                    topLevel.forEach { c -> CollectionRow(c) { scope.push(Route.Collection(c.id, c.name, c.tabId, c.description)) } }
                }
                if (home.uncollected.isNotEmpty()) {
                    any = true
                    Spacer(Modifier.height(20.dp))
                    SectionLabel(scope.strings.get(R.string.a44_articles))
                    ArticleList(home.uncollected)
                }
                if (!any) EmptyView(scope.strings.get(R.string.a44_no_results), Glyphs.document)
                ContactTeamButton()
                Spacer(Modifier.height(10.dp))
                PoweredBy()
            }
        }
    }
}

@Composable
internal fun ContactTeamButton(articleId: String? = null) {
    val scope = LocalScope.current
    val coroutines = rememberCoroutineScope()
    // The way out when no article answers it: a full button, not a link.
    StrongButton(scope.strings.get(R.string.a44_contact_team), Modifier.padding(top = 24.dp), icon = Glyphs.chat) {
        coroutines.launch { scope.client.help.trackContactClick(articleId) }
        scope.contactTeam()
    }
}

/** The help center's search, drawn as a pill-shaped field: tapping it opens the search. */
@Composable
internal fun SearchField(hint: String, onClick: () -> Unit) {
    val palette = LocalPalette.current
    Surface(
        Modifier.fillMaxWidth().defaultMinSize(minHeight = 52.dp).clip(RoundedCornerShape(50)).clickable(role = Role.Button, onClick = onClick),
        shape = RoundedCornerShape(50), color = palette.card,
    ) {
        Row(Modifier.padding(horizontal = 20.dp, vertical = 15.dp), verticalAlignment = Alignment.CenterVertically) {
            GlyphIcon(Glyphs.search, 20.dp, palette.muted)
            Spacer(Modifier.width(10.dp))
            Text(hint, color = palette.muted, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** One of the help center's tabs, as a filter: near-black when selected. */
@Composable
private fun TabChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val palette = LocalPalette.current
    // 36dp on screen inside a 44dp touch target: the whole height takes the tap, and the
    // pill shows the ripple.
    val interactions = remember { MutableInteractionSource() }
    Box(
        Modifier.defaultMinSize(minHeight = 44.dp)
            .clickable(interactionSource = interactions, indication = null, role = Role.Tab, onClick = onClick)
            .semantics { this.selected = selected },
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            Modifier.clip(RoundedCornerShape(50)),
            shape = RoundedCornerShape(50),
            color = if (selected) palette.strong else palette.card,
        ) {
            Box(Modifier.indication(interactions, ripple()).defaultMinSize(minHeight = 36.dp).padding(horizontal = 14.dp), contentAlignment = Alignment.Center) {
                Text(label, color = if (selected) palette.onStrong else palette.muted, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            }
        }
    }
}

/** Articles in a card, each opening its page. */
@Composable
internal fun ArticleCard(articles: List<HelpArticleSummary>) {
    val scope = LocalScope.current
    SdkCard(rows = articles.map { a -> { CardRow(a.title, a.excerpt, icon = Glyphs.document) { scope.push(Route.Article(a.id, a.title, a.url)) } } })
}

/** Articles as rows on the page, with no card around them, each opening its page. */
@Composable
internal fun ArticleList(articles: List<HelpArticleSummary>) {
    val scope = LocalScope.current
    val palette = LocalPalette.current
    Column {
        articles.forEach { a ->
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button) { scope.push(Route.Article(a.id, a.title, a.url)) }
                    .heightIn(min = 44.dp).padding(vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                GlyphIcon(Glyphs.document, 20.dp, palette.muted)
                Text(a.title, Modifier.weight(1f), color = palette.text, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                GlyphIcon(Glyphs.chevron, 18.dp, palette.muted)
            }
        }
    }
}

/** A collection on the page, with no card around it: its name, description and article count, and a chevron. */
@Composable
private fun CollectionRow(c: HelpCollection, onClick: () -> Unit) {
    val scope = LocalScope.current
    val palette = LocalPalette.current
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable(role = Role.Button, onClick = onClick).padding(vertical = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(c.name, color = palette.text, fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold)
            c.description?.takeIf { it.isNotBlank() }?.let {
                Spacer(Modifier.height(4.dp))
                Text(it, color = palette.muted, fontSize = 15.sp, lineHeight = 21.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.height(6.dp))
            Text(scope.strings.articleCount(c.articleCount), color = palette.muted, fontSize = 13.sp)
        }
        GlyphIcon(Glyphs.chevron, 18.dp, palette.muted)
    }
}

/**
 * One collection: its description, then its sub-collections and articles. A screen pushed
 * on the help center, so back sits at the start and the name is the small title (it wraps
 * rather than being cut off).
 */
@Composable
internal fun CollectionScreen(id: String, title: String, tabId: String?, description: String? = null) {
    val scope = LocalScope.current
    val palette = LocalPalette.current
    var children by remember { mutableStateOf<List<HelpCollection>?>(null) }
    var articles by remember { mutableStateOf<List<HelpArticleSummary>?>(null) }
    var about by remember { mutableStateOf(description) }
    var error by remember { mutableStateOf<Throwable?>(null) }
    var attempt by remember { mutableIntStateOf(0) }

    suspend fun load() {
        try {
            coroutineScope {
                val all = async { scope.client.help.collections(tabId) }
                val list = async { scope.client.help.articles(collectionId = id) }
                val collections = all.await()
                children = collections.filter { it.parentId == id }
                collections.firstOrNull { it.id == id }?.description?.let { about = it }
                articles = list.await()
            }
            error = null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (articles == null) error = e
        }
    }
    LaunchedEffect(attempt) { load() }
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        ContentColumn { SmallTopBar(title) }
        val a = articles
        val c = children
        when {
            a != null && c != null -> Refreshable(onRefresh = { load() }, modifier = Modifier.fillMaxSize()) {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(top = 4.dp, bottom = 16.dp)) {
                    ContentColumn {
                        Column(Modifier.padding(horizontal = Gutter)) {
                            about?.takeIf { it.isNotBlank() }?.let {
                                Text(it, color = palette.muted, fontSize = 16.sp, lineHeight = 22.sp, modifier = Modifier.padding(bottom = 12.dp))
                            }
                            c.forEach { child -> CollectionRow(child) { scope.push(Route.Collection(child.id, child.name, tabId, child.description)) } }
                            if (c.isNotEmpty() && a.isNotEmpty()) Spacer(Modifier.height(16.dp))
                            if (a.isNotEmpty()) ArticleList(a)
                            if (a.isEmpty() && c.isEmpty()) EmptyView(scope.strings.get(R.string.a44_no_results), Glyphs.document)
                            ContactTeamButton()
                        }
                    }
                }
            }
            error != null -> ErrorView(error!!) { error = null; attempt++ }
            else -> LoadingView()
        }
    }
}
