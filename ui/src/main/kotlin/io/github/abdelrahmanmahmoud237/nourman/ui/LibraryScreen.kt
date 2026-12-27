// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.abdelrahmanmahmoud237.nourman.library.GroupKind
import io.github.abdelrahmanmahmoud237.nourman.library.LineResult
import io.github.abdelrahmanmahmoud237.nourman.library.MixKind
import io.github.abdelrahmanmahmoud237.nourman.library.Playlist
import io.github.abdelrahmanmahmoud237.nourman.library.PlaylistKind
import io.github.abdelrahmanmahmoud237.nourman.library.Scope
import io.github.abdelrahmanmahmoud237.nourman.library.Song
import io.github.abdelrahmanmahmoud237.nourman.theme.Arrivals
import io.github.abdelrahmanmahmoud237.nourman.theme.Entrance
import io.github.abdelrahmanmahmoud237.nourman.theme.IconButton
import io.github.abdelrahmanmahmoud237.nourman.theme.Icons
import io.github.abdelrahmanmahmoud237.nourman.theme.Landing
import io.github.abdelrahmanmahmoud237.nourman.theme.Nour
import io.github.abdelrahmanmahmoud237.nourman.theme.Text
import io.github.abdelrahmanmahmoud237.nourman.theme.TextButton
import io.github.abdelrahmanmahmoud237.nourman.theme.arrives
import io.github.abdelrahmanmahmoud237.nourman.theme.lineBelow
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** What the pages of the library can do with songs, besides showing them. */
@Stable
internal class Desk(
    val model: LibraryViewModel, val connection: PlayerConnection, private val scope: CoroutineScope,
    val openSound: () -> Unit, val openDesign: (Target) -> Unit, val openLyrics: () -> Unit, val openOrbit: (Int) -> Unit, val openOutputs: () -> Unit,
    /** Opens the page of the phones nearby, perhaps with songs to send. Null where there is no such page. */
    val openNear: ((List<Long>?) -> Unit)?,
) {
    fun send(action: LibraryAction) = model.send(action)

    /** Does something with the songs of the list on screen, or only with the selected ones. */
    private fun withSongs(selectedOnly: Boolean = false, action: (List<Song>) -> PlayerAction) {
        scope.launch {
            val selected = model.state.value.selected
            val songs = model.currentSongs().filter { !selectedOnly || it.key in selected }
            if (songs.isNotEmpty()) connection.send(action(songs))
            if (selectedOnly) send(LibraryAction.ClearSelection)
        }
    }

    /** Puts the songs of the list on screen, or the selected ones, on the tray for a phone nearby. */
    fun passOn(selectedOnly: Boolean) {
        scope.launch {
            val selected = model.state.value.selected
            val songs = model.currentSongs().filter { !selectedOnly || it.key in selected }.map { it.id }.distinct()
            if (selectedOnly) send(LibraryAction.PickSongs(false))
            if (songs.isNotEmpty()) openNear?.invoke(songs)
        }
    }

    /** Remembers the list on screen as one the user plays from. */
    private fun note() { model.state.value.songs?.let(model::played) }

    /** Plays [songs] from number [index] on. */
    fun playThese(songs: List<Song>, index: Int = 0) { if (songs.isNotEmpty()) connection.send(PlayerAction.PlaySongs(songs, index.coerceAtLeast(0))) }

    /** A mix has an order that makes sense, so it is not shuffled. */
    fun playMix(songs: List<Song>) { if (songs.isNotEmpty()) connection.send(PlayerAction.PlaySongs(songs, inOrder = true)) }
    private val inMix get() = model.state.value.mix != null

    /** Plays the list on screen from this song on. */
    fun play(song: Song) = note().also { playFrom(song) }
    private fun playFrom(song: Song) = withSongs { list -> PlayerAction.PlaySongs(list, list.indexOfFirst { it.key == song.key }.coerceAtLeast(0), inOrder = inMix) }

    fun playAll(shuffle: Boolean) {
        note()
        fun play(songs: List<Song>) = if (shuffle) PlayerAction.ShuffleSongs(songs) else PlayerAction.PlaySongs(songs, inOrder = inMix)
        // A folder plays with everything in the folders and playlists inside of it.
        val folder = model.state.value.place?.takeIf { it.kind == PlaylistKind.FOLDER } ?: return withSongs(action = ::play)
        scope.launch { model.playlistSongs(folder.id).let { if (it.isNotEmpty()) connection.send(play(it)) } }
    }

    /** [next] is null to play the selected songs now, true for next and false for last. */
    fun queueSelected(next: Boolean?) = withSongs(true) { if (next == null) PlayerAction.PlaySongs(it) else PlayerAction.QueueSongs(it, next) }

    /** Plays the song of a found line from there on, and shows its lyrics. [current] is the song that plays. */
    fun playLine(lines: List<LineResult>, index: Int, current: Long?) {
        val line = lines[index]
        val start = line.startMs
        // The song that plays already only jumps, and its queue stays.
        if (line.song.id == current && start != null) { connection.send(PlayerAction.SeekTo(start)); connection.play() }
        else connection.send(PlayerAction.PlaySongs(lines.map { it.song }, index, start ?: 0))
        openLyrics()
    }

    /** What a swipe over a row, or its action, does with a song. */
    fun act(song: Song, action: GestureAction) = when (action) {
        GestureAction.PLAY_NEXT -> connection.send(PlayerAction.QueueSongs(listOf(song), true))
        GestureAction.ADD_TO_QUEUE -> connection.send(PlayerAction.QueueSongs(listOf(song), false))
        GestureAction.FAVORITE -> send(LibraryAction.SetFavorite(setOf(song.id), !song.favorite))
        GestureAction.ADD_TO_PLAYLIST -> send(LibraryAction.AddSong(song.id))
        GestureAction.VIBES -> send(LibraryAction.ShowVibes(listOf(song.id)))
        GestureAction.SIMILAR -> send(LibraryAction.OpenSimilar(song.id))
        else -> Unit
    }
}

