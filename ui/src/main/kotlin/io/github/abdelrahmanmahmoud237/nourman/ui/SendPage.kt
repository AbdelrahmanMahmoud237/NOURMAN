// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.ui

import android.content.ClipData
import android.content.ContentProvider
import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.abdelrahmanmahmoud237.nourman.theme.Arrivals
import io.github.abdelrahmanmahmoud237.nourman.theme.Icons
import io.github.abdelrahmanmahmoud237.nourman.theme.Nour
import io.github.abdelrahmanmahmoud237.nourman.theme.Text
import io.github.abdelrahmanmahmoud237.nourman.theme.TextButton
import io.github.abdelrahmanmahmoud237.nourman.theme.arrives
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Passes the app on to another phone. It needs no network for that: the user chooses what carries the file. */
@Composable
internal fun SendPage(desk: Desk, ui: LibraryUi) {
    val context = LocalContext.current
    val app by produceState<Pair<String, Long>?>(null, context) { value = withContext(Dispatchers.IO) { AppFile.version(context) to AppFile.of(context).length() } }
    val steps = listOf(R.string.send_step_accept, R.string.send_step_open, R.string.send_step_allow)
    PlainPage(desk, ui, R.string.send_app, R.string.send_app_help) { entrance ->
        item {
            Column(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 32.dp).arrives(entrance, 2, Arrivals.Rise), Arrangement.spacedBy(12.dp)) {
                TextButton(stringResource(R.string.send_app), icon = Icons.Share) { context.handOver(AppFile.uri(context), AppFile.TYPE, AppFile.name(context)) }
                // An empty line keeps the place until both are read.
                Facts(app?.let { (version, size) -> listOf(stringResource(R.string.version, version), Formatter.formatShortFileSize(context, size), stringResource(R.string.for_android)) } ?: listOf(""))
            }
        }
        item {
            Text(stringResource(R.string.other_phone), Modifier.padding(horizontal = 20.dp).arrives(entrance, 3, Arrivals.Rise).semantics { heading() }, Nour.type.large, lines = 2)
        }
        items(steps.size) { index ->
            Row(
                Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 12.dp).arrives(entrance, 4 + index, Arrivals.Rise).semantics(mergeDescendants = true) { },
                Arrangement.spacedBy(14.dp),
            ) {
                Text("${index + 1}", Modifier.alignByBaseline(), Nour.type.mono, Nour.colors.muted)
                BasicText(stringResource(steps[index]), Modifier.weight(1f).alignByBaseline(), Nour.type.body.copy(color = Nour.colors.text))
            }
        }
        item {
            Help(
                stringResource(R.string.free_software, stringResource(R.string.source_address)),
                Modifier.padding(start = 20.dp, end = 20.dp, top = 36.dp, bottom = 24.dp).arrives(entrance, 4 + steps.size, Arrivals.Rise),
            )
        }
    }
}

/** Lets the user choose an app that gets the file at [uri]. Only that app may read it, and only this one file. */
internal fun Context.handOver(uri: Uri, type: String, name: String) {
    val send = Intent(Intent.ACTION_SEND).setType(type).putExtra(Intent.EXTRA_STREAM, uri).putExtra(Intent.EXTRA_TITLE, name).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    send.clipData = ClipData.newRawUri(name, uri)
    startActivity(Intent.createChooser(send, null))
}

/** Lets the user choose an app that gets the files of these songs. More than [MOST_FILES] do not fit through Android in one go. */
internal suspend fun Context.handOver(model: LibraryViewModel, songs: List<Long>) {
    val all = model.files(songs)
    val files = all.take(MOST_FILES)
    if (files.isEmpty()) return
    if (all.size > files.size) model.send(LibraryAction.Tell(ListNotice.SharedSome(files.size)))
    val send = if (files.size == 1) Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, files[0]) else Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(files))
    send.setType(MUSIC).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    send.clipData = ClipData("", arrayOf(MUSIC), ClipData.Item(files[0])).apply { for (file in files.drop(1)) addItem(ClipData.Item(file)) }
    startActivity(Intent.createChooser(send, null))
}

private const val MUSIC = "audio/*"
/** All that apps give each other has to fit into one megabyte, and these are only the addresses. */
private const val MOST_FILES = 500

/**
 * Gives the app itself, as the file it was installed from, to the app the user chose. Nothing has to be copied for that.
 * Whatever an address says, there is only this one file, and nobody can change it.
 */
class AppFile : ContentProvider() {
    private val app get() = checkNotNull(context)

    override fun onCreate() = true
    override fun getType(uri: Uri) = TYPE

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (mode != "r") throw SecurityException("The app can only be read, not opened with \"$mode\"")
        return ParcelFileDescriptor.open(of(app), ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor {
        val facts = mapOf(OpenableColumns.DISPLAY_NAME to name(app), OpenableColumns.SIZE to of(app).length())
        // Some apps ask for more than there is. They look whether a column came back.
        val columns = projection?.filter { it in facts } ?: facts.keys
        return MatrixCursor(columns.toTypedArray(), 1).apply { addRow(columns.map { facts[it] }) }
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0

    companion object {
        const val TYPE = "application/vnd.android.package-archive"

        /** A store may install an app in parts. One of them alone does not run on another phone. */
        fun isWhole(context: Context) = context.applicationInfo.splitSourceDirs.isNullOrEmpty()

        fun of(context: Context) = File(context.applicationInfo.sourceDir)
        fun version(context: Context) = context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
        fun name(context: Context) = "NOURMAN-${version(context)}.apk"

        /** The name stands in the address as well, because some apps take it from there. */
        fun uri(context: Context): Uri = Uri.Builder().scheme(ContentResolver.SCHEME_CONTENT).authority("${context.packageName}.app").appendPath(name(context)).build()
    }
}
