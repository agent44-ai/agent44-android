package ai.agent44.api

import ai.agent44.core.Agent44Http
import ai.agent44.core.DeviceContext
import java.util.TimeZone

/**
 * Push tokens for the current user (`/v1/push/devices`). The app's public key decides
 * the push service: Firebase Cloud Messaging for an Android app's key.
 */
class DevicesApi internal constructor(
    private val http: Agent44Http,
    private val device: () -> DeviceContext,
    private val timeZone: () -> TimeZone = { TimeZone.getDefault() },
) {
    /** Registers (or moves) [token] to the current user. [enabled] is false when the user turned notifications off. */
    suspend fun register(token: String, environment: String? = null, enabled: Boolean = true) {
        val d = device()
        http.postJson(
            "/v1/push/devices",
            body = buildMap {
                put("token", token)
                if (environment != null) put("environment", environment)
                if (d.appVersion != null) put("app_version", d.appVersion)
                if (d.locale != null) put("locale", d.locale)
                // Where the device's clock is, so a campaign sent "at 9:00 in each person's
                // time zone" reaches it at its 9:00.
                val zone = timeZone()
                if ('/' in zone.id) put("timezone", zone.id)
                put("utc_offset_minutes", zone.getOffset(System.currentTimeMillis()) / 60_000)
                put("enabled", enabled)
            },
        )
    }

    /** Removes [token] (on sign-out, before the user id is cleared). The token goes in the body, never the URL. */
    suspend fun unregister(token: String) = http.delete("/v1/push/devices", body = mapOf("token" to token))
}
