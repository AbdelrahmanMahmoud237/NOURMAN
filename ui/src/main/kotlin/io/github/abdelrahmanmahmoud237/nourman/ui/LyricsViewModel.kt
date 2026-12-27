// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.ui

import android.app.Application
import android.net.Uri
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.abdelrahmanmahmoud237.nourman.library.LibraryHost
import io.github.abdelrahmanmahmoud237.nourman.library.LyricsFiles
import io.github.abdelrahmanmahmoud237.nourman.library.SongLyrics
import io.github.abdelrahmanmahmoud237.nourman.lyrics.Draft
import io.github.abdelrahmanmahmoud237.nourman.lyrics.History
import io.github.abdelrahmanmahmoud237.nourman.lyrics.Lrc
import io.github.abdelrahmanmahmoud237.nourman.lyrics.Lyrics
import io.github.abdelrahmanmahmoud237.nourman.lyrics.LyricsStyle
import io.github.abdelrahmanmahmoud237.nourman.lyrics.Sync
import io.github.abdelrahmanmahmoud237.nourman.player.Storage
import io.github.abdelrahmanmahmoud237.nourman.theme.Look
import io.github.abdelrahmanmahmoud237.nourman.theme.mix
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** What the lyrics screen shows. [songId] is null for files that are not in the library, which cannot have lyrics. */
data class LyricsUi(
    val songId: Long? = null,
    /** Null while there are none. */
    val lyrics: SongLyrics? = null,
    val look: LyricsLook? = null,
    /** The look before what this song changes. */
    val general: LyricsStyle = LyricsStyle(),
    val delayMs: Int = 0,
) {
    val hasLyrics get() = lyrics != null && !lyrics.lyrics.isEmpty
    val hasOwnLook get() = look != null && look.style != general
}

/** Lyrics being edited. They belong to [songId] even when another song begins to play. */
data class Editor(
    val songId: Long, val original: Lyrics, val history: History<Draft>, val timing: Boolean = false, val byWord: Boolean = false,
    /** The user wants to leave and has to say what happens to the changes. */
    val leaving: Boolean = false,
    /** The user wants the original lyrics back, which deletes their own version, and has to confirm it. */
    val restoring: Boolean = false,
) {
    val draft get() = history.now
    val changed get() = draft.lyrics.lines != original.lines && !(draft.lyrics.isEmpty && original.isEmpty)
}

enum class Notice { FONT_UNREADABLE, FILE_UNREADABLE, EXPORTED, EXPORT_FAILED, NOT_SAVED }

sealed interface LyricsAction {
    /** The song that plays now. */
    data class Show(val songId: Long?) : LyricsAction
    data object Edit : LyricsAction
    data class SetText(val text: String) : LyricsAction
    data class SetTiming(val timing: Boolean) : LyricsAction
    data class SetByWord(val byWord: Boolean) : LyricsAction
    /** Changes the draft in a way that can be undone. */
    data class Change(val change: (Draft) -> Draft) : LyricsAction
    /** Marks what the next tap gives a time to. */
    data class Mark(val line: Int, val word: Int = 0) : LyricsAction
    data object Undo : LyricsAction
    data object Redo : LyricsAction
    data object Save : LyricsAction
    data object Leave : LyricsAction
    data object StayInEditor : LyricsAction
    data object Discard : LyricsAction
    data class ImportFile(val uri: Uri) : LyricsAction
    data class Export(val uri: Uri) : LyricsAction
    /** Throws the user's version away and shows the lyrics of the file again. In the editor it must be sent twice. */
    data object UseFile : LyricsAction
    /** Changes the look of this song only, or of all songs. */
    data class SetLook(val style: LyricsStyle, val thisSong: Boolean) : LyricsAction
    data class ResetLook(val thisSong: Boolean) : LyricsAction
    data class ImportFont(val uri: Uri, val thisSong: Boolean) : LyricsAction
    data class RemoveFont(val font: String) : LyricsAction
    data class SetDelay(val ms: Int) : LyricsAction
    data object ForgetNotice : LyricsAction
}

