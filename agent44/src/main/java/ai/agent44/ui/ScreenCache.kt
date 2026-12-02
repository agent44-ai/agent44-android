package ai.agent44.ui

import ai.agent44.Agent44Client

/**
 * What the messenger's tabs last loaded (the home, the conversations, the help center),
 * kept in memory between visits so a screen opens on it and refreshes in the background
 * instead of showing a bare spinner each time.
 *
 * Everything belongs to one [owner] (a client and the user signed in to it): asking as
 * another owner finds nothing, and storing as another owner first forgets the last one's,
 * so one user never sees another's conversations.
 */
internal object ScreenCache {
    private var owner: String? = null
    private val values = HashMap<String, Any>()

    @Synchronized
    fun <T : Any> get(owner: String, key: String): T? {
        if (owner != this.owner) return null
        @Suppress("UNCHECKED_CAST")
        return values[key] as T?
    }

    @Synchronized
    fun put(owner: String, key: String, value: Any) {
        if (owner != this.owner) {
            values.clear()
            this.owner = owner
        }
        values[key] = value
    }

    @Synchronized
    fun clear() {
        values.clear()
        owner = null
    }
}

/** Who [ScreenCache] keeps things for: this client and its current user (or anonymous visitor). */
internal fun Agent44Client.cacheOwner(): String {
    val anonymous = runCatching { identity.anonymousId }.getOrNull()
    return "${System.identityHashCode(this)}|$anonymous|${identity.userId}"
}
