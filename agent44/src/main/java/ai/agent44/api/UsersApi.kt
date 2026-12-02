package ai.agent44.api

import ai.agent44.core.Agent44ErrorContext
import ai.agent44.core.Agent44Http
import ai.agent44.core.isoString
import ai.agent44.core.sdkError
import ai.agent44.model.Agent44EventColor
import java.util.Date
import kotlin.coroutines.cancellation.CancellationException

/** The current user's segments and timeline events. */
class UsersApi internal constructor(private val http: Agent44Http) {
    /**
     * Adds segments (`vip`, `beta`…) to the user, or with [overwrite] replaces them all.
     * Throws [IllegalArgumentException] for a segment that isn't 1–64 of `a-z`, `0-9`, `-`
     * and `_` starting with a letter or digit (after trimming and lowercasing).
     */
    suspend fun setSegments(segments: List<String>, overwrite: Boolean = false) {
        val cleaned = linkedSetOf<String>()
        for (raw in segments) {
            val segment = raw.trim().lowercase()
            require(SEGMENT.matches(segment)) { "Segment \"$raw\": use 1–64 lowercase letters, digits, - or _" }
            cleaned.add(segment)
        }
        if (cleaned.isEmpty() && !overwrite) return
        http.postJson("/v1/segments", body = mapOf("segments" to cleaned.toList(), "overwrite" to overwrite))
    }

    /**
     * Adds an event to the user's timeline. Best effort: network and server errors, and
     * [data] that can't be encoded as JSON, are logged, never thrown. An invalid [name]
     * throws [IllegalArgumentException].
     */
    suspend fun trackEvent(name: String, data: Map<String, Any?> = emptyMap(), color: Agent44EventColor = Agent44EventColor.BLUE) {
        val trimmed = checkEventName(name)
        try {
            http.postJson(
                "/v1/events",
                body = buildMap {
                    put("name", trimmed)
                    put("color", color.wireName)
                    if (data.isNotEmpty()) put("data", data)
                    put("occurred_at", isoString(Date()))
                },
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            sdkError(Agent44ErrorContext.TRACKING, e, "agent44: tracking \"$trimmed\" failed: $e")
        }
    }

    companion object {
        /** Checks an event name, throwing [IllegalArgumentException] for an invalid one. Returns it trimmed. */
        @JvmStatic
        fun checkEventName(name: String): String {
            val trimmed = name.trim()
            require(EVENT_NAME.matches(trimmed)) { "Event name \"$name\": use 1–100 letters, digits, spaces or _ . : -" }
            return trimmed
        }

        private val SEGMENT = Regex("^[a-z0-9][a-z0-9_-]{0,63}$")
        private val EVENT_NAME = Regex("^[A-Za-z0-9][A-Za-z0-9 _.:-]{0,99}$")
    }
}
