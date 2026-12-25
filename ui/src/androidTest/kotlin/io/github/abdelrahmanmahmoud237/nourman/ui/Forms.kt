// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.ui

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import kotlin.math.roundToInt

/** The screens every page has to fit, in dp. */
internal enum class Form(val wide: Int, val high: Int, val text: Float = 1f, val direction: LayoutDirection = LayoutDirection.Ltr) {
    USUAL(360, 640), SMALL(320, 533), LARGE_TEXT(360, 640, 2f), WIDE(640, 360), MIRRORED(360, 640, 1f, LayoutDirection.Rtl)
}

/** Shows [content] as on a screen of another [form], in whatever size that has here. */
@Composable
internal fun Formed(form: Form, content: @Composable () -> Unit) = BoxWithConstraints(Modifier.fillMaxSize()) {
    val density = Density(minOf(constraints.maxWidth / form.wide.toFloat(), constraints.maxHeight / form.high.toFloat()), form.text)
    val window = remember(form, density) {
        object : WindowInfo {
            override val isWindowFocused = true
            override val containerSize = IntSize((form.wide * density.density).roundToInt(), (form.high * density.density).roundToInt())
        }
    }
    CompositionLocalProvider(LocalDensity provides density, LocalWindowInfo provides window, LocalLayoutDirection provides form.direction) {
        Box(Modifier.size(form.wide.dp, form.high.dp).testTag("form")) { content() }
    }
}

/** The density a [form] has on this screen. */
internal fun ComposeTestRule.densityOf(form: Form) = Density(onNodeWithTag("form", true).fetchSemanticsNode().size.width / form.wide.toFloat(), form.text)

/** Keeps a picture of the screen, for people to look at. */
internal fun ComposeTestRule.picture(name: String) = keep(name, onNodeWithTag("form", true).captureToImage().asAndroidBitmap())

/** Keeps a picture. Gradle copies it to build/outputs/connected_android_test_additional_output. */
internal fun keep(name: String, picture: Bitmap) {
    val folder = InstrumentationRegistry.getArguments().getString("additionalTestOutputDir")?.let(::File) ?: InstrumentationRegistry.getInstrumentation().targetContext.getExternalFilesDir("pictures")!!
    folder.mkdirs()
    File(folder, "$name.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
}
