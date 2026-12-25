// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.library

import android.content.Context
import android.content.ContextWrapper
import android.database.sqlite.SQLiteException
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.abdelrahmanmahmoud237.nourman.player.Storage
import java.io.File
import java.io.IOException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DamageTest {
    private val root = File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, "damage")
    /** A place of its own, so that the library of the test device stays as it is. */
    private val context: Context = object : ContextWrapper(InstrumentationRegistry.getInstrumentation().targetContext) {
        override fun getApplicationContext() = this
        override fun getDatabasePath(name: String) = File(root, name)
        override fun getNoBackupFilesDir() = root
    }
    private val database = File(root, "library.db")

    @Before fun clean() { root.deleteRecursively(); root.mkdirs() }

    private fun songs() = runBlocking { LibraryDatabase.open(context).run { try { browse().songList(Query.songs(listOf(1)).toRoom()).size } finally { close() } } }

    @Test fun aHealthyLibraryStays() {
        assertFalse("there is none yet", Damage(context).repair())
        songs()
        val size = database.length()
        assertTrue(size > 0)
        assertFalse(Damage(context).repair())
        assertEquals(size, database.length())
        Damage(context).note(SQLiteException("UNIQUE constraint failed"))
        assertFalse("other errors are not damage", Damage(context).repair())
    }

    @Test fun aBrokenLibraryStartsOverAndIsKept() {
        database.writeText("this was a database once")
        assertTrue(Damage(context).repair())
        assertEquals("this was a database once", File(root, "library.db.damaged").readText())
        assertEquals(0, songs())
        assertFalse("only once", Damage(context).repair())
    }

    @Test fun damageInTheMiddleIsNoticedOnce() {
        songs()
        // The beginning is fine, what follows is not.
        val bytes = database.readBytes()
        for (i in 4096 until bytes.size) bytes[i] = 0x5A
        database.writeBytes(bytes)
        File(database.path + "-wal").delete()
        val error = assertThrows(Exception::class.java) { songs() }
        assertTrue("$error", Storage.isDamage(error))
        Damage(context).note(RuntimeException(error))
        assertTrue(Damage(context).repair())
        assertEquals(0, songs())
    }

    @Test fun aFullPhoneCostsOnlyTheChange() = runBlocking {
        val before = Storage.failures.value
        assertFalse(Storage.attempt { throw IOException("write failed: ENOSPC") })
        assertFalse(Storage.attempt { throw SQLiteException("Error code: 13, message: database or disk is full") })
        assertEquals(before + 2, Storage.failures.value)
        assertThrows(IllegalStateException::class.java) { runBlocking { Storage.attempt { error("a mistake in the program") } } }
        assertTrue(Storage.attempt { })
    }
}
