// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.ui

import io.github.abdelrahmanmahmoud237.nourman.theme.Moon
import java.time.LocalDate
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeTest {
    @Test fun `the edge of the light is as far as the moon was turned`() {
        for (i in 0..40) {
            val at = i / 20f
            assertEquals("$at", Dial.light(at), Moon.lit(Dial.phase(at)), 0.001f)
            // And back again. A new moon is the same at both ends.
            if (i < 40) assertEquals("$at", at, Dial.of(Dial.phase(at)), 0.002f)
        }
        assertTrue("it grows first", Dial.phase(0.5f) < 0.5f && Dial.phase(1.5f) > 0.5f)
    }

    @Test fun `the moon is the one in the sky`() {
        // Full on March 3 of 2026 at 11:38 and new on March 19 at 1:23, world time.
        assertTrue(Dial.light(Dial.of(Home.sky(LocalDate.of(2026, 3, 3), ZoneOffset.UTC))) > 0.99f)
        assertTrue(Dial.light(Dial.of(Home.sky(LocalDate.of(2026, 3, 18), ZoneOffset.UTC))) < 0.01f)
        assertEquals(0.5f, Dial.light(Dial.of(Home.sky(LocalDate.of(2026, 3, 11), ZoneOffset.UTC))), 0.08f)
    }

    @Test fun `the review is looked at when a year ends and when the next one begins`() {
        assertEquals(2026, inReview(LocalDate.of(2026, 12, 1)))
        assertEquals(2026, inReview(LocalDate.of(2027, 1, 31)))
        assertNull(inReview(LocalDate.of(2026, 11, 30)))
        assertNull(inReview(LocalDate.of(2027, 2, 1)))
    }
}
