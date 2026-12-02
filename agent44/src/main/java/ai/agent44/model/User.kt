package ai.agent44.model

import java.net.URI

/** The signed-in user, for `Agent44.identify`. */
data class Agent44User @JvmOverloads constructor(
    /** Your app's own user id. Use one that can't be guessed (a database id or UUID). */
    val userId: String,
    val email: String? = null,
    val name: String? = null,
    /** In any format; shown to your team as written. */
    val phone: String? = null,
    /** An `https://` image the team sees next to the user. */
    val avatarUrl: String? = null,
    val company: Agent44Company? = null,
    /**
     * Identity verification: the HMAC-SHA256 of [userId] keyed with your workspace's whole
     * identity secret (`a44_idv_…`), as lowercase hex. Compute it on your server, never in the app.
     */
    val signature: String? = null,
    /** Custom attributes, merged into what's stored (a null value removes one). */
    val attributes: Map<String, Any?> = emptyMap(),
    /**
     * Identity verification with a sign-in provider (Firebase Auth's ID token, Supabase
     * Auth's access token, or an OpenID Connect provider's token), for a workspace that
     * connected one in Settings › Identity verification. Its `sub` must be [userId]. Either
     * this or [signature] proves the user. When it expires, the SDK asks `onTokenExpired`
     * (see `Agent44.configure`) for a fresh one; pass refreshed tokens with
     * `Agent44.updateUserToken`.
     */
    val token: String? = null,
) {
    /** Throws [IllegalArgumentException] for an empty id, a malformed email, avatar, company URL or signature. */
    fun validate() {
        require(userId.isNotBlank()) { "userId must not be empty" }
        val mail = email?.trim()
        require(mail.isNullOrEmpty() || emailPattern.matches(mail)) { "email \"$email\" is not an email address" }
        require(avatarUrl == null || isHttpUrl(avatarUrl)) { "avatarUrl must be an http(s) URL" }
        val sig = signature?.trim()
        require(sig.isNullOrEmpty() || hexPattern.matches(sig)) { "signature must be a 64-character hex HMAC-SHA256" }
        company?.validate()
    }

    /** The `/v1/identify` fields for this user (without ids and attributes). */
    fun toProfileJson(): Map<String, Any?> = buildMap {
        email.present()?.let { put("email", it) }
        name.present()?.let { put("name", it) }
        phone.present()?.let { put("phone", it) }
        avatarUrl.present()?.let { put("avatar_url", it) }
        company?.let { put("company", it.toJson()) }
    }

    private companion object {
        val emailPattern = Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")
        val hexPattern = Regex("^[0-9a-fA-F]{64}$")
    }
}

data class Agent44Company @JvmOverloads constructor(
    val name: String? = null,
    /** The company's website. */
    val url: String? = null,
    val description: String? = null,
    /** The user's job at the company. */
    val employment: Agent44Employment? = null,
    /** Where the company is. */
    val geolocation: Agent44Geolocation? = null,
) {
    fun validate() = require(url == null || isHttpUrl(url)) { "company.url must be an http(s) URL" }

    fun toJson(): Map<String, Any?> = buildMap {
        name.present()?.let { put("name", it) }
        url.present()?.let { put("url", it) }
        description.present()?.let { put("description", it) }
        employment?.let { put("employment", it.toJson()) }
        geolocation?.let { put("geolocation", it.toJson()) }
    }
}

data class Agent44Employment @JvmOverloads constructor(val title: String? = null, val role: String? = null) {
    fun toJson(): Map<String, Any?> = buildMap {
        title.present()?.let { put("title", it) }
        role.present()?.let { put("role", it) }
    }
}

data class Agent44Geolocation @JvmOverloads constructor(val city: String? = null, val country: String? = null) {
    fun toJson(): Map<String, Any?> = buildMap {
        city.present()?.let { put("city", it) }
        country.present()?.let { put("country", it) }
    }
}

/** Colours for `Agent44.trackEvent`, as they appear on the user's timeline. */
enum class Agent44EventColor { BLACK, BLUE, BROWN, GREEN, GREY, ORANGE, PINK, PURPLE, RED, YELLOW;

    val wireName: String get() = name.lowercase()
}

private fun String?.present(): String? = this?.trim()?.ifEmpty { null }

internal fun isHttpUrl(value: String): Boolean = try {
    val uri = URI(value.trim())
    (uri.scheme == "http" || uri.scheme == "https") && !uri.host.isNullOrEmpty()
} catch (_: Exception) {
    false
}
