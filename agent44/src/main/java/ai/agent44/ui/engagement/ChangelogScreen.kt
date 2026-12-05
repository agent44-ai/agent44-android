package ai.agent44.ui.engagement

import ai.agent44.R
import ai.agent44.model.ChangelogEntry
import ai.agent44.model.InAppMessageEvent
import ai.agent44.model.MediaResolver
import ai.agent44.ui.ContentColumn
import ai.agent44.ui.ListColumn
import ai.agent44.ui.LocalContentWidth
import ai.agent44.ui.MaxContentWidth
import ai.agent44.ui.DocView
import ai.agent44.ui.EmptyView
import ai.agent44.ui.ErrorView
import ai.agent44.ui.Glyphs
import ai.agent44.ui.Gutter
import ai.agent44.ui.LoadingView
import ai.agent44.ui.LocalPalette
import ai.agent44.ui.LocalScope
import ai.agent44.ui.Pill
import ai.agent44.ui.PoweredBy
import ai.agent44.ui.Route
import ai.agent44.ui.SectionLabel
import ai.agent44.ui.SmallTopBar
import ai.agent44.ui.TitleBar
import ai.agent44.ui.Refreshable
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** The changelog on a screen of its own. */
@Composable
internal fun ChangelogScreen() {
    Box(Modifier.fillMaxSize().statusBarsPadding()) { ChangelogView(inMessenger = false) }
}

/** Every update for this app version and platform, newest first, 10 at a time. */
@Composable
internal fun ChangelogView(inMessenger: Boolean) {
    val scope = LocalScope.current
    val palette = LocalPalette.current
    val coroutines = rememberCoroutineScope()
    val entries = remember { mutableStateListOf<ChangelogEntry>() }
    var media by remember { mutableStateOf(MediaResolver.NONE) }
    var next by remember { mutableStateOf<String?>(null) }
    var loaded by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<Throwable?>(null) }
    var loadingMore by remember { mutableStateOf(false) }
    var moreError by remember { mutableStateOf<Throwable?>(null) }
    var moreAttempt by remember { mutableIntStateOf(0) }
    var attempt by remember { mutableIntStateOf(0) }
    suspend fun load() {
        try {
            val page = scope.client.engagement.changelog()
            entries.clear()
            entries.addAll(page.entries)
            media = page.media
            next = page.nextBefore
            loaded = true
            error = null
            moreError = null
            page.entries.forEach { scope.client.engagement.trackChangelog(it.id, InAppMessageEvent.SHOWN) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // A failed pull to refresh keeps what's on screen.
            if (!loaded) error = e
        }
    }
    LaunchedEffect(attempt) { load() }
    Column(Modifier.fillMaxSize()) {
        // While the first page loads, only the spinner: a title over it looks broken.
        // The messenger's Updates tab says "Latest updates"; on its own the changelog is "What's new", as on iOS.
        val title = scope.strings.get(if (inMessenger) R.string.a44_latest_updates else R.string.a44_changelog_title)
        if (loaded || error != null) ContentColumn { TitleBar(title) }
        when {
            loaded && entries.isEmpty() -> EmptyView(scope.strings.get(R.string.a44_changelog_empty), Glyphs.megaphone, Modifier.fillMaxSize().padding(top = 48.dp))
            loaded -> Refreshable(onRefresh = { load() }, modifier = Modifier.fillMaxSize()) { LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = Gutter, vertical = 16.dp)) {
                val latest = entries.first()
                item(key = latest.id) {
                    ListColumn { FeaturedEntry(latest, media) { scope.push(Route.ChangelogEntry(latest.id, latest.title)) } }
                }
                if (entries.size > 1) {
                    item(key = "earlier") {
                        ListColumn { Box(Modifier.padding(top = 28.dp, bottom = 0.dp)) { SectionLabel(scope.strings.get(R.string.a44_earlier)) } }
                    }
                    items(entries.drop(1), key = { it.id }) { entry ->
                        ListColumn { EarlierRow(entry) { scope.push(Route.ChangelogEntry(entry.id, entry.title)) } }
                    }
                }
                if (next != null) {
                    item(key = "more") {
                        // No button: this spinner loads the next page as it scrolls into view (and
                        // again for each new cursor); a failure says why, with a retry.
                        LaunchedEffect(next, moreAttempt) {
                            if (moreError != null) return@LaunchedEffect
                            loadingMore = true
                            try {
                                val page = scope.client.engagement.changelog(before = next)
                                val known = entries.map { it.id }.toSet()
                                entries.addAll(page.entries.filter { it.id !in known })
                                next = page.nextBefore
                                coroutines.launch { page.entries.forEach { scope.client.engagement.trackChangelog(it.id, InAppMessageEvent.SHOWN) } }
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                moreError = e
                            } finally {
                                loadingMore = false
                            }
                        }
                        val failed = moreError
                        Column(
                            Modifier.fillMaxWidth().padding(top = 16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            if (failed == null) {
                                val label = scope.strings.get(R.string.a44_load_more)
                                CircularProgressIndicator(
                                    Modifier.size(20.dp).semantics { contentDescription = label },
                                    color = palette.muted,
                                    strokeWidth = 2.dp,
                                )
                            } else {
                                Text(scope.describe(failed), color = palette.muted, fontSize = 14.sp, textAlign = TextAlign.Center)
                                TextButton(onClick = { moreError = null; moreAttempt++ }, enabled = !loadingMore) {
                                    Text(scope.strings.get(R.string.a44_retry), color = palette.brandText)
                                }
                            }
                        }
                    }
                }
                item(key = "powered-by") { ContentColumn { Box(Modifier.padding(top = 14.dp)) { PoweredBy() } } }
                item { Spacer(Modifier.navigationBarsPadding()) }
            } }
            error != null -> ErrorView(error!!) { error = null; attempt++ }
            else -> LoadingView()
        }
    }
}

