// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.player

import android.database.SQLException
import android.util.Log
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.emptyPreferences
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

/** What happens when something cannot be saved. A full disk must cost the last change and not the whole app. */
object Storage {
    private val mutableFailures = MutableStateFlow(0)
    /** Goes up each time something was not saved, so that the screen can say so. */
    val failures: StateFlow<Int> = mutableFailures

    /** For coroutines that save something. Mistakes in the program still end the app, or nobody would find them. */
    val handler = CoroutineExceptionHandler { _, e ->
        if (!report(e)) Thread.getDefaultUncaughtExceptionHandler()?.uncaughtException(Thread.currentThread(), e)
    }

    /** Runs [block], for places that go on afterwards. False if it could not save. */
    suspend fun attempt(block: suspend () -> Unit): Boolean = try {
        block()
        true
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        if (!report(e)) throw e
        false
    }

    private fun report(e: Throwable): Boolean {
        if (!isUnsaved(e)) return false
        Log.w("nourman", "Not saved: ${e.javaClass.simpleName}")
        mutableFailures.update { it + 1 }
        return true
    }

    internal fun isUnsaved(e: Throwable) = causes(e).any { it is IOException || it is SQLException && it.message.orEmpty().let { text -> FULL.any(text::contains) } }
    /** The database file itself is broken. */
    fun isDamage(e: Throwable) = causes(e).any { it is SQLException && it.message.orEmpty().let { text -> DAMAGED.any(text::contains) } }
    private fun causes(e: Throwable) = generateSequence(e) { it.cause }.take(8)

    private val FULL = listOf("disk is full", "disk I/O error", "readonly database", "unable to open database")
    private val DAMAGED = listOf("malformed", "not a database")

    /** Settings that cannot be read start over. Without this the app would end at every start. */
    val startOver = ReplaceFileCorruptionHandler { Log.w("nourman", "Settings were damaged and start over"); emptyPreferences() }
}
