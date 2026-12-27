// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.ui

import android.app.Application
import android.net.Uri
import android.os.Bundle
import android.util.LruCache
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.paging.PagingData
import androidx.paging.cachedIn
import androidx.paging.insertSeparators
import androidx.paging.map
import io.github.abdelrahmanmahmoud237.nourman.library.AlbumFacts
import io.github.abdelrahmanmahmoud237.nourman.library.AnalysisCount
import io.github.abdelrahmanmahmoud237.nourman.library.AnalysisState
import io.github.abdelrahmanmahmoud237.nourman.library.BrokenFile
import io.github.abdelrahmanmahmoud237.nourman.library.Filter
import io.github.abdelrahmanmahmoud237.nourman.library.Group
import io.github.abdelrahmanmahmoud237.nourman.library.GroupKind
import io.github.abdelrahmanmahmoud237.nourman.library.GroupSort
import io.github.abdelrahmanmahmoud237.nourman.library.ImportState
import io.github.abdelrahmanmahmoud237.nourman.library.ImportedLyrics
import io.github.abdelrahmanmahmoud237.nourman.library.ImportedPlaylist
import io.github.abdelrahmanmahmoud237.nourman.library.LibraryHost
import io.github.abdelrahmanmahmoud237.nourman.library.Listen
import io.github.abdelrahmanmahmoud237.nourman.library.Mix
import io.github.abdelrahmanmahmoud237.nourman.library.Order
import io.github.abdelrahmanmahmoud237.nourman.library.Playlist
import io.github.abdelrahmanmahmoud237.nourman.library.PlaylistKind
import io.github.abdelrahmanmahmoud237.nourman.library.Recent
import io.github.abdelrahmanmahmoud237.nourman.library.RemovedEntries
import io.github.abdelrahmanmahmoud237.nourman.library.Rules
import io.github.abdelrahmanmahmoud237.nourman.library.ScanState
import io.github.abdelrahmanmahmoud237.nourman.library.Scope
import io.github.abdelrahmanmahmoud237.nourman.library.SearchResults
import io.github.abdelrahmanmahmoud237.nourman.library.Song
import io.github.abdelrahmanmahmoud237.nourman.library.SongDetails
import io.github.abdelrahmanmahmoud237.nourman.library.SongSort
import io.github.abdelrahmanmahmoud237.nourman.library.SongVibes
import io.github.abdelrahmanmahmoud237.nourman.library.Vibe
import io.github.abdelrahmanmahmoud237.nourman.library.VibeChoice
import io.github.abdelrahmanmahmoud237.nourman.player.Storage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class Tab(val kind: GroupKind?, val scope: Scope?) {
    HOME(null, null), SONGS(null, Scope.All), ALBUMS(GroupKind.ALBUM, null), ARTISTS(GroupKind.ARTIST, null), VIBES(GroupKind.VIBE, null),
    ALBUM_ARTISTS(GroupKind.ALBUM_ARTIST, null), GENRES(GroupKind.GENRE, null), FOLDERS(GroupKind.FOLDER, null),
    YEARS(GroupKind.YEAR, null), RECENT(null, Scope.RecentlyAdded), MOST_PLAYED(null, Scope.MostPlayed),
    FAVORITES(null, Scope.Favorites), PLAYLISTS(null, null), RECENTLY_PLAYED(null, Scope.RecentlyPlayed), LISTENING(null, null),
}

/** Something that happened, told at the bottom of the library for a while. */
sealed interface ListNotice {
    data class Added(val songs: Int, val to: String) : ListNotice
    data class Favored(val songs: Int) : ListNotice
    data class Removed(val entries: RemovedEntries) : ListNotice
    /** Null if the file could not be read. */
    data class Imported(val playlist: ImportedPlaylist?) : ListNotice
    data class Exported(val done: Boolean) : ListNotice
    /** Something could not be written down, most likely because the phone is full. */
    data object NotSaved : ListNotice
    /** The library was broken and is being built anew. */
    data object StartedOver : ListNotice
    /** Too little is known about a song to find others like it. */
    data object NothingSimilar : ListNotice
    /** Another app gets so many songs in one go and not more. */
    data class SharedSome(val songs: Int) : ListNotice
}

/** A playlist that is being made or renamed. [songs] go into it at once. A smart one also has [rules], and so does a [vibe]. */
data class Draft(
    val kind: PlaylistKind, val id: Long? = null, val name: String = "", val parent: Long? = null, val songs: List<Long> = emptyList(),
    val rules: Rules = Rules(), val vibe: Boolean = false,
)

