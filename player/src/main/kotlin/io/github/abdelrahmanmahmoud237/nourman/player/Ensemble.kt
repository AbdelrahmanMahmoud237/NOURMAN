// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.player

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** What the phone that leads plays now or next. [key] is its number there. [mediaId] is null for a song that is not on this phone. */
data class Upcoming(val key: Long, val mediaId: String?, val title: String?, val artist: String?, val album: String?, val durationMs: Long?)

/**
 * Where phones that play together meet the player. This phone leads another one, or it follows one. While it follows, its own music waits,
 * paused and unchanged. One exists as long as the player does. Main thread only.
 */
interface Ensemble {
    /** Learns what this phone plays while it leads. */
    interface Audience {
        fun onProgram(songs: List<Upcoming>)
        fun onBeat(beat: Beat)
    }

    /** Speaks for the phone that leads while this one follows. */
    interface Guide {
        fun onWish(wish: Wish)
        /** [missing] are entries of the other phone that this one does not have. */
        fun onProgress(phase: Phase, lateMs: Double?, missing: List<Long>)
        /** The user wants to hear something else, or nothing. */
        fun onLeft()
    }

    /** What this phone would lead with, or null if its queue is empty. */
    val current: Upcoming?
    /** The own music can be heard. */
    val isPlaying: Boolean
    /** Tells [audience] about the music of this phone, until it is called with null. */
    fun lead(audience: Audience?)
    /** Does what somebody at the other phone would like. */
    fun obey(wish: Wish)

    /** Pauses the own music and plays what [guide] says, until [leave] is called or [Guide.onLeft] was. */
    fun follow(guide: Guide)
    /** What the other phone plays now and next. */
    fun program(songs: List<Upcoming>)
    /** What the other phone says about its music, in the time of this phone. */
    fun beat(beat: Beat)
    /** Goes back to the own music. */
    fun leave()
}

