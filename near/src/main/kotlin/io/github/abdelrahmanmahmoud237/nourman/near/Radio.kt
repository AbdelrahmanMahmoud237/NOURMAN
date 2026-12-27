// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.near

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothServerSocket
import android.bluetooth.BluetoothSocket
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import java.io.IOException
import java.util.UUID
import kotlin.concurrent.thread
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.suspendCancellableCoroutine

/** A phone that can be called. */
data class Phone(
    val address: String, val name: String?,
    /** It was connected before, by this app or in the settings of the phone. */
    val known: Boolean = false,
    /** How strong its signal is, in dBm. Null if it was not found just now. */
    val signal: Int? = null,
)

/**
 * What another phone calls itself, but short enough that there is room for what is said about it. It cannot turn around the text beside it,
 * and a name in Arabic or Hebrew does not turn around an English sentence.
 */
internal fun briefName(name: String): String {
    val safe = name.replace(Regex("\\s+"), " ").filterNot { it.isISOControl() || it in '\u200E'..'\u200F' || it in '\u202A'..'\u202E' || it in '\u2066'..'\u2069' }.trim()
    val short = if (safe.length <= LONGEST_NAME) safe else safe.take(LONGEST_NAME - 1).let { if (it.last().isHighSurrogate()) it.dropLast(1) else it }.trimEnd() + "…"
    val turns = short.any { Character.getDirectionality(it).let { way -> way == Character.DIRECTIONALITY_RIGHT_TO_LEFT || way == Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC } }
    return if (turns) "\u2068$short\u2069" else short
}

private const val LONGEST_NAME = 28

/** What can be done now. */
data class RadioState(
    val power: Power = Power.NONE,
    val searching: Boolean = false,
    /** Other phones can find this one. */
    val visible: Boolean = false,
    val phones: List<Phone> = emptyList(),
) {
    enum class Power {
        /** This phone has no Bluetooth. */
        NONE,
        /** The user has not allowed it. */
        DENIED, OFF, ON,
    }
}

/** Finds other phones and connects to them. An interface, because tests have only one phone. */
interface Radio {
    val state: StateFlow<RadioState>
    /** What other phones call this one. */
    val name: String
    /** False on phones where searching needs the permission for the location. NOURMAN does not ask for that. */
    val canSearch: Boolean
    /** Permissions to ask for. */
    val permissions: List<String>

    /** Looks whether anything was allowed or switched on, and keeps looking until [close]. */
    fun open()
    fun close()
    fun search()
    fun stopSearching()
    /** Waits for other phones. [onCall] is called on any thread. */
    fun listen(onCall: (Pipe) -> Unit)
    fun stopListening()
    /** Null if the other phone does not answer. */
    suspend fun call(address: String): Pipe?
}

/**
 * Classic Bluetooth, because every phone has it and it needs neither the internet nor the location of the user. The connection is not paired:
 * whatever a phone wants from another one, somebody has to allow there.
 */
@SuppressLint("MissingPermission") // [power] is asked before, and the user can take the permission away at any time, so calls are guarded, too.
class BluetoothRadio(context: Context) : Radio {
    private val app = context.applicationContext
    private val adapter: BluetoothAdapter? by lazy { app.getSystemService(BluetoothManager::class.java)?.adapter }
    private val mutableState = MutableStateFlow(RadioState())
    override val state: StateFlow<RadioState> = mutableState
    private var isOpen = false
    @Volatile private var server: BluetoothServerSocket? = null

