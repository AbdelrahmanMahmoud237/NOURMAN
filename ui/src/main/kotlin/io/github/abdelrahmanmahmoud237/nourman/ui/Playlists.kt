// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.lifecycleScope
import io.github.abdelrahmanmahmoud237.nourman.library.Field
import io.github.abdelrahmanmahmoud237.nourman.library.FieldKind
import io.github.abdelrahmanmahmoud237.nourman.library.Playlist
import io.github.abdelrahmanmahmoud237.nourman.library.PlaylistKind
import io.github.abdelrahmanmahmoud237.nourman.library.Rule
import io.github.abdelrahmanmahmoud237.nourman.library.Rules
import io.github.abdelrahmanmahmoud237.nourman.library.Vibe
import io.github.abdelrahmanmahmoud237.nourman.theme.Glyph
import io.github.abdelrahmanmahmoud237.nourman.theme.Icon
import io.github.abdelrahmanmahmoud237.nourman.theme.IconButton
import io.github.abdelrahmanmahmoud237.nourman.theme.Icons
import io.github.abdelrahmanmahmoud237.nourman.theme.Nour
import io.github.abdelrahmanmahmoud237.nourman.theme.Text
import io.github.abdelrahmanmahmoud237.nourman.theme.TextButton
import io.github.abdelrahmanmahmoud237.nourman.theme.lineBelow
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal val PlaylistKind.icon get() = when (this) {
    PlaylistKind.FOLDER -> Icons.Folder; PlaylistKind.SONGS -> Icons.Playlist; PlaylistKind.SMART -> Icons.Smart
}

/** Everything that can be made here, in the folder that is open. */
internal fun LazyListScope.newPlaylists(ui: LibraryUi, send: (LibraryAction) -> Unit) {
    val parent = ui.place?.id
    item { NewRow(Icons.Playlist, R.string.new_playlist, R.string.new_playlist_help) { send(LibraryAction.StartDraft(Draft(PlaylistKind.SONGS, parent = parent))) } }
    item {
        NewRow(Icons.Smart, R.string.smart_playlist, R.string.smart_help) {
            send(LibraryAction.StartDraft(Draft(PlaylistKind.SMART, parent = parent, rules = Rules(rules = listOf(Rule(Field.GENRE, Field.GENRE.kind.tests[0]))))))
        }
    }
    item { NewRow(Icons.Folder, R.string.new_folder, R.string.new_folder_help) { send(LibraryAction.StartDraft(Draft(PlaylistKind.FOLDER, parent = parent))) } }
    item {
        // Few file managers know a MIME type for these.
        val file = rememberLauncherForActivityResult(OpenDocument()) { it?.let { uri -> send(LibraryAction.ClosePanel); send(LibraryAction.ImportPlaylist(uri)) } }
        NewRow(Icons.Down, R.string.import_m3u, R.string.import_m3u_help) { file.launch(arrayOf("*/*")) }
    }
}

