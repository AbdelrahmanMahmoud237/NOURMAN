// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.near

import android.app.Application
import android.os.ParcelFileDescriptor
import androidx.test.platform.app.InstrumentationRegistry
import java.util.concurrent.TimeUnit

/** The app of the tests. It is connected through a simulated radio, but everything else is the Android of the device. */
class TestApp : Application(), NearHost {
    internal lateinit var phone: Handset
    override val near get() = phone.near
}

internal val app get() = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as TestApp

/** What the user would allow in a dialog. */
internal fun allow(permission: String) = shell("pm grant ${app.packageName} android.permission.$permission")
internal fun shell(command: String): String =
    ParcelFileDescriptor.AutoCloseInputStream(InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(command)).use { it.readBytes().decodeToString() }

internal fun waitFor(what: String, seconds: Long = 10, ready: () -> Boolean) {
    val until = System.nanoTime() + TimeUnit.SECONDS.toNanos(seconds)
    while (!ready()) { check(System.nanoTime() < until) { "Waited too long for: $what" }; Thread.sleep(30) }
}
