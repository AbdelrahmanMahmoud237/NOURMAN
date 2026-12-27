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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import io.github.abdelrahmanmahmoud237.nourman.near.NearService
import io.github.abdelrahmanmahmoud237.nourman.player.PlaybackService
import io.github.abdelrahmanmahmoud237.nourman.ui.Arrival
import io.github.abdelrahmanmahmoud237.nourman.ui.Entry
import io.github.abdelrahmanmahmoud237.nourman.ui.LibraryAction
import io.github.abdelrahmanmahmoud237.nourman.ui.LibraryViewModel
import io.github.abdelrahmanmahmoud237.nourman.ui.LyricsViewModel
import io.github.abdelrahmanmahmoud237.nourman.ui.Moonrise
import io.github.abdelrahmanmahmoud237.nourman.ui.NourmanUi
import io.github.abdelrahmanmahmoud237.nourman.ui.PlayerConnection
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val library by viewModels<LibraryViewModel>()
    private val lyrics by viewModels<LyricsViewModel>()
    private lateinit var connection: PlayerConnection
    private var arrival by mutableStateOf<Arrival?>(null)
    private val moonrise = Moonrise()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // The app has its own colors, whatever the system theme is. The screen adjusts the bars to them.
        enableEdgeToEdge(SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT))
        val app = application as NourmanApp
        connection = PlayerConnection(this, lifecycleScope)
        if (savedInstanceState == null) arrive(intent)
        moonrise.take(this, back = savedInstanceState != null)
        setContent { NourmanUi(library, lyrics, connection, app.covers, app.playerSettings, app.appearance, app.backup, arrival, moonrise, app.near) }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                // Permissions can change in the system settings while the app is in the background.
                library.send(LibraryAction.PermissionChanged)
            }
        }
        // Reading files competes with the first page. That tells just before it is drawn, and needs a moment to come in. Not all pages tell.
        fullyDrawnReporter.addOnReportDrawnListener { window.decorView.postDelayed(app::startLibrary, 1000) }
        window.decorView.postDelayed(app::startLibrary, 3000)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        arrive(intent)
    }

    /** The notification leads to the player, the one of the phones nearby to their page, a widget or shortcut perhaps to a list, and the launcher icon to wherever the user was. */
    private fun arrive(intent: Intent) {
        val list = intent.getStringExtra(Entry.LIST)
        if (intent.getBooleanExtra(Entry.TONIGHT, false)) (application as NourmanApp).widgets.playTonight()
        if (list != null) library.send(LibraryAction.OpenList(list))
        if (intent.getBooleanExtra(NearService.EXTRA_OPEN_NEAR, false)) arrival = Arrival(toPlayer = false, toNear = true)
        else if (list != null || intent.getBooleanExtra(PlaybackService.EXTRA_OPEN_PLAYER, false)) arrival = Arrival(toPlayer = list == null)
    }

    override fun onDestroy() {
        connection.release()
        super.onDestroy()
    }
}
