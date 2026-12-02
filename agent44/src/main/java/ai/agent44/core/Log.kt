package ai.agent44.core

import android.util.Log

/**
 * Where in the SDK a failure reported to `Agent44.configure(onError = …)` happened.
 * [name] is short and stable (`push_token`), for a crash reporter's tag.
 */
class Agent44ErrorContext private constructor(val name: String) {
    override fun toString(): String = "Agent44ErrorContext.$name"

    companion object {
        /** `configure` failed in a release build, so the SDK is off for this launch. */
        @JvmField val CONFIGURE = Agent44ErrorContext("configure")

        /** Telling agent44 about this device and session, at launch and after a logout. */
        @JvmField val PING = Agent44ErrorContext("ping")

        /** Registering or removing the push token. */
        @JvmField val PUSH_TOKEN = Agent44ErrorContext("push_token")

        /** Loading the messenger's settings from the dashboard. */
        @JvmField val SETTINGS = Agent44ErrorContext("settings")

        /** Refreshing `Agent44.unreadCount`. */
        @JvmField val UNREAD_COUNT = Agent44ErrorContext("unread_count")

        /** Checking for this launch's in-app message, or finding a force update's store page. */
        @JvmField val IN_APP_MESSAGES = Agent44ErrorContext("in_app_messages")

        /** Best-effort events: trackEvent, in-app message events, article views, contact taps. */
        @JvmField val TRACKING = Agent44ErrorContext("tracking")

        /** Reading, moving or deleting the signed-in user in secure storage, or unsent messages. */
        @JvmField val STORAGE = Agent44ErrorContext("storage")

        /** An Ask AI answer that failed or was cut off (not one over the help center's limits). */
        @JvmField val ASK_AI = Agent44ErrorContext("ask_ai")

        /** `onTokenExpired` threw while the SDK asked for a fresh sign-in token. */
        @JvmField val USER_TOKEN = Agent44ErrorContext("user_token")

        @JvmField val VALUES = listOf(CONFIGURE, PING, PUSH_TOKEN, SETTINGS, UNREAD_COUNT, IN_APP_MESSAGES, TRACKING, STORAGE, ASK_AI, USER_TOKEN)
    }
}

/** Called for each failure the SDK recovered from (see `Agent44.configure`'s `onError`). */
fun interface Agent44ErrorHandler {
    fun onError(error: Throwable, context: Agent44ErrorContext)
}

/**
 * Every line the SDK logs goes through here. Debuggable builds print it to logcat under
 * the tag `agent44`; release builds print nothing, so nothing the SDK knows (links,
 * event names, errors) reaches the device's log.
 */
object Agent44Log {
    /** Whether to print. Set from the app's `debuggable` flag by `Agent44.configure`. */
    @Volatile
    @JvmStatic
    var enabled: Boolean = false

    /** Tests: where lines go instead of logcat. */
    @Volatile
    internal var sink: ((String) -> Unit)? = null

    @Volatile
    internal var errorHandler: Agent44ErrorHandler? = null
}

internal fun sdkLog(message: String) {
    if (!Agent44Log.enabled) return
    val sink = Agent44Log.sink
    if (sink != null) sink(message) else Log.d("agent44", message)
}

/**
 * A failure the SDK recovered from: logs [message] like [sdkLog] and hands [error] to the
 * app's `onError`, in every build. Never pass an error built from message contents,
 * tokens or signatures. What the callback throws is logged and dropped.
 */
internal fun sdkError(context: Agent44ErrorContext, error: Throwable, message: String) {
    sdkLog(message)
    val handler = Agent44Log.errorHandler ?: return
    try {
        handler.onError(error, context)
    } catch (e: Throwable) {
        sdkLog("agent44: the onError callback threw: $e")
    }
}