/** The library. Leaves room at the bottom for the closed player. */
@Composable
fun LibraryScreen(model: LibraryViewModel, connection: PlayerConnection, player: PlayerState, onOpenSound: () -> Unit, onDesign: (Target) -> Unit, onOpenLyrics: () -> Unit, onOpenOrbit: (Int) -> Unit = {}, onOpenOutputs: () -> Unit = {}, onNear: ((List<Long>?) -> Unit)? = null) {
    val ui by model.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val sound by rememberUpdatedState(onOpenSound)
    val design by rememberUpdatedState(onDesign)
    val lyrics by rememberUpdatedState(onOpenLyrics)
    val orbit by rememberUpdatedState(onOpenOrbit)
    val outputs by rememberUpdatedState(onOpenOutputs)
    val desk = remember(model, connection, onNear) { Desk(model, connection, scope, { sound() }, { design(it) }, { lyrics() }, { orbit(it) }, { outputs() }, onNear) }
    val deck = rememberDeckState(ui.bar.indexOf(ui.tab).coerceAtLeast(0), ui.bar)
    val atRoot = ui.trail.isEmpty()
    var wasAtRoot by remember { mutableStateOf(atRoot) }
    LaunchedEffect(ui.tab, deck) {
        val to = ui.bar.indexOf(ui.tab)
        // Below a page that goes away the lists must not move as well.
        if (to >= 0) if (atRoot && wasAtRoot) deck.go(to) else deck.put(to)
    }
    LaunchedEffect(atRoot) { wasAtRoot = atRoot }
    val within = ui.selected.isNotEmpty() || ui.filtering || atRoot && ui.picking
    // Whoever picks songs for a phone nearby came from its page, and goes back there.
    val stopPicking = { model.send(LibraryAction.PickSongs(false)); onNear?.invoke(null) ?: Unit }
    // On a turned phone the closed player stands beside the bar, because there is no room for both on top of each other.
    val beside = isWide()
    val mini by animateDpAsState(if (player.count > 0 && !beside) MiniHeight else 0.dp, Nour.settle(), label = "mini")
    val part by animateFloatAsState(if (player.count > 0 && beside) MiniPart else 0f, Nour.settle(), label = "part")
    Ground(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            Stage(
                ui.stack, LibraryUi::page, if (atRoot || within) null else ({ model.send(LibraryAction.Back) }), Modifier.weight(1f).fillMaxWidth(),
                round = { it.screen == Screen.SEARCH }, frame = { page, content -> PageTheme(page, content) },
            ) { page ->
                Box(Modifier.fillMaxSize().sidesPadding()) { if (page.top == null) Lists(desk, page, player, deck) else Opened(desk, page, player) }
            }
            BackHandler(within) { if (ui.selected.isEmpty() && !ui.filtering) stopPicking() else model.send(LibraryAction.Back) }
            // From another list the way out leads over the first one, as in other apps.
            PredictiveBackHandler(atRoot && !within && ui.tab != ui.bar.first()) { events ->
                try {
                    events.collect { deck.pull(0, it.progress) }
                    model.send(LibraryAction.Back)
                } catch (e: CancellationException) {
                    deck.letGo()
                    throw e
                }
            }
            Notices(ui, stopPicking, model::send)
            Spacer(Modifier.height(mini))
            Row {
                Spacer(Modifier.fillMaxWidth(part))
                Navigation(ui, deck, if (beside && player.count > 0) MiniHeight else NavHeight, if (part > 0f) 1 - MiniPart else 1f, Modifier.weight(1f), model::send)
            }
        }
    }
}