/** Pages that are not lists of music. */
enum class Screen { SEARCH, MORE, SOURCES, LYRICS, MISSING, HISTORY, WIDGETS, SEND }

/** A page that lies on top of a list of the bar. */
sealed interface Place {
    /** Tells pages apart. The same page can lie in the trail twice. */
    val key: String

    /** One of the lists that are not in the bar. */
    data class OfTab(val tab: Tab) : Place { override val key get() = "tab ${tab.name}" }
    data class OfGroup(val kind: GroupKind, val group: Group) : Place { override val key get() = "$kind ${group.key}" }
    data class OfPlaylist(val playlist: Playlist) : Place { override val key get() = "playlist ${playlist.id}" }
    data class OfScreen(val screen: Screen) : Place { override val key get() = "screen ${screen.name}" }
    data class OfMix(val mix: Mix) : Place { override val key get() = "mix ${mix.kind} ${mix.name.orEmpty()}" }
}

/** What the user is looking at. */
data class LibraryUi(
    /** The list of the bar at the back of everything. */
    val tab: Tab = MainTabs[0],
    /** What was opened on top of it, one after the other. */
    val trail: List<Place> = emptyList(),
    /** The lists whose filter is open, by [list]. */
    val filters: Map<String, Filter> = emptyMap(),
    /** The [Song.key]s of the selected rows. */
    val selected: Set<Long> = emptySet(),
    val panel: Panel? = null,
    /** The lists at the bottom of the screen. The others are opened from the More page. */
    val bar: List<Tab> = MainTabs.take(Custom.BAR),
    val folders: List<Uri> = emptyList(),
    val hasPermission: Boolean = false,
    /** What is typed into the search over everything. */
    val search: String = "",
    val notice: ListNotice? = null,
    val draft: Draft? = null,
    /** The playlist or folder whose options are open. */
    val options: Playlist? = null,
    /** The songs that wait for the user to choose a playlist or vibes. */
    val adding: List<Long> = emptyList(),
    /** Songs are being picked for a phone nearby. A tap selects them and does not play them. */
    val picking: Boolean = false,
    /** Grows each time a list should go back to its beginning. */
    val rewinds: Int = 0,
) {
    val top: Place? get() = trail.lastOrNull()
    /** The list on screen. */
    val list: String get() = top?.key ?: tab.name
    /** Tells the pages of the trail apart. The lists of the bar are one page together. */
    val page: String get() = if (top == null) "lists" else "${trail.size} ${top?.key}"
    /** What [page] will be once [place] is open. */
    internal fun next(place: Place) = "${trail.size + 1} ${place.key}"
    /** The list on screen, if it is one of the main ones and not something that was opened from it. */
    val shown: Tab? get() = if (top == null) tab else (top as? Place.OfTab)?.tab
    val opened: Group? get() = (top as? Place.OfGroup)?.group
    /** The kind of what is opened. */
    val kind: GroupKind? get() = (top as? Place.OfGroup)?.kind
    /** The opened playlist or folder. */
    val place: Playlist? get() = (top as? Place.OfPlaylist)?.playlist
    val mix: Mix? get() = (top as? Place.OfMix)?.mix
    val screen: Screen? get() = (top as? Place.OfScreen)?.screen
    val songs: Scope? get() = place?.scope ?: mix?.scope ?: opened?.let { Scope.In(kind!!, it.key) } ?: shown?.scope
    val filter: Filter get() = filters[list] ?: Filter()
    /** The filter field is open. */
    val filtering: Boolean get() = list in filters

    /** One step back, or null where only leaving the app is left. */
    fun back(): LibraryUi? = when {
        panel == Panel.NAME && draft?.songs?.isNotEmpty() == true -> copy(panel = Panel.ADD_TO, draft = null)
        panel == Panel.RULES && options != null -> copy(panel = Panel.OPTIONS, draft = null)
        panel != null -> copy(panel = null, draft = null, options = null, adding = emptyList())
        selected.isNotEmpty() -> copy(selected = emptySet())
        filtering -> copy(filters = filters - list)
        trail.isNotEmpty() -> copy(trail = trail.dropLast(1), search = if (screen == Screen.SEARCH) "" else search)
        picking -> copy(picking = false)
        tab != bar.first() -> copy(tab = bar.first())
        else -> null
    }

    /** The pages that lie on top of each other now, each as if it were the last one. */
    val stack: List<LibraryUi> get() = List(trail.size + 1) { i -> if (i == trail.size) this else copy(trail = trail.take(i), selected = emptySet()) }

    /** Opens a page on top. */
    internal fun open(place: Place) = copy(trail = trail + place, filters = filters - place.key, selected = emptySet(), panel = null)
}

