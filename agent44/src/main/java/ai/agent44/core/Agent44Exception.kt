package ai.agent44.core

/**
 * An error from the agent44 API, or from talking to it.
 *
 * [message] is the server's own sentence (`{"error": "…"}`), safe to show to the user
 * (for example "You're sending messages too fast. Wait a moment.").
 *
 * Calls that need an answer from agent44 throw it for every network and HTTP error:
 * [isNetworkError] when no answer came (offline, a timeout), [statusCode] otherwise,
 * including a reply that isn't agent44's JSON (a captive portal's page), which is
 * "Unexpected response" with its status. Best-effort calls never throw it.
 */
class Agent44Exception(
    override val message: String,
    /** The HTTP status, or null when the request never got an answer. */
    val statusCode: Int? = null,
    /** The underlying error for network failures. */
    override val cause: Throwable? = null,
    /** The server's machine-readable reason (`{"code": "identity_token_expired"}`), when it gave one. */
    val code: String? = null,
    /** The server's whole JSON error, when it sent one (a 409 from a confirm carries the card). */
    val body: kotlinx.serialization.json.JsonObject? = null,
) : Exception(message, cause) {
    /** The server rate-limited the request (429). */
    val isRateLimited: Boolean get() = statusCode == 429

    /** The resource doesn't exist for this user (404). */
    val isNotFound: Boolean get() = statusCode == 404

    /** The request never reached the server or timed out. */
    val isNetworkError: Boolean get() = statusCode == null

    /** agent44 refused the app's public SDK key (401): mistyped, deleted, or from another environment. */
    val isInvalidKey: Boolean get() = statusCode == 401 && message.contains("public SDK key")

    /**
     * The user's sign-in token has expired (401 `identity_token_expired`) and
     * `onTokenExpired` couldn't replace it.
     */
    val isTokenExpired: Boolean get() = statusCode == 401 && code == "identity_token_expired"

    override fun toString(): String =
        if (statusCode == null) "Agent44Exception: $message" else "Agent44Exception($statusCode): $message"
}

/**
 * Thrown when the SDK is used while it's off: before [ai.agent44.Agent44.configure], or
 * after it failed. [ai.agent44.Agent44.client] throws it in every build; the other calls
 * throw it in debuggable builds only, and are logged and skipped in release builds.
 */
class Agent44NotConfiguredError : IllegalStateException("Call Agent44.configure() before using the agent44 SDK.")