@Composable
private fun NewRow(icon: Glyph, name: Int, help: Int, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().clickable(onClick = onClick).lineBelow().padding(horizontal = 20.dp, vertical = 12.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically,
) {
    Icon(icon, Nour.colors.muted)
    Column(Modifier.weight(1f)) {
        Text(stringResource(name))
        Help(stringResource(help))
    }
}

@Composable
internal fun Notices(ui: LibraryUi, onStopPicking: () -> Unit, send: (LibraryAction) -> Unit) {
    if (ui.picking && ui.selected.isEmpty()) NoticeBar(stringResource(R.string.near_pick), Unit, {}, stringResource(R.string.cancel), stays = true, onAction = onStopPicking)
    val notice = ui.notice ?: return
    if (ui.screen == Screen.MISSING) return
    val undo = notice is ListNotice.Removed
    val list = (notice as? ListNotice.Imported)?.playlist?.missing?.isNotEmpty() == true
    val text = when (notice) {
        is ListNotice.Added -> pluralStringResource(R.plurals.added_to, notice.songs, notice.songs, notice.to)
        is ListNotice.Favored -> pluralStringResource(R.plurals.added_to, notice.songs, notice.songs, stringResource(R.string.tab_favorites))
        is ListNotice.Removed -> pluralStringResource(R.plurals.taken_out, notice.entries.count, notice.entries.count)
        is ListNotice.Exported -> stringResource(if (notice.done) R.string.exported else R.string.export_failed)
        is ListNotice.SharedSome -> stringResource(R.string.near_shared_some, notice.songs)
        ListNotice.NotSaved -> stringResource(R.string.not_saved)
        ListNotice.StartedOver -> stringResource(R.string.started_over)
        ListNotice.NothingSimilar -> stringResource(R.string.nothing_similar)
        is ListNotice.Imported -> notice.playlist?.let { made ->
            if (made.found == 0) stringResource(R.string.import_none)
            else pluralStringResource(R.plurals.import_found, made.found, made.found, made.name) +
                if (list) " " + pluralStringResource(R.plurals.import_missing, made.missing.size, made.missing.size) else ""
        } ?: stringResource(R.string.playlist_unreadable)
    }
    // Whoever lost playlists must get to know it, also when they look at the phone later.
    val lost = notice == ListNotice.StartedOver
    val action = if (undo) R.string.undo else if (list) R.string.show else if (lost) R.string.close else null
    NoticeBar(text, notice, { send(LibraryAction.ForgetNotice) }, action?.let { stringResource(it) }, stays = lost) {
        send(if (undo) LibraryAction.UndoRemove else if (lost) LibraryAction.ForgetNotice else LibraryAction.OpenScreen(Screen.MISSING))
    }
}

/** Playlists and folders with what is inside of them right below, and how deep each one is. */
private fun tree(all: List<Playlist>, parent: Long? = null, depth: Int = 0): List<Pair<Playlist, Int>> =
    all.filter { it.parentId == parent }.flatMap { listOf(it to depth) + tree(all, it.id, depth + 1) }

internal fun LazyListScope.addTo(model: LibraryViewModel, ui: LibraryUi, playlists: List<Playlist>, onNear: ((List<Long>?) -> Unit)?) {
    item {
        TextButton(stringResource(R.string.new_playlist), Modifier.padding(start = 20.dp, bottom = 16.dp), Icons.Add) {
            model.send(LibraryAction.StartDraft(Draft(PlaylistKind.SONGS, songs = ui.adding)))
        }
    }
    item { PassOn(model, { ui.adding }, onNear) { icon, name, onClick -> TargetRow(icon, name, 0, onClick) } }
    item { TargetRow(Icons.Heart, stringResource(R.string.tab_favorites), 0) { model.send(LibraryAction.AddTo(null)) } }
    item { TargetRow(Icons.Vibe, stringResource(R.string.tab_vibes), 0) { model.send(LibraryAction.ShowVibes()) } }
    items(tree(playlists).filter { it.first.kind != PlaylistKind.SMART }, { it.first.id }) { (playlist, depth) ->
        TargetRow(playlist.kind.icon, playlist.name, depth) { model.send(LibraryAction.AddTo(playlist)) }
    }
}

/** Songs can also go to somebody else: to a phone nearby, or with another app to anywhere. */
@Composable
private fun PassOn(model: LibraryViewModel, songs: suspend () -> List<Long>, onNear: ((List<Long>?) -> Unit)?, row: @Composable (Glyph, String, () -> Unit) -> Unit) {
    val context = LocalContext.current
    // It goes on after this panel has closed.
    val scope = LocalLifecycleOwner.current.lifecycleScope
    fun go(what: suspend (List<Long>) -> Unit) { scope.launch { val all = songs(); model.send(LibraryAction.ClosePanel); model.send(LibraryAction.ClearSelection); what(all) } }
    if (onNear != null) row(Icons.Near, stringResource(R.string.near_pass_on)) { go { onNear(it) } }
    row(Icons.Share, stringResource(R.string.near_share)) { go { context.handOver(model, it) } }
}

@Composable
private fun TargetRow(icon: Glyph, name: String, depth: Int, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().clickable(onClick = onClick).lineBelow().heightIn(min = Nour.row).padding(start = 20.dp + 24.dp * depth.coerceAtMost(5), end = 20.dp),
    Arrangement.spacedBy(16.dp), Alignment.CenterVertically,
) {
    Icon(icon, Nour.colors.muted)
    Text(name, Modifier.weight(1f))
}

/** The name of something new, and the button that makes it. */
@Composable
internal fun DraftName(draft: Draft, send: (LibraryAction) -> Unit) {
    val field = @Composable { modifier: Modifier ->
        SearchField(draft.name, stringResource(R.string.name), modifier, { send(LibraryAction.SaveDraft) }) { send(LibraryAction.ChangeDraft(draft.copy(name = it))) }
    }
    val around = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 16.dp)
    // On a turned phone the keyboard leaves no room below the name.
    if (isWide()) Row(around, Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
        field(Modifier.weight(1f))
        SaveButton(draft, send)
    } else Column(around, Arrangement.spacedBy(16.dp)) {
        field(Modifier.fillMaxWidth())
        SaveButton(draft, send)
    }
}

@Composable
private fun SaveButton(draft: Draft, send: (LibraryAction) -> Unit) =
    if (draft.name.isBlank()) Help(stringResource(R.string.name_first)) else TextButton(stringResource(R.string.save)) { send(LibraryAction.SaveDraft) }