/** What can be laid over a list for a while. */
enum class Panel { SORT, NEW, ADD_TO, NAME, RULES, OPTIONS, VIBES }

sealed interface LibraryAction {
    data class OpenTab(val tab: Tab) : LibraryAction
    data class OpenGroup(val kind: GroupKind, val group: Group) : LibraryAction
    /** Opens the artist with this key, for example from an album. */
    data class OpenArtist(val key: Long) : LibraryAction
    data class OpenArtistOf(val song: Long) : LibraryAction
    data class OpenAlbum(val key: Long) : LibraryAction
    data class OpenScreen(val screen: Screen) : LibraryAction
    data class Search(val text: String) : LibraryAction
    data class ImportLyrics(val files: List<Uri>) : LibraryAction
    data class ImportLyricsFolder(val tree: Uri) : LibraryAction
    data object CancelImport : LibraryAction
    /** Says which song an imported file belongs to. Null throws the file away. */
    data class DecideImport(val import: Long, val song: Long?) : LibraryAction
    data object DiscardImports : LibraryAction
    data class OpenPlaylist(val playlist: Playlist) : LibraryAction
    data class OpenMix(val mix: Mix) : LibraryAction
    /** Opens songs that sound like this one. */
    data class OpenSimilar(val song: Long) : LibraryAction
    /** Opens the place to name a new playlist, or to set the rules of a smart one. */
    data class StartDraft(val draft: Draft) : LibraryAction
    data class ChangeDraft(val draft: Draft) : LibraryAction
    data object SaveDraft : LibraryAction
    /** Makes a playlist of these songs at once. */
    data class MakePlaylist(val name: String, val songs: List<Long>) : LibraryAction
    data class ShowOptions(val playlist: Playlist) : LibraryAction
    data class RenamePlaylist(val id: Long, val name: String) : LibraryAction
    data class MovePlaylist(val id: Long, val folder: Long?) : LibraryAction
    data class DeletePlaylist(val id: Long) : LibraryAction
    data class ImportPlaylist(val file: Uri) : LibraryAction
    data class ExportPlaylist(val id: Long, val file: Uri) : LibraryAction
    /** Asks where the selected songs should go. */
    data object AddSelected : LibraryAction
    data class AddSong(val song: Long) : LibraryAction
    /** Null adds to the favorites. */
    data class AddTo(val playlist: Playlist?) : LibraryAction
    /** Shows the vibes of these songs, or of the ones that were about to be added to a playlist. */
    data class ShowVibes(val songs: List<Long>? = null) : LibraryAction
    /** Says that songs belong to a vibe or not. Null leaves it to the rules. */
    data class ChooseVibe(val vibe: Long, val songs: List<Long>, val choice: VibeChoice?) : LibraryAction
    data class DeleteVibe(val id: Long) : LibraryAction
    data object RestoreVibes : LibraryAction
    data class Analyze(val on: Boolean, val first: Long? = null) : LibraryAction
    data class AnalyzeOnCharger(val on: Boolean) : LibraryAction
    data class RemoveEntries(val entries: Set<Long>) : LibraryAction
    /** Puts an entry behind another one, or first. */
    data class MoveEntry(val entry: Long, val after: Long?) : LibraryAction
    data object UndoRemove : LibraryAction
    data object ForgetNotice : LibraryAction
    data class RememberListening(val on: Boolean) : LibraryAction
    data object ForgetListening : LibraryAction
    data class SetFilter(val filter: Filter) : LibraryAction
    data object ToggleFilter : LibraryAction
    data class SetFavorite(val songs: Set<Long>, val favorite: Boolean) : LibraryAction
    data class SetColumns(val columns: Int) : LibraryAction
    data class Show(val panel: Panel) : LibraryAction
    /** Takes away what is laid over the page, with all of its steps. */
    data object ClosePanel : LibraryAction
    data class ToggleSelected(val row: Long) : LibraryAction
    data object SelectAll : LibraryAction
    data object ClearSelection : LibraryAction
    /** Begins to pick songs for a phone nearby, or ends that. */
    data class PickSongs(val on: Boolean) : LibraryAction
    data class Tell(val notice: ListNotice) : LibraryAction
    data class SortSongs(val by: SongSort) : LibraryAction
    data class SortGroups(val by: GroupSort) : LibraryAction
    data class AddFolder(val tree: Uri) : LibraryAction
    data class RemoveFolder(val tree: Uri) : LibraryAction
    data object Rescan : LibraryAction
    data object PermissionChanged : LibraryAction
    data object Back : LibraryAction
    /** Something outside of the app opens a list: one of the bar, named after [Entry.TAB], or a [Recent] by its id. */
    data class OpenList(val id: String) : LibraryAction
}