/** The lists of the bar, side by side. */
@Composable
private fun Lists(desk: Desk, ui: LibraryUi, player: PlayerState, deck: DeckState) {
    val gone = remember { mutableStateMapOf<Tab, () -> Float>() }
    val swipes = LocalCustom.current.action(Gesture.PAGE_SWIPE) == GestureAction.PAGES
    val flights = LocalFlights.current
    var search by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val shine = remember(deck) { ui.bar.indexOf(Tab.HOME).let { home -> Shine { (1 - abs(deck.place - home)).coerceIn(0f, 1f) } } }
    CompositionLocalProvider(LocalShine provides shine) { Column(Modifier.fillMaxSize()) {
        val shown = ui.bar.getOrNull(deck.page) ?: ui.tab
        Prism(ui.selected.isNotEmpty(), {
            TopBar(stringResource(shown.label), { if (deck.other == DeckState.NONE) gone[shown]?.invoke() ?: 0f else 0f }, null) {
                IconButton(Icons.Search, stringResource(R.string.search), Modifier.onPlaced { search = it }) { flights.open(search); desk.send(LibraryAction.OpenScreen(Screen.SEARCH)) }
                IconButton(Icons.More, stringResource(R.string.more)) { desk.send(LibraryAction.OpenScreen(Screen.MORE)) }
            }
        }) { SelectionBar(desk, ui) }
        if (ui.filtering) FilterBar(ui, desk::send)
        Deck(deck, ui.bar, swipes && ui.selected.isEmpty() && !ui.filtering, { ui.bar.getOrNull(it)?.let { tab -> if (tab != desk.model.state.value.tab) desk.send(LibraryAction.OpenTab(tab)) } }, Modifier.weight(1f)) { tab, visible ->
            MainList(desk, ui.copy(tab = tab, trail = emptyList(), selected = if (tab == ui.tab) ui.selected else emptySet()), player, visible) { gone[tab] = it }
        }
    } }
}

/** One of the main lists. [onScroll] gets what tells how far its title has left the screen. */
@Composable
private fun MainList(desk: Desk, ui: LibraryUi, player: PlayerState, visible: Boolean, onScroll: (() -> Float) -> Unit) {
    val tab = ui.shown ?: return
    val kind = tab.kind
    if (kind == GroupKind.ALBUM) return Albums(desk, ui, player, visible, onScroll)
    val list = rememberLazyListState()
    LaunchedEffect(list) { onScroll { list.gone() } }
    Rewinds(ui, visible) { list.animateScrollToItem(0) }
    when {
        kind != null -> Groups(desk, ui, kind, visible, list)
        tab == Tab.HOME -> HomePage(desk, ui, visible, list)
        tab == Tab.PLAYLISTS -> Playlists(desk, ui, visible, list)
        tab == Tab.LISTENING -> ListeningPage(desk, ui, player, visible, list)
        else -> Songs(desk, ui, player, visible, list) { count, entrance -> SongsTitle(desk, ui, stringResource(tab.label), count, entrance) }
    }
}

