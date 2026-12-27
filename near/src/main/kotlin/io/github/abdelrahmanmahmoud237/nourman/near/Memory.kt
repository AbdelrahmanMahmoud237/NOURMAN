// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.near

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import io.github.abdelrahmanmahmoud237.nourman.player.Storage
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Remembers which phone was connected last. */
interface Memory {
    suspend fun last(): Phone?
    fun remember(phone: Phone)
}

private val Context.nearSettings by preferencesDataStore("near", Storage.startOver)

/** Only on this phone and not in backups: the address of another phone is nobody else's business. */
class LastPhone(context: Context, private val scope: CoroutineScope) : Memory {
    private val app = context.applicationContext

    override suspend fun last(): Phone? = try {
        app.nearSettings.data.first().let { saved -> saved[ADDRESS]?.let { Phone(it, saved[NAME], known = true) } }
    } catch (_: IOException) { null }

    override fun remember(phone: Phone) {
        scope.launch(Storage.handler) {
            app.nearSettings.edit {
                it[ADDRESS] = phone.address
                it[NAME] = phone.name.orEmpty()
            }
        }
    }

    private companion object {
        val ADDRESS = stringPreferencesKey("address")
        val NAME = stringPreferencesKey("name")
    }
}
