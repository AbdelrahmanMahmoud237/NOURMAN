// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.ui

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.lifecycle.viewModelScope
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.abdelrahmanmahmoud237.nourman.library.Library
import io.github.abdelrahmanmahmoud237.nourman.library.LibraryHost
import io.github.abdelrahmanmahmoud237.nourman.lyrics.Lrc
import io.github.abdelrahmanmahmoud237.nourman.lyrics.LyricsStyle
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LyricsModelTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val fonts = LyricsFonts(context)

    @Test fun importsFontsAndNothingElse() = runBlocking {
        fonts.imported().forEach { fonts.remove(it) }
        val system = File("/system/fonts").listFiles()!!.first { it.name.startsWith("Roboto") && it.extension == "ttf" }
        val copy = File(context.cacheDir, "My Font: 1.ttf".replace(":", "")).also { system.copyTo(it, overwrite = true) }
        val name = fonts.import(Uri.fromFile(copy))!!
        assertEquals(listOf(name), fonts.imported())
        assertTrue(name.startsWith(LyricsStyle.FILE))
        val text = File(context.cacheDir, "fake.ttf").also { it.writeText("this is no font") }
        assertNull(fonts.import(Uri.fromFile(text)))
        assertEquals(listOf(name), fonts.imported())
        // A font that is gone falls back to the app's own.
        fonts.remove(name)
        LyricsLook.load(LyricsStyle(font = name), fonts)
        LyricsLook.load(LyricsStyle(font = LyricsStyle.FILE + "../../databases/library.db"), fonts)
        assertEquals(emptyList<String>(), fonts.imported())
    }

    private class Host(base: Context) : Application(), LibraryHost, AppearanceHost {
        init { attachBaseContext(base) }
        override val library = Library(base)
        override val appearance by lazy { Appearance(base, library) }
    }

    private fun editing(test: suspend (LyricsViewModel) -> Unit) = runBlocking(Dispatchers.Main) {
        val model = LyricsViewModel(Host(context))
        val watching = launch { model.state.collect { } }
        model.send(LyricsAction.Show(7))
        withTimeout(5000) { model.state.first { it.songId == 7L && it.look != null } }
        model.send(LyricsAction.Edit)
        test(model)
        watching.cancel()
        model.viewModelScope.cancel()
    }

    private val LyricsViewModel.now get() = editor.value!!

    @Test fun editsWithUndoAndAsksBeforeLosingChanges() = editing { model ->
        model.send(LyricsAction.Leave)
        assertNull("nothing changed, nothing to ask", model.editor.value)
        model.send(LyricsAction.Edit)
        for (text in listOf("O", "On", "One")) model.send(LyricsAction.SetText(text))
        model.send(LyricsAction.Change { it.stampLine(1500) })
        assertEquals(1500L, model.now.draft.lines[0].startMs)
        model.send(LyricsAction.Undo)
        assertNull(model.now.draft.lines[0].startMs)
        model.send(LyricsAction.Undo)
        assertEquals("fast typing is one step", "", model.now.draft.text)
        model.send(LyricsAction.Redo)
        assertEquals("One", model.now.draft.text)
        model.send(LyricsAction.Leave)
        assertTrue(model.now.leaving)
        model.send(LyricsAction.StayInEditor)
        assertEquals(false, model.now.leaving)
        // Another song may begin while the user edits.
        model.send(LyricsAction.Show(8))
        assertEquals(7L, model.now.songId)
        model.send(LyricsAction.UseFile)
        assertTrue("deleting the user's version needs a second yes", model.now.restoring)
        model.send(LyricsAction.StayInEditor)
        model.send(LyricsAction.Leave)
        model.send(LyricsAction.Discard)
        assertNull(model.editor.value)
    }

    @Test fun readsPastedAndPickedLyricsAndExportsThem() = editing { model ->
        model.send(LyricsAction.SetText("[00:01.00]One\n[00:02.50]Two"))
        assertEquals(listOf<Long?>(1000, 2500), model.now.draft.lines.map { it.startMs })
        val file = File(context.cacheDir, "words.lrc").also { it.writeText("[00:03.00]قمر من ورق") }
        model.send(LyricsAction.ImportFile(Uri.fromFile(file)))
        withTimeout(5000) { model.editor.first { it?.draft?.text == "قمر من ورق" } }
        model.send(LyricsAction.Change { it.shift(500) })
        val out = File(context.cacheDir, "out.lrc").also { it.delete() }
        model.send(LyricsAction.Export(Uri.fromFile(out)))
        assertEquals(Notice.EXPORTED, withTimeout(5000) { model.notice.first { it != null } })
        assertEquals(listOf<Long?>(3500), Lrc.parse(out.readText()).lines.map { it.startMs })
        model.send(LyricsAction.ForgetNotice)
        file.writeBytes(ByteArray(100) { (it % 7).toByte() })
        model.send(LyricsAction.ImportFile(Uri.fromFile(file)))
        assertEquals(Notice.FILE_UNREADABLE, withTimeout(5000) { model.notice.first { it != null } })
        assertEquals("a bad file changes nothing", "قمر من ورق", model.now.draft.text)
    }
}