/** Goes back to the beginning of a list when its name in the bar is tapped again. */
@Composable
internal fun Rewinds(ui: LibraryUi, visible: Boolean, rewind: suspend () -> Unit) {
    var seen by remember { mutableIntStateOf(ui.rewinds) }
    LaunchedEffect(ui.rewinds) {
        if (seen == ui.rewinds) return@LaunchedEffect
        seen = ui.rewinds
        if (visible) rewind()
    }
}

/** A page that was opened on top of the lists. */
@Composable
private fun Opened(desk: Desk, ui: LibraryUi, player: PlayerState) {
    val list = rememberLazyListState()
    val back = { desk.send(LibraryAction.Back) }
    when (val top = ui.top ?: return) {
        is Place.OfScreen -> when (top.screen) {
            Screen.SEARCH -> SearchScreen(desk, ui, player)
            Screen.MORE -> MorePage(desk, ui)
            Screen.SOURCES -> SourcesPage(desk, ui)
            Screen.LYRICS -> ImportPage(desk, ui)
            Screen.WIDGETS -> WidgetsPage(desk, ui)
            Screen.SEND -> SendPage(desk, ui)
            Screen.MISSING -> MissingPage(desk, ui)
            Screen.HISTORY -> HistoryPage(desk, ui, player)
        }
        is Place.OfTab -> {
            var gone by remember { mutableStateOf<() -> Float>({ 0f }) }
            Page(desk, ui, stringResource(top.tab.label), { gone() }, false, back) { MainList(desk, ui, player, true) { gone = it } }
        }
        is Place.OfGroup -> {
            val group = top.group
            val name = group.name ?: stringResource(top.kind.unknown)
            // The cover reaches up to the edge of the screen. A filter needs the room for the keyboard.
            val head = !ui.filtering
            Page(desk, ui, name, list::gone, head, back) {
                val albums: (@Composable (Entrance) -> Unit)? = if (!head || top.kind != GroupKind.ARTIST && top.kind != GroupKind.ALBUM_ARTIST) null else ({ ArtistAlbums(desk, ui, group, it) })
                Songs(desk, ui, player, true, list, albums) { count, entrance ->
                    val buttons = @Composable { Buttons(desk, ui, group.takeIf { top.kind == GroupKind.VIBE }?.key) }
                    if (!head) return@Songs
                    when (top.kind) {
                        GroupKind.ALBUM -> AlbumHead(desk, group, list, entrance, buttons)
                        GroupKind.ARTIST, GroupKind.ALBUM_ARTIST -> ArtistHead(desk, ui, group, list, entrance, buttons)
                        else -> SleevesHead(desk, name, Scope.In(top.kind, group.key), songsAndTime(count ?: group.songs, group.durationMs), list, entrance, group.art, buttons)
                    }
                }
            }
        }
        is Place.OfMix -> {
            val mix = top.mix
            val name = mix.title()
            val head = !ui.filtering
            Page(desk, ui, name, list::gone, head, back) {
                Songs(desk, ui, player, true, list) { count, entrance ->
                    if (!head) return@Songs
                    SleevesHead(desk, name, mix.scope, listOf(pluralStringResource(R.plurals.songs, count ?: mix.songs.size, count ?: mix.songs.size)), list, entrance) {
                        Help(mix.detail(), Modifier.padding(horizontal = 20.dp).arrives(entrance, 3, Arrivals.Rise))
                        PlayRow(desk::playAll) {
                            FilterButton(ui, desk::send)
                            val words = rememberWords()
                            val today = rememberToday()
                            // Tomorrow it is another one, so the day belongs to the name.
                            val saved = if (mix.kind == MixKind.SIMILAR) name else stringResource(R.string.mix_of_day, name, words.date(today))
                            IconButton(Icons.Playlist, stringResource(R.string.save_mix)) { desk.send(LibraryAction.MakePlaylist(saved, mix.songs)) }
                        }
                    }
                }
            }
        }
        is Place.OfPlaylist -> {
            val playlist = top.playlist
            val head = !ui.filtering
            Page(desk, ui, playlist.name, list::gone, head, back) {
                Songs(desk, ui, player, true, list) { count, entrance ->
                    if (!head) return@Songs
                    // A folder plays with everything inside, so that is what its numbers are about.
                    val all by desk.model.playlists.collectAsStateWithLifecycle()
                    val inside = remember(all, playlist) { if (playlist.kind == PlaylistKind.FOLDER) all.orEmpty().inside(playlist) else listOf(playlist) }
                    val songs = if (playlist.kind == PlaylistKind.SMART) count ?: 0 else inside.sumOf { it.songs }
                    val time = inside.sumOf { it.durationMs }
                    val facts = if (time > 0) songsAndTime(songs, time) else listOf(pluralStringResource(R.plurals.songs, songs, songs))
                    SleevesHead(desk, playlist.name, playlist.scope, facts, list, entrance) { Buttons(desk, ui, null) }
                }
            }
        }
    }
}

