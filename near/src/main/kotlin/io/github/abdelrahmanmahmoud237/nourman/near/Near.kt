// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.near

import io.github.abdelrahmanmahmoud237.nourman.player.Beat
import io.github.abdelrahmanmahmoud237.nourman.player.Ensemble
import io.github.abdelrahmanmahmoud237.nourman.player.Phase
import io.github.abdelrahmanmahmoud237.nourman.player.Upcoming
import io.github.abdelrahmanmahmoud237.nourman.player.Wish
import kotlin.random.Random
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Implemented by the application, so that the service reaches the one connection of the process. */
interface NearHost { val near: Near }

/** What the app knows about the music on this phone. All of it may take a while. */
interface Music {
    /** How another phone can recognize these songs. Null for those that are not in the library. */
    suspend fun cards(mediaIds: List<String>): List<Card?>
    /** The same songs on this phone, as media ids. Null for those that are not here. */
    suspend fun find(cards: List<Card>): List<String?>
    /** The files of these songs, each of them once. */
    suspend fun files(songs: List<Long>): List<Local>
    /** Which of these files are here already, under whatever name. */
    suspend fun has(parcels: List<Parcel>): List<Boolean>
    fun isMusic(fileName: String): Boolean
    /** Says something whenever songs came or went. */
    val changes: Flow<Any?>
}

/** Two phones that play the same music. */
data class Together(
    /** This phone decides what plays. */
    val leads: Boolean,
    /** How the phone that follows is getting on, whichever of the two that is. */
    val phase: Phase = Phase.JOINING,
    /** How much later the music is heard on the phone that follows. */
    val lateMs: Double? = null,
    /** Songs of the other phone that are not on this one. The first is the next to be missed. */
    val missing: List<Card> = emptyList(),
    /** The other phone was asked for them. */
    val asked: Boolean = false,
)

/** Songs that were chosen to be sent. [songs] are their ids in the library, because another app can take them as well. */
data class Tray(val files: Int, val bytes: Long, val arts: List<String>, val songs: List<Long>)

/** Something that only the user can decide. */
sealed interface Question {
    /** Play together? [song] is what plays there now. */
    data class Join(val song: Card?, internal val number: Int) : Question
    /** Take these songs? [here] others are on this phone already. */
    data class Songs(val id: Long, internal val offered: Map<Int, Parcel>, val here: Int, val room: Long) : Question {
        val parcels = offered.values.toList()
        val bytes = parcels.sumOf { it.size }
    }
    /** Send these songs to the phone that follows? */
    data class Wants(val songs: List<Card>) : Question
}

/** Something that happened, to be told once. [name] is the other phone. */
data class Notice(val what: What, val name: String?) {
    enum class What { NO_ANSWER, LOST, ENDED, OTHER_VERSION, DECLINED, LEFT, SONGS_DECLINED, ALL_THERE, NOTHING_TO_SEND, TOO_MANY }
}

data class NearState(
    val radio: RadioState = RadioState(),
    /** Who is being called. */
    val calling: Phone? = null,
    /** What the connected phone calls itself. */
    val peer: String? = null,
    /** The connection to this phone broke off, and both try to find each other again. */
    val lost: String? = null,
    /** The other phone was asked to play together and has not answered yet. */
    val inviting: Boolean = false,
    val together: Together? = null,
    val question: Question? = null,
    val sending: Transfer? = null,
    val receiving: Transfer? = null,
    val tray: Tray? = null,
    val notice: Notice? = null,
)

/**
 * What this phone does with the one next to it: play together and exchange songs. There is one connection at a time. It begins only while a
 * page of the app waits for it, and nothing happens over it that was not allowed on both phones.
 *
 * One per process. Everything here runs on the thread of [scope], except what [work] and the connection do.
 */
