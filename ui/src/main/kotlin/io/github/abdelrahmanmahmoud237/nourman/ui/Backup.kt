// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.ui

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Log
import io.github.abdelrahmanmahmoud237.nourman.library.Library
import io.github.abdelrahmanmahmoud237.nourman.library.Listening
import io.github.abdelrahmanmahmoud237.nourman.library.PageKind
import io.github.abdelrahmanmahmoud237.nourman.library.PageStyle
import io.github.abdelrahmanmahmoud237.nourman.library.Pictures
import io.github.abdelrahmanmahmoud237.nourman.library.PortableListens
import io.github.abdelrahmanmahmoud237.nourman.library.PortablePage
import io.github.abdelrahmanmahmoud237.nourman.library.PortableVibe
import io.github.abdelrahmanmahmoud237.nourman.player.PlayerSettings
import io.github.abdelrahmanmahmoud237.nourman.theme.Look
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

enum class BackupState { IDLE, RUNNING, WRITTEN, WRITE_FAILED, RESTORED, READ_FAILED }

/**
 * All settings in one file: a ZIP with a JSON file, the pictures and the fonts. Vibes and the listening history are in it, too. Music, playlists,
 * lyrics and estimates are not.
 * Reading is careful, because the file can come from anywhere: names never become paths, and sizes are limited.
 */
class Backup(context: Context, private val library: Library, private val player: PlayerSettings, private val appearance: Appearance) {
    private val app = context.applicationContext

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mutableState = MutableStateFlow(BackupState.IDLE)
    val state: StateFlow<BackupState> = mutableState

    /** Goes on when the screen is closed. */
    fun start(file: Uri, restore: Boolean = false) {
        if (state.value == BackupState.RUNNING) return
        mutableState.value = BackupState.RUNNING
        scope.launch {
            mutableState.value = if (restore) { if (read(file)) BackupState.RESTORED else BackupState.READ_FAILED }
                else if (write(file)) BackupState.WRITTEN else BackupState.WRITE_FAILED
        }
    }

    suspend fun write(file: Uri): Boolean = attempt { app.contentResolver.openOutputStream(file, "wt")?.use { write(it) } }
    /** Replaces the settings with those in [file]. If the file is damaged, everything stays as it is. */
    suspend fun read(file: Uri): Boolean = attempt { app.contentResolver.openInputStream(file)?.use { read(it) } }

    private suspend fun attempt(block: suspend () -> Unit?): Boolean = withContext(Dispatchers.IO) {
        try {
            block() != null
        } catch (e: IOException) {
            Log.w("nourman", "Backup failed: ${e.message}")
            false
        } catch (e: JSONException) {
            false
        } catch (e: RuntimeException) { // storage providers of other apps can throw anything
            Log.w("nourman", "Backup failed: ${e.javaClass.simpleName}")
            false
        }
    }

    internal suspend fun write(out: OutputStream) {
        val custom = appearance.custom.filterNotNull().first()
        val pages = library.exportPages()
        val looks = pages.map { it.style.look } + custom.presets.map { it.changes } + custom.look
        val pictures = (pages.mapNotNull { it.style.image } + looks.mapNotNull { it["image"] }).distinct()
        val files = pictures.mapNotNull { name -> library.pictures.file(name)?.let { name to it } }
        val fonts = appearance.fonts.imported()
        val listens = library.exportListens()
        val json = JSONObject().put("format", FORMAT).put("files", files.size + fonts.size + 1).put("app", JSONObject(custom.encode())).put("sound", JSONObject(player.export()))
            .put("lists", JSONObject(library.exportSettings()))
            .put("vibes", JSONArray(library.exportVibes().map { JSONObject().put("name", it.name).put("rules", it.rules) }))
            .put("pages", JSONArray(pages.map { page ->
                JSONObject().put("kind", page.kind.name).put("place", JSONArray(page.place)).put("look", JSONObject(page.style.look)).putOpt("image", page.style.image)
            }))
        ZipOutputStream(out).use { zip ->
            zip.putNextEntry(ZipEntry(SETTINGS))
            zip.write(json.toString(1).toByteArray())
            for ((name, file) in files) { zip.putNextEntry(ZipEntry(PICTURES + name)); file.inputStream().use { it.copyTo(zip) } }
            zip.putNextEntry(ZipEntry(HISTORY))
            zip.writer().run { Listening.write(listens, this); flush() }
            for (font in fonts) appearance.fonts.open(font)?.use { zip.putNextEntry(ZipEntry(FONTS + font.removePrefix(Look.FILE))); it.copyTo(zip) }
        }
    }