@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
class LibraryViewModel(application: Application, saved: SavedStateHandle) : AndroidViewModel(application) {
    private val library = (application as LibraryHost).library
    private val restored = saved.get<Bundle>(SAVED)?.let { LibraryUi().restored(it) }
    private val mutableState = MutableStateFlow((restored?.first ?: LibraryUi()).copy(hasPermission = library.hasPermission(), folders = library.folders()))
    val state: StateFlow<LibraryUi> = mutableState
    val scan: StateFlow<ScanState> = library.scanState
    val broken: Flow<List<BrokenFile>> by lazy { library.brokenFiles() }
    val permission get() = library.permission
    /** Null in tests of single parts. */
    internal val widgets: Widgets? get() = (getApplication<Application>() as? WidgetHost)?.widgets

    private val scope = state.map { it.songs }.distinctUntilChanged()
    private val kind = state.map { it.shown?.kind }.distinctUntilChanged()

    /** How the list on screen is sorted. */
    val songOrders: StateFlow<List<Order<SongSort>>> =
        scope.flatMapLatest { if (it == null) flowOf(emptyList()) else library.songOrders(it) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val groupOrders: StateFlow<List<Order<GroupSort>>> =
        kind.flatMapLatest { if (it == null) flowOf(emptyList()) else library.groupOrders(it) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /** How the songs of [scope] are sorted. */
    fun ordersOf(scope: Scope): Flow<List<Order<SongSort>>> = library.songOrders(scope)

    /** A list whose pages stay loaded as long as somebody looks at it, and a little longer. */
    private class Kept(val scope: CoroutineScope, val pages: Flow<PagingData<*>>) {
        var users = 0
        var end: Job? = null
    }

    private val kept = HashMap<Any, Kept>()

    /**
     * Several lists can be on screen at once, because one passes over the other. So each has pages of its own. A list that is shown
     * again begins at [start], where it was scrolled to.
     */
    @Suppress("UNCHECKED_CAST")
    private fun <T : Any> keep(key: Any, pages: () -> Flow<PagingData<T>>): Flow<PagingData<T>> = kept.getOrPut(key) {
        val scope = CoroutineScope(viewModelScope.coroutineContext + SupervisorJob(viewModelScope.coroutineContext[Job]))
        Kept(scope, pages().cachedIn(scope)).also { expire(key, it) }
    }.pages as Flow<PagingData<T>>

    private fun expire(key: Any, list: Kept) {
        list.end = viewModelScope.launch {
            delay(KEEP_MS)
            kept.remove(key)
            list.scope.cancel()
        }
    }

    /** Must be called for every list that is on screen, and [release] when it goes. */
    fun hold(key: Any) { kept[key]?.run { users++; end?.cancel(); end = null } }
    fun release(key: Any) { kept[key]?.let { if (--it.users == 0) expire(key, it) } }

    private fun filterOf(list: String) = state.map { it.filters[list] ?: Filter() }.distinctUntilChanged().debounce { if (it.text.isEmpty()) 0 else 120 }

    fun songs(list: String, scope: Scope, start: Int = 0): Flow<PagingData<Song>> = keep(list to scope) {
        combine(library.songOrders(scope), filterOf(list), ::Pair).flatMapLatest { (orders, filter) -> library.songs(scope, orders, filter, start) }
    }

    fun groups(list: String, kind: GroupKind, start: Int = 0): Flow<PagingData<Group>> = keep(list to kind) {
        combine(library.groupOrders(kind), filterOf(list), ::Pair).flatMapLatest { (orders, filter) -> library.groups(kind, orders, filter, start) }
    }

    internal val statistics by lazy { Statistics(library.listening) }
    internal val home by lazy { Home(library, viewModelScope) }
    fun history(): Flow<PagingData<Past>> = keep("history") {
        library.listening.history().map { all ->
            all.map<Listen, Past> { Past.Heard(it) }.insertSeparators { before, after ->
                val day = (after as? Past.Heard)?.listen?.day
                if (day != null && day != (before as? Past.Heard)?.listen?.day) Past.OfDay(day) else null
            }
        }
    }

    /** The user plays from this list. */
    fun played(from: Scope) = library.notePlayed(from)

    private val covers = LruCache<Scope, List<String>>(300)
    /** Pictures of different albums in [scope], and what is known of them already, so that rows do not flicker when they come back. */
    fun covers(scope: Scope): Flow<List<String>> = library.covers(scope).onEach { covers.put(scope, it) }
    fun knownCovers(scope: Scope): List<String>? = covers[scope]
    fun albums(within: Scope.In): Flow<List<Group>> = library.albums(within)
    /** How many songs in [scope] were heard at least once. */
    fun heard(scope: Scope): Flow<Int> = library.heard(scope)
    fun albumFacts(album: String): Flow<AlbumFacts?> = album.toLongOrNull()?.let(library::albumFacts) ?: flowOf(null)

    val columns: StateFlow<Int> = library.gridColumns.stateIn(viewModelScope, SharingStarted.Eagerly, 3)

    /** Null while nothing is typed. The last results stay until the next ones are there. */
    val results: StateFlow<SearchResults?> = state.map { it.search.trim() }.distinctUntilChanged().mapLatest { text ->
        if (text.isEmpty()) return@mapLatest null
        delay(TYPING_MS)
        library.search(text)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    /**
     * The first search is slow, because the index is not in memory yet and the code not compiled.
     * So the app searches for something once when the search opens, before anybody has typed.
     */
    private var searched = false

    suspend fun findSongs(text: String): List<Song> = if (text.isBlank()) emptyList() else library.search(text).songs.take(6)

    val importState: StateFlow<ImportState> = library.importState
    val imports: Flow<List<ImportedLyrics>> by lazy { library.lyricsImports() }
    val importCount: Flow<Int> by lazy { library.lyricsImportCount() }

    private val mutablePlaylists = MutableStateFlow<List<Playlist>?>(null)
    /** All playlists and folders, read when they are first needed. */
    val playlists: StateFlow<List<Playlist>?> = mutablePlaylists

    /** For everything that saves: a full disk is told to the user instead of ending the app. */
    private fun launch(block: suspend CoroutineScope.() -> Unit) = viewModelScope.launch(Storage.handler, block = block)

    init {
        saved.setSavedStateProvider(SAVED) { state.value.toBundle() }
        viewModelScope.launch {
            var before = Storage.failures.value
            Storage.failures.collect { now -> if (now > before) mutableState.update { it.copy(notice = ListNotice.NotSaved) }; before = now }
        }
        viewModelScope.launch { library.startedOver.first { it }; mutableState.update { it.copy(notice = ListNotice.StartedOver) } }
        restored?.second?.let { rest ->
            viewModelScope.launch {
                val byId = library.playlists.first().associateBy { it.id }
                mutableState.update { ui -> if (ui.trail == restored.first.trail) ui.copy(trail = ui.trail + rest.current(byId)) else ui }
            }
        }
        viewModelScope.launch(Dispatchers.Default) {
            // The main thread is busy with the first page now, and that page is not complete without its mix.
            if ((restored?.first?.tab ?: (application as AppearanceHost).appearance.stored.await().bar.first()) == Tab.HOME) home.begin()
        }
        viewModelScope.launch {
            // The app opens with the first list of the bar.
            var first = restored == null
            (application as AppearanceHost).appearance.custom.filterNotNull().map { it.bar }.distinctUntilChanged().collect { bar ->
                val start = first
                first = false
                // Another list may have been opened before this was read.
                mutableState.update { if (start && it.tab == MainTabs[0] || it.tab !in bar) it.copy(bar = bar, tab = bar.first()) else it.copy(bar = bar) }
            }
        }
        viewModelScope.launch {
            state.map { ui -> ui.tab == Tab.PLAYLISTS || ui.panel == Panel.ADD_TO || ui.trail.any { it is Place.OfPlaylist || it == Place.OfTab(Tab.PLAYLISTS) } }.distinctUntilChanged()
                .flatMapLatest { if (it) library.playlists else emptyFlow() }.collect { all ->
                    mutablePlaylists.value = all
                    val byId = all.associateBy { it.id }
                    // What is open may have been renamed or deleted.
                    mutableState.update { ui -> ui.copy(trail = ui.trail.current(byId), options = byId[ui.options?.id]) }
                }
        }
    }

    val vibes: Flow<List<Vibe>> get() = library.vibes
    fun vibesOf(song: Long): Flow<SongVibes> = library.vibesOf(song)
    val defaultVibes get() = library.defaultVibes
    val analysis: StateFlow<AnalysisState> = library.analysisState
    val analysisCount: Flow<AnalysisCount> get() = library.analysisCount
    val analyzesOnCharger: Flow<Boolean> get() = library.analyzesOnCharger

    suspend fun count(rules: Rules): Int = library.count(rules)
    suspend fun playlistSongs(id: Long): List<Song> = library.playlistSongs(id)

    private fun save(draft: Draft) = launch {
        val name = draft.name.trim().ifEmpty { return@launch }
        val smart = draft.kind == PlaylistKind.SMART
        if (draft.vibe) {
            library.saveVibe(draft.id, name, draft.rules)
        } else if (draft.id != null) {
            library.renamePlaylist(draft.id, name)
            if (smart) library.setRules(draft.id, draft.rules)
        } else {
            library.createPlaylist(name, draft.kind, draft.parent, draft.rules.takeIf { smart }, draft.songs)
        }
        mutableState.update {
            it.copy(
                trail = if (!draft.vibe) it.trail else it.trail.map { place ->
                    if (place is Place.OfGroup && place.kind == GroupKind.VIBE && place.group.key == draft.id.toString()) place.copy(group = place.group.copy(name = name)) else place
                },
                panel = null, draft = null, options = null, adding = emptyList(), selected = if (draft.songs.isEmpty()) it.selected else emptySet(),
                notice = if (draft.songs.isEmpty()) it.notice else ListNotice.Added(draft.songs.size, name),
            )
        }
    }

    fun details(song: Long): Flow<SongDetails?> = library.details(song)

    fun send(action: LibraryAction) {
        when (action) {
            is LibraryAction.OpenTab -> mutableState.update {
                // Something from the More page lies on top of it.
                if (action.tab !in it.bar) it.open(Place.OfTab(action.tab))
                else if (it.tab == action.tab && it.trail.isEmpty() && it.panel == null) it.copy(rewinds = it.rewinds + 1)
                else it.copy(tab = action.tab, trail = emptyList(), draft = null, options = null, adding = emptyList(), selected = emptySet(), panel = null, search = "")
            }
            is LibraryAction.OpenList -> launch {
                val screen = Screen.entries.find { Entry.SCREEN + it.name == action.id }
                val recent = if (screen != null || action.id.startsWith(Entry.TAB)) null else library.recent(action.id) ?: return@launch
                val tab = if (recent == null) Tab.entries.find { Entry.TAB + it.name == action.id } else recent.tab
                if (screen == null && tab == null && recent == null) return@launch
                // Whatever is open belongs to another errand.
                mutableState.update { it.copy(trail = emptyList(), draft = null, options = null, adding = emptyList(), selected = emptySet(), panel = null, search = "") }
                val kind = (recent?.scope as? Scope.In)?.kind
                if (screen != null) send(LibraryAction.OpenScreen(screen))
                else if (tab != null) send(LibraryAction.OpenTab(tab))
                else if (kind != null) recent.group?.let { send(LibraryAction.OpenGroup(kind, it)) }
                else recent?.playlist?.let { send(LibraryAction.OpenPlaylist(it)) }
            }
            is LibraryAction.OpenGroup -> mutableState.update { it.open(Place.OfGroup(action.kind, action.group)) }
            is LibraryAction.OpenArtist -> launch {
                // Collections name an artist that no single song has.
                val kind = GroupKind.ARTIST.takeIf { library.group(it, "${action.key}") != null } ?: GroupKind.ALBUM_ARTIST
                library.group(kind, "${action.key}")?.let { send(LibraryAction.OpenGroup(kind, it)) }
            }
            is LibraryAction.OpenArtistOf -> launch { library.artistOf(action.song)?.let { send(LibraryAction.OpenGroup(GroupKind.ARTIST, it)) } }
            is LibraryAction.OpenAlbum -> launch { library.group(GroupKind.ALBUM, "${action.key}")?.let { send(LibraryAction.OpenGroup(GroupKind.ALBUM, it)) } }
            is LibraryAction.OpenScreen -> {
                if (action.screen == Screen.SEARCH && !searched) { searched = true; launch { library.search("the") } }
                mutableState.update {
                    val place = Place.OfScreen(action.screen)
                    // More is the beginning of a new trail, like a list of the bar.
                    val under = if (action.screen == Screen.MORE) it.copy(trail = emptyList()) else it.copy(trail = it.trail - place)
                    under.open(place).copy(search = if (action.screen == Screen.SEARCH) "" else it.search, folders = if (action.screen == Screen.SOURCES) library.folders() else it.folders)
                }
            }
            is LibraryAction.Search -> mutableState.update { it.copy(search = action.text) }
            is LibraryAction.ImportLyrics -> library.importLyrics(action.files)
            is LibraryAction.ImportLyricsFolder -> library.importLyrics(action.tree)
            LibraryAction.CancelImport -> library.cancelImport()
            is LibraryAction.DecideImport -> launch { library.decideImport(action.import, action.song) }
            LibraryAction.DiscardImports -> launch { library.discardImports() }
            is LibraryAction.OpenPlaylist -> mutableState.update { it.open(Place.OfPlaylist(action.playlist)) }
            is LibraryAction.OpenMix -> mutableState.update { it.open(Place.OfMix(action.mix)) }
            is LibraryAction.OpenSimilar -> launch {
                val mix = library.songsById(listOf(action.song)).firstOrNull()?.let { library.similar(it) }
                mutableState.update { if (mix == null) it.copy(notice = ListNotice.NothingSimilar) else it.open(Place.OfMix(mix)) }
            }
            is LibraryAction.StartDraft -> mutableState.update {
                it.copy(draft = action.draft, panel = if (action.draft.kind == PlaylistKind.SMART) Panel.RULES else Panel.NAME)
            }
            is LibraryAction.ChangeDraft -> mutableState.update { it.copy(draft = action.draft) }
            LibraryAction.SaveDraft -> state.value.draft?.let(::save)
            is LibraryAction.MakePlaylist -> save(Draft(PlaylistKind.SONGS, name = action.name, songs = action.songs))
            is LibraryAction.ShowOptions -> mutableState.update { it.copy(options = action.playlist, panel = Panel.OPTIONS) }
            is LibraryAction.RenamePlaylist -> launch { library.renamePlaylist(action.id, action.name.trim().ifEmpty { return@launch }) }
            is LibraryAction.MovePlaylist -> launch { library.movePlaylist(action.id, action.folder) }
            is LibraryAction.DeletePlaylist -> {
                mutableState.update { it.copy(panel = null, options = null) }
                launch { library.deletePlaylist(action.id) }
            }
            is LibraryAction.ImportPlaylist -> launch {
                val outcome = library.importPlaylist(action.file, state.value.place?.id)
                mutableState.update { it.copy(notice = ListNotice.Imported(outcome)) }
            }
            is LibraryAction.ExportPlaylist -> launch {
                val done = library.exportPlaylist(action.id, action.file)
                mutableState.update { it.copy(notice = ListNotice.Exported(done), panel = null, options = null) }
            }
            LibraryAction.AddSelected -> launch {
                val selected = state.value.selected
                val songs = currentSongs().filter { it.key in selected }.map { it.id }
                mutableState.update { it.copy(adding = songs, panel = Panel.ADD_TO) }
            }
            is LibraryAction.AddSong -> mutableState.update { it.copy(adding = listOf(action.song), panel = Panel.ADD_TO) }
            is LibraryAction.AddTo -> launch {
                val songs = state.value.adding
                if (action.playlist == null) library.setFavorite(songs, true) else library.addToPlaylist(action.playlist.id, songs)
                val notice = if (action.playlist == null) ListNotice.Favored(songs.size) else ListNotice.Added(songs.size, action.playlist.name)
                mutableState.update { it.copy(adding = emptyList(), panel = null, selected = emptySet(), notice = notice) }
            }
            is LibraryAction.ShowVibes -> mutableState.update { it.copy(adding = action.songs ?: it.adding, panel = Panel.VIBES) }
            is LibraryAction.ChooseVibe -> launch { library.chooseVibe(action.vibe, action.songs, action.choice) }
            is LibraryAction.DeleteVibe -> {
                mutableState.update { it.copy(panel = null, draft = null, trail = it.trail.filterNot { place -> place is Place.OfGroup && place.kind == GroupKind.VIBE && place.group.key == action.id.toString() }) }
                launch { library.deleteVibe(action.id) }
            }
            LibraryAction.RestoreVibes -> launch { library.addDefaultVibes() }
            is LibraryAction.Analyze -> if (action.on) library.startAnalysis(action.first) else library.stopAnalysis()
            is LibraryAction.AnalyzeOnCharger -> launch { library.setAnalyzesOnCharger(action.on) }
            is LibraryAction.RemoveEntries -> launch {
                val removed = library.removeFromPlaylist(action.entries)
                mutableState.update { it.copy(selected = it.selected - action.entries, notice = ListNotice.Removed(removed)) }
            }
            is LibraryAction.MoveEntry -> launch { library.moveInPlaylist(action.entry, action.after) }
            LibraryAction.UndoRemove -> launch {
                (state.value.notice as? ListNotice.Removed)?.let { library.putBack(it.entries) }
                mutableState.update { it.copy(notice = null) }
            }
            LibraryAction.ForgetNotice -> mutableState.update { it.copy(notice = null) }
            is LibraryAction.RememberListening -> launch { library.listening.setOn(action.on) }
            LibraryAction.ForgetListening -> launch { library.listening.clear() }
            is LibraryAction.SetFilter -> mutableState.update { it.copy(filters = it.filters + (it.list to action.filter), selected = emptySet()) }
            LibraryAction.ToggleFilter -> mutableState.update {
                it.copy(filters = if (it.filtering) it.filters - it.list else it.filters + (it.list to Filter()), selected = emptySet())
            }
            is LibraryAction.SetFavorite -> launch { library.setFavorite(action.songs, action.favorite) }
            is LibraryAction.SetColumns -> launch { library.setGridColumns(action.columns) }
            is LibraryAction.Show -> mutableState.update { it.copy(panel = action.panel) }
            LibraryAction.ClosePanel -> mutableState.update { it.copy(panel = null, draft = null, options = null, adding = emptyList()) }
            is LibraryAction.ToggleSelected -> mutableState.update {
                it.copy(selected = if (action.row in it.selected) it.selected - action.row else it.selected + action.row)
            }
            LibraryAction.SelectAll -> launch {
                val all = currentSongs().mapTo(LinkedHashSet()) { it.key }
                mutableState.update { it.copy(selected = all) }
            }
            LibraryAction.ClearSelection -> mutableState.update { it.copy(selected = emptySet()) }
            is LibraryAction.PickSongs -> {
                mutableState.update { it.copy(picking = action.on, selected = emptySet(), panel = null) }
                if (action.on) send(LibraryAction.OpenTab(Tab.SONGS))
            }
            is LibraryAction.Tell -> mutableState.update { it.copy(notice = action.notice) }
            is LibraryAction.SortSongs -> launch {
                val scope = state.value.songs ?: return@launch
                library.setSongOrders(scope, next(library.songOrders(scope).first(), action.by))
            }
            is LibraryAction.SortGroups -> launch {
                val kind = state.value.shown?.kind ?: return@launch
                library.setGroupOrders(kind, next(library.groupOrders(kind).first(), action.by))
            }
            is LibraryAction.AddFolder -> { library.addFolder(action.tree); mutableState.update { it.copy(folders = library.folders()) } }
            is LibraryAction.RemoveFolder -> { library.removeFolder(action.tree); mutableState.update { it.copy(folders = library.folders()) } }
            LibraryAction.Rescan -> library.requestScan()
            LibraryAction.PermissionChanged -> {
                val has = library.hasPermission()
                if (has != state.value.hasPermission) library.requestScan()
                mutableState.update { it.copy(hasPermission = has) }
            }
            LibraryAction.Back -> mutableState.update { it.back() ?: it }
        }
    }

    /** Where the files of these songs are, for other apps. Songs from one long file have the same. */
    suspend fun files(songs: List<Long>): List<Uri> = library.songsById(songs).mapNotNull { it?.uri }.distinct().map(Uri::parse)

    /** All songs of the list on screen, in its order. */
    suspend fun currentSongs(): List<Song> {
        val scope = state.value.songs ?: return emptyList()
        return library.songList(scope, library.songOrders(scope).first(), state.value.filter)
    }

    /** Sorts by [by] first and keeps up to two earlier choices for ties. Choosing the first one again turns it around. */
    private fun <T> next(orders: List<Order<T>>, by: T): List<Order<T>> {
        val current = orders.find { it.by == by } ?: Order(by)
        val first = if (current == orders.firstOrNull()) current.copy(descending = !current.descending) else current
        return (listOf(first) + orders.filter { it.by != by }).take(3)
    }

    /** Short enough to feel immediate, long enough not to search for every letter of a fast typist. */
    private companion object { const val TYPING_MS = 30L; const val SAVED = "library"; const val KEEP_MS = 15_000L }
}

/** The same places with what is known about their playlists now. What was deleted is gone, with everything that lay on it. */
private fun List<Place>.current(playlists: Map<Long, Playlist>): List<Place> {
    val gone = indexOfFirst { it is Place.OfPlaylist && it.playlist.id !in playlists }
    return (if (gone < 0) this else take(gone)).map { if (it is Place.OfPlaylist) Place.OfPlaylist(playlists.getValue(it.playlist.id)) else it }
}