class Near(
    private val radio: Radio, private val music: Music, private val shelf: Shelf, private val memory: Memory,
    private val scope: CoroutineScope, private val work: CoroutineDispatcher, private val now: () -> Long,
    /** Called when a connection begins, so that somebody keeps the app alive as long as there is one. */
    private val onLinked: () -> Unit = {},
    /** Tests do not have the patience of people. */
    private val haste: Int = 1,
) {
    private enum class Role { NONE, INVITES, LEADS, FOLLOWS }

    private class Session(val link: Link, val id: Long, val name: String, val called: Boolean, /** Before the connection broke off. */ val before: Role) {
        val clock = PeerClock()
        var role = Role.NONE
        /** Tells the invitations apart, because an answer can come after the question was taken back. */
        var invitation = 0
        /** One of the two said goodbye, so its end is no surprise. */
        var isOver = false
        var heart: Job? = null
        var program: Job? = null
        var watch: Job? = null
        var slots = emptyList<Slot>()
        /** A beat from before the clocks were compared. */
        var early: Beat? = null
        var reported: Phase? = null
        var reportedAt = 0L
        /** What the phone that follows asked for, by the hash of the files. */
        var awaited = emptySet<String>()
    }

    private class Lost(val id: Long, val role: Role)

    /** Tells apart who called whom when both did. Another one each time the app starts, because nobody needs to recognize this phone. */
    private val me = Random.nextLong()
    private val mutableState = MutableStateFlow(NearState())
    val state: StateFlow<NearState> = mutableState

    /** What other phones call this one. */
    val name: String get() = radio.name
    /** False where Android would want to know the location for it. */
    val canSearch: Boolean get() = radio.canSearch
    /** What the user has to allow before phones can find each other. */
    val permissions: List<String> get() = radio.permissions
    /** What the user has to allow before songs can be kept. Null if nothing is missing. */
    val shelfPermission: String? get() = shelf.permission

    private var isOpen = false
    private var session: Session? = null
    private var call: Job? = null
    /** Connected by this phone, but the other one did not say hello yet. */
    private var pending: Link? = null
    private var lost: Lost? = null
    private var retry: Job? = null
    private var usedAt = now()
    /** Songs on the tray, and those that are being offered. */
    private var chosen = emptyList<Local>()
    private var offered = emptyList<Local>()
    private var sender: Sender? = null
    @Volatile private var receiver: Receiver? = null
    /** Files that were received a moment ago. The library needs some time until it knows them. */
    private val kept = HashMap<String, Long>()
    private val cards = HashMap<String, Card?>()

    /** Set as long as there is a player. */
    var ensemble: Ensemble? = null
        set(value) {
            if (value == null) leave()
            field = value
        }

    init {
        scope.launch {
            radio.state.collect { radio ->
                change { copy(radio = radio) }
                listen()
            }
        }
    }

    private fun change(change: NearState.() -> NearState) = mutableState.update(change)
    private fun tell(what: Notice.What, name: String? = session?.name ?: state.value.peer) = change { copy(notice = Notice(what, name)) }
    fun forgetNotice() = change { copy(notice = null) }

    // Finding each other.

    /** The page is on the screen: other phones may call, and the last one is tried. */
    fun open() {
        if (isOpen) return
        isOpen = true
        usedAt = now()
        radio.open()
        listen()
        if (session == null && lost == null) scope.launch {
            val last = memory.last() ?: return@launch
            if (isOpen && session == null && pending == null && call?.isActive != true && radio.state.value.power == RadioState.Power.ON) call(last, quietly = true)
        }
    }

    fun close() {
        if (!isOpen) return
        isOpen = false
        usedAt = now()
        cancelCall()
        if (lost == null) radio.stopListening()
        radio.close()
    }

    private val waits get() = session == null && (isOpen || lost != null)
    private fun listen() { if (waits) radio.listen { pipe -> scope.launch { if (waits) attach(pipe, called = false) else pipe.close() } } }

    /** Permissions or the Bluetooth of the phone may have changed. */
    fun look() { if (isOpen) { radio.open(); listen() } }
    fun search() { cancelCall(); radio.search() }
    fun stopSearching() = radio.stopSearching()

    fun call(phone: Phone) = call(phone, quietly = false)

    /** [quietly]: nobody asked for it, so nobody needs to know that there was no answer. */
    private fun call(phone: Phone, quietly: Boolean) {
        if (session != null) return
        cancelCall()
        giveUp()
        radio.stopSearching()
        change { copy(calling = phone, notice = null) }
        call = scope.launch {
            val pipe = radio.call(phone.address)
            if (pipe == null || session != null) {
                change { copy(calling = null) }
                pipe?.close?.invoke()
                if (session == null && !quietly) tell(Notice.What.NO_ANSWER, phone.name)
            } else attach(pipe, called = true, phone, quietly)
        }
    }

    fun cancelCall() {
        call?.cancel()
        call = null
        pending?.close()
        pending = null
        change { copy(calling = null) }
    }

    /** Both phones say who they are before anything else. */
    private fun attach(pipe: Pipe, called: Boolean, phone: Phone? = null, quietly: Boolean = false) {
        val link = Link(pipe, now, object : Link.Listener {
            override fun onMessage(link: Link, message: Message, at: Long) {
                // Files are written right here: when that takes long, the other phone has to wait.
                when (message) {
                    is Message.File -> receiver?.takeIf { it.id == message.id }?.file(message.index)
                    is Message.Chunk -> receiver?.chunk(message)
                    is Message.End -> receiver?.end(message.index, message.digest)
                    else -> scope.launch {
                        if (message is Message.Hello) greet(link, message, called, phone) else session?.takeIf { it.link === link }?.let { hear(it, message, at) }
                    }
                }
            }
            override fun onClosed(link: Link) { scope.launch { unanswered(link, phone, quietly); closed(link) } }
        })
        if (called) pending = link
        link.start()
        link.send(Message.Hello(Wire.VERSION, me, radio.name))
        scope.launch {
            delay(HELLO_MS / haste)
            if (session?.link === link) return@launch
            link.close()
            unanswered(link, phone, quietly)
        }
    }

    /** The other phone hung up before it said hello, or it says nothing. */
    private fun unanswered(link: Link, phone: Phone?, quietly: Boolean) {
        if (pending !== link) return
        pending = null
        if (state.value.calling == null) return
        change { copy(calling = null) }
        if (!quietly) tell(Notice.What.NO_ANSWER, phone?.name)
    }

    private fun greet(link: Link, hello: Message.Hello, called: Boolean, phone: Phone?) {
        if (link.closed || session?.link === link) return
        if (pending === link) pending = null
        val name = briefName(hello.name).ifEmpty { phone?.name ?: "?" }
        if (hello.version != Wire.VERSION) {
            change { copy(calling = null) }
            tell(Notice.What.OTHER_VERSION, name)
            return link.end()
        }
        session?.let { old ->
            // Both called at the same moment. Both keep the call of the same phone, unless its connection is dead.
            val newWins = old.id == hello.id && (called == old.called || called == (me < hello.id) || now() - old.link.heardAt > STALE)
            if (!newWins) { if (old.id != hello.id) link.send(Message.Bye); return link.end() }
            old.isOver = true
            old.link.end()
            over(old)
        }
        val before = lost?.takeIf { it.id == hello.id }?.role ?: Role.NONE
        giveUp()
        val session = Session(link, hello.id, name, called, before).also { session = it }
        usedAt = now()
        radio.stopListening()
        radio.stopSearching()
        link.address?.let { memory.remember(Phone(it, name, known = true)) }
        change { copy(calling = null, peer = name, notice = null) }
        session.heart = scope.launch { beat(session) }
        onLinked()
        if (before == Role.LEADS) invite(again = true)
    }

    /** Compares the clocks and notices when the other phone is gone. */
    private suspend fun beat(session: Session) {
        repeat(6) { session.link.send(Message.Probe(0, quiet = true)); delay(80) }
        // Rounds are counted and not the time, because a phone that slept has not heard anything for a while either.
        var heard = 0L
        var silent = 0
        while (true) {
            if (session.link.heardAt == heard) silent++ else { silent = 0; heard = session.link.heardAt }
            if (silent > PATIENCE) return session.link.close()
            if (state.value.run { sending?.stage == Transfer.Stage.RUNNING || receiving?.stage == Transfer.Stage.RUNNING || question != null } || isOpen) usedAt = now()
            if (now() - usedAt > IDLE) return hangUp()
            if (session.role == Role.FOLLOWS) repeat(4) { session.link.send(Message.Probe(0, quiet = true)); delay(60) }
            else session.link.send(Message.Probe(0, quiet = false))
            delay((if (session.role == Role.FOLLOWS) 3000L else 2000L) / haste)
        }
    }

    fun hangUp() {
        val session = session ?: return giveUp()
        session.isOver = true
        session.link.send(Message.Bye)
        session.link.end()
        over(session)
    }

    private fun closed(link: Link) {
        val session = session?.takeIf { it.link === link } ?: return
        val role = session.role
        over(session)
        if (session.isOver) return
        tell(Notice.What.LOST, session.name)
        lost = Lost(session.id, role)
        change { copy(lost = session.name) }
        listen()
        retry = scope.launch {
            withTimeoutOrNull(RETURN_MS / haste) {
                while (true) {
                    delay(RETRY_MS / haste)
                    // The one that called before does it again, the other one waits.
                    val address = link.address?.takeIf { session.called } ?: continue
                    val pipe = radio.call(address) ?: continue
                    attach(pipe, called = true, Phone(address, session.name))
                    delay(HELLO_MS / haste)
                }
            }
            giveUp()
        }
    }

    /** Does not look for the lost phone any longer. */
    private fun giveUp() {
        if (lost == null) return
        lost = null
        change { copy(lost = null) }
        if (!isOpen) radio.stopListening()
        retry?.cancel()
        retry = null
    }

    private fun over(session: Session) {
        session.heart?.cancel()
        part(session)
        sender?.stop(); sender = null
        dropReceiver()
        this.session = null
        change {
            copy(
                peer = null, inviting = false, together = null, question = null,
                sending = sending?.stopped(), receiving = receiving?.stopped(),
            )
        }
        listen()
    }

    private fun Transfer.stopped() = when (stage) {
        Transfer.Stage.DONE -> this
        Transfer.Stage.ASKING -> null
        else -> copy(stage = Transfer.Stage.STOPPED, bytesPerSecond = null)
    }

    // What the other phone says.

    private fun hear(session: Session, message: Message, at: Long) {
        when (message) {
            is Message.Echo -> {
                session.clock.add(message.sent, message.received, message.answered, at)
                session.early?.let { if (follow(session, it)) session.early = null }
            }
            Message.Bye -> { session.isOver = true; tell(Notice.What.ENDED, session.name); session.link.close(); over(session) }
            is Message.Invite -> {
                val question = Question.Join(message.song, message.number)
                when (session.role) {
                    // Both asked at the same moment. One of the questions is enough.
                    Role.INVITES -> if (me > session.id) { session.role = Role.NONE; change { copy(inviting = false) }; ask(question) }
                    Role.NONE -> if (message.again && session.before == Role.FOLLOWS && ensemble?.isPlaying == false) follow(session, message.number) else ask(question)
                    else -> refuse(question)
                }
            }
            is Message.Reply -> if (session.role == Role.INVITES && message.number == session.invitation) {
                change { copy(inviting = false) }
                if (message.yes) lead(session) else { session.role = Role.NONE; tell(Notice.What.DECLINED) }
            }
            is Message.Program -> if (session.role == Role.FOLLOWS) { session.slots = message.slots; resolve(session) }
            is Message.Tick -> if (session.role == Role.FOLLOWS) { if (message.beat.playing) usedAt = now(); if (!follow(session, message.beat)) session.early = message.beat }
            is Message.Please -> if (session.role == Role.LEADS) ensemble?.obey(message.wish)
            is Message.Report -> if (session.role == Role.LEADS) change { copy(together = together?.copy(phase = message.phase, lateMs = message.lateMs)) }
            Message.Leave -> {
                if (state.value.question is Question.Join) change { copy(question = null) }
                if (session.role == Role.LEADS || session.role == Role.FOLLOWS) tell(Notice.What.LEFT)
                part(session)
            }
            is Message.Ask -> if (session.role == Role.LEADS && message.songs.isNotEmpty()) {
                val question = Question.Wants(message.songs)
                if (state.value.sending?.isActive == true) refuse(question) else ask(question)
            }
            is Message.Offer -> consider(session, message)
            is Message.Accept -> deliver(session, message)
            is Message.Got -> state.value.sending?.takeIf { it.id == message.id && it.stage == Transfer.Stage.RUNNING }?.let { sending ->
                val now = sending.counted(message.ok)
                change { copy(sending = if (now.stage == Transfer.Stage.DONE) now else now.copy(art = wantedFiles.getOrNull(now.finished + now.failed)?.art)) }
            }
            is Message.Stop -> {
                if (receiver?.id == message.id) dropReceiver()
                if (state.value.sending?.id == message.id) sender?.stop()
                (state.value.question as? Question.Songs)?.let { if (it.id == message.id) change { copy(question = null) } }
                change { copy(sending = sending?.let { if (it.id == message.id) it.stopped() else it }, receiving = receiving?.let { if (it.id == message.id) it.stopped() else it }) }
            }
            else -> Unit // the connection deals with it itself
        }
    }

    /** One question at a time. Whoever asks another one meanwhile has to ask again. */
    private fun ask(question: Question) {
        if (state.value.question == null) change { copy(question = question) } else refuse(question)
    }

    private fun refuse(question: Question) {
        val link = session?.link ?: return
        when (question) {
            is Question.Join -> link.send(Message.Reply(question.number, false))
            is Question.Songs -> link.send(Message.Accept(question.id, emptyList(), 0))
            is Question.Wants -> link.send(Message.Offer(0, emptyList()))
        }
    }

    fun answer(yes: Boolean) {
        val question = state.value.question ?: return
        val session = session ?: return
        change { copy(question = null) }
        if (!yes) return refuse(question)
        when (question) {
            is Question.Join -> follow(session, question.number)
            is Question.Songs -> take(session, question.id, question.offered, question.here)
            is Question.Wants -> scope.launch {
                val files = music.files(music.find(question.songs).mapNotNull { it?.toLongOrNull() })
                // The songs may be gone, or something else is on its way by now. The other phone waits for an answer in any case.
                if (files.isEmpty() || state.value.sending?.isActive == true) refuse(question)
                offer(files)
            }
        }
    }

    // Playing together.

    /** Asks the other phone to play what this one plays. */
    fun invite() = invite(again = false)

    private fun invite(again: Boolean) {
        val session = session ?: return
        val ensemble = ensemble ?: return
        if (session.role != Role.NONE) return
        session.role = Role.INVITES
        val number = ++session.invitation
        change { copy(inviting = true, notice = null) }
        scope.launch {
            val song = ensemble.current?.let { cards(listOf(it)).first() }
            // It may have been taken back meanwhile.
            if (session.role == Role.INVITES && session.invitation == number) session.link.send(Message.Invite(number, song, again))
        }
    }

    /** Stops playing together, or takes back the invitation. The connection stays. */
    fun leave() {
        val session = session ?: return
        if (session.role == Role.NONE) return
        session.link.send(Message.Leave)
        part(session)
    }

    private fun part(session: Session) {
        val role = session.role
        session.role = Role.NONE
        session.program?.cancel()
        session.watch?.cancel()
        session.early = null
        session.awaited = emptySet()
        session.link.window = Link.WINDOW
        if (role == Role.LEADS) ensemble?.lead(null)
        if (role == Role.FOLLOWS) ensemble?.leave()
        change { copy(inviting = false, together = null, question = question.takeIf { it !is Question.Wants }) }
    }

    /** Songs may come and go while phones play together, also those that were missing. */
    private fun watch(session: Session) {
        session.watch = scope.launch { music.changes.collect { cards.clear(); if (session.role == Role.FOLLOWS && state.value.together?.missing?.isNotEmpty() == true) resolve(session) } }
    }

    private fun lead(session: Session) {
        session.role = Role.LEADS
        val ensemble = ensemble ?: return leave()
        watch(session)
        session.link.window = Link.SMALL_WINDOW
        change { copy(together = Together(leads = true)) }
        ensemble.lead(object : Ensemble.Audience {
            override fun onProgram(songs: List<Upcoming>) {
                session.program?.cancel()
                session.program = scope.launch {
                    val cards = cards(songs)
                    session.link.send(Message.Program(songs.zip(cards) { song, card -> Slot(song.key, card) }))
                }
            }
            override fun onBeat(beat: Beat) { if (beat.playing) usedAt = now(); session.link.send(Message.Tick(beat)) }
        })
    }

    /** A song that is not in the library can at least be named. */
    private suspend fun cards(songs: List<Upcoming>): List<Card> {
        val unknown = songs.mapNotNull { it.mediaId }.distinct().filter { it !in cards }
        if (unknown.isNotEmpty()) unknown.zip(music.cards(unknown)).toMap(cards)
        return songs.map { cards[it.mediaId] ?: Card("", 0, 0, it.title.orEmpty(), it.artist, it.album, it.durationMs ?: 0) }
    }

    private fun follow(session: Session, invitation: Int) {
        val ensemble = ensemble ?: return refuse(Question.Join(null, invitation))
        session.role = Role.FOLLOWS
        watch(session)
        session.reported = null
        session.slots = emptyList()
        session.link.window = Link.SMALL_WINDOW
        change { copy(together = Together(leads = false)) }
        ensemble.follow(object : Ensemble.Guide {
            override fun onWish(wish: Wish) = session.link.send(Message.Please(wish))
            override fun onProgress(phase: Phase, lateMs: Double?, missing: List<Long>) {
                if (session.role != Role.FOLLOWS) return
                val songs = missing.mapNotNull { key -> session.slots.find { it.key == key }?.song }.distinct()
                change { copy(together = together?.copy(phase = phase, lateMs = lateMs, missing = songs, asked = together.asked && songs.any { it.hash in session.awaited })) }
                if (phase == session.reported && now() - session.reportedAt < REPORT) return
                session.reported = phase
                session.reportedAt = now()
                session.link.send(Message.Report(phase, lateMs))
            }
            override fun onLeft() = leave()
        })
        session.link.send(Message.Reply(invitation, true))
    }

    /** Looks which of the songs are here. */
    private fun resolve(session: Session) {
        session.program?.cancel()
        session.program = scope.launch {
            val slots = session.slots
            val here = music.find(slots.map { it.song })
            if (session.role == Role.FOLLOWS) ensemble?.program(slots.zip(here) { slot, id -> slot.song.run { Upcoming(slot.key, id, title, artist, album, durationMs) } })
        }
    }

    /** Puts a beat into the time of this phone. False if that is not known yet. */
    private fun follow(session: Session, beat: Beat): Boolean {
        val ahead = session.clock.ahead(now()) ?: return false
        ensemble?.beat(beat.copy(at = beat.at - ahead))
        return true
    }

    /** Asks the phone that leads for the songs that are missing here. */
    fun askForMissing() {
        val session = session ?: return
        val songs = state.value.together?.takeIf { !it.leads }?.missing?.filter { it.hash.isNotEmpty() }?.take(Wire.MAX_SLOTS).orEmpty().ifEmpty { return }
        session.awaited = songs.mapTo(HashSet()) { it.hash }
        change { copy(together = together?.copy(asked = true)) }
        session.link.send(Message.Ask(songs))
    }

    // Sending songs.

    /** Puts these songs on the tray, to be sent when there is a phone and the user says so. */
    fun choose(songs: List<Long>) {
        scope.launch {
            val all = music.files(songs)
            chosen = all.take(Wire.MAX_PARCELS)
            if (chosen.isEmpty()) { change { copy(tray = null) }; return@launch tell(Notice.What.NOTHING_TO_SEND) }
            change { copy(tray = Tray(chosen.size, chosen.sumOf { it.parcel.size }, chosen.mapNotNull { it.art }.distinct().take(MOST_ARTS), songs)) }
            if (all.size > chosen.size) tell(Notice.What.TOO_MANY)
        }
    }

    fun clearTray() { chosen = emptyList(); change { copy(tray = null) } }

    fun sendTray() {
        if (session == null || state.value.sending?.isActive == true) return
        offer(chosen)
        clearTray()
    }

    /** Offers again what was not sent to its end. What arrived before is not sent twice. */
    fun sendRest() { if (state.value.sending?.stage == Transfer.Stage.STOPPED) offer(offered) }

    private val Transfer.isActive get() = stage == Transfer.Stage.ASKING || stage == Transfer.Stage.RUNNING

    private fun offer(files: List<Local>) {
        val session = session ?: return
        if (files.isEmpty()) return tell(Notice.What.NOTHING_TO_SEND)
        if (state.value.sending?.isActive == true) return
        val id = Random.nextLong()
        offered = files
        change { copy(sending = Transfer(id, outgoing = true, Transfer.Stage.ASKING, files.map { it.parcel }, art = files.first().art), notice = null) }
        session.link.send(Message.Offer(id, files.map { it.parcel }))
    }

    /** What the other phone wants of the offered files. */
    private fun deliver(session: Session, answer: Message.Accept) {
        val sending = state.value.sending?.takeIf { it.id == answer.id && it.stage == Transfer.Stage.ASKING } ?: return
        val wanted = answer.wanted.distinct().filter { it in offered.indices }
        if (wanted.isEmpty()) {
            change { copy(sending = null) }
            return tell(if (answer.here > 0) Notice.What.ALL_THERE else Notice.What.SONGS_DECLINED)
        }
        wantedFiles = wanted.map { offered[it] }
        change { copy(sending = sending.copy(stage = Transfer.Stage.RUNNING, parcels = wantedFiles.map { it.parcel }, here = answer.here, art = wantedFiles.first().art)) }
        val speed = Pace(now)
        val told = Told()
        val sender = Sender(session.link, answer.id, offered, wanted) { bytes ->
            if (told.again()) scope.launch {
                speed.add(bytes)
                change { copy(sending = this.sending?.at(answer.id, bytes, speed)) }
            }
        }.also { sender = it }
        Thread({ sender.run() }, "nourman-near-send").apply { isDaemon = true }.start()
    }

    private var wantedFiles = emptyList<Local>()
    private fun Transfer.at(id: Long, bytes: Long, speed: Pace) = if (this.id == id && stage == Transfer.Stage.RUNNING) copy(bytes = bytes, bytesPerSecond = speed.bytesPerSecond()) else this

    fun stopSending() {
        val sending = state.value.sending ?: return
        sender?.stop()
        if (sending.isActive) session?.link?.send(Message.Stop(sending.id))
        change { copy(sending = if (sending.isActive) sending.stopped() else null) }
    }

    fun stopReceiving() {
        val receiving = state.value.receiving ?: return
        dropReceiver()
        if (receiving.isActive) session?.link?.send(Message.Stop(receiving.id))
        change { copy(receiving = if (receiving.isActive) receiving.stopped() else null) }
    }

    /** Looks what of an offer is worth asking the user about. */
    private fun consider(session: Session, offer: Message.Offer) {
        if (offer.parcels.isEmpty()) {
            session.awaited = emptySet()
            if (state.value.together?.asked == true) tell(Notice.What.SONGS_DECLINED)
            return change { copy(together = together?.copy(asked = false)) }
        }
        scope.launch {
            val has = music.has(offer.parcels).zip(offer.parcels) { has, parcel -> has || kept[parcel.hash].let { it != null && now() - it < RECENT } }
            if (this@Near.session !== session) return@launch
            val here = has.count { it }
            val new = offer.parcels.withIndex().filter { (i, parcel) -> !has[i] && parcel.size > 0 && music.isMusic(parcel.name) }.associate { it.index to it.value }
            when {
                state.value.receiving?.isActive == true -> session.link.send(Message.Accept(offer.id, emptyList(), 0))
                new.isEmpty() -> session.link.send(Message.Accept(offer.id, emptyList(), here))
                new.values.all { it.hash in session.awaited } -> take(session, offer.id, new, here)
                else -> ask(Question.Songs(offer.id, new, here, withContext(work) { shelf.room() }))
            }
        }
    }

    /** [parcels] have the numbers that the other phone gave them. */
    private fun take(session: Session, id: Long, parcels: Map<Int, Parcel>, here: Int) {
        val speed = Pace(now)
        val told = Told()
        receiver = Receiver(id, parcels, shelf, onBytes = { bytes ->
            if (told.again()) scope.launch {
                speed.add(bytes)
                change { copy(receiving = receiving?.at(id, bytes, speed)) }
            }
        }, onFile = { index, ok ->
            session.link.send(Message.Got(id, index, ok))
            scope.launch {
                if (ok) kept[parcels.getValue(index).hash] = now()
                change { copy(receiving = receiving?.let { if (it.id == id && it.stage == Transfer.Stage.RUNNING) it.counted(ok) else it }) }
            }
        })
        change { copy(receiving = Transfer(id, outgoing = false, Transfer.Stage.RUNNING, parcels.values.toList(), here)) }
        session.link.send(Message.Accept(id, parcels.keys.toList(), here))
    }

    /** It may be writing right now, and nobody should wait for that. */
    private fun dropReceiver() { receiver?.let { scope.launch(work) { it.close() } }; receiver = null }

    private fun Transfer.counted(ok: Boolean): Transfer {
        val now = copy(finished = finished + if (ok) 1 else 0, failed = failed + if (ok) 0 else 1)
        return if (now.finished + now.failed < parcels.size) now else now.copy(stage = Transfer.Stage.DONE, bytes = total, bytesPerSecond = null)
    }

    /** Bytes come many times per second. The screens do not need to know each time. */
    private inner class Told {
        @Volatile private var at = 0L
        fun again(): Boolean { val time = now(); if (time - at < TELL) return false; at = time; return true }
    }

    private companion object {
        const val SECOND = 1_000_000_000L
        const val HELLO_MS = 8000L
        /** So many questions without an answer: the other phone is gone. One is asked every two or three seconds. */
        const val PATIENCE = 4
        const val STALE = 5 * SECOND
        /** How long two phones look for each other after their connection broke off, and how often. */
        const val RETURN_MS = 60_000L
        const val RETRY_MS = 1500L
        /** Nobody used the connection for so long. */
        const val IDLE = 600 * SECOND
        const val REPORT = SECOND
        const val TELL = SECOND / 5
        const val RECENT = 120 * SECOND
        const val MOST_ARTS = 5
    }
}
