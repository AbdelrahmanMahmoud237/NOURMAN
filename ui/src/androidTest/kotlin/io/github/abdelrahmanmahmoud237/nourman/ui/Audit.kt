// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.ui

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue

/** Everything on screen that can be tapped must say what it is and be large enough for a finger. */
internal fun ComposeTestRule.audit(screen: String, density: Density = this.density) {
    waitForIdle()
    // 48 dp is the rule. On the narrowest phones a row of many buttons may go down to 44, which is what WCAG asks for.
    val least = with(density) { 44.dp.toPx() } - 1
    val problems = ArrayList<String>()
    var controls = 0
    fun name(node: SemanticsNode): String = (node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() + node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text })
        .firstOrNull { it.isNotBlank() } ?: node.config.getOrNull(SemanticsProperties.EditableText)?.text.orEmpty().ifBlank { node.children.firstNotNullOfOrNull { child -> name(child).ifBlank { null } }.orEmpty() }
    fun look(node: SemanticsNode) {
        // Lists prepare entries that are about to come. They are not on the screen yet, and a screen reader does not see them either.
        if (!node.layoutInfo.isPlaced) return
        if (node.config.contains(SemanticsActions.OnClick)) {
            controls++
            val label = name(node)
            if (label.isBlank()) problems += "nothing to read at ${node.boundsInRoot}"
            // The real size. Compose extends the touch area of small ones, but it does so over their neighbors, too.
            if (node.size.width < least || node.size.height < least) problems += "$label is only ${node.size}"
        }
        node.children.forEach(::look)
    }
    onAllNodes(isRoot()).fetchSemanticsNodes().forEach(::look)
    assertTrue("$screen has no controls", controls > 0)
    assertEquals(screen, emptyList<String>(), problems)
}