/**
 * A page with its bar. [reaches] is true if its picture lies under the bar and the clock. Then the bar is clear until the
 * picture has gone.
 */
@Composable
internal fun Page(desk: Desk, ui: LibraryUi, title: String, gone: () -> Float, reaches: Boolean, onBack: () -> Unit, content: @Composable () -> Unit) {
    val pages = ui.pages
    val shine = remember { Shine() }
    CompositionLocalProvider(LocalShine provides shine) { Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            if (!reaches) Spacer(Modifier.statusBarsPadding().height(BarHeight))
            if (ui.filtering) FilterBar(ui, desk::send)
            Box(Modifier.weight(1f).fillMaxWidth().clipToBounds()) { content() }
        }
        Prism(ui.selected.isNotEmpty(), {
            // The picture of a turned phone is small, and texts and buttons beside it come under the bar at once.
            TopBar(title, if (ui.filtering) ({ 1f }) else if (reaches && isWide()) ({ (gone() * 4).coerceAtMost(1f) }) else gone, onBack, solid = reaches) {
                if (pages.isNotEmpty()) IconButton(Icons.Appearance, stringResource(R.string.look_of_page)) { desk.openDesign(Target(pages, title)) }
            }
        }) { SelectionBar(desk, ui) }
    } }
}

/** This folder, and all that lies in it. */
private fun List<Playlist>.inside(folder: Playlist): List<Playlist> = listOf(folder) + filter { it.parentId == folder.id }.flatMap { inside(it) }

/** What can be done with an opened group or playlist. */
@Composable
private fun Buttons(desk: Desk, ui: LibraryUi, vibe: String?) = PlayRow(desk::playAll, crowded = ui.place?.kind == PlaylistKind.FOLDER || !vibe.isNullOrEmpty()) {
    FilterButton(ui, desk::send)
    // A smart playlist has its order in its rules.
    if (ui.place?.kind != PlaylistKind.SMART) SortButton(desk::send)
    if (!vibe.isNullOrEmpty()) EditVibe(desk.model, vibe)
    // A playlist has this among its options.
    if (ui.place == null && desk.openNear != null) IconButton(Icons.Near, stringResource(R.string.near_pass_on)) { desk.passOn(false) }
    ui.place?.let { place ->
        if (place.kind == PlaylistKind.FOLDER) IconButton(Icons.Add, stringResource(R.string.new_here)) { desk.send(LibraryAction.Show(Panel.NEW)) }
        IconButton(Icons.More, stringResource(R.string.playlist_options)) { desk.send(LibraryAction.ShowOptions(place)) }
    }
}

@Composable
internal fun FilterButton(ui: LibraryUi, send: (LibraryAction) -> Unit) = IconButton(
    Icons.Filter, stringResource(R.string.filter), tint = if (ui.filtering) Nour.colors.accent else Nour.colors.text,
    state = stringResource(if (ui.filtering) R.string.on else R.string.off),
) { send(LibraryAction.ToggleFilter) }