@OptIn(ExperimentalCoroutinesApi::class)
class LyricsViewModel(application: Application) : AndroidViewModel(application) {
    private val library = (application as LibraryHost).library
    private val fontStore = LyricsFonts(application)
    private val song = MutableStateFlow<Long?>(null)

    // Lyrics start out in the colors of the app.
    private val basis = (application as AppearanceHost).appearance.custom.filterNotNull().map { it.general }.distinctUntilChanged().map { look ->
        if (look.text == Look().text && look.accent == Look().accent) LyricsStyle()
        else LyricsStyle(current = look.text, sung = look.accent, others = mix(look.text, look.surface, 0.13f), background = look.surface)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, LyricsStyle())
    private val general = combine(basis, library.lyricsLook(), LyricsStyle::with)
    private val style = song.flatMapLatest { id ->
        combine(general, if (id == null) flowOf(emptyMap()) else library.lyricsLook(id)) { general, own -> general to general.with(own) }
    }.distinctUntilChanged()
    private val look = style.mapLatest { (general, style) -> general to LyricsLook.load(style, fontStore) }
    // The song's id travels along, so that no lyrics are ever shown for another song.
    private val lyrics = song.flatMapLatest { id -> (if (id == null) flowOf(null) else library.lyrics(id)).map { id to it } }