@OptIn(UnstableApi::class)
internal class PlayerEnsemble(
    private val context: Context, private val own: MpvPlayer, private val host: PlaybackHost, private val scope: CoroutineScope,
    private val engineOptions: Map<String, String> = emptyMap(),
    /** Puts a player on the screens and into the notification. */
    private val show: (Player) -> Unit,
) : Ensemble {
    private val handler = Handler(Looper.getMainLooper())
    private val outputs = host.playerSettings.outputs

    // Leading.

    private var audience: Ensemble.Audience? = null
    private val pulse = Pulse()
    private var program = emptyList<Upcoming>()
    private var lastKey = 0L
    private var turnedAt = 0L
    private var turns = 0
    private val look = Runnable { look() }

    private val music = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            if (events.containsAny(Player.EVENT_TIMELINE_CHANGED, Player.EVENT_REPEAT_MODE_CHANGED, Player.EVENT_MEDIA_ITEM_TRANSITION)) tellProgram()
            if (events.containsAny(
                    Player.EVENT_PLAY_WHEN_READY_CHANGED, Player.EVENT_PLAYBACK_STATE_CHANGED, Player.EVENT_PLAYBACK_SUPPRESSION_REASON_CHANGED,
                    Player.EVENT_POSITION_DISCONTINUITY, Player.EVENT_MEDIA_ITEM_TRANSITION, Player.EVENT_PLAYBACK_PARAMETERS_CHANGED,
                )
            ) turn()
        }
    }

    override fun lead(audience: Ensemble.Audience?) {
        if (this.audience === audience) return
        if (this.audience != null) own.removeListener(music)
        handler.removeCallbacks(look)
        this.audience = audience
        own.leads = audience != null
        program = emptyList()
        if (audience == null) return
        if (guest != null) end(told = false)
        own.addListener(music)
        tellProgram()
        turn()
    }

    override fun obey(wish: Wish) {
        when (wish) {
            Wish.Play -> Util.handlePlayButtonAction(own)
            Wish.Pause -> Util.handlePauseButtonAction(own)
            Wish.Next -> own.seekToNext()
            Wish.Previous -> own.seekToPrevious()
            is Wish.Seek -> if (wish.key == own.currentKey) own.seekTo(wish.positionMs.coerceIn(0, own.duration.takeIf { it > 0 } ?: Long.MAX_VALUE))
            is Wish.Go -> own.indexOf(wish.key).takeIf { it >= 0 }?.let(own::seekToDefaultPosition)
        }
    }

    private fun upcoming(count: Int) = own.upcoming(count).map { (key, media) ->
        media.mediaMetadata.run { Upcoming(key, media.mediaId, title?.toString(), artist?.toString(), albumTitle?.toString(), durationMs) }
    }
    override val current: Upcoming? get() = upcoming(1).firstOrNull()
    override val isPlaying get() = own.isPlaying

    private fun tellProgram() {
        val now = upcoming(AHEAD)
        if (now == program) return
        program = now
        audience?.onProgram(now)
    }

    private fun turn() {
        turnedAt = SystemClock.elapsedRealtimeNanos()
        turns++
        pulse.turn(turnedAt)
        look()
    }

    private fun look() {
        handler.removeCallbacks(look)
        val audience = audience ?: return
        val now = SystemClock.elapsedRealtimeNanos()
        val speed = own.playbackParameters.speed
        val pitch = own.playbackParameters.pitch
        val key = own.currentKey?.also { lastKey = it }
        if (key == null || !own.isPlaying) {
            // A song that is being opened says something as soon as it runs.
            val opens = key != null && own.playWhenReady && own.playbackState == Player.STATE_BUFFERING
            if (opens) handler.postDelayed(look, SOON_MS) else audience.onBeat(pulse.paused(lastKey, own.currentPosition.toDouble(), now, speed, pitch))
            return
        }
        val turn = turns
        own.measure { heard ->
            if (this.audience !== audience || turn != turns) return@measure
            // The others adjust to where this phone shall be heard, because it cannot be moved itself.
            val beat = if (heard != null) pulse.playing(heard.id, heard.positionMs + outputs.trimMs * speed, heard.at, speed, pitch)
            else if (now - turnedAt > UNKNOWN) Beat(key, own.currentPosition.toDouble(), now, true, speed, pitch, exact = false, round = turns) else null
            beat?.let(audience::onBeat)
            handler.postDelayed(look, if (beat == null) SOON_MS else if (now - turnedAt < YOUNG) OFTEN_MS else CALM_MS)
        }
    }

    // Following.

    private var guide: Ensemble.Guide? = null
    private var guest: FollowPlayer? = null
    private var counter: PlayCounter? = null
    private var search: Job? = null

    override fun follow(guide: Ensemble.Guide) {
        lead(null)
        if (guest != null) end(told = false)
        own.pause()
        this.guide = guide
        val player = FollowPlayer(context, engineOptions, host, object : FollowPlayer.Listener {
            override fun onWish(wish: Wish) = guide.onWish(wish)
            override fun onProgress() { guest?.let { guide.onProgress(it.phase, it.lateMs, it.missing) } }
            override fun onEnough() { handler.post { end(told = true) } }
            override fun onOwnMusic(items: List<MediaItem>, index: Int, positionMs: Long) {
                val from = guest ?: return
                // Not at once, because this is in the middle of a command for the player that is about to go.
                handler.post {
                    if (guest !== from) return@post
                    val play = from.wantsMusic
                    end(told = true)
                    own.setMediaItems(items, index, positionMs)
                    own.prepare()
                    if (play) own.play()
                }
            }
        })
        guest = player
        counter = PlayCounter(player, host).also(player::addListener)
        player.addListener(object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED || host.playerSettings.sleep.value != Sleep.AfterThisSong) return
                host.playerSettings.setSleep(null)
                handler.post { end(told = true) }
            }
        })
        host.playerSettings.sound.value?.let(player::apply)
        show(player)
    }

    override fun program(songs: List<Upcoming>) {
        val player = guest ?: return
        search?.cancel()
        search = scope.launch {
            val here = songs.mapNotNull { it.mediaId }.distinct()
            val items = here.zip(host.findItems(here)).toMap()
            if (guest === player) player.program(songs.map { it.key to (items[it.mediaId]?.addressed() ?: it.absent()) })
        }
    }

    /** A song without an address: only its names are known here. */
    private fun Upcoming.absent() = MediaItem.Builder()
        .setMediaMetadata(MediaMetadata.Builder().setTitle(title).setArtist(artist).setAlbumTitle(album).setDurationMs(durationMs).build()).build()

    override fun beat(beat: Beat) { guest?.beat(beat) }
    override fun leave() = end(told = false)

    private fun end(told: Boolean) {
        val player = guest ?: return
        val guide = guide
        guest = null
        this.guide = null
        search?.cancel()
        counter?.close()
        counter = null
        show(own)
        player.release()
        if (told) guide?.onLeft()
    }

    internal fun sleep() = end(told = true)
    internal fun apply(sound: Sound) { guest?.apply(sound) }
    internal fun close() { lead(null); end(told = true) }

    /** For tests. */
    internal val following get() = guest

    private companion object {
        const val AHEAD = 10
        const val SOON_MS = 50L
        const val OFTEN_MS = 400L
        const val CALM_MS = 1000L
        const val YOUNG = 4_000_000_000L
        const val UNKNOWN = 3_000_000_000L
    }
}
