// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.near

import android.os.Build
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Emulators have no other phones around them, and some have no Bluetooth at all. At least nothing may go wrong then. */
@RunWith(AndroidJUnit4::class)
class BluetoothRadioTest {
    private fun main(block: () -> Unit) = InstrumentationRegistry.getInstrumentation().runOnMainSync(block)

    private fun useEverything(radio: BluetoothRadio) {
        main { radio.open(); radio.listen { it.close() }; radio.search() }
        assertNull(runBlocking { withTimeoutOrNull(5000) { radio.call("00:11:22:33:44:55") } })
        assertTrue(radio.name.isNotEmpty())
        main { radio.stopSearching(); radio.stopListening(); radio.close(); radio.close() }
        assertTrue(radio.state.value.phones.isEmpty())
    }

    @Test fun worksWithWhateverThereIs() {
        val radio = BluetoothRadio(app)
        Log.i("nourman", "Before: ${radio.state.value}")
        useEverything(radio)
        // Granting them cannot be taken back without ending the tests, so this comes second.
        for (permission in radio.permissions) allow(permission.removePrefix("android.permission."))
        main(radio::open)
        Log.i("nourman", "Allowed: ${radio.state.value}, called ${radio.name}")
        assertTrue(radio.state.value.power != RadioState.Power.DENIED)
        main(radio::close)
        useEverything(radio)
        assertEquals(Build.VERSION.SDK_INT >= 31, radio.canSearch)
    }

    @Test fun remembersTheLastPhone() = runBlocking {
        val memory = LastPhone(app, CoroutineScope(Dispatchers.Default))
        memory.remember(Phone("AA:BB:CC:DD:EE:FF", "Moon phone", signal = -50))
        waitFor("the phone") { runBlocking { memory.last() } == Phone("AA:BB:CC:DD:EE:FF", "Moon phone", known = true) }
    }
}