    val state: StateFlow<LyricsUi> = combine(lyrics, look, library.lyricsDelayMs) { (id, lyrics), (general, look), delay ->
        LyricsUi(id, lyrics, look, general, delay)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), LyricsUi())

    private val mutableEditor = MutableStateFlow<Editor?>(null)
    val editor: StateFlow<Editor?> = mutableEditor
    private val mutableFonts = MutableStateFlow<List<String>>(emptyList())
    val fonts: StateFlow<List<String>> = mutableFonts
    private val mutableNotice = MutableStateFlow<Notice?>(null)
    val notice: StateFlow<Notice?> = mutableNotice
    private var lastTyped = 0L
    private var typing = 0

    private val unsaved = UnsavedLyrics(File(application.noBackupFilesDir, "unsaved-lyrics.json"))

    init {
        viewModelScope.launch { mutableFonts.value = fontStore.imported() }
        viewModelScope.launch(Dispatchers.IO) {
            unsaved.read()?.let {
                // In a library that was built anew the number belongs to another song.
                if (title(it.songId) != null && !library.startedOver.value) mutableEditor.compareAndSet(null, it)
            }
            @OptIn(FlowPreview::class)
            editor.debounce(400).collect(unsaved::write)
        }
    }

    suspend fun title(songId: Long): String? = library.songsById(listOf(songId)).firstOrNull()?.title

    /** For everything that saves: a full disk is told to the user instead of ending the app. */
    private fun launch(block: suspend CoroutineScope.() -> Unit) = viewModelScope.launch(Storage.handler, block = block)


    fun send(action: LyricsAction) {
        when (action) {
            is LyricsAction.Show -> song.value = action.songId
            LyricsAction.Edit -> state.value.let { ui ->
                val id = ui.songId ?: return
                val lyrics = ui.lyrics?.lyrics ?: Lyrics(emptyList())
                mutableEditor.value = Editor(
                    id, lyrics, History(Draft.of(lyrics)), timing = lyrics.sync != Sync.NONE, byWord = lyrics.sync == Sync.WORD,
                )
            }
            is LyricsAction.SetText -> {
                // Letters typed without a pause are undone together.
                val now = SystemClock.uptimeMillis()
                if (now - lastTyped > PAUSE_MS) typing++
                lastTyped = now
                change("typing $typing") { it.typed(action.text) }
            }
            is LyricsAction.SetTiming -> edit { it.copy(timing = action.timing) }
            is LyricsAction.SetByWord -> edit { it.copy(byWord = action.byWord) }
            is LyricsAction.Change -> change(null, action.change)
            is LyricsAction.Mark -> edit { it.copy(history = it.history.replace(it.draft.at(action.line, action.word))) }
            LyricsAction.Undo -> edit { it.copy(history = it.history.undo()) }
            LyricsAction.Redo -> edit { it.copy(history = it.history.redo()) }
            LyricsAction.Save -> editor.value?.let { editor ->
                mutableEditor.value = null
                if (editor.changed) launch {
                    // The editor comes back with everything in it, so that nothing typed is lost.
                    if (!Storage.attempt { library.saveLyrics(editor.songId, editor.draft.lyrics) }) {
                        mutableEditor.compareAndSet(null, editor)
                        mutableNotice.value = Notice.NOT_SAVED
                    }
                }
            }
            LyricsAction.Leave -> mutableEditor.update { if (it?.changed == true) it.copy(leaving = true, restoring = false) else null }
            LyricsAction.StayInEditor -> edit { it.copy(leaving = false, restoring = false) }
            LyricsAction.Discard -> mutableEditor.value = null
            is LyricsAction.ImportFile -> launch {
                val lyrics = LyricsFiles.read(getApplication(), action.uri)?.let(Lrc::parse)
                if (lyrics == null || lyrics.isEmpty) mutableNotice.value = Notice.FILE_UNREADABLE
                else {
                    if (editor.value == null) send(LyricsAction.Edit)
                    change(null) { Draft.of(lyrics) }
                }
            }
            is LyricsAction.Export -> launch {
                val content = editor.value?.let { it.songId to it.draft.lyrics }
                    ?: state.value.let { ui -> ui.songId?.let { id -> ui.lyrics?.let { id to it.lyrics } } } ?: return@launch
                val done = LyricsFiles.write(getApplication(), action.uri, library.lyricsFile(content.first, content.second))
                mutableNotice.value = if (done) Notice.EXPORTED else Notice.EXPORT_FAILED
            }
            LyricsAction.UseFile -> {
                if (editor.value?.restoring == false) return edit { it.copy(restoring = true, leaving = false) }
                val id = editor.value?.songId ?: state.value.songId ?: return
                mutableEditor.value = null
                launch { library.saveLyrics(id, null) }
            }
            is LyricsAction.SetLook -> launch {
                if (action.thisSong) state.value.let { ui -> ui.songId?.let { library.setLyricsLook(it, action.style.changesFrom(ui.general)) } }
                else library.setLyricsLook(action.style.changesFrom(basis.value))
            }
            is LyricsAction.ResetLook -> launch {
                if (action.thisSong) state.value.songId?.let { library.setLyricsLook(it, emptyMap()) } else library.setLyricsLook(emptyMap())
            }
            is LyricsAction.ImportFont -> launch {
                val font = fontStore.import(action.uri)
                mutableFonts.value = fontStore.imported()
                if (font == null) mutableNotice.value = Notice.FONT_UNREADABLE
                else state.value.let { ui -> send(LyricsAction.SetLook((if (action.thisSong) ui.look?.style ?: ui.general else ui.general).copy(font = font), action.thisSong)) }
            }
            is LyricsAction.RemoveFont -> launch {
                fontStore.remove(action.font)
                mutableFonts.value = fontStore.imported()
            }
            is LyricsAction.SetDelay -> launch { library.setLyricsDelay(action.ms) }
            LyricsAction.ForgetNotice -> mutableNotice.value = null
        }
    }

    private fun edit(change: (Editor) -> Editor) = mutableEditor.update { it?.let(change) }
    private fun change(merge: Any?, change: (Draft) -> Draft) = edit { it.copy(history = it.history.change(change(it.draft), merge)) }

    /** Typed text, or a pasted LRC file, which brings its own times. */
    private fun Draft.typed(text: String): Draft {
        if (text.length > this.text.length + 8 && '[' in text) Lrc.parse(text).let { if (it.sync != Sync.NONE) return Draft.of(it) }
        return withText(text)
    }

    private companion object { const val PAUSE_MS = 1200 }
}
