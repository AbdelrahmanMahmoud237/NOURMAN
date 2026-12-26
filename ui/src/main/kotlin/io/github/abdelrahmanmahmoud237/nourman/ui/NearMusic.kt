// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.ui

import android.content.Context
import android.net.Uri
import io.github.abdelrahmanmahmoud237.nourman.library.AudioFormats
import io.github.abdelrahmanmahmoud237.nourman.library.Library
import io.github.abdelrahmanmahmoud237.nourman.library.Traits
import io.github.abdelrahmanmahmoud237.nourman.near.Card
import io.github.abdelrahmanmahmoud237.nourman.near.Local
import io.github.abdelrahmanmahmoud237.nourman.near.Music
import io.github.abdelrahmanmahmoud237.nourman.near.Parcel
import kotlinx.coroutines.flow.Flow

/** What a phone nearby may know about the library: only the songs that play here or that the user chose for it. */
class NearMusic(context: Context, private val library: Library) : Music {
    private val resolver = context.applicationContext.contentResolver

    override suspend fun cards(mediaIds: List<String>): List<Card?> =
        library.songFiles(mediaIds.map { it.toLongOrNull() ?: 0 }).map { song -> song?.run { Card(hash, size, startMs, title, artist, album, durationMs) } }

    override suspend fun find(cards: List<Card>): List<String?> =
        library.findTwins(cards.map { Traits(it.hash, it.size, it.startMs, it.title, it.artist, it.album, it.durationMs) }).map { it?.toString() }

    override suspend fun files(songs: List<Long>): List<Local> {
        val arts = library.songsById(songs)
        return library.songFiles(songs).mapIndexedNotNull { i, song ->
            // All songs of a long file with a CUE sheet are the same file, so the name of one of them would be wrong for it.
            song?.run { uri to Local(Parcel(name, size, hash, if (shared) album ?: name else title, artist, album), arts[i]?.art) { resolver.openInputStream(Uri.parse(uri)) } }
        }.distinctBy { it.first }.map { it.second }
    }

    override suspend fun has(parcels: List<Parcel>): List<Boolean> = library.hasFiles(parcels.map { it.hash to it.size })
    override fun isMusic(fileName: String) = AudioFormats.isAudio(fileName)
    override val changes: Flow<Any?> get() = library.songCount()
}
