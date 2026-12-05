package ai.agent44.ui

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.ViewGroup
import android.widget.FrameLayout
import ai.agent44.Agent44
import ai.agent44.engagement.InAppMessagePresenter
import ai.agent44.model.InAppMessage
import ai.agent44.model.InAppMessageEvent
import ai.agent44.model.InAppMessageKind
import ai.agent44.model.InAppMessageStyle
import ai.agent44.ui.engagement.Banner
import ai.agent44.ui.engagement.InAppMessageContent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.lifecycle.findViewTreeLifecycleOwner
import java.util.concurrent.atomic.AtomicLong

/** A message on its way to the screen, handed to [Agent44OverlayActivity] by id. */
internal class InAppSession(
    val message: InAppMessage,
    val storeLink: String?,
    val onEvent: (InAppMessageEvent) -> Unit,
    val onClosed: () -> Unit,
) {
    private var closed = false

    fun close() {
        if (closed) return
        closed = true
        onClosed()
    }
}

/** Draws in-app messages over the activity on screen. */
internal object AndroidInAppPresenter : InAppMessagePresenter {
    private val sessions = HashMap<Long, InAppSession>()
    private val ids = AtomicLong()

    fun session(id: Long): InAppSession? = sessions[id]

    fun forget(id: Long) {
        sessions.remove(id)?.close()
    }

    override fun isReady(): Boolean = Agent44.currentActivity != null

    override fun present(message: InAppMessage, storeLink: String?, onEvent: (InAppMessageEvent) -> Unit, onClosed: () -> Unit): Boolean {
        val activity = Agent44.currentActivity ?: return false
        val session = InAppSession(message, storeLink, onEvent, onClosed)
        onEvent(InAppMessageEvent.SHOWN)
        val banner = message.kind != InAppMessageKind.FORCE_UPDATE && message.kind != InAppMessageKind.CHAT && message.style == InAppMessageStyle.BANNER
        if (banner && showBanner(activity, session)) return true
        val id = ids.incrementAndGet()
        sessions[id] = session
        activity.startActivity(Intent(activity, Agent44OverlayActivity::class.java).putExtra(Agent44OverlayActivity.EXTRA_SESSION, id))
        @Suppress("DEPRECATION")
        activity.overridePendingTransition(android.R.anim.fade_in, 0)
        return true
    }

    /** A banner on the app's own window, so the app stays usable under it. */
    private fun showBanner(activity: Activity, session: InAppSession): Boolean {
        val root = activity.window?.decorView as? ViewGroup ?: return false
        if (root.findViewTreeLifecycleOwner() == null) return false
        val view = ComposeView(activity)
        view.setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
        val remove = {
            root.removeView(view)
            session.close()
        }
        view.setContent {
            Agent44Frame(navigator = null, background = false) {
                // In the middle on tablets, where the banner is narrower than the window.
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                    Banner(session.message, session.onEvent) { remove() }
                }
            }
        }
        root.addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        return true
    }
}

/** Shows an in-app message (force update, modal, sheet, chat) over the app, in the SDK's own theme. */
class Agent44OverlayActivity : ComponentActivity() {
    private var sessionId = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        sessionId = intent.getLongExtra(EXTRA_SESSION, 0)
        val session = AndroidInAppPresenter.session(sessionId)
        if (session == null) {
            // Recreated after the process died: the message is shown again at the next check.
            finish()
            return
        }
        window.setBackgroundDrawableResource(android.R.color.transparent)
        enableEdgeToEdge()
        setContent {
            Agent44Frame(navigator = null, onUnavailable = { finish() }, background = session.message.kind == InAppMessageKind.FORCE_UPDATE) {
                InAppMessageContent(session.message, session.storeLink, session.onEvent) { finish() }
            }
        }
    }

    override fun onDestroy() {
        if (isFinishing) AndroidInAppPresenter.forget(sessionId)
        super.onDestroy()
    }

    override fun finish() {
        super.finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, android.R.anim.fade_out)
    }

    internal companion object {
        const val EXTRA_SESSION = "ai.agent44.in_app_session"
    }
}
