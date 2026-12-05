package ai.agent44.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.InfiniteRepeatableSpec
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay

/**
 * How the SDK's screens move. The contract (agent44-nextjs `docs/sdk/motion.md`) is shared
 * with the Flutter, React Native and iOS SDKs and the web messenger: every screen takes its
 * numbers from [Motion], never its own.
 */
object Agent44Motion {
    /**
     * Turn the SDK's motion off in your own UI tests and screenshots: loops (typing dots, the AI
     * agent's eyes, skeletons) stand still and entrances finish at once, so Compose tests can idle.
     */
    @JvmStatic
    var animate: Boolean = true
}

/** The motion tokens. Only opacity and transforms animate. */
internal object Motion {
    const val MICRO = 120
    const val SHORT = 200
    const val MEDIUM = 280
    const val LONG = 340
    const val EXIT = 240

    /** Anything arriving (easeOutCubic). */
    val Enter: Easing = CubicBezierEasing(0.33f, 1f, 0.68f, 1f)

    /** Anything leaving (easeInCubic). */
    val Leave: Easing = CubicBezierEasing(0.32f, 0f, 0.67f, 0f)

    /** Loops (easeInOutCubic). */
    val Move: Easing = CubicBezierEasing(0.65f, 0f, 0.35f, 1f)

    const val SETTLE_STIFFNESS = 380f
    const val SETTLE_DAMPING = 0.8f

    const val CHIP_STAGGER = 30
    const val MESSAGE_STAGGER = 40
    const val MAX_STAGGER_STEPS = 3
    const val SKELETON_DELAY = 300L

    const val TYPING_LOOP = 1200
    const val TYPING_GAP = 200
    const val SCAN_LOOP = 1800
    const val BLINK_LOOP = 5500
    const val SKELETON_PULSE = 1200
    const val LAUNCHER_BLINKS = 3

    const val PRESS = 0.94f
    const val CHIP_PRESS = 0.97f
    const val SENDING_ALPHA = 0.7f

    fun <T> settle(): SpringSpec<T> = spring(dampingRatio = SETTLE_DAMPING, stiffness = SETTLE_STIFFNESS)

    /**
     * Which of [ids] (oldest first) are new since [known], with each one's delay: the burst
     * staggers [MESSAGE_STAGGER] ms per message, at most [MAX_STAGGER_STEPS] steps. Nothing is
     * new while [known] is null (the first load).
     */
    fun entrances(ids: List<String>, known: Set<String>?): Map<String, Int> {
        if (known == null) return emptyMap()
        // Only what comes after the newest entry already on screen: an older page loaded
        // above never animates.
        val last = ids.indexOfLast { it in known }
        val fresh = ids.drop(last + 1).filter { it !in known }
        return fresh.withIndex().associate { (i, id) -> id to minOf(i, MAX_STAGGER_STEPS) * MESSAGE_STAGGER }
    }

    /**
     * A typing dot at [millis] into its 1.2 s loop: opacity 0.35 to 1 and back, lifted up to
     * 1 (times 2 dp) at its peak; [index] starts [TYPING_GAP] ms later per dot.
     */
    fun typingDot(millis: Int, index: Int): Pair<Float, Float> {
        val t = (((millis - index * TYPING_GAP) % TYPING_LOOP) + TYPING_LOOP) % TYPING_LOOP / TYPING_LOOP.toFloat()
        val wave = if (t < 0.5f) Move.transform(t * 2) else Move.transform((1 - t) * 2)
        return (0.35f + 0.65f * wave) to wave
    }

    /** The eyes' height in a blink cycle at fraction [t]: open, closing to 10% at 95%, open again. */
    fun blink(t: Float): Float = when {
        t < 0.92f -> 1f
        t < 0.95f -> 1f - 0.9f * ((t - 0.92f) / 0.03f)
        t < 0.98f -> 0.1f + 0.9f * ((t - 0.95f) / 0.03f)
        else -> 1f
    }
}

/**
 * Remembers which thread entries were on screen, so only those that arrive while it's open
 * animate (M4, M5). Read and written during composition: nothing observes it.
 */
internal class EntranceTracker {
    private var known: Set<String>? = null
    private val delays = HashMap<String, Int>()

    /** The entrance delay of each entry still to play, given the thread's [keys] (oldest first). */
    fun update(keys: List<String>): Map<String, Int> {
        delays.putAll(Motion.entrances(keys, known))
        known = (known ?: emptySet()) + keys
        return delays
    }
}

/**
 * Whether motion is off: "Remove animations" (animator duration scale 0, read again when the
 * app comes back) or [Agent44Motion.animate] turned off.
 */
@Composable
internal fun reduceMotion(): Boolean {
    val context = LocalContext.current
    fun read() = !Agent44Motion.animate ||
        android.provider.Settings.Global.getFloat(context.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    var reduced by remember(context) { mutableStateOf(read()) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, context) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) reduced = read() }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    return reduced
}

/** What an entrance looks like: rise (dp), starting scale, and where it scales from. */
internal enum class EnterKind(val rise: Float, val scale: Float) {
    /** A message from the team or the AI agent (M4). */
    MESSAGE(8f, 0.98f),

