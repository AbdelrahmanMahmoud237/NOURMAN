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
import androidx.core.graphics.createBitmap
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import io.github.abdelrahmanmahmoud237.nourman.library.Library
import io.github.abdelrahmanmahmoud237.nourman.library.LibraryHost
import java.io.ByteArrayOutputStream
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
