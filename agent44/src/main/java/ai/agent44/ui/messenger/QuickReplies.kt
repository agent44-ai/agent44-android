package ai.agent44.ui.messenger

import ai.agent44.model.PickerChoice
import ai.agent44.model.PickerContent
import ai.agent44.ui.EnterKind
import ai.agent44.ui.LocalPalette
import ai.agent44.ui.Motion
import ai.agent44.ui.enter
import ai.agent44.ui.pressScale
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * A question's choices as chips over the message box (a picker with
 * [ai.agent44.model.PickerStyle.QUICK_REPLIES]): shown for the newest message only, until
 * it's answered. A tap sends the choice's label as the user's message; typing works too.
 * While that answer is on its way the tapped chip keeps its look and the others fade out (M9).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun QuickReplies(picker: PickerContent, enabled: Boolean, onChoose: (PickerChoice) -> Unit) {
    val palette = LocalPalette.current
    // The tapped chip's value, until its answer is sent; the chips come back if it couldn't be.
    var chosen by remember(picker) { mutableStateOf<String?>(null) }
    LaunchedEffect(enabled) { if (enabled) chosen = null }
    FlowRow(
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 8.dp)
            .semantics(mergeDescendants = false) { contentDescription = picker.text },
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        picker.choices.forEachIndexed { i, choice ->
            // Rise in 30 ms apart (M9); a press dips the chip to 0.97.
            val interaction = remember { MutableInteractionSource() }
            val isChosen = chosen == choice.value
            val leaving = chosen != null && !isChosen
            val alpha by animateFloatAsState(
                if (leaving) 0f else 1f,
                tween(Motion.MICRO, easing = Motion.Leave),
                label = "chip",
            )
            Surface(
                onClick = {
                    chosen = choice.value
                    onChoose(choice)
                },
                enabled = enabled && chosen == null,
                interactionSource = interaction,
                shape = CircleShape,
                color = palette.card,
                border = BorderStroke(1.dp, palette.brand.copy(alpha = 0.45f)),
                // 44dp to tap, whatever the label's size.
                modifier = Modifier.enter(EnterKind.CHIP, delayMillis = i * Motion.CHIP_STAGGER)
                    .alpha(alpha)
                    .then(if (leaving) Modifier.clearAndSetSemantics {} else Modifier)
                    .pressScale(interaction, Motion.CHIP_PRESS).defaultMinSize(minHeight = 44.dp),
            ) {
                Text(
                    listOfNotNull(choice.icon, choice.label).joinToString(" "),
                    color = if (enabled || isChosen) palette.brandText else palette.muted,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                )
            }
        }
    }
}
