// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.ui

import android.content.Context
import android.view.MotionEvent
import android.widget.FrameLayout
import android.widget.RemoteViews
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import io.github.abdelrahmanmahmoud237.nourman.theme.Arrivals
import io.github.abdelrahmanmahmoud237.nourman.theme.Icons
import io.github.abdelrahmanmahmoud237.nourman.theme.Nour
import io.github.abdelrahmanmahmoud237.nourman.theme.Text
import io.github.abdelrahmanmahmoud237.nourman.theme.TextButton
import io.github.abdelrahmanmahmoud237.nourman.theme.arrives

/** The widgets of the app with what they show right now, and a way to put them on the home screen. */
@Composable
internal fun WidgetsPage(desk: Desk, ui: LibraryUi) {
    val widgets = desk.model.widgets ?: return
    val custom = LocalCustom.current
    val appearance = LocalAppearance.current
    PlainPage(desk, ui, R.string.widgets, if (widgets.canPin) R.string.widgets_help else R.string.widgets_help_by_hand) { entrance ->
        items(WidgetKind.entries.size, { WidgetKind.entries[it].name }) { index ->
            val kind = WidgetKind.entries[index]
            val room = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.width.toDp() } - 40.dp
            val place = Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 36.dp).arrives(entrance, 2 + index, Arrivals.Rise)
            if (kind.size.width > 200.dp) Column(place, Arrangement.spacedBy(12.dp)) {
                Shown(widgets, kind, kind.size.copy(width = room.coerceIn(260.dp, 400.dp)))
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    About(kind, Modifier.weight(1f))
                    Pin(widgets, kind)
                }
            } else Row(place, Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
                Shown(widgets, kind, kind.size)
                Column(Modifier.weight(1f), Arrangement.spacedBy(12.dp)) {
                    About(kind, Modifier)
                    Pin(widgets, kind)
                }
            }
        }
        if (appearance != null) item {
            Column(Modifier.padding(bottom = 24.dp)) {
                Slider(R.string.widgets_ground, custom.widgets, 0..100, 5, "%") { percent -> appearance.update { it.copy(widgets = percent) } }
            }
        }
    }
}

@Composable
private fun About(kind: WidgetKind, modifier: Modifier) = Column(modifier) {
    Text(stringResource(kind.label), Modifier.semantics { heading() }, Nour.type.large)
    Text(stringResource(kind.help), style = Nour.type.small, color = Nour.colors.muted, lines = 8)
}

@Composable
private fun Pin(widgets: Widgets, kind: WidgetKind) {
    val label = stringResource(R.string.widget_add, stringResource(kind.label))
    if (widgets.canPin) TextButton(stringResource(R.string.add), Modifier.semantics { contentDescription = label }, Icons.Add) { widgets.pin(kind) }
}

/** A widget as the launcher would show it, but only to look at. */
@Composable
private fun Shown(widgets: Widgets, kind: WidgetKind, size: DpSize) {
    val face by produceState<Face?>(null, widgets, kind) { widgets.faces(kind).collect { value = it } }
    AndroidView({ Shelf(it) }, Modifier.size(size).clearAndSetSemantics { }) { shelf -> face?.let { shelf.show(it.views(size)) } }
}

/** Does what the frame of a widget on the home screen does, but keeps fingers away from it. */
private class Shelf(context: Context) : FrameLayout(context) {
    private var layout = 0

    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS }

    fun show(views: RemoteViews) {
        if (views.layoutId == layout && childCount == 1) return views.reapply(context, getChildAt(0))
        layout = views.layoutId
        removeAllViews()
        addView(views.apply(context, this))
    }

    override fun onInterceptTouchEvent(event: MotionEvent) = true
}