internal fun LazyListScope.rules(model: LibraryViewModel, draft: Draft) {
    val rules = draft.rules
    fun set(rules: Rules) = model.send(LibraryAction.ChangeDraft(draft.copy(rules = rules)))
    item {
        SearchField(draft.name, stringResource(R.string.name), Modifier.padding(horizontal = 20.dp)) {
            model.send(LibraryAction.ChangeDraft(draft.copy(name = it)))
        }
    }
    item {
        Choices(R.string.songs_must) {
            Choice(stringResource(R.string.fit_all), rules.all) { set(rules.copy(all = true)) }
            Choice(stringResource(R.string.fit_any), !rules.all) { set(rules.copy(all = false)) }
        }
    }
    itemsIndexed(rules.rules) { index, rule ->
        RuleRow(rule, if (draft.vibe) Vibe.FIELDS else Field.entries, { new -> set(rules.copy(rules = rules.rules.mapIndexed { i, old -> if (i == index) new else old })) }) {
            set(rules.copy(rules = rules.rules.filterIndexed { i, _ -> i != index }))
        }
    }
    item {
        TextButton(stringResource(R.string.add_rule), Modifier.padding(start = 20.dp, top = 16.dp), Icons.Add) {
            set(rules.copy(rules = rules.rules + Rule.of(if (draft.vibe) Field.ENERGY else Field.ARTIST)))
        }
    }
    if (!draft.vibe) item {
        Choices(R.string.order) { for (by in Rules.SORTS) Choice(stringResource(by.label), rules.sort == by) { set(rules.copy(sort = by)) } }
        Row(Modifier.padding(start = 20.dp, top = 8.dp), Arrangement.spacedBy(8.dp)) {
            Choice(stringResource(R.string.order_up), !rules.descending) { set(rules.copy(descending = false)) }
            Choice(stringResource(R.string.order_down), rules.descending) { set(rules.copy(descending = true)) }
        }
    }
    if (!draft.vibe) item {
        Choices(R.string.at_most) {
            for (limit in listOf(null, 25, 50, 100, 500)) Choice(if (limit == null) stringResource(R.string.no_limit) else "$limit", rules.limit == limit) {
                set(rules.copy(limit = limit))
            }
        }
    }
    item {
        val count by produceState<Int?>(null, rules) { delay(200); value = model.count(rules) }
        Column(Modifier.padding(20.dp), Arrangement.spacedBy(16.dp), Alignment.Start) {
            Text(
                if (draft.vibe && rules.rules.isEmpty()) stringResource(R.string.vibe_by_hand) else count?.let { pluralStringResource(R.plurals.songs_fit, it, it) }.orEmpty(),
                style = Nour.type.small, color = Nour.colors.muted, lines = 3,
            )
            SaveButton(draft, model::send)
        }
    }
    if (draft.vibe && draft.id != null) item { DeleteVibe(draft.name) { model.send(LibraryAction.DeleteVibe(draft.id)) } }
}

/** What is looked at, how it is compared, and with what. The first two open their choices below. */
@Composable
private fun RuleRow(rule: Rule, fields: List<Field>, onChange: (Rule) -> Unit, onRemove: () -> Unit) {
    var choosing by remember { mutableIntStateOf(0) }
    Column(Modifier.fillMaxWidth().lineBelow().padding(start = 20.dp, end = 4.dp, top = 16.dp, bottom = 12.dp), Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            FlowRow(Modifier.weight(1f), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) {
                TextButton(stringResource(rule.field.label)) { choosing = if (choosing == 1) 0 else 1 }
                TextButton(stringResource(rule.test.label)) { choosing = if (choosing == 2) 0 else 2 }
            }
            IconButton(Icons.Close, stringResource(R.string.remove_rule), onClick = onRemove)
        }
        if (choosing != 0) FlowRow(Modifier.padding(end = 16.dp), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) {
            if (choosing == 1) for (field in fields) Choice(stringResource(field.label), rule.field == field) {
                val same = field.kind == rule.field.kind && field.range == null && rule.field.range == null
                onChange(if (same) rule.copy(field = field) else Rule.of(field))
                choosing = 0
            }
            else for (test in rule.field.kind.tests) Choice(stringResource(test.label), rule.test == test) { onChange(rule.copy(test = test)); choosing = 0 }
        }
        val range = rule.field.range
        if (range != null) Box(Modifier.layout { measurable, constraints ->
            // The slider brings its own margin at the start.
            val margin = 20.dp.roundToPx()
            val slider = measurable.measure(constraints.copy(minWidth = constraints.maxWidth + margin, maxWidth = constraints.maxWidth + margin))
            layout(constraints.maxWidth, slider.height) { slider.placeRelative(-margin, 0) }
        }) {
            Slider(stringResource(rule.test.label), rule.value.toIntOrNull()?.coerceIn(range) ?: range.first, range, 1, { estimate(rule.field, it) }) { onChange(rule.copy(value = "$it")) }
        }
        else if (rule.field.kind != FieldKind.FLAG) ValueField(
            rule.value, stringResource(when (rule.field.kind) { FieldKind.DAYS -> R.string.days; FieldKind.NUMBER -> R.string.number; else -> R.string.text }),
            rule.field.kind != FieldKind.TEXT, Modifier.padding(end = 16.dp),
        ) { onChange(rule.copy(value = it)) }
    }
}

