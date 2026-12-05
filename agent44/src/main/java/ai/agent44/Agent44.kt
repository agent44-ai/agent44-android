package ai.agent44

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.net.ConnectivityManager
import android.net.Network
import android.os.Bundle
import ai.agent44.core.Agent44ErrorContext
import ai.agent44.core.Agent44ErrorHandler
import ai.agent44.core.Agent44Exception
import ai.agent44.core.Agent44Log
import ai.agent44.core.Agent44NotConfiguredError
import ai.agent44.core.Agent44Storage
import ai.agent44.core.DeviceContext
import ai.agent44.core.SharedPreferencesStorage
import ai.agent44.core.isAllowedCampaignLink
import ai.agent44.core.launchExternal
import ai.agent44.core.parseDeepLinkSchemes
import ai.agent44.core.parseLink
import ai.agent44.core.sdkError
import ai.agent44.core.sdkLog
import ai.agent44.engagement.InAppMessageCoordinator
import ai.agent44.engagement.InAppMessageHandler
import ai.agent44.model.Agent44Event
import ai.agent44.model.Agent44EventColor
import ai.agent44.model.Agent44User
import ai.agent44.model.ConversationThread
import ai.agent44.model.InAppMessage
import ai.agent44.model.InAppMessageEvent
import ai.agent44.model.MessageContent
import ai.agent44.model.MessengerSettings
import ai.agent44.model.PushReceived
import ai.agent44.ui.Agent44Activity
import ai.agent44.ui.Agent44Theme
import ai.agent44.ui.AndroidInAppPresenter
import ai.agent44.ui.OpenConversations
import ai.agent44.ui.Route
import ai.agent44.ui.push.PushNotifications
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import java.lang.ref.WeakReference

/** Called when a non-suspending call finishes: `error` is null on success. For Java callers. */
fun interface Agent44Callback {
    fun onComplete(error: Throwable?)
}

/**
 * agent44 for Android.
 *
 * ```kotlin
 * // Application.onCreate
 * Agent44.configure(this, publicKey = "a44_pub_…")
 *
 * // after sign-in (from a coroutine)
 * Agent44.identify(Agent44User(userId = user.id, email = user.email, signature = user.agent44Hash))
 *
 * Agent44.openChat(context)
 * Agent44.showMessenger(context)
 * Agent44.showHelpCenter(context)
 * ```
 *
 * ## When configure fails
 *
 * [configure] never stops an app from starting over its key: a missing, malformed or
 * refused key is logged, and the SDK's screens show "agent44 isn't set up" with, in
 * debuggable builds, how to get a key. In debuggable builds a bad deep-link scheme
 * throws, so you notice. In release builds failures are logged and the SDK stays off for the
 * launch: [isConfigured] is false, and every call is safe (screens don't open, the
 * launcher hides, [identify] and friends do nothing, [runWorkflow] throws
 * [Agent44Exception]).
 *
 * ## Threads
 *
 * Call the SDK from the main thread. Suspending calls are main-safe.
 *
 * ## Errors
 *
 * Only [identify], [setAttributes], [setSegments] and [runWorkflow] throw
 * [Agent44Exception] (agent44 can't be reached, or refused the call). [logout],
 * [trackEvent], [registerPushToken], [checkInAppMessages], [refreshUnreadCount], the push
 * handlers and the screens never throw for network errors. Bad arguments throw
 * [IllegalArgumentException].
 *
 * ## Links
 *
 * The SDK's screens open a link only when it's `https://`, `http://`, `mailto:` or `tel:`,
 * or a deep link with one of the `deepLinkSchemes` given to [configure].
 */
object Agent44 {
    private val mainScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var clientReady = CompletableDeferred<Agent44Client?>()
    private var configureCalled = false
    private var failLoudly = false
    private var appContext: Context? = null
    private var inAppMessages: InAppMessageCoordinator? = null
    private var lifecycleRegistered = false
    private var launchCheck: Job? = null
    private var showInAppMessagesAtLaunch = true
    private var pushToken: String? = null
    private var pushEnabled = true
    private var deepLinkSchemesSet: Set<String> = emptySet()
    private var currentActivityRef: WeakReference<Activity>? = null
    private var forwardEvents: Job? = null