@Composable
internal fun SortButton(send: (LibraryAction) -> Unit) = IconButton(Icons.Sort, stringResource(R.string.sort)) { send(LibraryAction.Show(Panel.SORT)) }

@Composable
private fun FilterBar(ui: LibraryUi, send: (LibraryAction) -> Unit) = Column {
    val lossless = @Composable {
        TextButton(stringResource(R.string.lossless_only), active = ui.filter.losslessOnly) {
            send(LibraryAction.SetFilter(ui.filter.copy(losslessOnly = !ui.filter.losslessOnly)))
        }
    }
    // Large letters need the whole width to show what is typed.
    val large = LocalDensity.current.fontScale > 1.3f && !isWide()
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 12.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        // Kept here as well: the field must show each letter at once, not after a trip through the model.
        var text by remember(ui.list) { mutableStateOf(ui.filter.text) }
        val hint = stringResource(R.string.filter_hint)
        val focus = remember { FocusRequester() }
        LaunchedEffect(Unit) { focus.requestFocus() }
        BasicTextField(
            text, { text = it; send(LibraryAction.SetFilter(ui.filter.copy(text = it))) },
            Modifier.weight(1f).focusRequester(focus).lineBelow(Nour.colors.muted).heightIn(min = 48.dp).semantics { contentDescription = hint },
            textStyle = Nour.type.body.copy(color = Nour.colors.text), singleLine = true, cursorBrush = SolidColor(Nour.colors.accent),
            decorationBox = { field ->
                Box(contentAlignment = Alignment.CenterStart) {
                    if (text.isEmpty()) Text(hint, color = Nour.colors.muted)
                    field()
                }
            },
        )
        if (!large) lossless()
        IconButton(Icons.Close, stringResource(R.string.close)) { send(LibraryAction.ToggleFilter) }
    }
    if (large) Box(Modifier.padding(start = 20.dp, bottom = 8.dp)) { lossless() }
}

@Composable
private fun SelectionBar(desk: Desk, ui: LibraryUi) {
    // While the bar rolls away nothing is selected any more, but the number must not change to 0, nor the buttons to others.
    var count by remember { mutableIntStateOf(ui.selected.size) }
    var picking by remember { mutableStateOf(ui.picking) }
    if (ui.selected.isNotEmpty()) { count = ui.selected.size; picking = ui.picking }
    Row(
        Modifier.fillMaxWidth().barGround().statusBarsPadding().height(BarHeight).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(Icons.Close, stringResource(R.string.clear_selection), Modifier.weight(1f)) { desk.send(LibraryAction.ClearSelection) }
        val spoken = pluralStringResource(R.plurals.selected, count, count)
        Box(Modifier.weight(1f)) { Text("$count", Modifier.semantics { contentDescription = spoken }, Nour.type.mono) }
        if (picking) {
            IconButton(Icons.SelectAll, stringResource(R.string.select_all)) { desk.send(LibraryAction.SelectAll) }
            TextButton(stringResource(R.string.near_pass), Modifier.padding(horizontal = 8.dp), Icons.Near, main = true) { desk.passOn(true) }
            return@Row
        }
        IconButton(Icons.Play, stringResource(R.string.play), Modifier.weight(1f)) { desk.queueSelected(null) }
        IconButton(Icons.PlayNext, stringResource(R.string.play_next), Modifier.weight(1f)) { desk.queueSelected(true) }
        IconButton(Icons.AddToQueue, stringResource(R.string.add_to_queue), Modifier.weight(1f)) { desk.queueSelected(false) }
        IconButton(Icons.Playlist, stringResource(R.string.add_to_playlist), Modifier.weight(1f)) { desk.send(LibraryAction.AddSelected) }
        if (ui.place != null && ui.place?.kind != PlaylistKind.SMART)
            IconButton(Icons.Remove, stringResource(R.string.remove_from_playlist), Modifier.weight(1f)) { desk.send(LibraryAction.RemoveEntries(ui.selected)) }
        IconButton(Icons.SelectAll, stringResource(R.string.select_all), Modifier.weight(1f)) { desk.send(LibraryAction.SelectAll) }
    }
}

