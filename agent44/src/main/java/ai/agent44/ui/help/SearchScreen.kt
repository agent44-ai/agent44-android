package ai.agent44.ui.help

import ai.agent44.R
import ai.agent44.model.HelpArticleSummary
import ai.agent44.ui.ContentColumn
import ai.agent44.ui.EmptyView
import ai.agent44.ui.ErrorView
import ai.agent44.ui.GlyphIcon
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
import ai.agent44.ui.CardRow
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Search help: results as you type (300 ms after the last key), then "Can't find it?". */
@Composable
internal fun SearchScreen(initialQuery: String) {
    val scope = LocalScope.current
    val palette = LocalPalette.current
    val coroutines = rememberCoroutineScope()
    var query by rememberSaveable { mutableStateOf(initialQuery) }
    var results by remember { mutableStateOf<List<HelpArticleSummary>?>(null) }
    var error by remember { mutableStateOf<Throwable?>(null) }
    var searching by remember { mutableStateOf(false) }
    var attempt by remember { mutableStateOf(0) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    LaunchedEffect(query, attempt) {
        val q = query.trim()
        if (q.length < 2) {
            results = null
            error = null
            return@LaunchedEffect
        }
        delay(300)
        searching = true
        try {
            results = scope.client.help.search(q)
            error = null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e
        } finally {
            searching = false
        }
    }
    val aiAnswers = scope.settings?.helpCenter?.aiAnswers == true
    Column(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
        ContentColumn { TitleBar(scope.strings.get(R.string.a44_search_title)) }
        ContentColumn {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(horizontal = Gutter, vertical = 12.dp).focusRequester(focus),
                shape = RoundedCornerShape(14.dp),
                placeholder = { Text(scope.strings.get(R.string.a44_search_help), color = palette.muted) },
                leadingIcon = { GlyphIcon(Glyphs.search, 20.dp, palette.muted) },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { query = "" }) { GlyphIcon(Glyphs.close, 18.dp, palette.muted, scope.strings.get(R.string.a44_clear_search)) }
                    }
                },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = palette.brand, unfocusedBorderColor = palette.border,
                    focusedContainerColor = palette.card, unfocusedContainerColor = palette.card,
                ),
            )
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).navigationBarsPadding()) {
            ContentColumn {
                Column(Modifier.padding(horizontal = Gutter)) {
                    val list = results
                    when {
                        error != null -> ErrorView(error!!, Modifier.fillMaxWidth()) { error = null; attempt++ }
                        searching && list == null -> LoadingView(Modifier.fillMaxWidth().height(120.dp))
                        list != null && list.isEmpty() -> EmptyView(scope.strings.get(R.string.a44_no_results), Glyphs.search)
                        list != null -> {
                            SectionLabel("${scope.strings.get(R.string.a44_articles)} · ${list.size}")
                            SdkCard(rows = list.map { a -> { ResultRow(a) { scope.push(Route.Article(a.id, a.title, a.url)) } } })
                        }
                    }
                    if (aiAnswers && query.trim().length >= 3) {
                        Spacer(Modifier.height(16.dp))
                        SdkCard(rows = listOf({ CardRow(scope.strings.get(R.string.a44_ask_ai), query.trim(), icon = Glyphs.sparkle, iconTint = palette.brandText) { scope.push(Route.AskAi(query.trim())) } }))
                    }
                    if (query.trim().length >= 2) {
                        Spacer(Modifier.height(24.dp))
                        SectionLabel(scope.strings.get(R.string.a44_cant_find_it))
                        StrongButton(scope.strings.get(R.string.a44_new_conversation)) {
                            coroutines.launch { scope.client.help.trackContactClick() }
                            scope.contactTeam()
                        }
                        Spacer(Modifier.height(24.dp))
                    }
                }
            }
        }
    }
}

/** A result: its title and the text around the match, with the match (between « and ») in bold. */
@Composable
private fun ResultRow(article: HelpArticleSummary, onClick: () -> Unit) {
    val palette = LocalPalette.current
    val snippet = article.snippet ?: article.excerpt
    Column(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).padding(horizontal = 14.dp, vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            GlyphIcon(Glyphs.document, 18.dp, palette.muted)
            Spacer(Modifier.width(10.dp))
            Text(article.title, color = palette.text, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (!snippet.isNullOrBlank()) {
            Spacer(Modifier.height(4.dp))
            Text(highlight(snippet, palette.onBrandTint), color = palette.muted, fontSize = 14.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
    }
}

private fun highlight(snippet: String, color: androidx.compose.ui.graphics.Color) = buildAnnotatedString {
    var rest = snippet
    while (true) {
        val start = rest.indexOf('«')
        val end = if (start >= 0) rest.indexOf('»', start) else -1
        if (start < 0 || end < 0) {
            append(rest)
            break
        }
        append(rest.substring(0, start))
        withStyle(SpanStyle(fontWeight = FontWeight.SemiBold, color = color)) { append(rest.substring(start + 1, end)) }
        rest = rest.substring(end + 1)
    }
}
