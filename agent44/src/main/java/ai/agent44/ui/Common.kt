package ai.agent44.ui

import ai.agent44.R
import ai.agent44.core.POWERED_BY_URL
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.unit.TextUnit
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.launch
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** The widest the content gets on tablets: wider screens centre it. */
internal val MaxContentWidth = 600.dp
internal val Gutter = 20.dp

/** The widest the messenger's two-column home gets on tablets. */
internal val WideContentWidth = 960.dp

/** From this width the messenger has a rail at the side instead of the bar at the bottom, and the home has two columns (Flutter's `messengerRailWidth`). */
internal val RailBreakpoint = 600.dp

/** How wide [ContentColumn]s get: [MaxContentWidth], or [WideContentWidth] beside the messenger's rail, where every tab has the home's column (so the close button stays put). */
internal val LocalContentWidth = compositionLocalOf { MaxContentWidth }

/** [content] centred and no wider than [maxWidth]. */
@Composable
internal fun ContentColumn(modifier: Modifier = Modifier, maxWidth: Dp = LocalContentWidth.current, content: @Composable () -> Unit) {
    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
        Box(Modifier.widthIn(max = maxWidth).fillMaxWidth()) { content() }
    }
}

/** A [ContentColumn] for a list whose content padding is already [gutter] wide, so its items line up with the title above it. */
@Composable
internal fun ListColumn(gutter: Dp = Gutter, content: @Composable () -> Unit) = ContentColumn(maxWidth = LocalContentWidth.current - gutter * 2, content = content)

/**
 * [content] with pull to refresh: [onRefresh] runs while the spinner shows. The content
 * must scroll (a lazy list or a vertical scroll) for the pull to reach it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun Refreshable(onRefresh: suspend () -> Unit, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val coroutines = rememberCoroutineScope()
    var refreshing by remember { mutableStateOf(false) }
    PullToRefreshBox(
        isRefreshing = refreshing,
        onRefresh = {
            if (!refreshing) {
                coroutines.launch {
                    refreshing = true
                    try {
                        onRefresh()
                    } finally {
                        refreshing = false
                    }
                }
            }
        },
        modifier = modifier,
    ) { content() }
}

/**
 * The unread count on a red pill: at least [size] round, wider for two digits, and
 * growing with the system's font size so the number is never cut off. Over 99 it's "99+".
 */
@Composable
internal fun UnreadBadge(count: Int, modifier: Modifier = Modifier, size: Dp = 18.dp, ring: Color? = null) {
    if (count <= 0) return
    val shape = RoundedCornerShape(50)
    val base = modifier.defaultMinSize(minWidth = size, minHeight = size).clip(shape)
    Box(
        (if (ring != null) base.border(2.dp, ring, shape) else base).background(Color(0xFFE53935)).padding(horizontal = 5.dp, vertical = 1.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            unreadBadgeText(count, stringResource(R.string.a44_badge_overflow)),
            color = Color.White,
            fontSize = 10.sp,
            lineHeight = 12.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
        )
    }
}

/** The badge's text: the count, or [overflow] ("99+") over 99. */
internal fun unreadBadgeText(count: Int, overflow: String = "99+"): String = if (count > 99) overflow else count.toString()

