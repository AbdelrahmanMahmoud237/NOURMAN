// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import io.github.abdelrahmanmahmoud237.nourman.player.PlaybackService
import io.github.abdelrahmanmahmoud237.nourman.ui.LibraryAction
import io.github.abdelrahmanmahmoud237.nourman.ui.LibraryViewModel
import io.github.abdelrahmanmahmoud237.nourman.ui.LyricsViewModel
import io.github.abdelrahmanmahmoud237.nourman.ui.NourmanUi
import io.github.abdelrahmanmahmoud237.nourman.ui.PlayerConnection
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val library by viewModels<LibraryViewModel>()
    private val lyrics by viewModels<LyricsViewModel>()
    private lateinit var connection: PlayerConnection
    private var openPlayer by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // The app has its own colors, whatever the system theme is. The screen adjusts the bars to them.
        enableEdgeToEdge(SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT))
        val app = application as NourmanApp
        connection = PlayerConnection(this, lifecycleScope)
        if (savedInstanceState == null) showPlayer(intent)
        setContent { NourmanUi(library, lyrics, connection, app.covers, app.playerSettings, app.appearance, app.backup, openPlayer) }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                // Permissions can change in the system settings while the app is in the background.
                library.send(LibraryAction.PermissionChanged)
            }
        }
        // Reading files competes with loading the first list, so it starts after that, or soon if there is no list.
        fullyDrawnReporter.addOnReportDrawnListener(app::startLibrary)
        window.decorView.postDelayed(app::startLibrary, 3000)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        showPlayer(intent)
    }

    /** The notification leads to the player, the launcher icon to wherever the user was. */
    private fun showPlayer(intent: Intent) { if (intent.getBooleanExtra(PlaybackService.EXTRA_OPEN_PLAYER, false)) openPlayer++ }

    override fun onDestroy() {
        connection.release()
        super.onDestroy()
    }
}
