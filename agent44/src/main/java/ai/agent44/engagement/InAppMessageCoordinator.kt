package ai.agent44.engagement

import ai.agent44.Agent44Client
import ai.agent44.core.Agent44ErrorContext
import ai.agent44.core.sdkError
import ai.agent44.core.sdkLog
import ai.agent44.model.InAppMessage
import ai.agent44.model.InAppMessageEvent
import ai.agent44.model.InAppMessageFrequency
import ai.agent44.model.InAppMessageKind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

/** Decides whether to handle an in-app message yourself. Return true to take it over. */
fun interface InAppMessageHandler {
    fun handle(message: InAppMessage): Boolean
}

/** Draws in-app messages for the coordinator. The SDK's draws them over the current activity. */
interface InAppMessagePresenter {
    /** Whether there's a screen to show a message on right now. */
    fun isReady(): Boolean

    /**
     * Shows [message]. Reports what the viewer does through [onEvent] and calls [onClosed]
     * once it's gone. Returns false when it couldn't be shown after all.
     */
    fun present(message: InAppMessage, storeLink: String?, onEvent: (InAppMessageEvent) -> Unit, onClosed: () -> Unit): Boolean
}

/**
 * Fetches the in-app messages for this launch, shows the most important one, and reports
 * what the viewer did, like agent44-flutter's `InAppMessageCoordinator`:
 *
 * * Runs once per launch; a check that didn't finish (offline, no activity yet) runs
 *   again at the next [check] or [retryIfIncomplete] (when the app comes back).
 * * A force update is shown only with a store page to send the user to; without one
 *   it's skipped, and the next message shows instead.
 * * Shows only the first message: the server orders them.
 * * Keeps its own record of what was seen and clicked, as a fallback for the server's.
 * * A message with a `triggerEvent` isn't for launch: it's held, and [onEvent] shows it
 *   when the app tracks that event (once per launch each). An event tracked before the
 *   launch check has its messages, or while another message is on screen, waits (the last
 *   [MAX_PENDING_EVENTS], for up to [PENDING_EVENT_MILLIS]) and is matched once the check
 *   lands or the message on screen closes, so an event early in a session isn't lost.
 */
