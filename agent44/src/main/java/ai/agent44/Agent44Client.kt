package ai.agent44

import ai.agent44.api.ConversationsApi
import ai.agent44.api.DevicesApi
import ai.agent44.api.EngagementApi
import ai.agent44.api.HelpApi
import ai.agent44.api.UsersApi
import ai.agent44.api.enc
import ai.agent44.core.Agent44ErrorContext
import ai.agent44.core.Agent44Exception
import ai.agent44.core.Agent44Http
import ai.agent44.core.Agent44Storage
import ai.agent44.core.DeviceContext
import ai.agent44.core.IdentityStore
import ai.agent44.core.SharedPreferencesStorage
import ai.agent44.core.sdkError
import ai.agent44.core.sdkLog
import ai.agent44.messenger.MessageOutbox
import ai.agent44.model.Agent44Event
import ai.agent44.model.Agent44User
import ai.agent44.model.ConversationThread
import ai.agent44.model.MessageContent
import ai.agent44.model.MessageSent
import ai.agent44.model.SessionLoaded
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.OkHttpClient
import java.util.Date

/** A message the app showed in the chat with [Agent44Client.showMessage], on this device only. */
data class LocalMessage(val id: String, val content: MessageContent, val createdAt: Date)

/**
 * The headless agent44 client: every API, no UI. `Agent44.configure` makes one for you
 * (`Agent44.client`). Create your own only to build every screen yourself, or in tests.
 *
 * Its methods are main-thread APIs, like the rest of the SDK: call them from [scope]'s
 * thread (the main thread unless you passed another scope).
 */
