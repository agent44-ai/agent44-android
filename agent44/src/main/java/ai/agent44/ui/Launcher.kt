package ai.agent44.ui

import android.content.Context
import android.util.AttributeSet
import ai.agent44.Agent44
import ai.agent44.R
import ai.agent44.model.LauncherPosition
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.AbstractComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * The round chat button, the AI agent's eyes on the brand colour: shows the unread count, and a tap opens the chat. Put it in the
 * corner of any screen; [Agent44.launcherAlignment] says which corner the dashboard picked.
 * It hides while the SDK is off.
 */
@Composable
fun Agent44Launcher(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null) {
    val disabled by Agent44.disabled.collectAsState()
    val settings by Agent44.settings.collectAsState()
    val unread by Agent44.unreadCount.collectAsState()
    if (disabled) return
    val context = LocalContext.current
    SdkTheme(Agent44.theme, settings?.brandColor) {
        val palette = LocalPalette.current
        val strings = context.getString(R.string.a44_chat_with_us)
        val label = if (unread > 0) context.getString(R.string.a44_message_label, strings, context.resources.getQuantityString(R.plurals.a44_unread_conversations, unread, unread)) else strings
        val interaction = remember { MutableInteractionSource() }
        Box(modifier.defaultMinSize(minWidth = 60.dp, minHeight = 60.dp)) {
            // Presses to 0.94 and springs back (M14); the eyes blink a few times once it appears (M8).
            Surface(
                Modifier.size(56.dp).align(Alignment.Center).pressScale(interaction).semantics { contentDescription = label }
                    .clip(CircleShape)
                    .clickable(interaction, LocalIndication.current, role = Role.Button) { onClick?.invoke() ?: Agent44.openChat(context) },
                shape = CircleShape, color = palette.brand, shadowElevation = 6.dp,
            ) {
                Box(contentAlignment = Alignment.Center) { HorizonEyes(palette.onBrand, 28.dp, blinks = Motion.LAUNCHER_BLINKS) }
            }
            // Grows with the count and the font size; the button's label carries the count for TalkBack.
            // Pops in from 0.6 on the settle spring when it appears (M13).
            UnreadBadge(
                unread, Modifier.align(Alignment.TopEnd).offset(x = 2.dp, y = (-2).dp).clearAndSetSemantics {}.enter(EnterKind.BADGE),
                size = 20.dp, ring = Color.White,
            )
        }
    }
}

/** Which bottom corner the launcher belongs in, as set in the dashboard (Settings › Messenger). */
val Agent44.launcherAlignment: Alignment
    get() = if (settings.value?.position == LauncherPosition.LEFT) Alignment.BottomStart else Alignment.BottomEnd

/**
 * [Agent44Launcher] for View-based layouts:
 *
 * ```xml
 * <ai.agent44.ui.Agent44LauncherView
 *     android:layout_width="wrap_content"
 *     android:layout_height="wrap_content"
 *     android:layout_gravity="bottom|end"
 *     android:layout_margin="16dp" />
 * ```
 *
 * Needs an AndroidX activity (`AppCompatActivity` or `ComponentActivity`).
 */
class Agent44LauncherView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null, defStyle: Int = 0) :
    AbstractComposeView(context, attrs, defStyle) {
    @Composable
    override fun Content() = Agent44Launcher()
}