/**
 * The newest update, at the top of the changelog: its main image (else its first image),
 * labels and date, title and a two-line summary, on the page with no card around it.
 */
@Composable
private fun FeaturedEntry(entry: ChangelogEntry, media: MediaResolver, onClick: () -> Unit) {
    val palette = LocalPalette.current
    val image = (entry.image ?: firstImageSrc(entry.doc?.content.orEmpty()))?.let { media.resolve(it, 1024) }
    val summary = changelogSummary(entry)
    Column(
        // No rounded clip here: it would cut into the summary's last line at the bottom corners.
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick),
    ) {
        if (image != null) {
            // Beside the messenger's rail 16:9 across the column would fill the screen.
            val wide = LocalContentWidth.current > MaxContentWidth
            Box(Modifier.fillMaxWidth().then(if (wide) Modifier.height(340.dp) else Modifier.aspectRatio(16f / 9f)).clip(RoundedCornerShape(16.dp)).background(palette.chip)) {
                ai.agent44.ui.RemoteImage(image, null, Modifier.fillMaxSize(), androidx.compose.ui.layout.ContentScale.Crop, 1024)
            }
            Spacer(Modifier.height(12.dp))
        }
        EntryMeta(entry, large = true)
        Spacer(Modifier.height(8.dp))
        Text(entry.title, color = palette.text, fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold)
        if (summary.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            Text(summary, color = palette.muted, fontSize = 15.sp, lineHeight = 21.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** An update in the changelog's "Earlier" list: its title on one line and its date at the end. */
@Composable
private fun EarlierRow(entry: ChangelogEntry, onClick: () -> Unit) {
    val palette = LocalPalette.current
    val scope = LocalScope.current
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClick = onClick).heightIn(min = 44.dp).padding(vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(entry.title, Modifier.weight(1f), color = palette.text, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(scope.strings.shortDate(entry.publishedAt), color = palette.muted, fontSize = 13.sp)
    }
}

/** An update's excerpt, else the start of its body. */
internal fun changelogSummary(entry: ChangelogEntry): String {
    entry.excerpt?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
    val out = StringBuilder()
    fun walk(nodes: List<ai.agent44.model.DocNode>) {
        for (n in nodes) {
            n.text?.let { out.append(it) }
            walk(n.content)
            if (n.type == "paragraph" || n.type == "heading") out.append(' ')
        }
    }
    walk(entry.doc?.content.orEmpty())
    val text = out.toString().replace(Regex("\\s+"), " ").trim()
    return if (text.length > 240) text.substring(0, 240) + "…" else text
}

/** The `src` of the first image in [nodes], at any depth. */
internal fun firstImageSrc(nodes: List<ai.agent44.model.DocNode>): String? {
    for (n in nodes) {
        if (n.type == "image") n.attr("src")?.takeIf { it.isNotEmpty() }?.let { return it }
        firstImageSrc(n.content)?.let { return it }
    }
    return null
}

@Composable
internal fun EntryMeta(entry: ChangelogEntry, large: Boolean = false) {
    val palette = LocalPalette.current
    val scope = LocalScope.current
    val size = if (large) 13.sp else 12.sp
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        entry.labels.forEach {
            // "New" in the brand colour, the others grey.
            val brand = it == "new"
            val background = if (brand) palette.brandTint else palette.chip
            val color = if (brand) palette.onBrandTint else palette.text
            if (large) LabelPill(scope.strings.changelogLabel(it), background, color) else Pill(scope.strings.changelogLabel(it), background, color)
        }
        entry.version?.let { Text(scope.strings.get(R.string.a44_version, it), color = palette.muted, fontSize = size) }
        Text(scope.strings.shortDate(entry.publishedAt), color = palette.muted, fontSize = size)
    }
}

/** A changelog label at the size of the changelog's newest update. */
@Composable
private fun LabelPill(text: String, background: androidx.compose.ui.graphics.Color, color: androidx.compose.ui.graphics.Color) {
    Text(
        text,
        modifier = Modifier.clip(RoundedCornerShape(50)).background(background).padding(horizontal = 10.dp, vertical = 3.dp),
        color = color,
        fontSize = 13.sp,
        fontWeight = FontWeight.SemiBold,
        maxLines = 1,
    )
}

/** One update, in full. */
@Composable
internal fun ChangelogEntryScreen(id: String, title: String?) {
    val scope = LocalScope.current
    val palette = LocalPalette.current
    var entry by remember { mutableStateOf<Pair<ChangelogEntry, MediaResolver>?>(null) }
    var error by remember { mutableStateOf<Throwable?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(attempt) {
        try {
            entry = scope.client.engagement.changelogEntry(id)
            scope.client.engagement.trackChangelog(id, InAppMessageEvent.SHOWN)
            scope.client.engagement.trackChangelog(id, InAppMessageEvent.CLICKED)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e
        }
    }
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        SmallTopBar(title ?: entry?.first?.title.orEmpty())
        val loaded = entry
        when {
            loaded != null -> Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding()) {
                ContentColumn {
                    Column(Modifier.padding(horizontal = Gutter, vertical = 16.dp)) {
                        MainImage(loaded.first.image, loaded.second)
                        EntryMeta(loaded.first)
                        Spacer(Modifier.height(10.dp))
                        Text(loaded.first.title, color = palette.text, fontSize = 24.sp, fontWeight = FontWeight.Bold, modifier = Modifier.semantics { heading() })
                        Spacer(Modifier.height(16.dp))
                        loaded.first.doc?.let { DocView(it, loaded.second) }
                    }
                }
            }
            error != null -> ErrorView(error!!) { error = null; attempt++ }
            else -> LoadingView()
        }
    }
}

/** An update's or post's main image above its title: 16:9, rounded. Nothing without one. */
@Composable
private fun MainImage(src: String?, media: MediaResolver) {
    val url = media.resolve(src, 1024) ?: return
    ai.agent44.ui.RemoteImage(
        url, null,
        Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(12.dp)),
        androidx.compose.ui.layout.ContentScale.Crop, 1024,
    )
    Spacer(Modifier.height(16.dp))
}

