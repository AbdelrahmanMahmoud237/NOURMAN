// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.theme

import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.graphics.vector.rememberVectorPainter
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

/** [state] is spoken after the label, for example "On". A change of [icon] or [tint] is drawn, not just shown. */
@Composable
fun IconButton(
    icon: Glyph, label: String, modifier: Modifier = Modifier, size: Dp = 48.dp, iconSize: Dp = 22.dp,
    tint: Color = Nour.colors.text, state: String? = null, outlined: Boolean = false, enabled: Boolean = true, onClick: () -> Unit,
) = SignButton(label, modifier, size, state, if (outlined) tint else Color.Unspecified, enabled, onClick) {
    LiveIcon(icon, if (enabled) tint else Nour.colors.line, iconSize)
}

/** A button around a [sign] of its own. [frame] is the color of its outline, if it has one. */
@Composable
fun SignButton(
    label: String, modifier: Modifier = Modifier, size: Dp = 48.dp, state: String? = null, frame: Color = Color.Unspecified, enabled: Boolean = true,
    onClick: () -> Unit, sign: @Composable () -> Unit,
) = Box(
    // An outline belongs to what gives way under the finger, so such a button tilts as a whole.
    modifier.size(size).clickable(null, if (frame.isSpecified) TiltIndication else CoronaIndication, enabled, role = Role.Button, onClick = onClick)
        .then(if (frame.isSpecified) Modifier.border(1.dp, frame, Nour.shape) else Modifier)
        .semantics { contentDescription = label; if (state != null) stateDescription = state },
    Alignment.Center,
) { sign() }

/** [active] marks a choice that is on; leave it null for a plain action. The [main] one of several actions stands out. */
@Composable
fun TextButton(label: String, modifier: Modifier = Modifier, icon: Glyph? = null, active: Boolean? = null, main: Boolean = false, onClick: () -> Unit) {
    val colors = Nour.colors
    Row(
        modifier.clickable(role = if (active == null) Role.Button else Role.Checkbox, onClick = onClick)
            .border(1.dp, if (active == true || main) colors.accent else colors.line, Nour.shape)
            .semantics { if (active != null) toggleableState = ToggleableState(active) }
            .sizeIn(minWidth = 48.dp, minHeight = 48.dp).padding(horizontal = 14.dp, vertical = 4.dp),
        Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), Alignment.CenterVertically,
    ) {
        val tint = when (active) { true -> colors.accent; false -> colors.muted; null -> if (main) colors.accent else colors.text }
        if (icon != null) Icon(icon, tint, 18.dp)
        // Large text may need a second line, but words stay whole.
        Text(label, style = Nour.type.small, color = tint, lines = if (' ' in label) 2 else 1)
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

/** Lets what is drawn here dissolve towards the upper and the lower edge, on any background. Only these two strips need a layer. */
fun Modifier.dissolves(top: Dp, bottom: Dp) = drawWithContent {
    val upper = top.toPx()
    val lower = size.height - bottom.toPx()
    clipRect(top = upper, bottom = lower) { this@drawWithContent.drawContent() }
    if (upper > 0) dissolve(0f, upper, 0f, upper)
    if (lower < size.height) dissolve(lower, size.height, size.height, lower)
}

/** Draws only what lies between [from] and [to]. There is nothing of it at [clear] and all of it at [full]. */
fun ContentDrawScope.dissolve(from: Float, to: Float, clear: Float, full: Float) {
    val part = Rect(0f, from, size.width, to)
    drawContext.canvas.saveLayer(part, Paint())
    clipRect(top = from, bottom = to) { this@dissolve.drawContent() }
    drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black), clear, full), part.topLeft, part.size, blendMode = BlendMode.DstIn)
    drawContext.canvas.restore()
}
