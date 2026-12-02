package ai.agent44.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Whether the SDK's screens are light or dark. */
enum class Agent44DarkMode { SYSTEM, LIGHT, DARK }

/**
 * How the SDK's screens look. They never use the app's own theme: they get their own,
 * made from the brand colour (the dashboard's, or [brandColor]), in the system's light
 * or dark mode.
 */
data class Agent44Theme @JvmOverloads constructor(
    /** Overrides the workspace's brand colour (ARGB, e.g. `0xFF2F6BFF.toInt()`). */
    val brandColor: Int? = null,
    /** Use the brand colour set in the dashboard when [brandColor] isn't given. */
    val useWorkspaceBrandColor: Boolean = true,
    /** The font of the SDK's screens. Default: the system's. */
    val fontFamily: FontFamily? = null,
    val darkMode: Agent44DarkMode = Agent44DarkMode.SYSTEM,
    /** The chat's look: bubbles and team avatars. */
    val chatStyle: Agent44ChatStyle = Agent44ChatStyle(),
) {
    companion object {
        /** The brand colour when neither [brandColor] nor the dashboard sets one. */
        const val DEFAULT_BRAND_COLOR: Int = 0xFF2F6BFF.toInt()
    }
}

/** The chat's look. The defaults draw it like the messenger. */
data class Agent44ChatStyle @JvmOverloads constructor(
    /** Corner radius of message bubbles, in dp. */
    val bubbleRadius: Float = 20f,
    /** Radius of the corner next to the speaker (the bubble's tail), in dp. */
    val tailRadius: Float = 6f,
    /** Show up to three teammates' faces over the greeting of a new conversation. */
    val showTeamAvatars: Boolean = true,
    /** The user's bubbles. Default: the brand colour, faint, with dark text. */
    val userBubbleColor: Int? = null,
    /** The team's bubbles. Default: white cards. */
    val teamBubbleColor: Int? = null,
)

// ---- Contrast -------------------------------------------------------------------------

/** WCAG's minimum contrast for body text (AA). */
internal const val TEXT_CONTRAST = 4.5

/** WCAG's minimum contrast for large or bold text and for icons (AA). */
internal const val LABEL_CONTRAST = 3.0

/** The WCAG contrast ratio of two opaque colours, from 1 to 21. */
internal fun contrastRatio(a: Color, b: Color): Double {
    val la = a.luminance().toDouble()
    val lb = b.luminance().toDouble()
    val light = max(la, lb)
    val dark = min(la, lb)
    return (light + 0.05) / (dark + 0.05)
}

internal data class Hsl(val h: Float, val s: Float, val l: Float) {
    fun withLightness(lightness: Float) = copy(l = lightness)

    fun toColor(alpha: Float = 1f): Color {
        val c = (1 - abs(2 * l - 1)) * s
        val hp = h / 60f
        val x = c * (1 - abs(hp % 2 - 1))
        val (r, g, b) = when {
            hp < 1 -> Triple(c, x, 0f)
            hp < 2 -> Triple(x, c, 0f)
            hp < 3 -> Triple(0f, c, x)
            hp < 4 -> Triple(0f, x, c)
            hp < 5 -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }
        val m = l - c / 2
        return Color((r + m).coerceIn(0f, 1f), (g + m).coerceIn(0f, 1f), (b + m).coerceIn(0f, 1f), alpha)
    }

    companion object {
        fun of(color: Color): Hsl {
            val r = color.red
            val g = color.green
            val b = color.blue
            val maxC = max(r, max(g, b))
            val minC = min(r, min(g, b))
            val delta = maxC - minC
            val l = (maxC + minC) / 2
            val h = when {
                delta == 0f -> 0f
                maxC == r -> 60f * (((g - b) / delta) % 6)
                maxC == g -> 60f * ((b - r) / delta + 2)
                else -> 60f * ((r - g) / delta + 4)
            }.let { if (it < 0) it + 360f else it }
            val s = if (l == 0f || l == 1f) 0f else delta / (1 - abs(2 * l - 1))
            return Hsl(h, s.coerceIn(0f, 1f), l)
        }
    }
}

/**
 * [color], darkened on a light [background] or lightened on a dark one, keeping its hue,
 * just enough to reach [minRatio]. For a brand colour drawn as text or icons.
 */
internal fun readableOn(color: Color, background: Color, minRatio: Double = TEXT_CONTRAST): Color {
    val opaque = color.copy(alpha = 1f)
    if (contrastRatio(opaque, background) >= minRatio) return color
    val darken = contrastRatio(Color.Black, background) >= contrastRatio(Color.White, background)
    val hsl = Hsl.of(opaque)
    var near = hsl.l
    var far = if (darken) 0f else 1f
    var best = hsl.withLightness(far).toColor()
    if (contrastRatio(best, background) < minRatio) return best.copy(alpha = color.alpha)
    repeat(24) {
        val mid = (near + far) / 2
        val candidate = hsl.withLightness(mid).toColor()
        if (contrastRatio(candidate, background) >= minRatio) {
            best = candidate
            far = mid
        } else {
            near = mid
        }
    }
    return best.copy(alpha = color.alpha)
}

/**
 * Black or white, for text and icons on a [fill]: white while it reaches [LABEL_CONTRAST]
 * (3:1), otherwise black. The bar is 3:1 because what sits on a fill is a bold label or an
 * icon, and because WCAG's ratio undersells white on saturated colours: on pure red black
 * scores 5.25:1 against white's 4:1, yet white is the one that reads.
 */
internal fun onColorFor(fill: Color): Color =
    if (contrastRatio(Color.White, fill) >= LABEL_CONTRAST) Color.White else Color.Black