/** A green dot and "Online" on the faint brand colour: the team (or the AI agent) answers now. Flutter's `OnlinePill`. */
@Composable
internal fun OnlinePill(label: String) {
    val palette = LocalPalette.current
    Row(
        Modifier.defaultMinSize(minHeight = 24.dp).clip(RoundedCornerShape(12.dp)).background(palette.brandTint).padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Green, as on the home: the brand colour can be red, which reads as offline.
        Box(Modifier.size(6.dp).clip(CircleShape).background(Color(0xFF2FD072)))
        Spacer(Modifier.width(6.dp))
        Text(label, color = palette.onBrandTint, fontSize = 12.sp, lineHeight = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

/** A near-black pill as wide as its label: "Try again" under an error. */
@Composable
internal fun FilledPillButton(label: String, modifier: Modifier = Modifier, icon: ImageVector? = null, onClick: () -> Unit) {
    val palette = LocalPalette.current
    Button(
        onClick = onClick,
        modifier = modifier.defaultMinSize(minHeight = 44.dp),
        shape = RoundedCornerShape(14.dp),
        colors = ButtonDefaults.buttonColors(containerColor = palette.strong, contentColor = palette.onStrong),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp),
    ) {
        if (icon != null) {
            GlyphIcon(icon, 18.dp, palette.onStrong)
            Spacer(Modifier.width(8.dp))
        }
        Text(label, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
internal fun GlyphIcon(glyph: ImageVector, size: Dp = 20.dp, tint: Color = LocalPalette.current.text, description: String? = null) {
    Icon(glyph, contentDescription = description, tint = tint, modifier = Modifier.size(size))
}

/** A grey round close button (or back, inside a stack of screens). */
@Composable
internal fun CloseButton(back: Boolean = false, onClick: () -> Unit) {
    val palette = LocalPalette.current
    val scope = LocalScope.current
    IconButton(
        onClick = onClick,
        modifier = Modifier.size(44.dp),
        colors = IconButtonDefaults.iconButtonColors(containerColor = palette.chip, contentColor = palette.text),
    ) {
        GlyphIcon(if (back) Glyphs.back else Glyphs.close, 20.dp, palette.text, scope.strings.get(if (back) R.string.a44_back else R.string.a44_close))
    }
}

/** A white round button: the chat's header buttons. */
@Composable
internal fun RoundButton(glyph: ImageVector, description: String, onClick: () -> Unit) {
    val palette = LocalPalette.current
    IconButton(
        onClick = onClick,
        modifier = Modifier.size(44.dp),
        colors = IconButtonDefaults.iconButtonColors(containerColor = palette.card, contentColor = palette.text),
    ) { GlyphIcon(glyph, 20.dp, palette.text, description) }
}

/** A tab's large title ("Messages", "Help"…) with the close button at the end; on a pushed screen, [SmallTopBar]: back at the start. */
@Composable
internal fun TitleBar(title: String, onClose: (() -> Unit)? = LocalScope.current.closeAction(), back: Boolean = LocalScope.current.canGoBack()) {
    if (back && onClose != null) {
        SmallTopBar(title)
        return
    }
    val palette = LocalPalette.current
    val wide = LocalContentWidth.current > MaxContentWidth
    Row(
        // As far down as the wide home's, whose close button is in the same place.
        Modifier.fillMaxWidth().padding(start = Gutter, end = Gutter, top = if (wide) 28.dp else 12.dp).defaultMinSize(minHeight = 44.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            title,
            modifier = Modifier.weight(1f).semantics { heading() },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            color = palette.text,
            fontSize = 28.sp,
            lineHeight = 34.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = (-0.56).sp,
        )
        if (onClose != null) CloseButton(onClick = onClose)
    }
}

/** A plain header for screens inside the messenger: back, a title, and actions. */
@Composable
internal fun SmallTopBar(title: String, actions: @Composable () -> Unit = {}) {
    // Pushed screens: back at the start and a small title that wraps to a second line
    // rather than cutting off a long name.
    val palette = LocalPalette.current
    val scope = LocalScope.current
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp).defaultMinSize(minHeight = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        scope.closeAction()?.let { CloseButton(back = scope.canGoBack(), onClick = it) }
        Spacer(Modifier.width(12.dp))
        Text(
            title,
            modifier = Modifier.weight(1f).semantics { heading() },
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            color = palette.text,
            fontSize = 17.sp,
            lineHeight = 22.sp,
            fontWeight = FontWeight.SemiBold,
        )
        actions()
    }
}

/** The small grey label over a section ("Recent message", "Popular articles"…). */
@Composable
internal fun SectionLabel(text: String) {
    Text(
        text,
        modifier = Modifier.padding(bottom = 8.dp).semantics { heading() },
        color = LocalPalette.current.muted,
        fontSize = 13.sp,
        lineHeight = 18.sp,
        fontWeight = FontWeight.Medium,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

/** A white card with a hairline border, holding [rows] with a divider between them. */
@Composable
internal fun SdkCard(modifier: Modifier = Modifier, rows: List<@Composable () -> Unit>) {
    val palette = LocalPalette.current
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = palette.card,
        border = BorderStroke(1.dp, palette.border),
    ) {
        Column {
            rows.forEachIndexed { i, row ->
                if (i > 0) HorizontalDivider(thickness = 1.dp, color = palette.divider)
                row()
            }
        }
    }
}

/** One row of a [SdkCard]: an optional icon, a title, a subtitle, and a chevron (or [trailing]). */
@Composable
internal fun CardRow(
    title: String,
    subtitle: String? = null,
    icon: ImageVector? = null,
    iconTint: Color? = null,
    trailing: (@Composable () -> Unit)? = null,
    onClick: () -> Unit,
) {
    val palette = LocalPalette.current
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).defaultMinSize(minHeight = 52.dp)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            GlyphIcon(icon, 20.dp, iconTint ?: palette.muted)
            Spacer(Modifier.width(12.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, color = palette.text, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (!subtitle.isNullOrEmpty()) {
                Spacer(Modifier.height(2.dp))
                Text(subtitle, color = palette.muted, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        Spacer(Modifier.width(12.dp))
        if (trailing != null) trailing() else GlyphIcon(Glyphs.chevron, 18.dp, palette.muted)
    }
}

/** The main button: near-black pill ("Send us a message"). */
@Composable
internal fun StrongButton(label: String, modifier: Modifier = Modifier, icon: ImageVector? = Glyphs.send, enabled: Boolean = true, onClick: () -> Unit) {
    val palette = LocalPalette.current
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.fillMaxWidth().defaultMinSize(minHeight = 52.dp),
        shape = RoundedCornerShape(14.dp),
        colors = ButtonDefaults.buttonColors(containerColor = palette.strong, contentColor = palette.onStrong),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 14.dp),
    ) {
        Text(label, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f, fill = false), maxLines = 2)
        if (icon != null) {
            Spacer(Modifier.width(10.dp))
            GlyphIcon(icon, 18.dp, palette.onStrong)
        }
    }
}

/** A brand-coloured pill button (in-app messages). */
@Composable
internal fun BrandButton(label: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    val palette = LocalPalette.current
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.fillMaxWidth().defaultMinSize(minHeight = 50.dp),
        shape = RoundedCornerShape(14.dp),
        colors = ButtonDefaults.buttonColors(containerColor = palette.brand, contentColor = palette.onBrand),
    ) { Text(label, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center) }
}

@Composable
internal fun QuietButton(label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    TextButton(onClick = onClick, modifier = modifier.defaultMinSize(minHeight = 44.dp)) {
        Text(label, color = LocalPalette.current.muted, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun LoadingView(modifier: Modifier = Modifier.fillMaxSize()) {
    // Placeholder rows after 300 ms, pulsing, rather than a spinner (M12).
    SkeletonList(modifier)
}

/** What went wrong, in words the user understands, with "Try again". */
@Composable
internal fun ErrorView(error: Throwable, modifier: Modifier = Modifier.fillMaxSize(), onRetry: (() -> Unit)?) {
    if (error is ai.agent44.core.Agent44Exception && error.isInvalidKey) {
        KeySetupView(stringResource(R.string.a44_key_setup_refused, error.message.orEmpty()), modifier)
        return
    }
    val palette = LocalPalette.current
    val scope = LocalScope.current
    val offline = error is ai.agent44.core.Agent44Exception && error.isNetworkError
    Column(modifier.padding(32.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        // Offline has its own icon: it's the connection, not the app, and trying again later helps.
        GlyphIcon(if (offline) Glyphs.offline else Glyphs.error, 40.dp, palette.muted)
        Spacer(Modifier.height(12.dp))
        Text(scope.describe(error), color = palette.text, fontSize = 15.sp, textAlign = TextAlign.Center)
        if (onRetry != null) {
            Spacer(Modifier.height(16.dp))
            FilledPillButton(scope.strings.get(R.string.a44_retry), icon = Glyphs.refresh, onClick = onRetry)
        }
    }
}

/** How to get a key: the same steps in every SDK, for developers (string resources, so apps can translate them). */
private val keySteps = listOf(
    R.string.a44_key_setup_step_1,
    R.string.a44_key_setup_step_2,
    R.string.a44_key_setup_step_3,
    R.string.a44_key_setup_step_4,
)

/**
 * In place of a screen when the app's public SDK key is missing, malformed or refused:
 * what's wrong and, in debuggable builds, how to get a key. Release builds say only that
 * support isn't available, since the steps are for the app's developers.
 *
 * Needs no [LocalScope]: it shows when the SDK couldn't start. The same as the Flutter
 * SDK's `KeySetupView`: change both. [problem] is for developers. Its words are string
 * resources (`a44_support_unavailable`, `a44_key_setup_*`), read without [LocalScope].
 */
@Composable
internal fun KeySetupView(problem: String, modifier: Modifier = Modifier.fillMaxSize(), onClose: (() -> Unit)? = null) {
    val palette = LocalPalette.current
    val context = LocalContext.current
    val debuggable = remember(context) { (context.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0 }
    val danger = Color(0xFFD92D20)
    Column(modifier.background(palette.page).statusBarsPadding().navigationBarsPadding()) {
        if (onClose != null) {
            Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.End) {
                IconButton(
                    onClick = onClose,
                    modifier = Modifier.size(44.dp),
                    colors = IconButtonDefaults.iconButtonColors(containerColor = palette.chip, contentColor = palette.text),
                ) { GlyphIcon(Glyphs.close, 20.dp, palette.text, stringResource(R.string.a44_close)) }
            }
        }
        if (!debuggable) {
            Column(Modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                GlyphIcon(Glyphs.error, 40.dp, palette.muted)
                Spacer(Modifier.height(12.dp))
                Text(stringResource(R.string.a44_support_unavailable), color = palette.text, fontSize = 15.sp, textAlign = TextAlign.Center)
            }
            return@Column
        }
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(28.dp)) {
            GlyphIcon(Glyphs.error, 40.dp, danger)
            Spacer(Modifier.height(16.dp))
            Text(stringResource(R.string.a44_key_setup_title), color = palette.text, fontSize = 24.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            Text(problem, color = danger, fontSize = 14.sp)
            Spacer(Modifier.height(20.dp))
            Text(stringResource(R.string.a44_key_setup_how), color = palette.text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            keySteps.forEachIndexed { i, step ->
                Row(Modifier.padding(bottom = 8.dp)) {
                    Text(stringResource(R.string.a44_step_number, i + 1), color = palette.muted, fontSize = 14.sp, modifier = Modifier.widthIn(min = 22.dp).padding(end = 4.dp))
                    Text(stringResource(step), color = palette.text, fontSize = 14.sp)
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(stringResource(R.string.a44_key_setup_debug_only), color = palette.muted, fontSize = 12.sp)
        }
    }
}

@Composable
internal fun EmptyView(text: String, glyph: ImageVector = Glyphs.chat, modifier: Modifier = Modifier.fillMaxWidth()) {
    val palette = LocalPalette.current
    Column(modifier.padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        GlyphIcon(glyph, 36.dp, palette.muted)
        Spacer(Modifier.height(10.dp))
        Text(text, color = palette.muted, fontSize = 15.sp, textAlign = TextAlign.Center)
    }
}

/** A round avatar: the image, else the name's initial on the brand tint. */
@Composable
internal fun Avatar(url: String?, name: String?, size: Dp = 32.dp, modifier: Modifier = Modifier) {
    val palette = LocalPalette.current
    val initial = name?.trim()?.firstOrNull()?.uppercase() ?: "?"
    Box(
        modifier.size(size).clip(CircleShape).background(palette.brandTint).border(1.dp, palette.card, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Text(initial, color = palette.onBrandTint, fontSize = (size.value * 0.42f).sp, fontWeight = FontWeight.SemiBold)
        if (!url.isNullOrEmpty()) RemoteImage(url, null, Modifier.size(size).clip(CircleShape), targetPx = (size.value * 3).toInt())
    }
}

/**
 * A soft wash of the brand colour spreading from the top end corner (the right, or the
 * left in right-to-left layouts) and fading out within [reach] of it. Fills [modifier]'s
 * bounds.
 *
 * The same as the Flutter SDK's `BrandGradient` (lib/src/ui/messenger/messenger_style.dart): change both.
 */
@Composable
internal fun BrandGradient(modifier: Modifier, reach: Dp = 420.dp) {
    val palette = LocalPalette.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val color = palette.brand
    val alpha = if (palette.dark) 0.24f else 0.2f
    Canvas(modifier) {
        if (size.width <= 0f || size.height <= 0f) return@Canvas
        val radius = min(max(size.width, size.height), reach.toPx())
        // Strong in the corner, then a long, soft tail.
        drawRect(
            Brush.radialGradient(
                0f to color.copy(alpha = alpha),
                0.3f to color.copy(alpha = alpha * 0.55f),
                0.65f to color.copy(alpha = alpha * 0.18f),
                1f to color.copy(alpha = 0f),
                center = Offset(if (rtl) 0f else size.width, 0f),
                radius = radius,
            ),
        )
    }
}

/** A layer of [BrandDots]: where its grid starts, the size of a cell (dp), its dots' opacity and its twinkle. */
private class DotLayer(val dx: Float, val dy: Float, val width: Float, val height: Float, val alpha: Float, val seconds: Float?, val delay: Float)

/** How faint a twinkling layer gets, as a share of its own opacity. */
private const val TWINKLE_LOW = 0.25f

/** Overlapping grids of different sizes make an uneven scatter, over a faint even grid that stays still. */
private val dotLayers = listOf(
    DotLayer(0f, 0f, 24f, 36f, 0.3f, 3.2f, 0.4f),
    DotLayer(12f, 12f, 36f, 24f, 0.3f, 4.1f, 2.3f),
    DotLayer(24f, 24f, 36f, 60f, 0.3f, 3.6f, 1.2f),
    DotLayer(12f, 0f, 60f, 36f, 0.3f, 4.6f, 3.1f),
    DotLayer(36f, 12f, 48f, 84f, 0.3f, 3.9f, 0.9f),
    DotLayer(0f, 36f, 84f, 60f, 0.3f, 5.0f, 2.7f),
    DotLayer(48f, 48f, 60f, 84f, 0.3f, 4.3f, 1.8f),
    DotLayer(0f, 0f, 12f, 12f, 0.16f, null, 0f),
)

/**
 * Dots of the brand colour scattered on a 12dp grid, fading out from the top end corner,
 * and twinkling: each grid of the scatter fades to a quarter of itself and back on its own
 * beat, so it shimmers without moving. Still when animations are off in the system settings.
 *
 * The same pattern and beats as the Flutter SDK's `BrandDots` and the dashboard's
 * `brandDotLayers()` (agent44-nextjs, lib/engagement/sdk-look.ts): change them all.
 */
/** Whether [BrandDots] twinkle. The SDK's Compose tests turn it off: an endless animation never lets them idle. */
internal var brandDotsAnimate = true

@Composable
internal fun BrandDots(modifier: Modifier) {
    val palette = LocalPalette.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val context = LocalContext.current
    fun animationsOn() = brandDotsAnimate &&
        android.provider.Settings.Global.getFloat(context.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) != 0f
    var moving by remember(context) { mutableStateOf(animationsOn()) }
    // "Remove animations" can change while the app is in the background: read it again on return.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, context) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) moving = animationsOn() }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    // Seconds since the screen opened, ticking once a frame while moving.
    val time = remember { mutableFloatStateOf(0f) }
    if (moving) {
        LaunchedEffect(Unit) {
            val start = withFrameNanos { it }
            while (true) withFrameNanos { time.floatValue = (it - start) / 1_000_000_000f }
        }
    }
    Box(modifier) {
        for (layer in dotLayers) {
            val seconds = layer.seconds
            // Each layer is drawn once; only its alpha changes per frame, in the draw phase.
            val layerModifier = if (seconds == null || !moving) {
                Modifier.matchParentSize()
            } else {
                Modifier.matchParentSize().graphicsLayer {
                    val phase = ((time.floatValue + layer.delay) % (seconds * 2)) / seconds
                    val progress = if (phase < 1f) phase else 2f - phase
                    val eased = 0.5f - 0.5f * cos(PI.toFloat() * progress)
                    alpha = 1f + (TWINKLE_LOW - 1f) * eased
                }
            }
            Canvas(layerModifier) { drawDotLayer(layer, palette.brand, rtl) }
        }
    }
}

private fun DrawScope.drawDotLayer(layer: DotLayer, color: Color, rtl: Boolean) {
    if (size.width <= 0f || size.height <= 0f) return
    val d = density
    val inset = 6f * d
    val r = 1.4f * d
    // Fully drawn in the corner, gone at 80% of the way to the opposite one.
    val fade = 0.8f * sqrt(size.width * size.width + size.height * size.height)
    var y = layer.dy * d + inset
    while (y < size.height + r) {
        var x = layer.dx * d + inset
        while (x < size.width + r) {
            val fromEnd = size.width - x
            val strength = 1f - sqrt(fromEnd * fromEnd + y * y) / fade
            if (strength > 0f) {
                drawCircle(color.copy(alpha = color.alpha * layer.alpha * strength), r, Offset(if (rtl) size.width - x else x, y))
            }
            x += layer.width * d
        }
        y += layer.height * d
    }
}

/** How tall [BrandBackdrop]'s gradient and dots are: taller than the gradient's reach, so it fades out first. */
internal val BrandBackdropHeight = 440.dp

/**
 * The backdrop every SDK screen sits on, as on the messenger's home: the page colour
 * (unless [fill] is false), then [BrandGradient] and [BrandDots] in the top end corner.
 *
 * The same as the Flutter SDK's `BrandBackdrop`: change both.
 */
@Composable
internal fun BrandBackdrop(modifier: Modifier = Modifier, fill: Boolean = true) {
    val palette = LocalPalette.current
    Box(if (fill) modifier.background(palette.page) else modifier) {
        BrandGradient(Modifier.fillMaxWidth().height(BrandBackdropHeight))
        BrandDots(Modifier.fillMaxWidth().height(BrandBackdropHeight))
    }
}

/** "Powered by agent44", a link to agent44.ai ([POWERED_BY_URL]) opened in the browser. */
@Composable
internal fun PoweredBy() {
    val palette = LocalPalette.current
    val scope = LocalScope.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
        modifier = Modifier.fillMaxWidth().wrapContentWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable { scope.openLink(POWERED_BY_URL) }
            .semantics(mergeDescendants = true) {}
            .defaultMinSize(minHeight = 44.dp)
            .padding(horizontal = 8.dp),
    ) {
        Text(scope.strings.get(R.string.a44_powered_by), color = palette.muted, fontSize = 12.sp)
        Spacer(Modifier.width(4.dp))
        Text("agent44", color = palette.text, fontSize = 12.sp, fontWeight = FontWeight.Bold)
    }
}

/** A small pill (the AI badge, changelog labels). */
@Composable
internal fun Pill(text: String, background: Color = LocalPalette.current.brandTint, color: Color = LocalPalette.current.onBrandTint) {
    Text(
        text,
        modifier = Modifier.clip(RoundedCornerShape(50)).background(background).padding(horizontal = 6.dp, vertical = 1.dp),
        color = color,
        fontSize = 11.sp,
        fontWeight = FontWeight.SemiBold,
        maxLines = 1,
    )
}

private val greetingEmoji = Regex("[\\x{1F000}-\\x{1FAFF}\\x{2300}-\\x{23FF}\\x{2600}-\\x{27BF}\\x{2B00}-\\x{2BFF}\\x{FE0F}\\x{200D}\\x{20E3}\\x{E0020}-\\x{E007F}]")

/**
 * The workspace's greeting without emoji, which not every device's fonts draw, ending in
 * "!" where the emoji ended it: "Hi there 👋" is "Hi there!". [fallback] when nothing is
 * left. The same as the Flutter SDK's `plainGreeting`.
 */
internal fun plainGreeting(greeting: String, fallback: String): String {
    val text = greeting.replace(greetingEmoji, "").replace(Regex("\\s+"), " ")
        .replace(Regex(" ([.,!?…:;])"), "$1").trim()
    if (text.isEmpty()) return fallback
    return if (text.last() in ".!?…。！？") text else "$text!"
}

/** Whether the greeting gets the waving hand: it had 👋, or there's none and the default stands in. */
internal fun greetingWaves(greeting: String): Boolean =
    greeting.contains("\uD83D\uDC4B") || greeting.replace(greetingEmoji, "").isBlank()

/**
 * The workspace's greeting as [plainGreeting], with the SDK's own waving hand
 * (R.drawable.a44_wave, from wave.svg) after it when [greetingWaves].
 */
@Composable
internal fun GreetingText(
    greeting: String,
    color: Color,
    fontSize: TextUnit,
    lineHeight: TextUnit = TextUnit.Unspecified,
    fontWeight: FontWeight = FontWeight.Medium,
    textAlign: TextAlign? = null,
) {
    val scope = LocalScope.current
    val text = plainGreeting(greeting, scope.strings.get(R.string.a44_home_greeting))
    if (!greetingWaves(greeting)) {
        Text(text, color = color, fontSize = fontSize, lineHeight = lineHeight, fontWeight = fontWeight, textAlign = textAlign)
        return
    }
    val hand = (fontSize.value * 1.05f).sp
    Text(
        buildAnnotatedString {
            append("$text ")
            appendInlineContent("wave", "👋")
        },
        color = color,
        fontSize = fontSize,
        lineHeight = lineHeight,
        fontWeight = fontWeight,
        textAlign = textAlign,
        inlineContent = mapOf(
            "wave" to InlineTextContent(Placeholder(hand, hand, PlaceholderVerticalAlign.TextCenter)) {
                Image(painterResource(R.drawable.a44_wave), contentDescription = null, modifier = Modifier.fillMaxSize())
            },
        ),
    )
}