class Agent44Client private constructor(
    val http: Agent44Http,
    val identity: IdentityStore,
    device: DeviceContext,
    /** Where the SDK's background work runs. */
    val scope: CoroutineScope,
    private val plainIdentityStorage: Boolean,
) {
    @Volatile
    var device: DeviceContext = device
        private set

    val conversations: ConversationsApi = ConversationsApi(http) { settings -> outbox.serverDedupes = settings.idempotentSends }

    /**
     * The user's messages that agent44 doesn't have yet. The chat puts a message here the
     * moment Send is pressed and sends it in the background; unsent messages are kept on
     * the device and retried once agent44 says a repeat can't send twice.
     */
    val outbox: MessageOutbox = MessageOutbox(api = conversations, scope = scope, read = identity::read, write = identity::write)
    val help: HelpApi = HelpApi(http, { this.device }, identity)
    val engagement: EngagementApi = EngagementApi(http, { this.device }, identity)
    val devices: DevicesApi = DevicesApi(http, device = { this.device })
    val users: UsersApi = UsersApi(http)

    private val _events = MutableSharedFlow<Agent44Event>(extraBufferCapacity = 64, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    private val _identityChanges = MutableSharedFlow<Unit>(extraBufferCapacity = 8, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    private val _conversationActivity = MutableSharedFlow<String>(extraBufferCapacity = 16, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    private val _localMessages = MutableStateFlow<List<LocalMessage>>(emptyList())
    private val _welcomeMessages = MutableStateFlow<List<LocalMessage>>(emptyList())
    private var localSeq = 0
    private var warnedPlainSignature = false

    init {
        outbox.addSentListener { sent -> sent.message?.let { emit(MessageSent(sent.thread, it)) } }
        http.onTokenExpired = ::refreshToken
    }

    /**
     * Asked for a fresh sign-in token when agent44 answers 401 `identity_token_expired`
     * (`Agent44.configure`'s `onTokenExpired`). Return null when there's none (the user
     * signed out of the provider): the request then stays refused.
     */
    @Volatile
    var onTokenExpired: (suspend () -> String?)? = null

    private val refreshLock = Mutex()
    private var refreshing: Deferred<Boolean>? = null

    /**
     * Replaces the signed-in user's sign-in token, when the app's provider refreshes it, so
     * requests rarely meet an expired one. Ignored while nobody is signed in; a blank token
     * clears the stored one.
     */
    suspend fun updateUserToken(token: String?) = identity.setUserToken(token)

    /** One refresh for every request refused at the same time. */
    private suspend fun refreshToken(): Boolean {
        val job = refreshLock.withLock { refreshing ?: scope.async { askForToken() }.also { refreshing = it } }
        return try {
            job.await()
        } finally {
            refreshLock.withLock { if (refreshing === job) refreshing = null }
        }
    }

    private suspend fun askForToken(): Boolean {
        val ask = onTokenExpired ?: return false
        if (!identity.isIdentified) return false
        val userId = identity.userId
        val token = try {
            IdentityStore.normalizeToken(ask())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            sdkError(Agent44ErrorContext.USER_TOKEN, e, "agent44: onTokenExpired failed: $e")
            return false
        }
        // A sign-out or another user while the app was asked: that token isn't theirs.
        if (token == null || identity.userId != userId) return false
        identity.setUserToken(token)
        return true
    }

    /** What happens in the SDK: chats opening and closing, messages, pushes, answers. */
    val events: SharedFlow<Agent44Event> get() = _events

    /** Reports [event] on [events]. The SDK's screens call this. */
    fun emit(event: Agent44Event) {
        _events.tryEmit(event)
    }

    /** Messages shown in the chat by the app ([showMessage]), oldest first. Never sent to agent44. */
    val localMessages: StateFlow<List<LocalMessage>> = _localMessages.asStateFlow()

    /** Messages that open every new conversation, from `configure`'s `welcomeMessages`. Local too. */
    val welcomeMessages: StateFlow<List<LocalMessage>> = _welcomeMessages.asStateFlow()

    /** Shows [content] in the chat as a message from the team, on this device only. */
    fun showMessage(content: MessageContent): LocalMessage {
        val message = LocalMessage("local_${++localSeq}", content, Date())
        _localMessages.value = _localMessages.value + message
        return message
    }

    /** Sets [welcomeMessages] from content, dated now. */
    fun setWelcomeMessages(contents: List<MessageContent>) {
        val now = System.currentTimeMillis()
        _welcomeMessages.value = contents.mapIndexed { i, c -> LocalMessage("welcome_$i", c, Date(now + i)) }
    }

    /** Replaces a local or welcome message's content (to record a picker's choice or a field's answer). */
    fun updateLocalMessage(id: String, content: MessageContent) {
        val local = _localMessages.value
        if (local.any { it.id == id }) {
            _localMessages.value = local.map { if (it.id == id) it.copy(content = content) else it }
            return
        }
        val welcome = _welcomeMessages.value
        if (welcome.any { it.id == id }) _welcomeMessages.value = welcome.map { if (it.id == id) it.copy(content = content) else it }
    }

    fun clearLocalMessages() {
        _localMessages.value = emptyList()
    }

    /**
     * Starts a workflow built in agent44 (AI agent › Workflows) whose trigger is "started by
     * your app", by its id ([slug]): in [conversationId], else the user's newest open
     * conversation, else a new one. Returns that conversation with the workflow's first
     * messages. Throws [IllegalArgumentException] for a blank [slug] and [Agent44Exception]
     * when agent44 can't be reached or refuses (404 unknown, off or not on the plan, 409 the
     * conversation is already in a workflow, 429 asked too often).
     */
    suspend fun runWorkflow(slug: String, conversationId: String? = null): ConversationThread {
        val id = slug.trim()
        require(id.isNotEmpty()) { "slug must not be empty" }
        val json = http.postJson("/v1/workflows/${enc(id)}/run", body = buildMap { if (conversationId != null) put("conversation_id", conversationId) })
        val thread = json?.let { ConversationThread.fromJson(it) } ?: throw Agent44Exception("Unexpected response")
        notifyConversationActivity(thread.conversation.id)
        return thread
    }

    /** Conversation ids with news (a push arrived): open screens reload right away. */
    val conversationActivity: SharedFlow<String> get() = _conversationActivity

    fun notifyConversationActivity(conversationId: String) {
        _conversationActivity.tryEmit(conversationId)
    }

    /** Fires after [identify] or [logout], so screens can reload. */
    val identityChanges: SharedFlow<Unit> get() = _identityChanges

    /** Tells agent44 the app launched, with the device attributes. */
    suspend fun ping(attributes: Map<String, Any?> = emptyMap()) {
        identifyRequest(attributes = attributes)
        emit(SessionLoaded(identity.anonymousId, identity.userId))
    }

    /**
     * Signs the user in to agent44 with your app's own user id and profile. Anything they
     * did anonymously on this device moves to them.
     *
     * Throws [IllegalArgumentException] for a malformed profile, or an attribute that can't
     * be encoded as JSON, and sends nothing. Throws [Agent44Exception] when agent44 can't be
     * reached or refuses the sign-in; the previous identity then stays in place.
     */
    suspend fun identify(user: Agent44User) {
        user.validate()
        warnIfSignatureInPlainStorage(user)
        val next = IdentityStore.normalizeUser(user.userId, user.signature, user.token)
        val anonymousId = identity.anonymousId
        // Sent as the new user, but kept only once agent44 has it.
        identifyRequest(user = next, profile = user.toProfileJson(), attributes = user.attributes)
        // A logout() while the call was in flight wins: don't sign back in.
        if (identity.anonymousId != anonymousId) return
        identity.setUserId(next.userId, next.userHash, next.userToken)
        _identityChanges.tryEmit(Unit)
        emit(SessionLoaded(identity.anonymousId, identity.userId))
    }

    private fun warnIfSignatureInPlainStorage(user: Agent44User) {
        if (warnedPlainSignature || !plainIdentityStorage || user.signature == null) return
        warnedPlainSignature = true
        sdkLog(
            "agent44: identify() got an identity signature, but the SDK keeps it in plain SharedPreferences, which backups copy. " +
                "Pass storage = Agent44Storage.secureIdentity(context) to Agent44.configure (see the README, \"Keep the signature out of backups\").",
        )
    }

    /**
     * Sets custom attributes on the current user (merged; null removes a key). Throws
     * [Agent44Exception] when agent44 can't be reached, [IllegalArgumentException] for a value
     * that can't be encoded as JSON.
     */
    suspend fun setAttributes(attributes: Map<String, Any?>) = identifyRequest(attributes = attributes, includeDevice = false)

    /**
     * Signs out: the device gets a new anonymous id. Never throws for network errors;
     * telling agent44 about the new anonymous id is best effort.
     */
    suspend fun logout() {
        identity.reset()
        clearLocalMessages()
        // The next person on this device mustn't send what this one left unsent.
        outbox.clear()
        _identityChanges.tryEmit(Unit)
        try {
            ping()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            sdkError(Agent44ErrorContext.PING, e, "agent44: ping after sign-out failed: $e")
        }
    }

    /** Overrides what the SDK read about the device (for example a custom app version). */
    fun overrideDevice(device: DeviceContext) {
        this.device = device
    }

    private suspend fun identifyRequest(
        user: IdentityStore.NormalizedUser? = null,
        profile: Map<String, Any?> = emptyMap(),
        attributes: Map<String, Any?> = emptyMap(),
        includeDevice: Boolean = true,
    ) {
        val userId = if (user == null) identity.userId else user.userId
        val userHash = if (user == null) identity.userHash else user.userHash
        val userToken = if (user == null) identity.userToken else user.userToken
        val payload = buildMap {
            put("anonymous_id", identity.anonymousId)
            if (userId != null) put("external_user_id", userId)
            if (userHash != null) put("user_hash", userHash)
            // Only for a sign-in not kept yet: the stored token goes in the X-A44-User-Token
            // header, which a retry after an expired token rebuilds with the fresh one. In the
            // body (encoded once, and read first by the server) it would stay the expired one.
            if (user != null && userId != null && userToken != null) put("user_token", userToken)
            putAll(profile)
            put("attributes", (if (includeDevice) device.toAttributes() else emptyMap()) + attributes)
        }
        http.postJson("/v1/identify", body = payload, identity = if (user == null) null else identity.headersFor(userId, userHash, userToken))
    }

    fun close() {
        outbox.close()
    }

    companion object {
        /** Production API host. */
        const val DEFAULT_API_BASE_URL = "https://api.agent44.ai"

        // Loose on purpose: the server decides which keys are valid. This only catches mistakes.
        private val keyFormat = Regex("^a44_pub_[A-Za-z0-9_-]{16,256}$")

        /**
         * Loads the identity and device, then returns a ready client. Throws
         * [IllegalArgumentException] when [publicKey] can't be a public SDK key. Never uses the network.
         */
        suspend fun create(
            publicKey: String,
            storage: Agent44Storage,
            device: DeviceContext,
            scope: CoroutineScope,
            apiBaseUrl: String = DEFAULT_API_BASE_URL,
            okHttpClient: OkHttpClient? = null,
        ): Agent44Client {
            publicKeyProblem(publicKey)?.let { throw IllegalArgumentException(it) }
            val identity = IdentityStore(storage)
            identity.load()
            identity.recordLaunch(device.appVersion)
            val http = Agent44Http(apiBaseUrl, publicKey, identity::headers, okHttpClient)
            val client = Agent44Client(http, identity, device, scope, storage is SharedPreferencesStorage)
            // Messages a previous run left unsent, read from the device; nothing is sent here.
            client.outbox.restore()
            return client
        }

        /** Why [publicKey] can't be a public SDK key, or null when it looks like one. Never includes the key. */
        @JvmStatic
        fun publicKeyProblem(publicKey: String): String? = when {
            publicKey.isEmpty() -> "publicKey is empty: pass the public SDK key (a44_pub_…) from Settings › Apps"
            publicKey.startsWith("a44_sec_") ->
                "publicKey is a secret key (a44_sec_…), which must never ship in an app: pass the public SDK key (a44_pub_…) from Settings › Apps"
            !keyFormat.matches(publicKey) -> "publicKey is not a public SDK key (a44_pub_…); find it in Settings › Apps"
            else -> null
        }
    }
}