/** One post from the messenger's news; it counts as seen once shown. */
@Composable
internal fun PostScreen(id: String, title: String?) {
    val scope = LocalScope.current
    val palette = LocalPalette.current
    var post by remember { mutableStateOf<Pair<ai.agent44.model.Post, MediaResolver>?>(null) }
    var error by remember { mutableStateOf<Throwable?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(attempt) {
        try {
            post = scope.client.engagement.post(id)
            scope.client.engagement.trackPost(id, InAppMessageEvent.SHOWN)
            scope.client.engagement.trackPost(id, InAppMessageEvent.CLICKED)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e
        }
    }
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        SmallTopBar(title ?: post?.first?.title.orEmpty())
        val loaded = post
        when {
            loaded != null -> Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding()) {
                ContentColumn {
                    Column(Modifier.padding(horizontal = Gutter, vertical = 16.dp)) {
                        MainImage(loaded.first.image, loaded.second)
                        Text(scope.strings.shortDate(loaded.first.publishedAt), color = palette.muted, fontSize = 12.sp)
                        Spacer(Modifier.height(8.dp))
                        Text(loaded.first.title, color = palette.text, fontSize = 24.sp, fontWeight = FontWeight.Bold, modifier = Modifier.semantics { heading() })
                        Spacer(Modifier.height(16.dp))
                        loaded.first.doc?.let { DocView(it, loaded.second) }
                            ?: loaded.first.excerpt?.let { Text(it, color = palette.text, fontSize = 16.sp) }
                    }
                }
            }
            error != null -> ErrorView(error!!) { error = null; attempt++ }
            else -> LoadingView()
        }
    }
}
