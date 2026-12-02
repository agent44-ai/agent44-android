package ai.agent44.core

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import java.security.SecureRandom

/**
 * Who the SDK is talking for.
 *
 * Every device gets a random anonymous id the first time the SDK runs, sent as
 * `X-A44-Anonymous-Id` with every request. After `identify`, the app's own user id is
 * sent as `X-A44-User-Id` too, and its identity-verification signature as
 * `X-A44-User-Hash`. A workspace with a sign-in provider (Firebase Auth, Supabase Auth,
 * OpenID Connect) takes the user's sign-in token instead, as `X-A44-User-Token`: either
 * proof is enough.
 */
class IdentityStore(private val storage: Agent44Storage) {
    private var _anonymousId: String? = null
    var userId: String? = null
        private set

    /** The identity-verification signature for [userId], if the app gave one. */
    var userHash: String? = null
        private set

    /** The sign-in provider's token for [userId], if the app gave one. */
    @Volatile
    var userToken: String? = null
        private set

    /** The app version of the previous launch, or null on a fresh install. */
    var previousVersion: String? = null
        private set
    private var loaded = false

    val anonymousId: String get() = _anonymousId ?: throw IllegalStateException("IdentityStore.load() has not run")
    val isIdentified: Boolean get() = userId != null

    suspend fun load() {
        if (loaded) return
        val stored = storage.read(ANONYMOUS_KEY)
        if (stored != null && anonymousFormat.matches(stored)) {
            _anonymousId = stored
        } else {
            _anonymousId = newAnonymousId()
            storage.write(ANONYMOUS_KEY, _anonymousId)
        }
        userId = storage.read(USER_KEY)
        userHash = if (userId == null) null else storage.read(HASH_KEY)
        userToken = if (userId == null) null else storage.read(TOKEN_KEY)
        loaded = true
    }

    /** Reads the version stored by the last launch, then stores [appVersion] for the next. */
    suspend fun recordLaunch(appVersion: String?) {
        previousVersion = storage.read(VERSION_KEY)
        if (appVersion != null) storage.write(VERSION_KEY, appVersion)
    }

    suspend fun setUserId(userId: String, signature: String?, token: String? = null) {
        val user = normalizeUser(userId, signature, token)
        this.userId = user.userId
        this.userHash = user.userHash
        this.userToken = user.userToken
        storage.write(USER_KEY, user.userId)
        storage.write(HASH_KEY, user.userHash)
        storage.write(TOKEN_KEY, user.userToken)
    }

    /** Replaces the signed-in user's sign-in token (the provider refreshed it). Ignored while nobody is signed in. */
    suspend fun setUserToken(token: String?) {
        if (userId == null) return
        userToken = normalizeToken(token)
        storage.write(TOKEN_KEY, userToken)
    }

    /** Signs the user out: forgets the user id and starts a new anonymous id. */
    suspend fun reset() {
        userId = null
        userHash = null
        userToken = null
        _anonymousId = newAnonymousId()
        storage.write(USER_KEY, null)
        storage.write(HASH_KEY, null)
        storage.write(TOKEN_KEY, null)
        storage.write(ANONYMOUS_KEY, _anonymousId)
    }

    fun headers(): Map<String, String> = headersFor(userId, userHash, userToken)

    /** The headers for this device signed in as [userId] (anonymous when null). */
    fun headersFor(userId: String?, userHash: String?, userToken: String? = null): Map<String, String> = buildMap {
        put("X-A44-Anonymous-Id", anonymousId)
        if (userId != null) {
            put("X-A44-User-Id", userId)
            if (userHash != null) put("X-A44-User-Hash", userHash)
            if (userToken != null) put("X-A44-User-Token", userToken)
        }
    }

    suspend fun readSet(key: String): Set<String> {
        val raw = storage.read(key) ?: return emptySet()
        return try {
            (sdkJson.parseToJsonElement(raw) as? JsonArray)?.mapNotNull { str(it) }?.toSet() ?: emptySet()
        } catch (_: Exception) {
            emptySet()
        }
    }

    /** Adds [value] to the set stored under [key], keeping the newest [limit] entries. */
    suspend fun addToSet(key: String, value: String, limit: Int = 200) {
        val values = readSet(key).toMutableList().apply { remove(value); add(value) }
        val kept = if (values.size > limit) values.subList(values.size - limit, values.size) else values
        storage.write(key, JsonArray(kept.map(::JsonPrimitive)).toString())
    }

    suspend fun read(key: String): String? = storage.read(key)
    suspend fun write(key: String, value: String?) = storage.write(key, value)

    data class NormalizedUser(val userId: String, val userHash: String?, val userToken: String? = null)

    companion object {
        private const val ANONYMOUS_KEY = "anonymous_id"
        private const val USER_KEY = "user_id"
        private const val HASH_KEY = "user_hash"
        private const val TOKEN_KEY = "user_token"
        private const val VERSION_KEY = "last_app_version"
        private val anonymousFormat = Regex("^[A-Za-z0-9_-]{8,64}$")
        private val random = SecureRandom()

        /** Checks and tidies a user id, its signature and its sign-in token without storing anything. */
        fun normalizeUser(userId: String, signature: String?, token: String? = null): NormalizedUser {
            val trimmed = userId.trim()
            require(trimmed.isNotEmpty()) { "userId must not be empty" }
            val hash = signature?.trim()?.lowercase()
            return NormalizedUser(if (trimmed.length > 256) trimmed.substring(0, 256) else trimmed, hash?.ifEmpty { null }, normalizeToken(token))
        }

        /** A sign-in token trimmed, or null when blank. */
        fun normalizeToken(token: String?): String? = token?.trim()?.ifEmpty { null }

        /** 32 random hex characters. */
        fun newAnonymousId(): String {
            val bytes = ByteArray(16).also(random::nextBytes)
            return bytes.joinToString("") { "%02x".format(it.toInt() and 0xff) }
        }
    }
}