class InAppMessageCoordinator(
    private val client: Agent44Client,
    private val presenter: InAppMessagePresenter,
    var handler: InAppMessageHandler? = null,
    /** Runs before a message is drawn, for up to [PREPARE_TIMEOUT_MILLIS]: loads the workspace's settings. */
    private val prepare: (suspend () -> Unit)? = null,
) {
    private var attempted = false
    private var checked = false
    private var running = false
    private var showing = false

    /** Messages waiting for their event, as the last check returned them. */
    private var held: List<InAppMessage> = emptyList()

    /** Whether a check has returned the messages ([held] is real, not just empty). */
    private var loaded = false

    /** Events tracked before the check landed or while a message was on screen, oldest first. */
    private var pending: List<Pair<String, Long>> = emptyList()
    private val triggered = HashSet<String>()

    /** The clock events are timed with, in milliseconds; tests replace it. */
    internal var now: () -> Long = System::currentTimeMillis

    /** Fetches and shows the message for this launch. Returns it, or null. */
    suspend fun check(force: Boolean = false): InAppMessage? {
        if (showing || running || (checked && !force)) return null
        attempted = true
        running = true
        try {
            return checkNow()
        } finally {
            running = false
        }
    }

    /** Runs the launch check again if one started but didn't finish. */
    suspend fun retryIfIncomplete(): InAppMessage? = if (attempted && !checked) check() else null

    private suspend fun checkNow(): InAppMessage? {
        val messages = try {
            client.engagement.inAppMessages()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            sdkError(Agent44ErrorContext.IN_APP_MESSAGES, e, "agent44: checking in-app messages failed, retrying when the app resumes: $e")
            return null
        }
        held = messages.filter { it.triggerEvent != null }
        loaded = true
        val (message, finished) = showFirst(messages.filter { it.triggerEvent == null })
        if (finished) checked = true
        // Events tracked while the check ran: shown now, or once the launch message closes.
        return message ?: showPending()
    }

    /**
     * The app tracked [name]: shows the first held message waiting for it, if nothing else
     * is showing. Returns it (or the one handed to [handler]), or null.
     */
    suspend fun onEvent(name: String): InAppMessage? {
        val event = name.trim().lowercase()
        if (event.isEmpty()) return null
        if (!loaded || showing) {
            // No messages to match yet, or one is on screen: try again when that changes.
            pending = (pending.filter { it.first != event } + (event to now())).takeLast(MAX_PENDING_EVENTS)
            return null
        }
        return showForEvent(event)
    }

    private suspend fun showForEvent(event: String): InAppMessage? {
        val waiting = held.filter { it.triggerEvent?.trim()?.lowercase() == event && it.id !in triggered }
        if (waiting.isEmpty()) return null
        val (message, _) = showFirst(waiting)
        if (message != null) triggered.add(message.id)
        return message
    }

    /** Matches the events that waited, oldest first, and shows the first message one of them is for. */
    private suspend fun showPending(): InAppMessage? {
        if (!loaded || showing || pending.isEmpty()) return null
        val at = now()
        val events = pending.filter { at - it.second <= PENDING_EVENT_MILLIS }
        pending = emptyList()
        events.forEachIndexed { i, (event, _) ->
            val message = showForEvent(event)
            if (message != null) {
                // The rest wait for this one to close.
                pending = events.drop(i + 1) + pending
                return message
            }
        }
        return null
    }

    /**
     * Shows the first of [messages] this device may show. The second value is false when it
     * should be tried again (no activity to show it on yet).
     */
    private suspend fun showFirst(messages: List<InAppMessage>): Pair<InAppMessage?, Boolean> {
        for (message in eligible(messages, client.identity.readSet(SEEN_KEY), client.identity.readSet(CLICKED_KEY))) {
            if (handler?.handle(message) == true) return message to true
            if (!presenter.isReady()) return null to false // shown at the next try
            var storeLink: String? = null
            if (message.kind == InAppMessageKind.FORCE_UPDATE) {
                storeLink = resolveStoreLink(client.device, message.storeUrl)
                if (storeLink == null) {
                    sdkLog(
                        "agent44: skipped force update ${message.id}: there is no store page to send users to. " +
                            "Give it a store link in agent44, or connect the app's store account.",
                    )
                    continue
                }
            }
            prepare?.let { ready ->
                try {
                    withTimeout(PREPARE_TIMEOUT_MILLIS) { ready() }
                } catch (e: TimeoutCancellationException) {
                    sdkLog("agent44: loading the settings before in-app message ${message.id} timed out, showing it anyway")
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    sdkLog("agent44: loading the settings before in-app message ${message.id} failed, showing it anyway: $e")
                }
            }
            if (!presenter.isReady()) return null to false
            if (showing) return null to true // another one got there while this prepared
            val launch = message.triggerEvent == null
            if (launch) checked = true
            showing = true
            val shown = presenter.present(message, storeLink, { event -> record(message, event) }) {
                showing = false
                // A force update only ends when the app goes away: show it again next time.
                if (message.kind == InAppMessageKind.FORCE_UPDATE) {
                    checked = false
                } else {
                    client.scope.launch {
                        try {
                            showPending()
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            sdkLog("agent44: showing a message an event waited for failed: $e")
                        }
                    }
                }
            }
            if (!shown) {
                showing = false
                if (launch) checked = false
                return null to false
            }
            return message to true
        }
        return null to true
    }

    private fun record(message: InAppMessage, event: InAppMessageEvent) {
        client.scope.launch {
            // agent44 counts a survey's answer as its click itself.
            if (!(message.kind == InAppMessageKind.SURVEY && event == InAppMessageEvent.CLICKED)) client.engagement.track(message.id, event)
            client.identity.addToSet(SEEN_KEY, message.id)
            if (event == InAppMessageEvent.CLICKED) client.identity.addToSet(CLICKED_KEY, message.id)
        }
    }

    companion object {
        const val PREPARE_TIMEOUT_MILLIS = 3_000L

        /** How long a tracked event waits for its message (the launch check, or the message on screen). */
        const val PENDING_EVENT_MILLIS = 60_000L
        const val MAX_PENDING_EVENTS = 10
        internal const val SEEN_KEY = "in_app.seen"
        internal const val CLICKED_KEY = "in_app.clicked"

        /** The messages this device may show, most important first. Force updates always may. */
        @JvmStatic
        fun eligible(messages: List<InAppMessage>, seen: Set<String>, clicked: Set<String>): List<InAppMessage> = messages.filter { m ->
            m.kind == InAppMessageKind.FORCE_UPDATE || !when (m.frequency) {
                InAppMessageFrequency.ONCE -> m.id in seen
                InAppMessageFrequency.UNTIL_CLICKED -> m.id in clicked
                InAppMessageFrequency.EVERY_LAUNCH -> false
            }
        }
    }
}
