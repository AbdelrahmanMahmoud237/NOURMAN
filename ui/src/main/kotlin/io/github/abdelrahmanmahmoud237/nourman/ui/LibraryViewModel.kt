// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.ui

import android.app.Application
import android.net.Uri
import android.os.Bundle
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.paging.PagingData
import androidx.paging.cachedIn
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
import io.github.abdelrahmanmahmoud237.nourman.library.Order
import io.github.abdelrahmanmahmoud237.nourman.library.Playlist
import io.github.abdelrahmanmahmoud237.nourman.library.PlaylistKind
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
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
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
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class Tab(val kind: GroupKind?, val scope: Scope?) {
    SONGS(null, Scope.All), ALBUMS(GroupKind.ALBUM, null), ARTISTS(GroupKind.ARTIST, null), VIBES(GroupKind.VIBE, null),
    ALBUM_ARTISTS(GroupKind.ALBUM_ARTIST, null), GENRES(GroupKind.GENRE, null), FOLDERS(GroupKind.FOLDER, null),
    YEARS(GroupKind.YEAR, null), RECENT(null, Scope.RecentlyAdded), MOST_PLAYED(null, Scope.MostPlayed),
    FAVORITES(null, Scope.Favorites), PLAYLISTS(null, null),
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
}

/** A playlist that is being made or renamed. [songs] go into it at once. A smart one also has [rules], and so does a [vibe]. */
data class Draft(
    val kind: PlaylistKind, val id: Long? = null, val name: String = "", val parent: Long? = null, val songs: List<Long> = emptyList(),
    val rules: Rules = Rules(), val vibe: Boolean = false,
)

/** What the user is looking at. [opened] is a group whose songs are shown on top of the tab. */
data class LibraryUi(
    val tab: Tab = Tab.SONGS,
    val opened: Group? = null,
    /** The opened playlist or folder, after the folders it is in. */
    val trail: List<Playlist> = emptyList(),
    val filter: Filter = Filter(),
    /** The filter field is open. */
    val filtering: Boolean = false,
    /** The [Song.key]s of the selected rows. */
    val selected: Set<Long> = emptySet(),
    val panel: Panel? = null,
    /** The lists at the bottom of the screen. The others are opened from the More panel. */
    val bar: List<Tab> = MainTabs,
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
) {
    val place: Playlist? get() = trail.lastOrNull()
    val songs: Scope? get() = place?.scope ?: opened?.let { Scope.In(tab.kind!!, it.key) } ?: tab.scope

    /** One step back, or null where only leaving the app is left. */
    fun back(): LibraryUi? = when {
        panel == Panel.LYRICS -> copy(panel = Panel.MORE)
        panel == Panel.SEARCH -> copy(panel = null, search = "")
        panel == Panel.NAME && draft?.songs?.isNotEmpty() == true -> copy(panel = Panel.ADD_TO, draft = null)
        panel == Panel.RULES && options != null -> copy(panel = Panel.OPTIONS, draft = null)
        // A song found by the search was to be added.
        (panel == Panel.ADD_TO || panel == Panel.VIBES) && opened == null && search.isNotEmpty() -> copy(panel = Panel.SEARCH, adding = emptyList())
        panel != null -> copy(panel = null, draft = null, options = null, adding = emptyList())
        selected.isNotEmpty() -> copy(selected = emptySet())
        filtering -> copy(filtering = false, filter = Filter())
        opened != null -> copy(opened = null, panel = if (search.isNotEmpty()) Panel.SEARCH else null)
        trail.isNotEmpty() -> copy(trail = trail.dropLast(1))
        tab !in bar -> LibraryUi(tab = bar.first(), panel = Panel.MORE, bar = bar, folders = folders, hasPermission = hasPermission)
        else -> null
    }
}

enum class Panel { SORT, SOURCES, MORE, SEARCH, LYRICS, ADD_TO, NAME, RULES, OPTIONS, MISSING, VIBES }

