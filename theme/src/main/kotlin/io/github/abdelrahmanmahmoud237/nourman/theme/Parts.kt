// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.theme

import androidx.compose.foundation.Image
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

/** One line of text, cut off with dots. Set [lines] for more. */
@Composable
fun Text(
    text: String, modifier: Modifier = Modifier, style: TextStyle = Nour.type.body, color: Color = Color.Unspecified, lines: Int = 1,
) = BasicText(
    text, modifier, style = style.copy(color = if (color.isSpecified) color else Nour.colors.text), maxLines = lines,
    overflow = TextOverflow.Ellipsis,
)

@Composable
fun Wordmark(gray: String, white: String, modifier: Modifier = Modifier) = BasicText(
    buildAnnotatedString {
        withStyle(SpanStyle(color = Nour.colors.brandGray)) { append(gray) }
        withStyle(SpanStyle(color = Nour.colors.text)) { append(white) }
    },
    modifier, style = Nour.type.brand, maxLines = 1, autoSize = TextAutoSize.StepBased(8.sp, Nour.type.brand.fontSize, 0.5.sp),
)

@Composable
fun Icon(icon: Glyph, tint: Color = Nour.colors.text, size: Dp = 22.dp, modifier: Modifier = Modifier) =
    Image(rememberVectorPainter(icon.vector(Nour.look.icons)), null, modifier.size(size), colorFilter = ColorFilter.tint(tint))

/** [state] is spoken after the label, for example "On". */
@Composable
fun IconButton(
    icon: Glyph, label: String, modifier: Modifier = Modifier, size: Dp = 48.dp, iconSize: Dp = 22.dp,
    tint: Color = Nour.colors.text, state: String? = null, outlined: Boolean = false, enabled: Boolean = true, onClick: () -> Unit,
) = Box(
    modifier.size(size).then(if (outlined) Modifier.border(1.dp, tint, Nour.shape) else Modifier)
        .clickable(enabled, role = Role.Button, onClick = onClick)
        .semantics { contentDescription = label; if (state != null) stateDescription = state },
    Alignment.Center,
) { Icon(icon, if (enabled) tint else Nour.colors.line, iconSize) }

/** [active] marks a choice that is on; leave it null for a plain action. */
@Composable
fun TextButton(label: String, modifier: Modifier = Modifier, icon: Glyph? = null, active: Boolean? = null, onClick: () -> Unit) {
    val colors = Nour.colors
    Row(
        modifier.border(1.dp, if (active == true) colors.accent else colors.line, Nour.shape)
            .clickable(role = if (active == null) Role.Button else Role.Checkbox, onClick = onClick)
            .semantics { if (active != null) toggleableState = ToggleableState(active) }
            .sizeIn(minWidth = 48.dp, minHeight = 48.dp).padding(horizontal = 14.dp),
        Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), Alignment.CenterVertically,
    ) {
        val tint = when (active) { true -> colors.accent; false -> colors.muted; null -> colors.text }
        if (icon != null) Icon(icon, tint, 18.dp)
        Text(label, style = Nour.type.small, color = tint)
    }
}

/** A hairline along the top edge. */
@Composable
fun Modifier.lineAbove(color: Color = Nour.colors.line) = drawBehind { drawRect(color, size = Size(size.width, 1.dp.toPx())) }

/** A hairline along the bottom edge. */
@Composable
fun Modifier.lineBelow(color: Color = Nour.colors.line) = drawBehind {
    val h = 1.dp.toPx()
    drawRect(color, Offset(0f, size.height - h), Size(size.width, h))
}

/** Lightens what is pressed and outlines what has keyboard focus. */
internal object TouchIndication : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode = Node(interactionSource)
    override fun hashCode() = 237
    override fun equals(other: Any?) = other === this

    private class Node(private val source: InteractionSource) : Modifier.Node(), DrawModifierNode, CompositionLocalConsumerModifierNode {
        private var presses = 0
        private var focused = false

        override fun onAttach() {
            coroutineScope.launch {
                source.interactions.collect {
                    when (it) {
                        is PressInteraction.Press -> presses++
                        is PressInteraction.Release, is PressInteraction.Cancel -> presses--
                        is FocusInteraction.Focus -> focused = true
                        is FocusInteraction.Unfocus -> focused = false
                    }
                    invalidateDraw()
                }
            }
        }

        override fun ContentDrawScope.draw() {
            drawContent()
            val color = if (presses > 0 || focused) currentValueOf(LocalPalette).text else return
            if (presses > 0) drawRect(color, alpha = 0.08f)
            if (focused) {
                val w = 2.dp.toPx()
                drawRect(color, Offset(w / 2, w / 2), Size(size.width - w, size.height - w), style = Stroke(w))
            }
        }
    }
}
