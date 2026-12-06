package ai.agent44.ui

import ai.agent44.Agent44
import ai.agent44.Agent44Client
import ai.agent44.R
import ai.agent44.ui.engagement.ChangelogEntryScreen
import ai.agent44.ui.engagement.ChangelogScreen
import ai.agent44.ui.engagement.PostScreen
import ai.agent44.ui.help.ArticleScreen
import ai.agent44.ui.help.AskAiScreen
import ai.agent44.ui.help.CollectionScreen
import ai.agent44.ui.help.HelpCenterScreen
import ai.agent44.ui.help.SearchScreen
import ai.agent44.ui.messenger.ConversationListScreen
import ai.agent44.ui.messenger.ConversationScreen
import ai.agent44.ui.messenger.MessengerScreen
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.LayoutDirection
import androidx.core.view.WindowCompat
import java.lang.ref.WeakReference

/**
 * Hosts the SDK's screens in Compose, with their own theme, so they work from any app
 * (View-based or Compose). Opened by `Agent44.openChat`, `showMessenger` and friends.
 */
class Agent44Activity : ComponentActivity() {
    private var rootKey: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(statusBarStyle = SystemBarStyle.auto(0, 0), navigationBarStyle = SystemBarStyle.auto(0, 0))
        super.onCreate(savedInstanceState)
        val route = Route.fromBundle(intent.getBundleExtra(EXTRA_ROUTE))
        if (route == null) {
            finish()
            return
        }
        rootKey = route.key
        setContent { Agent44Root(route, finish = { finish() }) }
    }

    override fun onResume() {
        super.onResume()
        top = WeakReference(this)
    }

    override fun onDestroy() {
        if (top?.get() === this) top = null
        super.onDestroy()
    }

    override fun finish() {
        super.finish()
        slideDown(this)
    }

    companion object {
        internal const val EXTRA_ROUTE = "ai.agent44.route"
        private var top: WeakReference<Agent44Activity>? = null

        /** Whether the SDK activity on top shows [key] (a double tap on the same button). */
        internal fun isShowing(key: String): Boolean {
            val activity = top?.get() ?: return false
            return !activity.isFinishing && activity.rootKey == key && activity.hasWindowFocus()
        }

        internal fun intent(context: Context, route: Route): Intent =
            Intent(context, Agent44Activity::class.java).putExtra(EXTRA_ROUTE, route.toBundle()).apply {
                if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }

        @Suppress("DEPRECATION")
        internal fun slideUp(context: Context) {
            val activity = context as? Activity ?: return
            if (Build.VERSION.SDK_INT >= 34) {
                activity.overrideActivityTransition(Activity.OVERRIDE_TRANSITION_OPEN, R.anim.a44_slide_up, R.anim.a44_stay)
            } else {
                activity.overridePendingTransition(R.anim.a44_slide_up, R.anim.a44_stay)
            }
        }

        @Suppress("DEPRECATION")
        internal fun slideDown(activity: Activity) {
            if (Build.VERSION.SDK_INT >= 34) {
                activity.overrideActivityTransition(Activity.OVERRIDE_TRANSITION_CLOSE, R.anim.a44_stay, R.anim.a44_slide_down)
            } else {
                activity.overridePendingTransition(R.anim.a44_stay, R.anim.a44_slide_down)
            }
        }
    }
}

/** The SDK's theme and scope around [content], once the client is ready. */
@Composable
internal fun Agent44Frame(
    navigator: Navigator?,
    onUnavailable: () -> Unit = {},
    onClose: (() -> Unit)? = null,
    background: Boolean = true,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val client by produceState<Agent44Client?>(Agent44.takeIf { it.isConfigured }?.client) {
        if (value == null) value = Agent44.ready("Opening a screen")
        if (value == null && Agent44.keyProblem == null) onUnavailable()
    }
    val settings by Agent44.settings.collectAsState()
    LaunchedEffect(client) { if (client != null && settings == null) Agent44.loadSettings() }
    SdkTheme(Agent44.theme, settings?.brandColor) {
        // The status and navigation bar icons follow the screens' own light or dark look: set once
        // at onCreate they stayed dark when the device switched to dark mode with a screen up
        // (uiMode is a config change the activity handles itself), or when the app forces a look.
        if (background) {
            val dark = LocalPalette.current.dark
            val view = LocalView.current
            SideEffect {
                val window = (context as? Activity)?.window ?: return@SideEffect
                WindowCompat.getInsetsController(window, view).apply {
                    isAppearanceLightStatusBars = !dark
                    isAppearanceLightNavigationBars = !dark
                }
            }
        }
        Box(if (background) Modifier.fillMaxSize() else Modifier) {
            // Every screen sits on the brand backdrop, which stays put as screens change.
            if (background) BrandBackdrop(Modifier.matchParentSize())
            val c = client
            // agent44 refusing the key, even while a screen is up, turns it into the key screen.
            val keyProblem by Agent44.keyProblemFlow.collectAsState()
            if (keyProblem != null) {
                KeySetupView(keyProblem!!, onClose = onClose)
            } else if (c == null) {
                if (background) LoadingView()
            } else {
                val strings = remember(context) { Agent44Strings(context) }
                val scope = remember(c, settings, navigator) { UiScope(context, c, strings, settings, Agent44.theme, Agent44.deepLinkSchemes, navigator) }
                CompositionLocalProvider(LocalScope provides scope) { content() }
            }
        }
    }
}

