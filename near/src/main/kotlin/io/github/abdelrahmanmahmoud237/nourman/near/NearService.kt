// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.near

import android.annotation.SuppressLint
import android.app.ActivityManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import io.github.abdelrahmanmahmoud237.nourman.player.PlaybackService
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Keeps the app going as long as it is connected to another phone, also when it is not on the screen, and says so in a notification. It ends
 * together with the connection. The player stays, too, because the other phone may want to play something.
 */
class NearService : Service() {
    private val scope = MainScope()
    private val near get() = (application as? NearHost)?.near
    private val notes by lazy { getSystemService(NotificationManager::class.java) }
    private val wakeLock by lazy { getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "nourman:near").apply { setReferenceCounted(false) } }
    /** Android keeps the player as long as somebody is connected to it. Nothing else is needed. */
    private val player = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, service: IBinder) = Unit
        override fun onServiceDisconnected(name: ComponentName) = Unit
    }
    private var holdsPlayer = false
    private var start = 0
    private var shown: Note? = null
    private var asked: Question? = null

    override fun onBind(intent: Intent?): IBinder? = null

    @SuppressLint("WakelockTimeout") // Nobody uses a connection for ten minutes: then it ends by itself.
    override fun onCreate() {
        super.onCreate()
        notes.createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.near_channel), NotificationManager.IMPORTANCE_LOW))
        notes.createNotificationChannel(NotificationChannel(ASKING, getString(R.string.near_channel_ask), NotificationManager.IMPORTANCE_HIGH))
        val near = near ?: return
        wakeLock.acquire()
        holdsPlayer = bindService(Intent(PLAYER).setClass(this, PlaybackService::class.java), player, Context.BIND_AUTO_CREATE)
        scope.launch {
            near.state.collect { state ->
                // If a new connection began just now, this one stays for it.
                if (!state.isLinked) { stopSelfResult(start); return@collect }
                val note = note(state)
                if (note != shown) { shown = note; notes.notify(NOTE, build(note)) }
                ask(state)
                delay(PAUSE) // Android leaves out some of the changes when they come too fast, perhaps the last one.
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        start = startId
        if (intent?.action == END) near?.hangUp()
        val state = near?.state?.value
        if (state?.isLinked != true) { stopSelfResult(startId); return START_NOT_STICKY }
        try {
            ServiceCompat.startForeground(this, NOTE, build(note(state)), if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE else 0)
        } catch (e: RuntimeException) { // the user has just left the app or taken back the permission. The connection works as long as Android lets it.
            Log.w("nourman", "Not kept alive: ${e.javaClass.simpleName}")
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        if (wakeLock.isHeld) wakeLock.release()
        if (holdsPlayer) unbindService(player)
        notes.cancel(QUESTION)
        // Android only takes it away by itself if this was in the foreground.
        notes.cancel(NOTE)
        super.onDestroy()
    }

    private val NearState.isLinked get() = peer != null || lost != null

    /** [done] of [all] songs. Without any, [all] is 0. */
    private data class Note(val title: String, val text: String?, val done: Int = 0, val all: Int = 0)

    private fun note(state: NearState): Note {
        val name = state.peer ?: state.lost.orEmpty()
        val title = getString(if (state.peer == null) R.string.near_lost else if (state.together != null) R.string.near_together else R.string.near_linked, name)
        val transfer = listOfNotNull(state.sending, state.receiving).find { it.stage == Transfer.Stage.RUNNING }
        if (transfer == null) return Note(title, state.question?.let { text(it, name) })
        val done = transfer.finished + transfer.failed
        val all = transfer.parcels.size
        return Note(title, getString(if (transfer.outgoing) R.string.near_sending else R.string.near_receiving, (done + 1).coerceAtMost(all), all), done, all)
    }

    private fun text(question: Question, name: String) = when (question) {
        is Question.Join -> getString(R.string.near_ask_join, name)
        is Question.Songs -> resources.getQuantityString(R.plurals.near_ask_songs, question.parcels.size, question.parcels.size, name)
        is Question.Wants -> resources.getQuantityString(R.plurals.near_ask_wants, question.songs.size, question.songs.size, name)
    }

    /** Leads to the page of the phones. Android tells intents apart by their address and not by their extras. */
    private fun builder(channel: String) = NotificationCompat.Builder(this, channel).setSmallIcon(R.drawable.ic_near).setContentIntent(
        packageManager.getLaunchIntentForPackage(packageName)?.let {
            it.setPackage(null).setData(Uri.fromParts("nourman-open", "near", null)).putExtra(EXTRA_OPEN_NEAR, true)
            PendingIntent.getActivity(this, 0, it, PendingIntent.FLAG_IMMUTABLE)
        },
    )

    private fun build(note: Note): Notification = builder(CHANNEL).setOngoing(true).setOnlyAlertOnce(true).setSilent(true).setShowWhen(false)
        .setContentTitle(note.title).setContentText(note.text)
        .addAction(0, getString(R.string.near_end), PendingIntent.getService(this, 0, Intent(this, NearService::class.java).setAction(END), PendingIntent.FLAG_IMMUTABLE))
        .apply { if (note.all > 0) setProgress(note.all, note.done, false) }.build()

    /** Somebody who does not look at the app does not see that it asks something. */
    private fun ask(state: NearState) {
        if (state.question == asked) return
        asked = state.question
        val question = asked ?: return notes.cancel(QUESTION)
        val on = ActivityManager.RunningAppProcessInfo().also(ActivityManager::getMyMemoryState).importance == ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND
        if (!on) notes.notify(QUESTION, builder(ASKING).setAutoCancel(true).setContentTitle(getString(R.string.near_ask)).setContentText(text(question, state.peer.orEmpty())).build())
    }

    companion object {
        /** On the launch intent: show the page of the phones. */
        const val EXTRA_OPEN_NEAR = "io.github.abdelrahmanmahmoud237.nourman.OPEN_NEAR"

        private const val CHANNEL = "near"
        private const val ASKING = "near_ask"
        private const val NOTE = 3001
        private const val QUESTION = 3002
        private const val END = "end"
        private const val PLAYER = "androidx.media3.session.MediaSessionService"
        private const val PAUSE = 1000L

        /**
         * Call it when a connection begins. The app is on the screen then, or this runs already, so an ordinary start is enough. After one with
         * a promise of a notification, Android would end the app if anything came in between.
         */
        fun start(context: Context) {
            try { context.startService(Intent(context, NearService::class.java)) } catch (e: IllegalStateException) {
                Log.w("nourman", "Not kept alive: ${e.javaClass.simpleName}")
            }
        }
    }
}
