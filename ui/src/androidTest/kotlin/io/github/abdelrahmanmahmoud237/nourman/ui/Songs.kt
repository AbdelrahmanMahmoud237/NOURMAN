// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.ui

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.net.Uri
import androidx.core.graphics.createBitmap
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import io.github.abdelrahmanmahmoud237.nourman.library.Library
import io.github.abdelrahmanmahmoud237.nourman.library.LibraryHost
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.random.Random

/** What the app is for its screens. */
internal class Host(base: Context, override val library: Library) : Application(), LibraryHost, AppearanceHost, WidgetHost {
    init { attachBaseContext(base) }
    override val appearance by lazy { Appearance(base, library) }
    override val widgets by lazy { Widgets(base, library, drawnCovers(base), appearance) }
}

/** Writes the songs A to E into the database of the library, because real files would need a permission. Then [more] can be added. */
internal fun fillSongs(context: Context, more: (SQLiteConnection) -> Unit = {}) = BundledSQLiteDriver().open(context.getDatabasePath("library.db").path).use { db ->
    db.execSQL("PRAGMA busy_timeout = 5000")
    db.execSQL("PRAGMA foreign_keys = ON")
    db.execSQL("DELETE FROM files")
    db.execSQL("DELETE FROM listens")
    "ABCDE".forEachIndexed { i, name ->
        db.execSQL(
            "INSERT INTO files (id, location, uri, name, folder, size, modified, hash, missing, art, coverModified) VALUES " +
                "(${i + 1}, 'primary:Music/$name.mp3', 'file:///none/$name.mp3', '$name.mp3', 'Music', 1, 1, '', 0, 0, 0)",
        )
        db.execSQL(
            "INSERT INTO tracks (id, fileId, segment, startMs, title, titleKey, artistKey, durationMs, codec, lossless, sampleRate, channels, " +
                "bits, bitrate, available, added, plays, favorite) VALUES (${i + 1}, ${i + 1}, 0, 0, 'Song $name', 'song ${name.lowercaseChar()}', '', " +
                "60000, 'mp3', 0, 44100, 2, 0, 128, 1, 1, $i, 0)",
        )
    }
    more(db)
}

/** Sixty more songs that get livelier from one to the next, by ten artists on ten albums, and what was heard in the last 400 days. */
internal fun fillShelves(context: Context, more: (SQLiteConnection) -> Unit = {}) = fillSongs(context) { db ->
    val today = LocalDate.now()
    for (table in listOf("playlists", "recents", "track_artists", "track_genres", "analysis")) db.execSQL("DELETE FROM $table")
    for (i in 1..10) {
        db.execSQL("INSERT OR REPLACE INTO artists (id, name, `key`) VALUES ($i, 'Artist $i', 'artist $i')")
        db.execSQL("INSERT OR REPLACE INTO albums (id, name, nameKey, `key`) VALUES ($i, '${if (i == 9) "An album with a name that is much longer than its cover is wide" else "Album $i"}', 'album $i', 'album $i|')")
    }
    db.execSQL("INSERT OR REPLACE INTO genres (id, name, `key`) VALUES (1, 'Ambient', 'ambient'), (2, 'Progressive Electronic', 'progressive')")
    for (i in 6..65) {
        db.execSQL(
            "INSERT INTO files (id, location, uri, name, folder, size, modified, hash, missing, art, coverModified) VALUES " +
                "($i, 'primary:Music/$i.mp3', 'file:///none/$i.mp3', '$i.mp3', 'Music', 1, 1, '', 0, ${if (i % 5 == 0) 0 else 2}, 0)",
        )
        db.execSQL(
            "INSERT INTO tracks (id, fileId, segment, startMs, title, titleKey, artistKey, albumId, durationMs, codec, lossless, sampleRate, channels, bits, bitrate, available, added, plays, favorite) " +
                "VALUES ($i, $i, 0, 0, 'Song $i', 'song $i', '', ${1 + i % 10}, 200000, 'mp3', 0, 44100, 2, 0, 128, 1, $i, 0, 0)",
        )
        db.execSQL("INSERT INTO track_artists (trackId, artistId) VALUES ($i, ${1 + i % 10})")
        db.execSQL("INSERT INTO track_genres (trackId, genreId) VALUES ($i, ${1 + i % 2})")
        db.execSQL("INSERT INTO analysis (trackId, hash, version, tempo, energy, brightness) VALUES ($i, '', 1, ${80 + i}, $i, 50)")
    }
    for (back in 0L..400L) for (song in 6..12) {
        val start = today.minusDays(back).atTime(song, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
        db.execSQL("INSERT INTO listens (startedAt, trackId, zone, heardMs, counted) VALUES ($start, ${song + back / 200}, 0, ${60_000 * (1 + back % 7)}, 1)")
    }
    more(db)
}

/** Writes a minute of silence, for songs that must really play. */
internal fun silence(context: Context): Uri {
    val rate = 8000
    val bytes = rate * 60 * 2
    val file = File(context.cacheDir, "silence.wav")
    file.writeBytes(
        ByteBuffer.allocate(44 + bytes).order(ByteOrder.LITTLE_ENDIAN).put("RIFF".toByteArray()).putInt(36 + bytes)
            .put("WAVEfmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(rate).putInt(rate * 2).putShort(2).putShort(16)
            .put("data".toByteArray()).putInt(bytes).array(),
    )
    return Uri.fromFile(file)
}

/** Draws a cover for each name, so that pages look as they do with music. */
internal fun drawnCovers(context: Context) = Covers(context) { art ->
    val random = Random(art.hashCode())
    fun color(light: Float) = Color.HSVToColor(floatArrayOf(random.nextFloat() * 360, 0.45f, light))
    val picture = createBitmap(240, 240)
    val canvas = Canvas(picture)
    canvas.drawPaint(Paint().apply { shader = LinearGradient(0f, 0f, 0f, 240f, color(0.25f), color(0.65f), Shader.TileMode.CLAMP) })
    canvas.drawCircle(60 + random.nextFloat() * 120, 50 + random.nextFloat() * 70, 22 + random.nextFloat() * 34, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color(0.95f) })
    ByteArrayOutputStream().also { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
}
