package ai.agent44.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/*
 * agent44's AI agent as drawn everywhere (the Horizon character, agent44-nextjs
 * `components/horizon/`, and agent44-flutter's `lib/src/ui/horizon.dart`): a dark planet with a
 * lit rim and two white eyes. Eyes always mean the AI agent: teammates keep their photo or
 * initial. Proportions match the web: an eye is 0.10 of the diameter wide (0.12 below 32dp),
 * 1.85 times as tall, centres 2.9 eye widths apart, at 0.47 of the height (0.5 below 32dp).
 */

/** The planet's five stops, rim to core, mixed from [brand] and navy so any brand colour gives a dark, lit planet. */
internal data class HorizonPlanet(val rim: Color, val a: Color, val b: Color, val c: Color, val core: Color) {
    companion object {
        fun from(brand: Color) = HorizonPlanet(
            lerp(brand, Color.White, 0.30f),
            lerp(brand, Color(0xFF1B1A3E), 0.45f),
            lerp(brand, Color(0xFF1B1A3E), 0.65f),
            lerp(brand, Color(0xFF121129), 0.80f),
            lerp(brand, Color(0xFF0B0B18), 0.90f),
        )
    }
}

/** Where the eyes go in a square of side [size] (in dp or px alike). */
internal data class HorizonEyeLayout(val width: Float, val height: Float, val centreY: Float, val offset: Float) {
    companion object {
        fun of(size: Float): HorizonEyeLayout {
            val small = size < 32f
            val w = size * (if (small) 0.12f else 0.10f)
            return HorizonEyeLayout(w, w * 1.85f, size * (if (small) 0.5f else 0.47f), w * 1.45f)
        }
    }
}

/** Whether the AI agent's eyes move. The SDK's Compose tests turn it off: an endless animation never lets them idle. */
internal var horizonAnimates = true

@Composable
private fun motionAllowed(): Boolean {
    val context = LocalContext.current
    return remember(context) {
        horizonAnimates &&
            android.provider.Settings.Global.getFloat(context.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) != 0f
    }
}

/**
 * The AI agent's avatar: the planet from [brand] and two white eyes. [scan] slides the eyes
 * side to side every 1.8 s while the AI agent is answering; otherwise, and with animations
 * off, they stay still.
 */
@Composable
internal fun HorizonAvatar(brand: Color, size: Dp = 28.dp, scan: Boolean = false, modifier: Modifier = Modifier) {
    val planet = remember(brand) { HorizonPlanet.from(brand) }
    val moving = scan && motionAllowed()
    val swing = if (moving) {
        val transition = rememberInfiniteTransition(label = "horizon")
        transition.animateFloat(-1f, 1f, infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Reverse), label = "scan").value
    } else 0f
    Canvas(modifier.size(size).clearAndSetSemantics {}) {
        val d = this.size.minDimension
        val small = size.value < 32f
        drawCircle(
            Brush.radialGradient(
                0f to planet.rim, 0.2f to planet.a, 0.42f to planet.b, 0.68f to planet.c, 1f to planet.core,
                center = Offset(d / 2, d * 0.04f), radius = d,
            ),
        )
        val ring = maxOf(1.dp.toPx(), d * (if (small) 0.035f else 0.018f))
        drawCircle(Color.White.copy(alpha = if (small) 0.45f else 0.85f), radius = d / 2 - ring / 2, style = Stroke(ring))
        val eyes = HorizonEyeLayout.of(d)
        drawEyes(eyes, d / 2 + swing * d * 0.05f, eyes.centreY, Color.White)
    }
}

/** The launcher's eyes, [color] on the brand colour, in a [size] square. */
@Composable
internal fun HorizonEyes(color: Color, size: Dp, modifier: Modifier = Modifier) {
    Canvas(modifier.size(size).clearAndSetSemantics {}) {
        val d = this.size.minDimension
        val w = d * 0.19f
        drawEyes(HorizonEyeLayout(w, w * 1.85f, d / 2, w * 1.45f), d / 2, d / 2, color)
    }
}

private fun DrawScope.drawEyes(eyes: HorizonEyeLayout, cx: Float, cy: Float, color: Color) {
    for (side in listOf(-1f, 1f)) {
        drawRoundRect(
            color,
            topLeft = Offset(cx + side * eyes.offset - eyes.width / 2, cy - eyes.height / 2),
            size = Size(eyes.width, eyes.height),
            cornerRadius = CornerRadius(eyes.width / 2),
        )
    }
}
