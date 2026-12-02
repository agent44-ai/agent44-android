package ai.agent44.engagement

import ai.agent44.core.DeviceContext
import ai.agent44.core.isAllowedStoreLink
import ai.agent44.core.sdkLog
import java.net.URLEncoder

/**
 * Where an update's "Update now" sends the user:
 *
 * 1. the store link the message carries (`store_url`), when it's `https://`;
 * 2. Google Play's page for the app's package name.
 *
 * Any other `store_url` (`http:`, `intent:`, `market:`…) is logged and ignored, as if the
 * message carried none. Returns null when there's no store page at all.
 */
fun resolveStoreLink(device: DeviceContext, storeUrl: String?): String? {
    val link = storeUrl?.trim().orEmpty()
    if (link.isNotEmpty()) {
        if (isAllowedStoreLink(link)) return link
        sdkLog("agent44: ignored the store link $link: only https:// links are opened. Looking for the app's store page instead.")
    }
    val bundleId = device.bundleId?.trim()
    if (bundleId.isNullOrEmpty() || device.platform != "android") return null
    return "https://play.google.com/store/apps/details?id=" + URLEncoder.encode(bundleId, "UTF-8")
}

/**
 * A campaign's image (`a44_image` in the notification's data), when it has one: always
 * `https://`. Android shows it by itself when the notification comes from FCM; this is for
 * apps that build their own notifications.
 */
fun pushImageUrl(data: Map<String, String>): String? {
    val link = data["a44_image"]?.trim().orEmpty()
    return if (link.isNotEmpty() && isAllowedStoreLink(link)) link else null
}