/** The names of the lists. A light on the line above them marks the open one and moves along while pages change. It can also be dragged. */
@Composable
private fun Navigation(ui: LibraryUi, deck: DeckState, height: Dp, part: Float, modifier: Modifier, send: (LibraryAction) -> Unit) {
    val colors = Nour.colors
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    // At the start the light runs along the line until it finds its place.
    val start = remember { Animatable(if (Nour.calm) 1f else 0f) }
    LaunchedEffect(Unit) { start.animateTo(1f, tween(900, 120, Landing)) }
    Row(
        // On a turned phone the bar goes on under the keys at the side.
        modifier.drawBehind {
            drawRect(colors.raised, Offset(-size.width, 0f), Size(3 * size.width, size.height))
            drawRect(colors.line, size = Size(size.width, 1.dp.toPx()))
            if (part < 1f) drawRect(colors.line, Offset(if (rtl) size.width - 1.dp.toPx() else 0f, 0f), Size(1.dp.toPx(), size.height))
            val width = size.width / ui.bar.size
            val x = ((if (rtl) ui.bar.size - 1 - deck.place else deck.place) + 0.5f) * width * start.value
            val moving = sin(abs(deck.offset).coerceIn(0f, 1f) * PI.toFloat())
            val light = lerp(colors.text, colors.accent, moving)
            val half = width * (0.36f + 0.3f * moving)
            drawRect(Brush.horizontalGradient(0f to Color.Transparent, 0.5f to light, 1f to Color.Transparent, startX = x - half, endX = x + half), Offset(x - half, 0f), Size(2 * half, 2.dp.toPx()))
            // The light falls on the bar below it.
            val reach = width * 0.62f
            drawRect(Brush.radialGradient(listOf(light.copy(alpha = 0.16f), Color.Transparent), Offset(x, 0f), reach), Offset(x - reach, 0f), Size(2 * reach, reach.coerceAtMost(size.height)))
        }.draggable(
            rememberDraggableState { deck.drag(-it * ui.bar.size * if (rtl) -1 else 1) }, Orientation.Horizontal, enabled = ui.trail.isEmpty() && ui.selected.isEmpty() && !ui.filtering,
            startDragImmediately = false, onDragStopped = { deck.release(-it * if (rtl) -1 else 1) },
        ).navigationBarsPadding().height(height),
    ) {
        // All names get smaller together until the longest one fits.
        val names = ui.bar.map { stringResource(it.label) }
        val style = Nour.type.small.copy(fontWeight = FontWeight(600))
        val measurer = rememberTextMeasurer()
        val density = LocalDensity.current
        val keys = WindowInsets.navigationBars.run { getLeft(density, LocalLayoutDirection.current) + getRight(density, LocalLayoutDirection.current) }
        val room = (LocalWindowInfo.current.containerSize.width * part - keys) / names.size - with(density) { 12.dp.toPx() }
        val fit = remember(names, style, room, measurer) { (room / names.maxOf { measurer.measure(it, style, maxLines = 1).size.width }).coerceIn(0.5f, 1f) }
        ui.bar.forEachIndexed { i, tab ->
            val near = { (1 - abs(deck.place - i)).coerceIn(0f, 1f) }
            NavTab(names[i], fit, near, ui.tab == tab, Modifier.weight(1f)) { send(LibraryAction.OpenTab(tab)) }
        }
    }
}

@Composable
private fun NavTab(label: String, fit: Float, near: () -> Float, active: Boolean, modifier: Modifier, onClick: () -> Unit) = Box(
    modifier.fillMaxHeight().clickable(role = Role.Tab, onClick = onClick).semantics { selected = active }, Alignment.Center,
) {
    val colors = Nour.colors
    val style = Nour.type.small.copy(fontSize = Nour.type.small.fontSize * fit, fontWeight = FontWeight(500))
    BasicText(label, style = style, maxLines = 1, color = { lerp(colors.muted, colors.text, near()) })
}