/** `#2f6bff` (or `2f6bff`, `#2f6bffcc`) as a colour, or null. */
internal fun parseHexColor(value: String?): Color? {
    val hex = value?.trim()?.removePrefix("#") ?: return null
    if (!Regex("^[0-9a-fA-F]{6}([0-9a-fA-F]{2})?$").matches(hex)) return null
    val rgb = hex.substring(0, 6).toLong(16)
    val alpha = if (hex.length == 8) hex.substring(6, 8).toLong(16) else 0xFF
    return Color(((alpha shl 24) or rgb).toInt())
}

internal fun lerp(a: Color, b: Color, t: Float) = Color(
    a.red + (b.red - a.red) * t, a.green + (b.green - a.green) * t, a.blue + (b.blue - a.blue) * t, a.alpha + (b.alpha - a.alpha) * t,
)

// ---- The messenger's palette ----------------------------------------------------------

/**
 * The colours of the SDK's screens: neutral greys around white cards, near-black text and
 * buttons, and the brand colour for accents (as agent44-flutter's `MessengerPalette`).
 * The brand colour drawn as text or icons is darkened (lightened in dark mode) until it
 * reads at 4.5:1.
 */
@Immutable
data class Agent44Palette(
    val page: Color,
    val card: Color,
    val border: Color,
    val divider: Color,
    val text: Color,
    val muted: Color,
    val strong: Color,
    val onStrong: Color,
    val chip: Color,
    val brand: Color,
    val onBrand: Color,
    val brandText: Color,
    val brandTint: Color,
    val onBrandTint: Color,
    val danger: Color,
    val dark: Boolean,
) {
    companion object {
        fun of(brand: Color, dark: Boolean): Agent44Palette {
            if (dark) {
                val card = Color(0xFF1A1D22)
                val hsl = Hsl.of(brand)
                val lifted = if (hsl.l < 0.45f) hsl.withLightness(0.55f).toColor() else brand
                val tint = lifted.copy(alpha = 0.24f).compositeOver(card)
                return Agent44Palette(
                    page = Color(0xFF0F1114), card = card, border = Color(0xFF2A2E35), divider = Color(0xFF24282E),
                    text = Color(0xFFF3F4F6), muted = Color(0xFF9AA1AD), strong = Color(0xFFF3F4F6), onStrong = Color(0xFF14161A),
                    chip = Color(0xFF2A2E35), brand = lifted, onBrand = onColorFor(lifted), brandText = readableOn(lifted, card),
                    brandTint = tint, onBrandTint = readableOn(lerp(brand, Color.White, 0.55f), tint), danger = Color(0xFFFF8A80), dark = true,
                )
            }
            val page = Color(0xFFF3F4F6)
            val tint = brand.copy(alpha = 0.14f).compositeOver(Color.White)
            return Agent44Palette(
                page = page, card = Color.White, border = Color(0xFFE4E6EA), divider = Color(0xFFEEF0F3),
                text = Color(0xFF14161A), muted = Color(0xFF5B6270), strong = Color(0xFF14161A), onStrong = Color.White,
                chip = Color(0xFFE6E8EC), brand = brand, onBrand = onColorFor(brand), brandText = readableOn(brand, page),
                brandTint = tint, onBrandTint = readableOn(lerp(brand, Color.Black, 0.25f), tint), danger = Color(0xFFC62828), dark = false,
            )
        }
    }
}

internal val LocalPalette = staticCompositionLocalOf { Agent44Palette.of(Color(Agent44Theme.DEFAULT_BRAND_COLOR), false) }

/** The SDK's own Material theme around [content], from [brand] and the light or dark mode. */
@Composable
internal fun SdkTheme(theme: Agent44Theme, workspaceBrandColor: String?, content: @Composable () -> Unit) {
    val dark = when (theme.darkMode) {
        Agent44DarkMode.SYSTEM -> isSystemInDarkTheme()
        Agent44DarkMode.LIGHT -> false
        Agent44DarkMode.DARK -> true
    }
    val brand = theme.brandColor?.let { Color(it) }
        ?: (if (theme.useWorkspaceBrandColor) parseHexColor(workspaceBrandColor) else null)
        ?: Color(Agent44Theme.DEFAULT_BRAND_COLOR)
    val palette = Agent44Palette.of(brand, dark)
    val base = if (dark) darkColorScheme() else lightColorScheme()
    val scheme = base.copy(
        primary = palette.brand, onPrimary = palette.onBrand, primaryContainer = palette.brandTint, onPrimaryContainer = palette.onBrandTint,
        background = palette.page, onBackground = palette.text, surface = palette.card, onSurface = palette.text,
        surfaceVariant = palette.chip, onSurfaceVariant = palette.muted, outline = palette.border, outlineVariant = palette.divider,
        error = palette.danger,
    )
    val typography = theme.fontFamily?.let { family ->
        val t = Typography()
        fun TextStyle.f() = copy(fontFamily = family)
        Typography(
            t.displayLarge.f(), t.displayMedium.f(), t.displaySmall.f(), t.headlineLarge.f(), t.headlineMedium.f(), t.headlineSmall.f(),
            t.titleLarge.f(), t.titleMedium.f(), t.titleSmall.f(), t.bodyLarge.f(), t.bodyMedium.f(), t.bodySmall.f(),
            t.labelLarge.f(), t.labelMedium.f(), t.labelSmall.f(),
        )
    } ?: Typography()
    MaterialTheme(colorScheme = scheme, typography = typography) {
        CompositionLocalProvider(LocalPalette provides palette, content = content)
    }
}

internal val Color.argb: Int get() = toArgb()
