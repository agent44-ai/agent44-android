package ai.agent44.ui.help

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.net.Uri
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import ai.agent44.R
import ai.agent44.core.Agent44Exception
import ai.agent44.core.sdkLog
import ai.agent44.ui.ContentColumn
import ai.agent44.ui.ErrorView
import ai.agent44.ui.GlyphIcon
import ai.agent44.ui.Glyphs
import ai.agent44.ui.LocalPalette
import ai.agent44.ui.LocalScope
import ai.agent44.ui.SmallTopBar
import ai.agent44.ui.UiScope
import ai.agent44.ui.argb
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * One help article: its page on the help center's website, in a web view, with "Talk to
 * the team" under it, like agent44-flutter's `ArticleScreen`:
 *
 * * Loaded with the embed marker `?a44_embed=sdk`, so the page leaves article views and
 *   contact clicks to the SDK, which records them against the contact.
 * * The first load follows redirects wherever they go; after it, the help center's own
 *   pages (the article's host or the one that load ended on) open in the view over
 *   `https://`, and its contact link opens the chat. Anything else opens outside the
 *   app, if the SDK opens it at all. The view can't load `file://` or `content://` URLs.
 */
@Composable
internal fun ArticleScreen(articleId: String, title: String?, url: String?) {
    val scope = LocalScope.current
    val palette = LocalPalette.current
    val coroutines = rememberCoroutineScope()
    var shownTitle by remember { mutableStateOf(title) }
    var page by remember { mutableStateOf(webPage(url)) }
    var error by remember { mutableStateOf<Throwable?>(null) }
    var progress by remember { mutableStateOf<Int?>(0) }
    var canGoBack by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    val state = remember { ArticleWebState(articleId) }

    LaunchedEffect(Unit) {
        scope.client.help.trackView(articleId)
    }
    LaunchedEffect(Unit) {
        try {
            val info = scope.client.help.info()
            state.contactUrl = info?.contactUrl?.trim()?.let { Uri.parse(it) }?.takeIf { it.scheme != null }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            sdkLog("agent44: loading the help center's contact link failed: $e")
        }
    }
    LaunchedEffect(attempt) {
        if (page != null) return@LaunchedEffect
        try {
            val article = scope.client.help.article(articleId)
            if (shownTitle == null) shownTitle = article.title
            page = webPage(article.summary.url) ?: throw Agent44Exception(scope.strings.get(R.string.a44_something_went_wrong), 404)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e
        }
    }

    val contactTeam: () -> Unit = {
        coroutines.launch { scope.client.help.trackContactClick(state.shownArticle) }
        scope.contactTeam()
    }
    val webView = remember { mutableStateOf<WebView?>(null) }
    BackHandler(enabled = canGoBack) { webView.value?.goBack() }
    DisposableEffect(Unit) { onDispose { webView.value?.destroy() } }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        SmallTopBar(shownTitle.orEmpty())
        progress?.let { p ->
            LinearProgressIndicator(progress = { p / 100f }, modifier = Modifier.fillMaxWidth(), color = palette.brand, trackColor = palette.page)
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            val target = page
            when {
                error != null -> ErrorView(error!!) {
                    error = null
                    progress = 0
                    val view = webView.value
                    val home = state.home
                    if (view != null && home != null) {
                        state.siteHosts = null
                        state.upgrading = null
                        view.loadUrl(home.toString())
                    } else {
                        attempt++
                    }
                }
                target != null -> AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { context ->
                        createWebView(context, scope, state, palette.page.argb, contactTeam,
                            onProgress = { progress = it },
                            onBackChanged = { canGoBack = it },
                            onError = { error = it },
                        ).also { view ->
                            webView.value = view
                            val home = embedded(target)
                            state.home = home
                            view.loadUrl(home.toString())
                        }
                    },
                )
            }
        }
        Surface(color = palette.card) {
            Column {
                HorizontalDivider(thickness = 1.dp, color = palette.border)
                ContentColumn {
                    Box(Modifier.fillMaxWidth().navigationBarsPadding().padding(8.dp), contentAlignment = Alignment.Center) {
                        TextButton(onClick = contactTeam) {
                            GlyphIcon(Glyphs.chat, 18.dp, palette.text)
                            Spacer(Modifier.width(8.dp))
                            Text(scope.strings.get(R.string.a44_contact_team), color = palette.text, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
    }
}

/** What the article's web view knows as it moves between pages. */
private class ArticleWebState(articleId: String) {
    var home: Uri? = null
    var siteHosts: Set<String>? = null
    var upgrading: Uri? = null
    var contactUrl: Uri? = null
    var shownArticle: String = articleId
    val viewed = mutableSetOf(articleId)

    /** The help center's hosts: once the first load finished, else the article's own. */
    val helpHosts: Set<String> get() = siteHosts ?: setOfNotNull(home?.host)
}

@SuppressLint("SetJavaScriptEnabled")
private fun createWebView(
    context: android.content.Context,
    scope: UiScope,
    state: ArticleWebState,
    background: Int,
    contactTeam: () -> Unit,
    onProgress: (Int?) -> Unit,
    onBackChanged: (Boolean) -> Unit,
    onError: (Throwable) -> Unit,
): WebView {
    val view = WebView(context)
    view.setBackgroundColor(background)
    view.settings.apply {
        javaScriptEnabled = true
        // The page remembers the embed marker in sessionStorage.
        domStorageEnabled = true
        // A website needs neither, and Android allows content:// always.
        allowFileAccess = false
        allowContentAccess = false
    }
    view.webChromeClient = object : android.webkit.WebChromeClient() {
        override fun onProgressChanged(view: WebView, newProgress: Int) = onProgress(if (newProgress < 100) newProgress else null)
    }
    view.webViewClient = object : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            if (!request.isForMainFrame) return false
            return !decide(view, request.url, scope, state, contactTeam, onError)
        }

        override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) = onProgress(0)

        override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
            shown(url, scope, state)
            onBackChanged(view.canGoBack())
        }

        override fun onPageFinished(view: WebView, url: String?) {
            state.upgrading = null
            if (state.siteHosts == null) {
                val last = url?.let(Uri::parse)
                state.siteHosts = setOfNotNull(state.home?.host, last?.takeIf(::isWeb)?.host)
            }
            onProgress(null)
            onBackChanged(view.canGoBack())
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            // A failed image or script leaves the page usable; a failed page doesn't.
            if (!request.isForMainFrame) return
            val network = error.errorCode in setOf(ERROR_HOST_LOOKUP, ERROR_CONNECT, ERROR_TIMEOUT, ERROR_IO, ERROR_FAILED_SSL_HANDSHAKE)
            onError(
                if (network) Agent44Exception(error.description?.toString() ?: "offline")
                else Agent44Exception(scope.strings.get(R.string.a44_something_went_wrong), 500),
            )
        }
    }
    return view
}

/** Whether the view may load [uri] itself (true), or the SDK handled it (false). */
private fun decide(view: WebView, uri: Uri, scope: UiScope, state: ArticleWebState, contactTeam: () -> Unit, onError: (Throwable) -> Unit): Boolean {
    val scheme = uri.scheme?.lowercase()
    if (scheme == "about" || scheme == "data") return true
    val contact = state.contactUrl
    if (contact != null && sameLink(uri, contact)) {
        contactTeam()
        return false
    }
    val hosts = state.siteHosts
    val firstLoad = hosts == null
    if (isWeb(uri) && (firstLoad || uri.host in hosts)) {
        if (scheme == "https") return true
        // The SDK loads this page itself, so a help center page gets the embed marker.
        val secure = secure(uri).let { if (it.host in state.helpHosts) embedded(it) else it }
        if (secure != state.upgrading) {
            state.upgrading = secure
            view.loadUrl(secure.toString())
            return false
        }
        sdkLog("agent44: $secure redirects to http://, which the article's web view doesn't load")
        if (firstLoad) {
            onError(Agent44Exception(scope.strings.get(R.string.a44_something_went_wrong), 500))
            return false
        }
    }
    scope.openLink(uri.toString())
    return false
}

/** The view moved to [url]: records a view of the help center article there, once per article. */
private fun shown(url: String?, scope: UiScope, state: ArticleWebState) {
    val id = articleIdIn(url?.let(Uri::parse), state.helpHosts) ?: return
    state.shownArticle = id
    if (state.viewed.add(id)) ai.agent44.Agent44.launch { scope.client.help.trackView(id) }
}

private val articleSegment = Regex("^([0-9a-z]{10})(?:-[a-z0-9-]*)?$")

internal fun articleIdIn(uri: Uri?, hosts: Set<String>): String? {
    if (uri == null || !isWeb(uri) || uri.host !in hosts) return null
    val segments = uri.pathSegments
    val at = segments.indexOf("articles")
    if (at < 0 || (at > 0 && segments[at - 1] != "help-center") || at + 1 >= segments.size) return null
    return articleSegment.find(segments[at + 1])?.groupValues?.get(1)
}

private fun isWeb(uri: Uri): Boolean = (uri.scheme == "https" || uri.scheme == "http") && !uri.host.isNullOrEmpty()

private fun secure(uri: Uri): Uri = if (uri.scheme == "https") uri else uri.buildUpon().scheme("https").build()

/** [page] with `a44_embed=sdk` added to its query. */
private fun embedded(page: Uri): Uri =
    if (page.getQueryParameter("a44_embed") == "sdk") page else page.buildUpon().appendQueryParameter("a44_embed", "sdk").build()

/** [url] when it's a whole web address, as its `https://` version; else null. */
private fun webPage(url: String?): Uri? {
    val uri = url?.trim()?.takeIf { it.isNotEmpty() }?.let(Uri::parse) ?: return null
    return if (isWeb(uri)) secure(uri) else null
}

private fun sameLink(a: Uri, b: Uri): Boolean {
    fun path(u: Uri) = (u.path ?: "").removeSuffix("/").let { if (u.scheme == "mailto") it.lowercase() else it }
    return a.scheme.equals(b.scheme, true) && (a.host ?: "").equals(b.host ?: "", true) && a.port == b.port && path(a) == path(b) && a.query == b.query
}
