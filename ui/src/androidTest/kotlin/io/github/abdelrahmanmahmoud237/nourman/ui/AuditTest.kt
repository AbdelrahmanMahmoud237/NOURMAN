// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.abdelrahmanmahmoud237.nourman.theme.Text
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** An audit that never finds anything would be worth nothing. */
@RunWith(AndroidJUnit4::class)
class AuditTest {
    @get:Rule val rule = createComposeRule()

    @Test fun findsWhatIsWrong() {
        rule.setContent {
            Row {
                Box(Modifier.size(60.dp).clickable { })
                // Three narrow ones side by side leave no room for larger touch areas.
                for (name in listOf("left", "middle", "right")) Box(Modifier.size(20.dp, 60.dp).clickable { }) { Text(name) }
            }
        }
        val found = assertThrows(AssertionError::class.java) { rule.audit("bad") }.message!!
        assertTrue(found, "nothing to read" in found)
        assertTrue(found, "middle is only" in found)
    }
}
