// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.abdelrahmanmahmoud237.nourman.ui

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import io.github.abdelrahmanmahmoud237.nourman.near.NearState
import io.github.abdelrahmanmahmoud237.nourman.near.Phone
import io.github.abdelrahmanmahmoud237.nourman.near.RadioState
import io.github.abdelrahmanmahmoud237.nourman.near.Together
import io.github.abdelrahmanmahmoud237.nourman.near.Transfer
import io.github.abdelrahmanmahmoud237.nourman.player.Phase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NearSkyTest {
    private val phone = Phone("1", "There")
    private val on = NearState(RadioState(RadioState.Power.ON))
    private val linked = on.copy(peer = "There")

    @Test fun eachMomentHasItsStep() {
        assertEquals(Step.NO_RADIO, NearState(RadioState(RadioState.Power.NONE)).step)
        assertEquals(Step.DENIED, NearState(RadioState(RadioState.Power.DENIED)).step)
        assertEquals(Step.OFF, NearState(RadioState(RadioState.Power.OFF)).step)
        assertEquals(Step.IDLE, on.step)
        assertEquals(Step.SEARCHING, on.copy(radio = on.radio.copy(searching = true)).step)
        assertEquals("calling ends the search", Step.CALLING, on.copy(radio = on.radio.copy(searching = true), calling = phone).step)
        assertEquals(Step.LOST, on.copy(lost = "There").step)
        assertEquals("a new call matters more than a lost phone", Step.CALLING, on.copy(lost = "There", calling = phone).step)
        assertEquals("Bluetooth that is off matters more than a lost phone", Step.OFF, NearState(RadioState(RadioState.Power.OFF), lost = "There").step)
        assertEquals(Step.LINKED, linked.step)
        assertEquals(Step.INVITING, linked.copy(inviting = true).step)
        assertEquals(Step.TOGETHER, linked.copy(together = Together(leads = true)).step)
    }

    @Test fun whoseMusicPlaysIsTheSun() {
        assertEquals(Sight.MOON, on.scene(true).own)
        assertFalse(on.scene(true).pair)
        assertEquals("alone it could play for the other one", Sight.SUN, linked.scene(true).own)
        assertEquals("nothing to shine with", Sight.MOON, linked.scene(false).own)
        assertEquals("it fills up with songs", Sight.MOON, linked.copy(receiving = Transfer(1, false, Transfer.Stage.RUNNING, emptyList())).scene(true).own)
        val leads = linked.copy(together = Together(leads = true)).scene(true)
        val follows = linked.copy(together = Together(leads = false)).scene(true)
        assertEquals(Sight.SUN to Sight.DARK, leads.own to leads.other)
        assertEquals("the other side sees it the other way round", Sight.DARK to Sight.SUN, follows.own to follows.other)
    }

    @Test fun anEclipseIsTotalOnlyInStep() {
        fun scene(phase: Phase, lateMs: Double? = null) = linked.copy(together = Together(true, phase, lateMs)).scene(true)
        assertTrue(scene(Phase.IN_STEP, 3.0).total)
        assertEquals(1f, scene(Phase.IN_STEP, 3.0).union, 0f)
        assertEquals("early is as good as late", scene(Phase.IN_STEP, 20.0).union, scene(Phase.IN_STEP, -20.0).union, 0f)
        assertTrue("what can be heard can be seen", scene(Phase.IN_STEP, 25.0).union < 1f)
        for (phase in Phase.entries - Phase.IN_STEP) assertFalse("$phase", scene(phase).total)
        val order = listOf(Phase.AWAY, Phase.MISSING, Phase.JOINING, Phase.PAUSED, Phase.IN_STEP).map { scene(it).union }
        assertEquals("the closer they are, the more is covered", order.sorted(), order)
    }

    @Test fun phonesHaveRoomInTheSky() {
        for (size in listOf(Size(720f, 600f), Size(640f, 533f), Size(500f, 900f), Size(900f, 500f))) for (side in listOf(1f, -1f)) {
            val sky = Meeting(size, side)
            val all = Rect(0f, 0f, size.width, size.height)
            for (near in listOf(0f, 0.5f, 1f)) {
                val places = Meeting.SLOTS.indices.map { sky.slot(it, near) }
                for (place in places) assertTrue("$place is outside of $size", all.contains(place))
                for (i in places.indices) for (j in 0 until i) assertTrue("$i and $j touch each other", (places[i] - places[j]).getDistance() > 48 * sky.unit)
                // The full moon in the middle is this phone.
                for (place in places) assertTrue((place - sky.middle).getDistance() > (44 + 12) * sky.unit)
            }
            assertTrue("this phone is where reading begins", (sky.own(1f, 0f).x - sky.middle.x) * side < 0)
            assertTrue("beside each other they do not touch", (sky.own(1f, 0f) - sky.other(1f, 0f, null)).getDistance() > sky.ownRadius(1f, 0f) + sky.otherRadius(1f, 0f))
            assertEquals("and in a total eclipse they are one", 0f, (sky.own(1f, 1f) - sky.other(1f, 1f, null)).getDistance(), 0.01f)
        }
    }

    @Test fun aStrongSignalIsNear() {
        assertEquals(0f, Meeting.near(null), 0f)
        assertEquals(1f, Meeting.near(-40), 0f)
        assertTrue(Meeting.near(-85) < Meeting.near(-70) && Meeting.near(-70) < Meeting.near(-55))
        assertTrue("a found phone is never quite dark", Meeting.near(-120) > 0f)
    }
}
