// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.player

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat

/** Audio focus and "headphones unplugged". ExoPlayer does this itself; a custom player must do it here. */
internal class AudioFocus(private val context: Context, private val callback: Callback) {
    interface Callback {
        fun onFocusLost()
        fun onFocusSuspended()
        fun onFocusRestored()
        fun onBecomingNoisy()
    }

    private val manager = context.getSystemService(AudioManager::class.java)
    private var held = false
    private val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setAudioAttributes(
            AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build(),
        )
        .setOnAudioFocusChangeListener({ change ->
            when (change) {
                AudioManager.AUDIOFOCUS_GAIN -> callback.onFocusRestored()
                AudioManager.AUDIOFOCUS_LOSS -> { abandon(); callback.onFocusLost() }
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> callback.onFocusSuspended()
                // The system lowers the volume for AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK by itself.
            }
        }, Handler(Looper.getMainLooper()))
        .build()
    private val noisy = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = callback.onBecomingNoisy()
    }

    fun request(): Boolean {
        if (held || ignored) return true
        if (manager.requestAudioFocus(request) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return false
        held = true
        ContextCompat.registerReceiver(
            context, noisy, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY), ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        return true
    }

    fun abandon() {
        if (!held) return
        held = false
        manager.abandonAudioFocusRequest(request)
        context.unregisterReceiver(noisy)
    }

    companion object {
        /** For tests with two players in one app, which would take the sound away from each other. */
        internal var ignored = false
    }
}
