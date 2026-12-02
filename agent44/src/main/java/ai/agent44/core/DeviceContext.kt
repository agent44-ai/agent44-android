package ai.agent44.core

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import ai.agent44.BuildConfig
import java.util.Locale

/** The SDK's version, sent as the `sdk_version` attribute and in the User-Agent. */
const val SDK_VERSION: String = BuildConfig.SDK_VERSION

/**
 * What the SDK knows about the device and app, sent as contact attributes (shown under
 * "Device and app" in the inbox) and as `platform` / `app_version` for targeting.
 */
data class DeviceContext(
    /** `android`: the server's targeting and AI agent read it. */
    val platform: String = "android",
    /** The app's `versionName`, e.g. `4.2.1`. */
    val appVersion: String? = null,
    /** The app's `versionCode`. */
    val build: String? = null,
    /** Android's release, e.g. `14`. */
    val osVersion: String? = null,
    /** `Build.VERSION.SDK_INT`, sent to `/v1/prompts` so updates a device can't install aren't shown. */
    val osApiLevel: Int? = null,
    val deviceModel: String? = null,
    val locale: String? = null,
    /** The package name. */
    val bundleId: String? = null,
) {
    val isIOS: Boolean get() = platform == "ios"

    /** Attribute names the dashboard already labels. */
    fun toAttributes(): Map<String, Any> = buildMap {
        put("platform", platform)
        appVersion?.let { put("app_version", it) }
        build?.let { put("build", it) }
        osVersion?.let { put("os_version", it) }
        deviceModel?.let { put("device_model", it) }
        locale?.let { put("locale", it) }
        put("sdk", "android")
        put("sdk_version", SDK_VERSION)
    }

    /** Query parameters for targeted content. */
    fun targeting(): Map<String, String?> = mapOf("platform" to platform, "app_version" to appVersion)

    companion object {
        /** Reads the running app and device. Never throws: what can't be read is left out. */
        @JvmStatic
        fun load(context: Context): DeviceContext {
            var appVersion: String? = null
            var build: String? = null
            try {
                @Suppress("DEPRECATION")
                val info = context.packageManager.getPackageInfo(context.packageName, 0)
                appVersion = info.versionName?.ifEmpty { null }
                @Suppress("DEPRECATION")
                build = (if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()).toString()
            } catch (_: PackageManager.NameNotFoundException) {
            } catch (_: RuntimeException) {
            }
            val model = "${Build.MANUFACTURER.orEmpty()} ${Build.MODEL.orEmpty()}".trim().ifEmpty { null }
            return DeviceContext(
                platform = "android",
                appVersion = appVersion,
                build = build,
                osVersion = Build.VERSION.RELEASE?.ifEmpty { null },
                osApiLevel = Build.VERSION.SDK_INT,
                deviceModel = model,
                locale = Locale.getDefault().toLanguageTag(),
                bundleId = context.packageName,
            )
        }
    }
}

private val versionPrefix = Regex("""^\d+(\.\d+){0,3}""")

/**
 * Compares app versions the way the server does: numeric parts left to right, missing
 * parts are 0 (`4.2` == `4.2.0`). Anything after the numbers is ignored.
 */
fun compareVersions(a: String, b: String): Int {
    fun parts(v: String): List<Int> = (versionPrefix.find(v.trim())?.value ?: "0").split('.').map { it.toIntOrNull() ?: 0 }
    val x = parts(a)
    val y = parts(b)
    for (i in 0 until 4) {
        val l = x.getOrElse(i) { 0 }
        val r = y.getOrElse(i) { 0 }
        if (l != r) return if (l < r) -1 else 1
    }
    return 0
}