    internal suspend fun read(input: InputStream) {
        var json: JSONObject? = null
        var listens = emptyList<PortableListens>()
        var files = 0
        ZipInputStream(input).use { zip ->
            var count = 0
            while (true) {
                val name = (zip.nextEntry ?: break).name
                if (name != SETTINGS) files++
                if (++count > MAX_FILES) throw IOException("too many files")
                when {
                    name == SETTINGS -> json = JSONObject(zip.take(MAX_SETTINGS).decodeToString()).also { if (it.getInt("format") > FORMAT) throw IOException("made by a newer version") }
                    json == null -> throw IOException("not a backup")
                    name.startsWith(PICTURES) && Pictures.isName(name.removePrefix(PICTURES)) -> {
                        val data = zip.take(MAX_PICTURE)
                        val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        BitmapFactory.decodeByteArray(data, 0, data.size, size)
                        // Pictures are named after their content, so the name is the same unless the file was changed.
                        if (size.outWidth in 1..MAX_SIDE && size.outHeight in 1..MAX_SIDE) library.pictures.add(data)
                    }
                    name == HISTORY -> listens = Listening.read(zip.take(MAX_HISTORY).inputStream().reader().buffered().lineSequence())
                    name.startsWith(FONTS) -> appearance.fonts.add(name.removePrefix(FONTS), zip.take(MAX_FONT))
                }
            }
        }
        val all = json ?: throw IOException("not a backup")
        if (files < all.optInt("files")) throw IOException("the end is missing")
        val pages = all.optJSONArray("pages")?.let { list ->
            List(list.length(), list::getJSONObject).mapNotNull { page ->
                val kind = PageKind.entries.find { it.name == page.getString("kind") } ?: return@mapNotNull null
                val place = page.getJSONArray("place").let { place -> List(place.length(), place::getString) }
                PortablePage(kind, place, PageStyle(strings(page.optJSONObject("look")), page.optString("image").takeIf(Pictures::isName)))
            }
        }.orEmpty()
        // Backups from before there were vibes leave them as they are.
        val vibes = all.optJSONArray("vibes")?.let { list -> List(list.length(), list::getJSONObject).map { PortableVibe(it.getString("name"), it.getString("rules")) } }
        val custom = Custom.decode(strings(all.optJSONObject("app")))
        // Everything could be read. Only now something changes.
        library.importSettings(strings(all.optJSONObject("lists")))
        withContext(Dispatchers.Main) {
            appearance.replace(custom)
            player.import(strings(all.optJSONObject("sound")))
        }
        // The pages of songs say which vibes the user chose for them, so the vibes come first.
        vibes?.let { library.importVibes(it) }
        library.importPages(pages)
        library.importListens(listens)
    }

    private fun strings(json: JSONObject?): Map<String, String> = json?.keys()?.asSequence()?.associateWith { json.getString(it) }.orEmpty()

    private fun InputStream.take(limit: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        while (true) {
            val n = read(buffer)
            if (n < 0) return out.toByteArray()
            out.write(buffer, 0, n)
            if (out.size() > limit) throw IOException("a file is too large")
        }
    }

    private companion object {
        const val FORMAT = 1
        const val SETTINGS = "nourman.json"
        const val HISTORY = "history.txt"
        const val PICTURES = "pictures/"
        const val FONTS = "fonts/"
        const val MAX_FILES = 20_000
        const val MAX_SETTINGS = 32 * 1024 * 1024
        const val MAX_HISTORY = 128 * 1024 * 1024
        const val MAX_PICTURE = 16 * 1024 * 1024
        const val MAX_SIDE = 4096
        const val MAX_FONT = 32 * 1024 * 1024
    }
}
