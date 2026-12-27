// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val library by viewModels<LibraryViewModel>()
    private lateinit var connection: PlayerConnection

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // The app is always dark, whatever the system theme is.
        enableEdgeToEdge(SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT))
        connection = PlayerConnection(this, lifecycleScope)
        setContent {
            var queueOpen by rememberSaveable { mutableStateOf(false) }
            BackHandler(queueOpen) { queueOpen = false }
            if (queueOpen) PlayerScreen(connection) { queueOpen = false }
            else LibraryScreen(library, connection) { queueOpen = true }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                // Permissions can change in the system settings while the app is in the background.
                library.send(LibraryAction.PermissionChanged)
            }
        }
        // Reading files competes with drawing the first screen, so it starts after that.
        window.decorView.post { (application as NourmanApp).startLibrary() }
    }

    override fun onDestroy() {
        connection.release()
        super.onDestroy()
    }
}