    override val canSearch get() = Build.VERSION.SDK_INT >= 31
    override val permissions = if (Build.VERSION.SDK_INT < 31) emptyList()
    else listOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_ADVERTISE)

    override val name: String get() = guarded { adapter?.name }?.takeIf { it.isNotBlank() } ?: Build.MODEL

    private fun power() = when {
        adapter == null -> RadioState.Power.NONE
        permissions.any { app.checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED } -> RadioState.Power.DENIED
        adapter?.isEnabled != true -> RadioState.Power.OFF
        else -> RadioState.Power.ON
    }

    /** The user can take back a permission while something runs. */
    private inline fun <T> guarded(block: () -> T): T? = try { block() } catch (e: SecurityException) { null }

    private val news = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                BluetoothDevice.ACTION_FOUND, BluetoothDevice.ACTION_NAME_CHANGED -> {
                    val device = IntentCompat.getParcelableExtra(intent, BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java) ?: return
                    if (!device.isPhone()) return
                    val signal = intent.getShortExtra(BluetoothDevice.EXTRA_RSSI, Short.MIN_VALUE).takeIf { it != Short.MIN_VALUE }?.toInt()
                    add(Phone(device.address, intent.getStringExtra(BluetoothDevice.EXTRA_NAME) ?: guarded { device.name }, signal = signal))
                }
                BluetoothAdapter.ACTION_DISCOVERY_STARTED -> mutableState.update { it.copy(searching = true) }
                BluetoothAdapter.ACTION_DISCOVERY_FINISHED -> mutableState.update { it.copy(searching = false) }
                else -> look()
            }
        }
    }

    /** Computers and tablets count, too. Headphones, watches and televisions do not. */
    private fun BluetoothDevice.isPhone() =
        guarded { bluetoothClass }?.majorDeviceClass.let { it == BluetoothClass.Device.Major.PHONE || it == BluetoothClass.Device.Major.COMPUTER }

    private fun add(phone: Phone) = mutableState.update { state ->
        val old = state.phones.find { it.address == phone.address }
        val new = phone.copy(name = phone.name?.let(::briefName)?.ifEmpty { null } ?: old?.name, known = phone.known || old?.known == true, signal = phone.signal ?: old?.signal)
        state.copy(phones = if (old == null) state.phones + new else state.phones.map { if (it === old) new else it })
    }

    private fun look() {
        val power = power()
        val visible = power == RadioState.Power.ON && guarded { adapter?.scanMode } == BluetoothAdapter.SCAN_MODE_CONNECTABLE_DISCOVERABLE
        mutableState.update { it.copy(power = power, visible = visible, searching = it.searching && power == RadioState.Power.ON, phones = if (power == RadioState.Power.ON) it.phones else emptyList()) }
        if (power == RadioState.Power.ON) guarded { adapter?.bondedDevices }.orEmpty().filter { it.isPhone() }.forEach { add(Phone(it.address, guarded { it.name }, known = true)) }
    }

    override fun open() {
        if (!isOpen) {
            isOpen = true
            val filter = IntentFilter().apply {
                addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
                addAction(BluetoothAdapter.ACTION_SCAN_MODE_CHANGED)
                addAction(BluetoothAdapter.ACTION_DISCOVERY_STARTED)
                addAction(BluetoothAdapter.ACTION_DISCOVERY_FINISHED)
                addAction(BluetoothDevice.ACTION_FOUND)
                addAction(BluetoothDevice.ACTION_NAME_CHANGED)
            }
            // They come from the Bluetooth app, which is another one than the system itself.
            ContextCompat.registerReceiver(app, news, filter, ContextCompat.RECEIVER_EXPORTED)
        }
        look()
    }

    override fun close() {
        if (!isOpen) return
        isOpen = false
        app.unregisterReceiver(news)
        stopSearching()
        mutableState.update { RadioState(it.power) }
    }

    override fun search() { if (canSearch && power() == RadioState.Power.ON) guarded { adapter?.startDiscovery() } }
    override fun stopSearching() { if (power() == RadioState.Power.ON) guarded { adapter?.cancelDiscovery() } }

    override fun listen(onCall: (Pipe) -> Unit) {
        if (server != null || power() != RadioState.Power.ON) return
        val socket = try { guarded { adapter?.listenUsingInsecureRfcommWithServiceRecord(SERVICE, ID) } } catch (e: IOException) {
            Log.w(TAG, "Cannot wait for calls", e)
            null
        } ?: return
        server = socket
        thread(name = "nourman-near-listen", isDaemon = true) {
            try { while (true) onCall(socket.accept().pipe()) } catch (_: IOException) { } // closed, or Bluetooth was switched off
            if (server === socket) server = null
        }
    }

    override fun stopListening() { server?.let { server = null; quietly { it.close() } } }

    override suspend fun call(address: String): Pipe? = suspendCancellableCoroutine { waiting ->
        var socket: BluetoothSocket? = null
        waiting.invokeOnCancellation { quietly { socket?.close() } }
        thread(name = "nourman-near-call", isDaemon = true) {
            var pipe: Pipe? = null
            // The first attempt often fails at once for no reason that Android would tell.
            for (attempt in 1..2) {
                val begun = System.nanoTime()
                pipe = guarded {
                    adapter?.cancelDiscovery() // it slows down everything else
                    val called = adapter?.getRemoteDevice(address)?.createInsecureRfcommSocketToServiceRecord(ID) ?: return@guarded null
                    socket = called
                    try { called.connect(); called.pipe() } catch (e: IOException) { quietly { called.close() }; null }
                }
                if (pipe != null || !waiting.isActive || System.nanoTime() - begun > QUICK) break
                Thread.sleep(400)
            }
            waiting.resume(pipe) { _, late, _ -> late?.close?.invoke() }
        }
    }

    private fun BluetoothSocket.pipe() = Pipe(inputStream, outputStream, remoteDevice.address) { close() }

    private companion object {
        const val TAG = "nourman"
        const val SERVICE = "NOURMAN"
        /** It says nour ma n- mo on, in ASCII, and the version of this kind of connection. */
        val ID: UUID = UUID.fromString("6e6f7572-6d61-6e2d-6d6f-6f6e00000001")
        const val QUICK = 3_000_000_000L
    }
}