sealed interface LibraryAction {
    data class OpenTab(val tab: Tab) : LibraryAction
    data class OpenGroup(val group: Group) : LibraryAction
    data class Search(val text: String) : LibraryAction
    /** Opens an artist or album from the search. Going back leads to the search again. */
    data class OpenFound(val tab: Tab, val group: Group) : LibraryAction
    data class ImportLyrics(val files: List<Uri>) : LibraryAction
    data class ImportLyricsFolder(val tree: Uri) : LibraryAction
    data object CancelImport : LibraryAction
    /** Says which song an imported file belongs to. Null throws the file away. */
    data class DecideImport(val import: Long, val song: Long?) : LibraryAction
    data object DiscardImports : LibraryAction
    data class OpenPlaylist(val playlist: Playlist) : LibraryAction
    /** Opens the place to name a new playlist, or to set the rules of a smart one. */
    data class StartDraft(val draft: Draft) : LibraryAction
    data class ChangeDraft(val draft: Draft) : LibraryAction
    data object SaveDraft : LibraryAction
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
    data class SetFilter(val filter: Filter) : LibraryAction
    data object ToggleFilter : LibraryAction
    data class SetFavorite(val songs: Set<Long>, val favorite: Boolean) : LibraryAction
    data class SetColumns(val columns: Int) : LibraryAction
    data class Show(val panel: Panel?) : LibraryAction
    data class ToggleSelected(val row: Long) : LibraryAction
    data object SelectAll : LibraryAction
    data object ClearSelection : LibraryAction
    data class SortSongs(val by: SongSort) : LibraryAction
    data class SortGroups(val by: GroupSort) : LibraryAction
    data class AddFolder(val tree: Uri) : LibraryAction
    data class RemoveFolder(val tree: Uri) : LibraryAction
    data object Rescan : LibraryAction
    data object PermissionChanged : LibraryAction
    data object Back : LibraryAction
}

@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
class LibraryViewModel(application: Application, saved: SavedStateHandle) : AndroidViewModel(application) {
    private val library = (application as LibraryHost).library
    private val restored = saved.get<Bundle>(SAVED)?.let { LibraryUi().restored(it) }
    private val mutableState = MutableStateFlow((restored?.first ?: LibraryUi()).copy(hasPermission = library.hasPermission()))
    val state: StateFlow<LibraryUi> = mutableState
    val scan: StateFlow<ScanState> = library.scanState
    val broken: Flow<List<BrokenFile>> by lazy { library.brokenFiles() }
    val permission get() = library.permission

    private val filter = state.map { it.filter }.distinctUntilChanged().debounce { if (it.text.isEmpty()) 0 else 120 }
    private val scope = state.map { it.songs }.distinctUntilChanged()
    private val kind = state.map { if (it.opened == null) it.tab.kind else null }.distinctUntilChanged()

