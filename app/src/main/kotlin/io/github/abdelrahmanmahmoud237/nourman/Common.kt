// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale

// Plain parts for the screens of Phases 1 and 2. The design system of Phase 3 replaces them.
internal val Surface = Color(0xFF0B0C0E)
internal val Raised = Color(0xFF16181B)
internal val Line = Color(0xFF2A2D31)
internal val Muted = Color(0xFF8A8D91)
internal val Body = TextStyle(color = Color.White, fontSize = 15.sp)
internal val Small = TextStyle(color = Muted, fontSize = 13.sp)
internal val Mono = Body.copy(fontFamily = FontFamily.Monospace, fontSize = 13.sp)

@Composable
internal fun Wordmark(modifier: Modifier = Modifier) {
    val gray = stringResource(R.string.brand_gray)
    val white = stringResource(R.string.brand_white)
    BasicText(
        buildAnnotatedString {
            withStyle(SpanStyle(color = Muted)) { append(gray) }
            withStyle(SpanStyle(color = Color.White)) { append(white) }
        },
        modifier,
        style = Body.copy(fontWeight = FontWeight.Bold, fontSize = 22.sp),
    )
}

@Composable
internal fun Line(text: String, style: TextStyle = Body, modifier: Modifier = Modifier) =
    BasicText(text, modifier, style = style, maxLines = 1, overflow = TextOverflow.Ellipsis)

/** [active] marks a choice that is on; leave it null for a plain action. */
@Composable
internal fun TextButton(label: String, modifier: Modifier = Modifier, active: Boolean? = null, onClick: () -> Unit) {
    Box(
        modifier.border(1.dp, if (active == true) Color.White else Line)
            .clickable(role = if (active == null) Role.Button else Role.Tab, onClick = onClick)
            .semantics { if (active != null) selected = active }
            .heightIn(min = 48.dp).padding(horizontal = 10.dp),
        Alignment.Center,
    ) { Line(label, if (active == false) Mono.copy(color = Muted) else Mono) }
}

internal fun time(ms: Long): String {
    val s = ms / 1000
    return if (s >= 3600) String.format(Locale.ROOT, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60)
    else String.format(Locale.ROOT, "%d:%02d", s / 60, s % 60)
}