    /** The user's own message (M5). */
    MINE(12f, 0.98f),

    /** A quick-reply chip (M9). */
    CHIP(6f, 1f),

    /** A tab's page (M3). */
    TAB(4f, 1f),

    /** A dialog, card, typing row or pill (M6, M10, M13). */
    POP(0f, 0.96f),

    /** The unread badge, on the settle spring (M13). */
    BADGE(0f, 0.6f),

    /** Just a fade (failed rows, content after a skeleton). */
    FADE(0f, 1f),
}

/**
 * Plays [kind]'s entrance once when this first composes, after [delayMillis], if [animate].
 * Under reduced motion it's a [Motion.MICRO] fade with no movement.
 */
internal fun Modifier.enter(
    kind: EnterKind,
    animate: Boolean = true,
    delayMillis: Int = 0,
    origin: TransformOrigin = TransformOrigin.Center,
): Modifier = composed {
    val reduced = reduceMotion()
    val progress = remember { Animatable(if (animate) 0f else 1f) }
    LaunchedEffect(Unit) {
        if (progress.value >= 1f) return@LaunchedEffect
        if (delayMillis > 0 && !reduced) delay(delayMillis.toLong())
        when {
            reduced -> progress.animateTo(1f, tween(Motion.MICRO))
            kind == EnterKind.BADGE -> progress.animateTo(1f, Motion.settle())
            else -> progress.animateTo(1f, tween(Motion.SHORT, easing = Motion.Enter))
        }
    }
    val rise = with(LocalDensity.current) { kind.rise.dp.toPx() }
    graphicsLayer {
        val p = progress.value
        alpha = if (kind == EnterKind.BADGE && !reduced) (p * 2).coerceIn(0f, 1f) else p.coerceIn(0f, 1f)
        if (!reduced) {
            translationY = (1 - p) * rise
            val s = kind.scale + (1 - kind.scale) * p
            scaleX = s
            scaleY = s
            transformOrigin = origin
        }
    }
}

/** Presses to [scale] while [interaction] is pressed and springs back on [Motion.settle] (M11, M14, chips). */
internal fun Modifier.pressScale(interaction: InteractionSource, scale: Float = Motion.PRESS): Modifier = composed {
    val pressed by interaction.collectIsPressedAsState()
    val reduced = reduceMotion()
    val value by animateFloatAsState(
        if (pressed && !reduced) scale else 1f,
        if (pressed) tween(Motion.MICRO, easing = Motion.Enter) else Motion.settle(),
        label = "press",
    )
    graphicsLayer {
        scaleX = value
        scaleY = value
    }
}

/** An endless 0..1 loop over [millis] on [easing], or null when motion is off. */
@Composable
internal fun loopProgress(millis: Int, easing: Easing, reverse: Boolean, label: String): Float? {
    if (reduceMotion()) return null
    val transition = rememberInfiniteTransition(label = label)
    val spec: InfiniteRepeatableSpec<Float> = infiniteRepeatable(
        tween(if (reverse) millis / 2 else millis, easing = easing),
        if (reverse) RepeatMode.Reverse else RepeatMode.Restart,
    )
    return transition.animateFloat(0f, 1f, spec, label = label).value
}

/** A placeholder block that pulses (opacity 1 to 0.5 over 1.2 s), still under reduced motion. */
@Composable
internal fun SkeletonBlock(modifier: Modifier, pulse: Float, shape: androidx.compose.ui.graphics.Shape = RoundedCornerShape(10.dp)) {
    val palette = LocalPalette.current
    Box(modifier.graphicsLayer { alpha = 1f - 0.5f * pulse }.background(palette.chip, shape))
}

/**
 * The first load's placeholder (M12): rows shaped like the content, shown only after
 * [Motion.SKELETON_DELAY] so a fast load never flashes it.
 */
@Composable
internal fun SkeletonList(modifier: Modifier = Modifier, rows: Int = 5) {
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(Motion.SKELETON_DELAY)
        visible = true
    }
    if (!visible) {
        Box(modifier)
        return
    }
    val pulse = loopProgress(Motion.SKELETON_PULSE, Motion.Move, reverse = true, label = "skeleton") ?: 0f
    Column(modifier.padding(16.dp).clearAndSetSemantics {}.enter(EnterKind.FADE), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        repeat(rows) { i ->
            Row {
                SkeletonBlock(Modifier.size(40.dp), pulse, CircleShape)
                Spacer(Modifier.size(12.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SkeletonBlock(Modifier.fillMaxWidth(if (i % 2 == 0) 0.6f else 0.45f).height(14.dp), pulse)
                    SkeletonBlock(Modifier.fillMaxWidth(if (i % 2 == 0) 0.9f else 0.75f).height(12.dp), pulse)
                }
            }
        }
    }
}

/** The settle spring's damping, for tests: 2·ζ·√(k·m). */
internal val settleDamping: Float get() = 2f * Motion.SETTLE_DAMPING * kotlin.math.sqrt(Motion.SETTLE_STIFFNESS)