    val songOrders: StateFlow<List<Order<SongSort>>> =
        scope.flatMapLatest { if (it == null) flowOf(emptyList()) else library.songOrders(it) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val groupOrders: StateFlow<List<Order<GroupSort>>> =
        kind.flatMapLatest { if (it == null) flowOf(emptyList()) else library.groupOrders(it) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // The orders are read here again, because the ones above may still belong to the previous list.
    val songs: Flow<PagingData<Song>> = scope.flatMapLatest { scope ->
        if (scope == null) flowOf(PagingData.empty())
        else combine(library.songOrders(scope), filter, ::Pair).flatMapLatest { (orders, filter) -> library.songs(scope, orders, filter) }
    }.cachedIn(viewModelScope)

    val groups: Flow<PagingData<Group>> = kind.flatMapLatest { kind ->
        if (kind == null) flowOf(PagingData.empty())
        else combine(library.groupOrders(kind), filter, ::Pair).flatMapLatest { (orders, filter) -> library.groups(kind, orders, filter) }
    }.cachedIn(viewModelScope)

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
        restored?.second?.let { place ->
            viewModelScope.launch {
                val byId = library.playlists.first().associateBy { it.id }
                mutableState.update { ui -> if (ui.trail.isEmpty()) ui.copy(trail = generateSequence(byId[place]) { byId[it.parentId] }.toList().asReversed()) else ui }
            }
        }
        viewModelScope.launch {
            // The app opens with the first list of the bar.
            var first = restored == null
            (application as AppearanceHost).appearance.custom.filterNotNull().map { it.bar }.distinctUntilChanged().collect { bar ->
                val start = first
                first = false
                mutableState.update { if (start) it.copy(bar = bar, tab = bar.first()) else it.copy(bar = bar) }
            }
        }
        viewModelScope.launch {
            state.map { it.tab == Tab.PLAYLISTS || it.panel == Panel.ADD_TO }.distinctUntilChanged()
                .flatMapLatest { if (it) library.playlists else emptyFlow() }.collect { all ->
                    mutablePlaylists.value = all
                    val byId = all.associateBy { it.id }
                    // What is open may have been renamed, moved or deleted.
                    mutableState.update { ui ->
                        val last = ui.trail.lastOrNull { it.id in byId }
                        ui.copy(trail = generateSequence(byId[last?.id]) { byId[it.parentId] }.toList().asReversed(), options = byId[ui.options?.id])
                    }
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
            val id = library.createPlaylist(name, draft.kind, draft.parent, draft.rules.takeIf { smart })
            library.addToPlaylist(id, draft.songs)
        }
        mutableState.update {
            it.copy(
                opened = if (draft.vibe) it.opened?.copy(name = name) else it.opened,
                panel = null, draft = null, options = null, adding = emptyList(), selected = if (draft.songs.isEmpty()) it.selected else emptySet(),
                notice = if (draft.songs.isEmpty()) it.notice else ListNotice.Added(draft.songs.size, name),
            )
        }
    }

    fun details(song: Long): Flow<SongDetails?> = library.details(song)

    fun send(action: LibraryAction) {
        when (action) {
            is LibraryAction.OpenTab -> mutableState.update { it.copy(tab = action.tab, opened = null, trail = emptyList(), draft = null, options = null, adding = emptyList(), selected = emptySet(), panel = null, search = "") }
            is LibraryAction.OpenGroup ->
                mutableState.update { it.copy(opened = action.group, filter = it.filter.copy(text = ""), filtering = it.filter.losslessOnly, selected = emptySet()) }
            is LibraryAction.Search -> mutableState.update { it.copy(search = action.text) }
            is LibraryAction.OpenFound ->
                mutableState.update { it.copy(tab = action.tab, opened = action.group, trail = emptyList(), panel = null, filter = Filter(), filtering = false, selected = emptySet()) }
            is LibraryAction.ImportLyrics -> library.importLyrics(action.files)
            is LibraryAction.ImportLyricsFolder -> library.importLyrics(action.tree)
            LibraryAction.CancelImport -> library.cancelImport()
            is LibraryAction.DecideImport -> launch { library.decideImport(action.import, action.song) }
            LibraryAction.DiscardImports -> launch { library.discardImports() }
            is LibraryAction.OpenPlaylist -> mutableState.update {
                it.copy(trail = it.trail + action.playlist, filter = Filter(), filtering = false, selected = emptySet())
            }
            is LibraryAction.StartDraft -> mutableState.update {
                it.copy(draft = action.draft, panel = if (action.draft.kind == PlaylistKind.SMART) Panel.RULES else Panel.NAME)
            }
            is LibraryAction.ChangeDraft -> mutableState.update { it.copy(draft = action.draft) }
            LibraryAction.SaveDraft -> state.value.draft?.let(::save)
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
                mutableState.update { it.copy(adding = emptyList(), panel = if (it.opened == null && it.search.isNotEmpty()) Panel.SEARCH else null, selected = emptySet(), notice = notice) }
            }
            is LibraryAction.ShowVibes -> mutableState.update { it.copy(adding = action.songs ?: it.adding, panel = Panel.VIBES) }
            is LibraryAction.ChooseVibe -> launch { library.chooseVibe(action.vibe, action.songs, action.choice) }
            is LibraryAction.DeleteVibe -> {
                mutableState.update { it.copy(panel = null, draft = null, opened = null) }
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
            is LibraryAction.SetFilter -> mutableState.update { it.copy(filter = action.filter, selected = emptySet()) }
            LibraryAction.ToggleFilter -> mutableState.update {
                it.copy(filtering = !it.filtering, filter = if (it.filtering) Filter() else it.filter, selected = emptySet())
            }
            is LibraryAction.SetFavorite -> launch { library.setFavorite(action.songs, action.favorite) }
            is LibraryAction.SetColumns -> launch { library.setGridColumns(action.columns) }
            is LibraryAction.Show -> {
                if (action.panel == Panel.SEARCH && !searched) { searched = true; launch { library.search("the") } }
                mutableState.update {
                    it.copy(panel = action.panel, search = if (action.panel == Panel.SEARCH && it.opened == null) "" else it.search, folders = if (action.panel == Panel.SOURCES) library.folders() else it.folders)
                }
            }
            is LibraryAction.ToggleSelected -> mutableState.update {
                it.copy(selected = if (action.row in it.selected) it.selected - action.row else it.selected + action.row)
            }
            LibraryAction.SelectAll -> launch {
                val all = currentSongs().mapTo(LinkedHashSet()) { it.key }
                mutableState.update { it.copy(selected = all) }
            }
            LibraryAction.ClearSelection -> mutableState.update { it.copy(selected = emptySet()) }
            is LibraryAction.SortSongs -> launch {
                val scope = state.value.songs ?: return@launch
                library.setSongOrders(scope, next(library.songOrders(scope).first(), action.by))
            }
            is LibraryAction.SortGroups -> launch {
                val kind = state.value.tab.kind ?: return@launch
                library.setGroupOrders(kind, next(library.groupOrders(kind).first(), action.by))
            }
            is LibraryAction.AddFolder -> { library.addFolder(action.tree); send(LibraryAction.Show(state.value.panel)) }
            is LibraryAction.RemoveFolder -> { library.removeFolder(action.tree); send(LibraryAction.Show(Panel.SOURCES)) }
            LibraryAction.Rescan -> library.requestScan()
            LibraryAction.PermissionChanged -> {
                val has = library.hasPermission()
                if (has != state.value.hasPermission) library.requestScan()
                mutableState.update { it.copy(hasPermission = has) }
            }
            LibraryAction.Back -> mutableState.update { it.back() ?: it }
        }
    }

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
    private companion object { const val TYPING_MS = 30L; const val SAVED = "library" }
}
