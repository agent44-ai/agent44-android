package ai.agent44.core

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import java.net.URI

/**
 * The schemes given to `Agent44.configure(deepLinkSchemes = …)`, cleaned up: trimmed,
 * lowercased, without a trailing `:` or `://`, blanks dropped. Throws
 * [IllegalArgumentException] for one that isn't a URL scheme.
 */
fun parseDeepLinkSchemes(schemes: Iterable<String>): Set<String> {
    val result = linkedSetOf<String>()
    for (given in schemes) {
        var scheme = given.trim().lowercase()
        scheme = when {
            scheme.endsWith("://") -> scheme.dropLast(3)
            scheme.endsWith(":") -> scheme.dropLast(1)
            else -> scheme
        }
        if (scheme.isEmpty()) continue
        require(schemePattern.matches(scheme)) { "Not a URL scheme: \"$given\". Pass the part before \"://\", like \"myapp\"." }
        result.add(scheme)
    }
    return result
}

private val schemePattern = Regex("^[a-z][a-z0-9+.-]*$")

/** A parsed link: scheme (lowercase), host, and whether it has an address or number. */
internal data class ParsedLink(val scheme: String?, val host: String?, val hasPath: Boolean)

internal fun parseLink(link: String): ParsedLink? = try {
    val uri = URI(link.trim())
    val scheme = uri.scheme?.lowercase()
    val host = uri.host ?: uri.rawAuthority?.substringAfterLast('@')?.substringBefore(':')
    ParsedLink(scheme, host?.ifEmpty { null }, !(uri.rawSchemeSpecificPart.isNullOrEmpty()))
} catch (_: Exception) {
    null
}

/** Whether the SDK may open [url] from a push campaign: `https://` with a host, or one of the app's [schemes]. */
fun isAllowedCampaignLink(url: String, schemes: Set<String>): Boolean {
    val link = parseLink(url) ?: return false
    if (link.scheme == "https") return link.host != null
    return link.scheme != null && link.scheme in schemes
}

/**
 * Whether the SDK may open [url] from what it shows (messages, attachments, help content,
 * updates): `https://`/`http://` with a host, `mailto:`/`tel:` with an address, or a deep
 * link with one of the app's [schemes]. Anything else (`intent:`, `javascript:`, `file:`,
 * `content:`, another app's scheme) is refused.
 */
fun isAllowedContentLink(url: String, schemes: Set<String>): Boolean {
    val link = parseLink(url) ?: return false
    return when (link.scheme) {
        "https", "http" -> link.host != null
        "mailto", "tel" -> link.hasPath
        null -> false
        else -> link.scheme in schemes
    }
}

/**
 * Where "Powered by agent44" leads, opened in the browser: agent44.ai, tagged with the
 * surface that sent the visit. Every SDK and the web messenger link the same way, each
 * with its own `utm_source` (agent44-nextjs `lib/powered-by.ts`).
 */
const val POWERED_BY_URL = "https://agent44.ai/?utm_source=android_sdk&utm_medium=referral&utm_campaign=powered_by"

/** Whether [url] may be an update's store page: an `https://` link with a host. */
fun isAllowedStoreLink(url: String): Boolean {
    val link = parseLink(url) ?: return false
    return link.scheme == "https" && link.host != null
}

/**
 * Opens [link] when [isAllowedContentLink] lets it, outside the app. A refused or
 * unopenable link is logged and returns false.
 */
internal fun openContentLink(context: Context, link: String, schemes: Set<String>): Boolean {
    if (!isAllowedContentLink(link, schemes)) {
        sdkLog(
            "agent44: ignored the link $link: only https://, http://, mailto: and tel: links and the deepLinkSchemes given to " +
                "configure (${if (schemes.isEmpty()) "none" else schemes.joinToString()}) are opened.",
        )
        return false
    }
    return launchExternal(context, link.trim())
}

/** Opens [url] with the system (the store app, else the browser). False when nothing could. */
internal fun launchExternal(context: Context, url: String): Boolean = try {
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
    if (context !is android.app.Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    context.startActivity(intent)
    true
} catch (e: ActivityNotFoundException) {
    sdkLog("agent44: no app opens $url")
    false
} catch (e: RuntimeException) {
    sdkLog("agent44: opening $url failed: $e")
    false
}
