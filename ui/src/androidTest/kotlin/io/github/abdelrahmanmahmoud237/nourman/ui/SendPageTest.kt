// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.ui

import android.app.Activity
import android.app.Instrumentation.ActivityMonitor
import android.app.Instrumentation.ActivityResult
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.core.content.IntentCompat
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.abdelrahmanmahmoud237.nourman.library.Library
import io.github.abdelrahmanmahmoud237.nourman.theme.NourTheme
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The app passes itself on to another phone. */
@RunWith(AndroidJUnit4::class)
class SendPageTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val scope = CoroutineScope(Dispatchers.Main)
    private lateinit var model: LibraryViewModel
    private lateinit var connection: PlayerConnection

    /** Takes the place of the list of apps, and keeps what it would have got. */
    private val chooser = object : ActivityMonitor() {
        val sent = mutableListOf<Intent>()
        override fun onStartActivity(intent: Intent): ActivityResult? {
            if (intent.action != Intent.ACTION_CHOOSER) return null
            synchronized(sent) { sent += intent }
            return ActivityResult(Activity.RESULT_OK, null)
        }
    }

    @Before fun begin() {
        instrumentation.addMonitor(chooser)
        rule.runOnUiThread {
            model = LibraryViewModel(Host(context, Library(context)), SavedStateHandle())
            connection = PlayerConnection(context, scope)
        }
    }

    @After fun end() {
        instrumentation.removeMonitor(chooser)
        rule.runOnUiThread { model.viewModelScope.cancel(); connection.release(); scope.cancel() }
    }

    private fun tap(text: Int) {
        val label = hasText(context.getString(text)) and hasClickAction()
        // What was opened last is also the last in the tree.
        rule.waitUntil("${context.getString(text)} is there", 10_000) {
            val lists = rule.onAllNodes(hasScrollToNodeAction())
            lists.fetchSemanticsNodes().indices.reversed().any { runCatching { lists[it].performScrollToNode(label) }.isSuccess }
        }
        rule.onAllNodes(label).onLast().performClick()
        rule.waitForIdle()
    }

    @Test fun theAppPassesItselfOn() {
        rule.setContent {
            CompositionLocalProvider(LocalCovers provides remember { drawnCovers(context) }) {
                NourTheme {
                    val state by connection.state.collectAsState()
                    LibraryScreen(model, connection, state, {}, {}, {})
                }
            }
        }
        rule.runOnUiThread { model.send(LibraryAction.OpenScreen(Screen.MORE)) }
        tap(R.string.send_app)
        rule.waitUntil("the page is open", 10_000) { model.state.value.screen == Screen.SEND }
        assertTrue("nothing is sent before the user says so", chooser.sent.isEmpty())
        rule.waitUntil("the page came in", 10_000) { rule.onAllNodes(hasText(context.getString(R.string.send_app_help))).fetchSemanticsNodes().isNotEmpty() }
        tap(R.string.send_app)
        rule.waitUntil("the list of apps opens", 10_000) { chooser.sent.isNotEmpty() }

        val send = checkNotNull(IntentCompat.getParcelableExtra(chooser.sent.single(), Intent.EXTRA_INTENT, Intent::class.java))
        assertEquals(Intent.ACTION_SEND, send.action)
        assertEquals("application/vnd.android.package-archive", send.type)
        assertTrue("the chosen app may read it", send.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        val uri = checkNotNull(IntentCompat.getParcelableExtra(send, Intent.EXTRA_STREAM, Uri::class.java))
        assertEquals("and this is what the permission is for", uri, send.clipData?.getItemAt(0)?.uri)
        lookAt(uri)
    }

    /** Does with [uri] what an app does that gets a file. */
    private fun lookAt(uri: Uri) {
        val resolver = context.contentResolver
        val own = File(context.applicationInfo.sourceDir)
        val version = context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
        for (columns in listOf(null, arrayOf(OpenableColumns.SIZE, "_data", OpenableColumns.DISPLAY_NAME))) {
            checkNotNull(resolver.query(uri, columns, null, null, null)).use { row ->
                assertEquals(1, row.count)
                assertTrue(row.moveToFirst())
                assertEquals("NOURMAN-$version.apk", row.getString(row.getColumnIndexOrThrow(OpenableColumns.DISPLAY_NAME)))
                assertEquals(own.length(), row.getLong(row.getColumnIndexOrThrow(OpenableColumns.SIZE)))
                assertEquals("where the file lies is nobody's business", -1, row.getColumnIndex("_data"))
            }
        }
        assertEquals("application/vnd.android.package-archive", resolver.getType(uri))

        val received = File(context.cacheDir, "received.apk")
        try {
            checkNotNull(resolver.openInputStream(uri)).use { from -> received.outputStream().use { from.copyTo(it) } }
            assertTrue("the same file, bit by bit", own.readBytes().contentEquals(received.readBytes()))
            assertEquals("Android takes it for this app", context.packageName, context.packageManager.getPackageArchiveInfo(received.path, 0)?.packageName)
        } finally {
            received.delete()
        }
        assertThrows("nobody may change it", SecurityException::class.java) { resolver.openOutputStream(uri) }
        assertEquals("other addresses lead to the same file", own.length(), checkNotNull(resolver.openFileDescriptor(uri.buildUpon().path("../../other").build(), "r")).use { it.statSize })

        val provider = checkNotNull(context.packageManager.resolveContentProvider(checkNotNull(uri.authority), 0))
        assertFalse("other apps get it only from the user", provider.exported)
        assertTrue(provider.grantUriPermissions)
    }
}