@Composable
private fun Agent44Root(initial: Route, finish: () -> Unit) {
    val navigator = remember { Navigator(initial, finish) }
    Agent44Frame(navigator, onUnavailable = finish, onClose = finish) {
        val holder = rememberSaveableStateHolder()
        BackHandler(enabled = navigator.stack.size > 1) { navigator.pop() }
        // A pushed screen comes 1/3 of the width in from the end edge with a fade, 280 ms; back
        // leaves the same way in 240 ms (M2). Under reduced motion, a 120 ms fade.
        val reduced = reduceMotion()
        val end = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1 else 1
        AnimatedContent(
            targetState = navigator.top,
            transitionSpec = {
                when {
                    reduced -> fadeIn(tween(Motion.MICRO)) togetherWith fadeOut(tween(Motion.MICRO))
                    // Screens are see-through over the backdrop, so the one below is gone before the new
                    // one starts to show: no frame shows both screens' text.
                    navigator.lastWasPush ->
                        (
                            slideInHorizontally(tween(Motion.MEDIUM, easing = Motion.Enter)) { end * it / 3 } +
                                fadeIn(tween(Motion.MICRO, delayMillis = PUSH_HANDOFF, easing = Motion.Enter))
                            ) togetherWith
                            fadeOut(tween(PUSH_HANDOFF, easing = LinearEasing))
                    else ->
                        fadeIn(tween(Motion.SHORT, easing = Motion.Enter)) togetherWith
                            (slideOutHorizontally(tween(Motion.EXIT, easing = Motion.Leave)) { end * it / 3 } + fadeOut(tween(Motion.EXIT, easing = Motion.Leave)))
                }
            },
            label = "agent44-screens",
        ) { entry ->
            holder.SaveableStateProvider(entry.id) { RouteScreen(entry.route) }
        }
    }
}

/**
 * One of the SDK's screens inside your own Compose layout (a tab, for example), with the
 * SDK's own theme. Screens it opens from there come up in the SDK's activity. Draws
 * nothing while the SDK is off.
 */
@Composable
fun Agent44Screen(route: Route, modifier: Modifier = Modifier) {
    val disabled by Agent44.disabled.collectAsState()
    if (disabled) {
        Agent44.keyProblem?.let { problem -> Box(modifier) { SdkTheme(Agent44.theme, null) { KeySetupView(problem) } } }
        return
    }
    Box(modifier) { Agent44Frame(navigator = null) { RouteScreen(route) } }
}

@Composable
internal fun RouteScreen(route: Route) {
    when (route) {
        is Route.Messenger -> MessengerScreen(route.tab)
        is Route.Chat -> ConversationScreen(conversationId = null, resumeLatest = true, initialMessage = route.message)
        is Route.NewConversation -> ConversationScreen(conversationId = null, resumeLatest = false, initialMessage = route.message)
        is Route.Conversation -> ConversationScreen(conversationId = route.id, resumeLatest = false, initialMessage = null)
        Route.Conversations -> ConversationListScreen()
        is Route.HelpCenter -> HelpCenterScreen(route.tabId)
        is Route.Collection -> CollectionScreen(route.id, route.title, route.tabId, route.description)
        is Route.Article -> ArticleScreen(route.id, route.title, route.url)
        is Route.Search -> SearchScreen(route.query)
        is Route.AskAi -> AskAiScreen(route.question)
        Route.Changelog -> ChangelogScreen()
        is Route.ChangelogEntry -> ChangelogEntryScreen(route.id, route.title)
        is Route.Post -> PostScreen(route.id, route.title)
    }
}

/** Conversations on screen right now: a reply push for one of them isn't shown. */
internal object OpenConversations {
    private val open = HashMap<String, Int>()

    fun isOpen(id: String): Boolean = synchronized(open) { (open[id] ?: 0) > 0 }

    fun add(id: String) = synchronized(open) { open[id] = (open[id] ?: 0) + 1 }

    fun remove(id: String) = synchronized(open) {
        val n = (open[id] ?: 1) - 1
        if (n <= 0) open.remove(id) else open[id] = n
    }
}

/** How long a pushed-over screen takes to fade out before the new one fades in. */
private const val PUSH_HANDOFF = 80