    @Volatile
    private var _client: Agent44Client? = null
    private val _unreadCount = MutableStateFlow(0)
    private val _settings = MutableStateFlow<MessengerSettings?>(null)
    private val _disabled = MutableStateFlow(false)

    /** What's wrong with the public SDK key given to [configure], or null. The SDK's screens show it. */
    internal val keyProblemFlow = MutableStateFlow<String?>(null)
    internal val keyProblem: String? get() = keyProblemFlow.value

    /** Marks the key refused when agent44 says so: the screens then show KeySetupView. */
    private fun checkKeyRefused(e: Exception) {
        if (e is ai.agent44.core.Agent44Exception && e.isInvalidKey) {
            keyProblemFlow.value = "agent44 refused the public SDK key: ${e.message}. Check it was copied whole, and is for this workspace."
        }
    }
    private val _events = MutableSharedFlow<Agent44Event>(extraBufferCapacity = 64, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    private const val PUSH_TOKEN_KEY = "push.token"
    private const val PUSH_ENABLED_KEY = "push.enabled"
    private const val PUSH_REGISTERED_KEY = "push.registered"
    private const val PUSH_TAP_PATIENCE_MILLIS = 30_000L

    /** The theme given to [configure]. */
    @JvmStatic
    var theme: Agent44Theme = Agent44Theme()
        private set

    /** The number of conversations with replies the user hasn't read. */
    @JvmStatic
    val unreadCount: StateFlow<Int> get() = _unreadCount.asStateFlow()

    /** The messenger's settings from the dashboard (name, team, brand colour, launcher side), once loaded. */
    @JvmStatic
    val settings: StateFlow<MessengerSettings?> get() = _settings.asStateFlow()

    /** Whether [configure] failed in a release build, leaving the SDK off. The launcher hides while it is. */
    @JvmStatic
    val disabled: StateFlow<Boolean> get() = _disabled.asStateFlow()

    /** What happens in the SDK. Collect any time, even before [configure]. */
    @JvmStatic
    val events: SharedFlow<Agent44Event> get() = _events

    /** Whether [configure] finished and the SDK is on. */
    @JvmStatic
    val isConfigured: Boolean get() = _client != null

    /** The headless client, for building your own screens. Throws [Agent44NotConfiguredError] when the SDK isn't on. */
    @JvmStatic
    val client: Agent44Client get() = _client ?: throw Agent44NotConfiguredError()

    /** This device's session id (its anonymous id). It changes on [logout]. Empty while the SDK is off. */
    @JvmStatic
    val sessionId: String get() = _client?.identity?.anonymousId.orEmpty()

    /** The deep link schemes given to [configure]. */
    internal val deepLinkSchemes: Set<String> get() = deepLinkSchemesSet

    /** The activity on screen, for in-app messages. */
    internal val currentActivity: Activity? get() = currentActivityRef?.get()?.takeIf { !it.isFinishing && !it.isDestroyed }

    /**
     * Sets the SDK up. Call once, early: in your `Application.onCreate`. Never waits on
     * the disk or the network; calls made before it's ready wait for it.
     *
     * @param publicKey the public SDK key of your Android app, from Settings › Apps (`a44_pub_…`).
     * @param showInAppMessages fetch and show this launch's in-app message (force update, What's New…) at once.
     * @param onInAppMessage return true to draw a message yourself instead.
     * @param welcomeMessages messages from the team that open every new conversation, on this device only.
     * @param deepLinkSchemes your app's own URL schemes (`myapp` for `myapp://…`) that links may use.
     * @param onError called for each failure the SDK recovers from and otherwise only logs.
     * @param storage where the SDK keeps its values; see [Agent44Storage.secureIdentity].
     * @param onTokenExpired for a workspace that proves users with a sign-in provider
     *   ([Agent44User.token]), returns a fresh token when agent44 says the stored one has
     *   expired (Firebase: `Firebase.auth.currentUser?.getIdToken(true)?.await()?.token`), or
     *   null when there's none. The refused request is then sent again, once. Concurrent
     *   refusals share one call.
     */
    @JvmStatic
    @JvmOverloads
    fun configure(
        context: Context,
        publicKey: String,
        theme: Agent44Theme = Agent44Theme(),
        showInAppMessages: Boolean = true,
        onInAppMessage: InAppMessageHandler? = null,
        welcomeMessages: List<MessageContent> = emptyList(),
        deepLinkSchemes: List<String> = emptyList(),
        onError: Agent44ErrorHandler? = null,
        apiBaseUrl: String = Agent44Client.DEFAULT_API_BASE_URL,
        storage: Agent44Storage? = null,
        okHttpClient: OkHttpClient? = null,
        device: DeviceContext? = null,
        onTokenExpired: (suspend () -> String?)? = null,
    ) {
        val app = context.applicationContext
        appContext = app
        failLoudly = (app.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        Agent44Log.enabled = failLoudly
        Agent44Log.errorHandler = onError
        configureCalled = true
        teardown()
        try {
            deepLinkSchemesSet = parseDeepLinkSchemes(deepLinkSchemes)
            val key = publicKey.trim()
            val problem = Agent44Client.publicKeyProblem(key)
            if (problem != null) {
                // Not thrown even in debug builds: the app starts, and the SDK's screens
                // show the problem and how to get a key (KeySetupView).
                keyProblemFlow.value = problem
                off(IllegalArgumentException(problem))
                clientReady.complete(null)
                return
            }
            keyProblemFlow.value = null
            this.theme = theme
            showInAppMessagesAtLaunch = showInAppMessages
            _disabled.value = false
            registerLifecycle(app)
            val ready = clientReady
            mainScope.launch {
                try {
                    val client = Agent44Client.create(
                        publicKey = key,
                        storage = storage ?: SharedPreferencesStorage(app),
                        device = device ?: DeviceContext.load(app),
                        scope = mainScope,
                        apiBaseUrl = apiBaseUrl,
                        okHttpClient = okHttpClient,
                    )
                    client.onTokenExpired = onTokenExpired
                    started(client, welcomeMessages, onInAppMessage)
                    ready.complete(client)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (failLoudly) {
                        ready.complete(null)
                        throw e
                    }
                    off(e)
                    ready.complete(null)
                }
            }
        } catch (e: IllegalArgumentException) {
            if (failLoudly) throw e
            off(e)
            clientReady.complete(null)
        }
    }

    private fun off(e: Throwable) {
        sdkError(Agent44ErrorContext.CONFIGURE, e, "agent44: configure failed, so the SDK is off for this launch: $e")
        _client = null
        _disabled.value = true
        pushToken = null
    }

    private fun started(client: Agent44Client, welcomeMessages: List<MessageContent>, handler: InAppMessageHandler?) {
        _client = client
        forwardEvents = mainScope.launch { client.events.collect { _events.emit(it) } }
        if (welcomeMessages.isNotEmpty()) client.setWelcomeMessages(welcomeMessages)
        // The chat draws the AI agent's confirm cards.
        client.conversations.capabilities = setOf("confirm_card")
        // What the SDK's own screens can show: agent44 sends nothing that needs more.
        client.engagement.capabilities = buildSet {
            add("survey")
            add("triggers")
            add("open_chat")
            if (deepLinkSchemesSet.isNotEmpty()) add("deep_link")
            if (appContext?.let { ai.agent44.ui.engagement.canAskForNotifications(it) } == true) add("push_prompt")
        }
        client.engagement.pushGranted = { pushToken != null && pushEnabled && appContext?.let { ai.agent44.ui.engagement.notificationsAllowed(it) } == true }
        inAppMessages = InAppMessageCoordinator(client, AndroidInAppPresenter, handler) { if (_settings.value == null) loadSettings() }
        mainScope.launch { client.identityChanges.collect { refreshUnreadCount() } }
        mainScope.launch {
            pushToken = client.identity.read(PUSH_TOKEN_KEY)
            pushEnabled = client.identity.read(PUSH_ENABLED_KEY) != "false"
            // Launch work in the background; the push token is registered again at every launch.
            try {
                client.ping()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                checkKeyRefused(e)
                sdkError(Agent44ErrorContext.PING, e, "agent44: launch ping failed: $e")
            }
            syncPushToken(force = true)
        }
        // Messages the last run left unsent go out once agent44 says a repeat is safe.
        mainScope.launch { loadSettings() }
        mainScope.launch { refreshUnreadCount() }
        if (showInAppMessagesAtLaunch) scheduleLaunchCheck()
    }

    /** Checks for this launch's in-app message once an activity is on screen. */
    private fun scheduleLaunchCheck() {
        launchCheck?.cancel()
        launchCheck = mainScope.launch {
            if (currentActivity == null) return@launch // the next activity to resume runs it
            checkInAppMessages()
        }
    }

    private fun registerLifecycle(app: Context) {
        if (lifecycleRegistered) return
        lifecycleRegistered = true
        (app as? Application)?.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityResumed(activity: Activity) {
                val first = currentActivityRef == null
                currentActivityRef = WeakReference(activity)
                if (first && showInAppMessagesAtLaunch && _client != null) scheduleLaunchCheck()
            }

            override fun onActivityPaused(activity: Activity) {}
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
            override fun onActivityStarted(activity: Activity) {}
            override fun onActivityStopped(activity: Activity) {}
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
            override fun onActivityDestroyed(activity: Activity) {
                if (currentActivityRef?.get() === activity) currentActivityRef = null
            }
        })
        mainScope.launch {
            ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
                private var started = false
                override fun onStart(owner: LifecycleOwner) {
                    if (!started) {
                        started = true
                        return
                    }
                    val client = _client ?: return
                    mainScope.launch { refreshUnreadCount() }
                    // A launch check that didn't finish (offline) runs again; a finished one doesn't.
                    mainScope.launch { inAppMessages?.retryIfIncomplete() }
                    // Messages that couldn't be sent for want of a connection go out again.
                    client.outbox.retryFailed()
                }
            })
        }
        watchConnection(app)
    }

    /**
     * Messages that failed for want of a connection go out as soon as the device is back online,
     * not at the chat's next poll (which backs off to a minute while offline). Needs
     * ACCESS_NETWORK_STATE, which the SDK's manifest declares; without it, nothing changes.
     */
    private fun watchConnection(app: Context) {
        val connectivity = app.getSystemService(ConnectivityManager::class.java) ?: return
        try {
            connectivity.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                private var lost = false
                override fun onLost(network: Network) {
                    lost = true
                }

                override fun onAvailable(network: Network) {
                    if (!lost) return
                    lost = false
                    mainScope.launch { _client?.outbox?.retryFailed() }
                }
            })
        } catch (e: SecurityException) {
            // The app removed ACCESS_NETWORK_STATE: retries wait for the next poll or resume.
        } catch (e: RuntimeException) {
            // Too many callbacks registered by the app (Android caps them): same.
        }
    }

    private fun teardown() {
        forwardEvents?.cancel()
        launchCheck?.cancel()
        _client?.close()
        _client = null
        _settings.value = null
        inAppMessages = null
        if (clientReady.isCompleted) clientReady = CompletableDeferred()
    }

    /**
     * The client once [configure] has finished, or null when the SDK is off. Calls made
     * before [configure] fail in debuggable builds and are logged and skipped otherwise.
     */
    internal suspend fun ready(what: String): Agent44Client? {
        _client?.let { return it }
        if (!configureCalled) {
            if (failLoudly) throw Agent44NotConfiguredError()
            sdkLog("agent44: $what skipped: configure has not been called.")
            return null
        }
        val client = clientReady.await()
        if (client == null) sdkLog("agent44: $what skipped: the SDK is off (configure failed at launch).")
        return client
    }

    private fun readyNow(what: String): Boolean {
        if (_client != null) return true
        if (!configureCalled && failLoudly) throw Agent44NotConfiguredError()
        if (!configureCalled || _disabled.value) {
            sdkLog("agent44: $what skipped: the SDK is off.")
            return false
        }
        return true // configure still running: the call waits for it
    }

    // ---- Users ----------------------------------------------------------------------

    /**
     * Signs the user in with your app's own user id and their profile. Anything they did
     * anonymously on this device moves to them. Pass [Agent44User.signature] (new
     * workspaces enforce identity verification).
     *
     * Throws [IllegalArgumentException] for a malformed profile, and [Agent44Exception]
     * when agent44 can't be reached or refuses the sign-in (a 401 when the workspace
     * enforces identity verification and the signature is missing or wrong). The previous
     * identity then stays in place, so call it again later.
     */
    @JvmStatic
    suspend fun identify(user: Agent44User) {
        val client = ready("identify") ?: return
        client.identify(user)
        syncPushToken(force = true)
    }

    /** [identify] for Java and callbacks. */
    @JvmStatic
    fun identify(user: Agent44User, callback: Agent44Callback?) = runForCallback(callback) { identify(user) }

    /**
     * Replaces the signed-in user's sign-in token ([Agent44User.token]). Call it whenever your
     * sign-in provider refreshes the token (Firebase `addIdTokenListener`, Supabase
     * `sessionStatus`), so requests rarely meet an expired one. Does nothing while nobody is
     * signed in, or when the SDK is off.
     */
    @JvmStatic
    suspend fun updateUserToken(token: String?) {
        val client = ready("updateUserToken") ?: return
        try {
            client.updateUserToken(token)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            sdkError(Agent44ErrorContext.STORAGE, e, "agent44: saving the sign-in token failed: $e")
        }
    }

    /** [updateUserToken] for Java and callbacks. */
    @JvmStatic
    fun updateUserToken(token: String?, callback: Agent44Callback?) = runForCallback(callback) { updateUserToken(token) }

    /** Sets custom attributes on the current user (null removes one). Throws like [identify]. */
    @JvmStatic
    suspend fun setAttributes(attributes: Map<String, Any?>) {
        ready("setAttributes")?.setAttributes(attributes)
    }

    @JvmStatic
    fun setAttributes(attributes: Map<String, Any?>, callback: Agent44Callback?) = runForCallback(callback) { setAttributes(attributes) }

    /**
     * Tags the user with segments (`vip`, `beta`…), shown in agent44 as SDK segments. Added
     * to the user's segments, or with [overwrite] replacing them; at most 50. Throws
     * [IllegalArgumentException] for a bad segment and [Agent44Exception] when refused.
     */
    @JvmStatic
    suspend fun setSegments(segments: List<String>, overwrite: Boolean = false) {
        ready("setSegments")?.users?.setSegments(segments, overwrite)
    }

    @JvmStatic
    fun setSegments(segments: List<String>, overwrite: Boolean, callback: Agent44Callback?) = runForCallback(callback) { setSegments(segments, overwrite) }

    /**
     * Adds an event to the user's timeline ("Checkout failed"), with optional [data] and
     * [color]. Best effort: never throws for network errors. An invalid [name] throws
     * [IllegalArgumentException] right away: 1–100 ASCII letters, digits, spaces, `_ . : -`,
     * starting with a letter or digit.
     */
    @JvmStatic
    @JvmOverloads
    fun trackEvent(name: String, data: Map<String, Any?> = emptyMap(), color: Agent44EventColor = Agent44EventColor.BLUE) {
        ai.agent44.api.UsersApi.checkEventName(name)
        if (!readyNow("trackEvent")) return
        mainScope.launch {
            val client = ready("trackEvent") ?: return@launch
            // An in-app message waiting for this event shows now, without waiting on the network.
            mainScope.launch { inAppMessages?.onEvent(name) }
            try {
                client.users.trackEvent(name, data, color)
            } catch (e: IllegalArgumentException) {
                sdkError(Agent44ErrorContext.TRACKING, e, "agent44: tracking \"$name\" failed: $e")
            }
        }
    }

    /**
     * Shows [content] in the chat as a message from the team, on this device only: it's
     * never sent to agent44. A picker's choice or a field's answer is sent as the user's reply.
     */
    @JvmStatic
    fun showMessage(content: MessageContent) {
        if (!readyNow("showMessage")) return
        val client = _client
        if (client != null) client.showMessage(content) else mainScope.launch { ready("showMessage")?.showMessage(content) }
    }

    /**
     * Starts a workflow built in agent44 (AI agent › Workflows) whose trigger is "started by
     * your app", by its id ([slug]), and, with [open], opens the chat on it. Throws
     * [Agent44Exception] (404 for an unknown or turned-off workflow, 409 when the
     * conversation is already in one, or when the SDK is off).
     */
    @JvmStatic
    suspend fun runWorkflow(slug: String, context: Context? = null, open: Boolean = true): ConversationThread {
        val client = ready("runWorkflow") ?: throw Agent44Exception("agent44 isn't configured")
        val thread = client.runWorkflow(slug)
        if (open && !OpenConversations.isOpen(thread.conversation.id)) {
            val target = context ?: currentActivity ?: appContext
            if (target != null) open(target, Route.Conversation(thread.conversation.id))
        }
        return thread
    }

    /**
     * Signs the user out of agent44 (call it when they sign out of your app). Push
     * notifications for them stop on this device. Never throws for network errors.
     */
    @JvmStatic
    suspend fun logout() {
        pendingPushTap = null
        val client = ready("logout")
        if (client == null) {
            _unreadCount.value = 0
            return
        }
        pushToken?.let { token ->
            try {
                client.devices.unregister(token)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                sdkError(Agent44ErrorContext.PUSH_TOKEN, withoutCause(e), "agent44: unregistering the push token failed: $e")
            }
        }
        client.identity.write(PUSH_REGISTERED_KEY, null)
        client.logout()
        _unreadCount.value = 0
        syncPushToken(force = true)
    }

    @JvmStatic
    fun logout(callback: Agent44Callback?) = runForCallback(callback) { logout() }

    private fun runForCallback(callback: Agent44Callback?, block: suspend () -> Unit) {
        mainScope.launch {
            val error = try {
                block()
                null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                if (callback == null) sdkLog("agent44: a call failed: $e")
                e
            }
            callback?.onComplete(error)
        }
    }

    // ---- Screens --------------------------------------------------------------------

    /** The chat: straight into the user's latest open conversation, or a new one. [message] prefills the message box. */
    @JvmStatic
    @JvmOverloads
    fun openChat(context: Context, message: String? = null) = open(context, Route.Chat(message))

    /** The messenger: home, conversations, help and updates. */
    @JvmStatic
    fun showMessenger(context: Context) = open(context, Route.Messenger())

    /** A new conversation, optionally with a prefilled message. */
    @JvmStatic
    @JvmOverloads
    fun showNewConversation(context: Context, message: String? = null) = open(context, Route.NewConversation(message))

    /** One conversation. */
    @JvmStatic
    fun showConversation(context: Context, conversationId: String) = open(context, Route.Conversation(conversationId))

    /** The user's conversations. */
    @JvmStatic
    fun showConversations(context: Context) = open(context, Route.Conversations)

    /** The help center. [tabId] opens one of its tabs. */
    @JvmStatic
    @JvmOverloads
    fun showHelpCenter(context: Context, tabId: String? = null) = open(context, Route.HelpCenter(tabId))

    /** Search help. */
    @JvmStatic
    @JvmOverloads
    fun showHelpSearch(context: Context, query: String = "") = open(context, Route.Search(query))

    /** Ask AI a question. */
    @JvmStatic
    @JvmOverloads
    fun showAskAi(context: Context, question: String? = null) = open(context, Route.AskAi(question))

    /** One help article by its public id (the 10 characters after `/articles/` in its URL). */
    @JvmStatic
    fun showArticle(context: Context, articleId: String) = open(context, Route.Article(articleId))

    /** The changelog: every update for this app version. */
    @JvmStatic
    fun showChangelog(context: Context) = open(context, Route.Changelog)

    /** One post. */
    @JvmStatic
    fun showPost(context: Context, postId: String) = open(context, Route.Post(postId))

    /**
     * Opens [route] in the SDK's activity, sliding up over the app. The same screen asked
     * for again while it's on top (a double tap) does nothing; nothing opens while the SDK is off.
     */
    @JvmStatic
    fun open(context: Context, route: Route) {
        // With a bad key, the screen opens to say so (KeySetupView).
        if (keyProblem == null && !readyNow("Opening a screen")) return
        if (keyProblem != null) sdkLog("agent44: showing the key problem in place of a screen: $keyProblem")
        if (Agent44Activity.isShowing(route.key)) return
        if (_settings.value == null && _client != null) mainScope.launch { loadSettings() }
        val intent = Agent44Activity.intent(context, route)
        context.startActivity(intent)
        Agent44Activity.slideUp(context)
    }

    // ---- In-app messages ------------------------------------------------------------

    /**
     * Fetches this launch's in-app message and shows it. Runs once per launch unless
     * [force]. Returns the message shown, or null. Never throws for network errors.
     */
    @JvmStatic
    suspend fun checkInAppMessages(force: Boolean = false): InAppMessage? {
        ready("checkInAppMessages") ?: return null
        return inAppMessages?.check(force)
    }

    /** Reports what the viewer did with a message you drew yourself (`onInAppMessage`). */
    @JvmStatic
    fun trackInAppMessage(messageId: String, event: InAppMessageEvent) {
        mainScope.launch { ready("trackInAppMessage")?.engagement?.track(messageId, event) }
    }

    // ---- Unread ---------------------------------------------------------------------

    /** Reloads [unreadCount]. Never throws: offline, the last count stays. */
    @JvmStatic
    suspend fun refreshUnreadCount() {
        val client = _client ?: return
        try {
            _unreadCount.value = client.conversations.list().count { it.unread }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            sdkError(Agent44ErrorContext.UNREAD_COUNT, e, "agent44: refreshing the unread count failed: $e")
        }
    }

    internal fun setUnreadCount(n: Int) {
        _unreadCount.value = n
    }

    /** Loads [settings]; screens call it too. */
    internal suspend fun loadSettings() {
        val client = _client ?: return
        try {
            _settings.value = client.conversations.settings()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            checkKeyRefused(e)
            sdkError(Agent44ErrorContext.SETTINGS, e, "agent44: loading the messenger's settings failed: $e")
        }
    }

    internal fun updateSettings(settings: MessengerSettings) {
        _settings.value = settings
    }

    internal fun launch(block: suspend CoroutineScope.() -> Unit) = mainScope.launch(block = block)

    // ---- Push notifications ---------------------------------------------------------

    /**
     * Hands the SDK this device's FCM registration token (`FirebaseMessaging.getInstance().token`),
     * so replies and push campaigns reach the user. Call it at start-up and from
     * `FirebaseMessagingService.onNewToken`. Pass [enabled] false when the user turned
     * notifications off. Never throws for network errors; registering is retried at the
     * next call, [identify] and launch.
     */
    @JvmStatic
    @JvmOverloads
    fun registerPushToken(token: String, enabled: Boolean = true) {
        if (!readyNow("registerPushToken")) return
        mainScope.launch {
            val client = ready("registerPushToken") ?: return@launch
            val cleaned = token.trim()
            if (cleaned != pushToken) {
                pushToken = cleaned
                client.identity.write(PUSH_TOKEN_KEY, cleaned)
            }
            pushEnabled = enabled
            client.identity.write(PUSH_ENABLED_KEY, if (enabled) "true" else "false")
            syncPushToken()
        }
    }

    /** Whether a notification came from agent44 (its data has `a44_type`). Pass `RemoteMessage.data`. */
    @JvmStatic
    fun isAgent44Push(data: Map<String, String>): Boolean = pushType(data) != null

    private fun pushType(data: Map<String, String?>): String? = when (data["a44_type"]) {
        "reply" -> "reply"
        "campaign" -> "campaign"
        else -> null
    }

    private data class PendingTap(val conversationId: String, val tappedAt: Long)

    private var pendingPushTap: PendingTap? = null

    /**
     * Call when the user taps a notification (or let [handlePushIntent] do it):
     *
     * * A **reply** opens its conversation, also when the tap launched the app and
     *   [configure] is still running (within 30 seconds).
     * * A **campaign** counts as opened and opens its link: an `https://` link, or a deep
     *   link with one of your `deepLinkSchemes`. Pass [onOpenUrl] to handle the link yourself.
     *
     * Returns true when the SDK handles [data], false when it isn't from agent44 or the SDK is off.
     */
    @JvmStatic
    @JvmOverloads
    fun handlePushTap(context: Context, data: Map<String, String>, onOpenUrl: ((String) -> Unit)? = null): Boolean {
        when (pushType(data)) {
            "reply" -> {
                val id = data["a44_conversation_id"]
                if (id.isNullOrEmpty() || _disabled.value || !configureCalled) return false
                val tap = PendingTap(id, System.currentTimeMillis())
                pendingPushTap = tap
                val target = context.applicationContext
                mainScope.launch {
                    val client = withTimeoutOrNull(PUSH_TAP_PATIENCE_MILLIS) { ready("handlePushTap") }
                    if (pendingPushTap !== tap) return@launch
                    pendingPushTap = null
                    if (client == null) {
                        sdkLog("agent44: a tapped reply wasn't opened: configure wasn't ready within 30 seconds.")
                        return@launch
                    }
                    open(currentActivity ?: target, Route.Conversation(id))
                }
                return true
            }
            "campaign" -> {
                val messageId = data["a44_message_id"]
                if (!messageId.isNullOrEmpty() && configureCalled && !_disabled.value) {
                    mainScope.launch { ready("handlePushTap")?.engagement?.track(messageId, InAppMessageEvent.CLICKED) }
                }
                val link = data["a44_url"]?.trim()
                val hasScheme = link != null && parseLink(link)?.scheme != null
                if (link != null && hasScheme && !isAllowedCampaignLink(link, deepLinkSchemesSet)) {
                    sdkLog(
                        "agent44: ignored the campaign link $link: only https:// links and the deepLinkSchemes given to configure " +
                            "(${if (deepLinkSchemesSet.isEmpty()) "none" else deepLinkSchemesSet.joinToString()}) are opened.",
                    )
                } else if (link != null && hasScheme) {
                    if (onOpenUrl != null) onOpenUrl(link) else launchExternal(context, link)
                }
                return true
            }
            else -> return false
        }
    }

    /**
     * Handles the intent of an activity opened by tapping one of agent44's notifications:
     * call it from your launcher activity's `onCreate` and `onNewIntent`. Firebase puts a
     * notification's data in the intent's extras when the app was in the background.
     * Returns true when it was agent44's.
     */
    @JvmStatic
    @JvmOverloads
    fun handlePushIntent(context: Context, intent: Intent?, onOpenUrl: ((String) -> Unit)? = null): Boolean {
        val extras = intent?.extras ?: return false
        @Suppress("DEPRECATION")
        val data = extras.keySet().filter { it.startsWith("a44_") }.associateWith { extras.get(it)?.toString().orEmpty() }
        if (pushType(data) == null) return false
        // Handled once: a recreated activity gets the same intent again.
        for (key in data.keys) intent.removeExtra(key)
        return handlePushTap(context, data, onOpenUrl)
    }

    /**
     * Call when a notification arrives while the app is open (`FirebaseMessagingService.onMessageReceived`).
     * Refreshes the unread count and, for a reply, its conversation. Returns whether to
     * show the notification: false for anything not from agent44, and for a reply whose
     * conversation is on screen. Never throws.
     */
    @JvmStatic
    fun handleForegroundPush(data: Map<String, String>): Boolean {
        val type = pushType(data) ?: return false
        _client?.emit(PushReceived(data))
        if (type == "campaign") return true
        mainScope.launch { refreshUnreadCount() }
        val id = data["a44_conversation_id"]
        if (!id.isNullOrEmpty()) {
            _client?.notifyConversationActivity(id)
            return !OpenConversations.isOpen(id)
        }
        return true
    }

    /**
     * For `FirebaseMessagingService.onMessageReceived`: runs [handleForegroundPush] and,
     * when it says so, shows the notification ([title] and [body], from
     * `RemoteMessage.notification`) in the SDK's channel; a tap opens the conversation or
     * the campaign's link. Returns false for anything not from agent44.
     */
    @JvmStatic
    @JvmOverloads
    fun handlePush(context: Context, data: Map<String, String>, title: String? = null, body: String? = null): Boolean {
        if (!isAgent44Push(data)) return false
        if (handleForegroundPush(data)) PushNotifications.show(context, data, title, body)
        return true
    }

    private suspend fun syncPushToken(force: Boolean = false) {
        val client = _client ?: return
        val token = pushToken ?: return
        val registeredFor = "${client.identity.userId ?: client.identity.anonymousId}:$token:$pushEnabled:null"
        if (!force && client.identity.read(PUSH_REGISTERED_KEY) == registeredFor) return
        try {
            client.devices.register(token, environment = null, enabled = pushEnabled)
            client.identity.write(PUSH_REGISTERED_KEY, registeredFor)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            sdkError(Agent44ErrorContext.PUSH_TOKEN, withoutCause(e), "agent44: registering the push token failed: $e")
        }
    }

    /** [error] without its cause: a network error's cause can name the URL. */
    private fun withoutCause(error: Throwable): Throwable =
        if (error is Agent44Exception && error.cause != null) Agent44Exception(error.message, error.statusCode) else error
}
