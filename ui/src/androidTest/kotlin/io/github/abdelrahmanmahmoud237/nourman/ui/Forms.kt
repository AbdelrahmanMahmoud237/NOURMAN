// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.ui

import android.graphics.Bitmap
import android.os.Build
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.WindowInsets
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import kotlin.math.roundToInt
import kotlinx.coroutines.awaitCancellation

/** The screens every page has to fit, in dp. */
internal enum class Form(val wide: Int, val high: Int, val text: Float = 1f, val direction: LayoutDirection = LayoutDirection.Ltr) {
    USUAL(360, 640), SMALL(320, 533), LARGE_TEXT(360, 640, 2f), WIDE(640, 360), MIRRORED(360, 640, 1f, LayoutDirection.Rtl)
}

/**
 * What Android covers of such a screen: the bar at the top, its three keys, which a turned phone has at the side, and the [keyboard].
 * Before Android 11 apps are not told about a keyboard. What is covered more than by the keys of the real device, [real], counts as one.
 */
private fun Form.covered(density: Density, keyboard: Boolean, real: Int) = with(density) {
    val isWide = this@covered == Form.WIDE
    val keys = 48.dp.roundToPx()
    val typing = if (keyboard) (if (isWide) 180.dp else 290.dp).roundToPx() else 0
    val below = if (isWide) 0 else keys
    WindowInsetsCompat.Builder()
        .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, 24.dp.roundToPx(), 0, 0))
        .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, if (isWide) keys else 0, if (Build.VERSION.SDK_INT >= 30) below else maxOf(typing, minOf(below, real))))
        .setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, typing))
        .build()
}

/**
 * Shows [content] as on a screen of another [form], in whatever size that has here. The bars of Android have the size they have on such a
 * screen, too: those of the small device the tests run on would cover half of it.
 */
@Composable
internal fun Formed(form: Form, keyboard: Boolean = false, content: @Composable () -> Unit) = BoxWithConstraints(Modifier.fillMaxSize()) {
    val density = Density(minOf(constraints.maxWidth / form.wide.toFloat(), constraints.maxHeight / form.high.toFloat()), form.text)
    val window = remember(form, density) {
        object : WindowInfo {
            override val isWindowFocused = true
            override val containerSize = IntSize((form.wide * density.density).roundToInt(), (form.high * density.density).roundToInt())
        }
    }
    val view = LocalView.current
    val covered = remember(form, density, keyboard) {
        form.covered(density, keyboard, ViewCompat.getRootWindowInsets(view)?.getInsetsIgnoringVisibility(WindowInsetsCompat.Type.navigationBars())?.bottom ?: 0)
    }
    DeviceConfigurationOverride(DeviceConfigurationOverride.WindowInsets(covered)) {
        // Before Android 11 it takes some frames until a page hears of other bars. Tests of Compose do not wait for that, but densityOf does.
        val known = WindowInsets.systemBars.union(WindowInsets.ime)
        val told = covered.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
        val knows = known.getLeft(density, form.direction) == told.left && known.getRight(density, form.direction) == told.right && known.getTop(density) == told.top && known.getBottom(density) == told.bottom
        CompositionLocalProvider(LocalDensity provides density, LocalWindowInfo provides window, LocalLayoutDirection provides form.direction) {
            Box(Modifier.size(form.wide.dp, form.high.dp).testTag(if (knows) "form" else "changing")) { content() }
        }
    }
}

/** The keyboard of the device comes and goes in its own time, and moves what a test is about to tap. So it stays away. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun Keyless(content: @Composable () -> Unit) = InterceptPlatformTextInput({ _, _ -> awaitCancellation() }, content)

/** The density a [form] has on this screen, once the page has changed to it. */
internal fun ComposeTestRule.densityOf(form: Form): Density {
    waitUntil("the page knows what covers it", 5_000) {
        // Before Android 11 the news waits until something is drawn, and a page at rest draws nothing.
        (onAllNodes(isRoot()).fetchSemanticsNodes().first().root as ViewRootForTest).view.postInvalidate()
        onAllNodesWithTag("form", true).fetchSemanticsNodes().size == 1
    }
    return Density(onNodeWithTag("form", true).fetchSemanticsNode().size.width / form.wide.toFloat(), form.text)
}

/** Keeps a picture of the screen, for people to look at. */
internal fun ComposeTestRule.picture(name: String) {
    val form = onNodeWithTag("form", true)
    // Compose waits two seconds for the next frame, which is too short for a device that has a lot to do.
    val picture = try { form.captureToImage() } catch (_: ComposeTimeoutException) { form.captureToImage() }
    keep(name, picture.asAndroidBitmap())
}

/** Keeps a picture. Gradle copies it to build/outputs/connected_android_test_additional_output. */
internal fun keep(name: String, picture: Bitmap) {
    val folder = InstrumentationRegistry.getArguments().getString("additionalTestOutputDir")?.let(::File) ?: InstrumentationRegistry.getInstrumentation().targetContext.getExternalFilesDir("pictures")!!
    folder.mkdirs()
    File(folder, "$name.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
}