@Composable
private fun ValueField(value: String, hint: String, number: Boolean, modifier: Modifier, onChange: (String) -> Unit) {
    // Kept here as well: the field must show each letter at once. Another rule may move into this row, though.
    var text by remember { mutableStateOf(value) }
    var sent by remember { mutableStateOf(value) }
    if (sent != value) { text = value; sent = value }
    BasicTextField(
        text, { text = it; sent = it; onChange(it) }, modifier.fillMaxWidth().lineBelow(Nour.colors.muted).heightIn(min = 48.dp).semantics { contentDescription = hint },
        textStyle = Nour.type.body.copy(color = Nour.colors.text), singleLine = true, cursorBrush = SolidColor(Nour.colors.accent),
        keyboardOptions = if (number) KeyboardOptions(keyboardType = KeyboardType.Decimal) else KeyboardOptions.Default,
        decorationBox = { field -> Box(contentAlignment = Alignment.CenterStart) { if (text.isEmpty()) Text(hint, color = Nour.colors.muted); field() } },
    )
}

/** Renaming, moving, writing to a file and deleting. */
internal fun LazyListScope.options(model: LibraryViewModel, playlist: Playlist, all: List<Playlist>, onNear: ((List<Long>?) -> Unit)?) {
    item {
        var name by remember(playlist.id) { mutableStateOf(playlist.name) }
        Row(Modifier.padding(horizontal = 20.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            SearchField(playlist.name, stringResource(R.string.name), Modifier.weight(1f)) { name = it }
            if (name.isNotBlank() && name.trim() != playlist.name) TextButton(stringResource(R.string.rename)) { model.send(LibraryAction.RenamePlaylist(playlist.id, name)) }
        }
    }
    item {
        val file = rememberLauncherForActivityResult(CreateDocument("audio/x-mpegurl")) { it?.let { uri -> model.send(LibraryAction.ExportPlaylist(playlist.id, uri)) } }
        FlowRow(Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) {
            if (playlist.kind == PlaylistKind.SMART) TextButton(stringResource(R.string.edit_rules), icon = Icons.Edit) {
                model.send(LibraryAction.StartDraft(Draft(PlaylistKind.SMART, playlist.id, playlist.name, playlist.parentId, rules = playlist.rules ?: Rules())))
            }
            TextButton(stringResource(R.string.export_m3u)) { file.launch(playlist.name.replace(Regex("[\\\\/:*?\"<>|]"), "_") + ".m3u8") }
            if (playlist.songs > 0 || playlist.kind != PlaylistKind.SONGS) PassOn(model, { model.playlistSongs(playlist.id).map { it.id }.distinct() }, onNear) { icon, name, onClick -> TextButton(name, icon = icon, onClick = onClick) }
        }
    }
    // A folder cannot go into itself or into anything inside of it.
    val own = tree(all, playlist.id).map { it.first.id } + playlist.id
    val folders = tree(all).map { it.first }.filter { it.kind == PlaylistKind.FOLDER && it.id !in own }
    if (folders.isNotEmpty() || playlist.parentId != null) item {
        Choices(R.string.keep_in) {
            Choice(stringResource(R.string.tab_playlists), playlist.parentId == null) { model.send(LibraryAction.MovePlaylist(playlist.id, null)) }
            for (folder in folders) Choice(folder.name, playlist.parentId == folder.id) { model.send(LibraryAction.MovePlaylist(playlist.id, folder.id)) }
        }
    }
    item {
        var asking by remember(playlist.id) { mutableStateOf(false) }
        Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 32.dp, bottom = 20.dp), Arrangement.spacedBy(12.dp)) {
            if (!asking) TextButton(stringResource(R.string.delete)) { asking = true }
            else {
                Text(stringResource(if (playlist.kind == PlaylistKind.FOLDER) R.string.delete_folder else R.string.delete_playlist, playlist.name), lines = 4)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(stringResource(R.string.delete)) { model.send(LibraryAction.DeletePlaylist(playlist.id)) }
                    TextButton(stringResource(R.string.cancel)) { asking = false }
                }
            }
        }
    }
}
