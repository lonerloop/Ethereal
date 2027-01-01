package com.music.etherealv2

import com.music.etherealv2.playback.autoplaySectionStart
import org.junit.Assert.assertEquals
import org.junit.Test

class QueueSectionsTest {

    private fun start(queue: String, currentIndex: Int) =
        autoplaySectionStart(queue.map { it == '~' }, currentIndex)

    @Test
    fun `the section starts where AutoPlay's tracks do`() {
        assertEquals(3, start("...~~~", currentIndex = 0))
    }

    @Test
    fun `a queue with nothing from AutoPlay has the section at its end`() {
        assertEquals(4, start("....", currentIndex = 1))
    }

    @Test
    fun `AutoPlay tracks already played sit above the section, not in it`() {
        // Playing the third of the mix: the two behind it have had their turn.
        assertEquals(5, start("..~~~~", currentIndex = 4))
    }

    @Test
    fun `the section closes the queue once the mix is on its last track`() {
        assertEquals(4, start("..~~", currentIndex = 3))
    }

    @Test
    fun `a track put in by hand mid-mix stays above the section`() {
        // Play next during the mix: the manual track at 3, heading below it.
        assertEquals(4, start("~~~.~~", currentIndex = 2))
    }

    @Test
    fun `an empty queue has nowhere for the section but the top`() {
        assertEquals(0, start("", currentIndex = 0))
        assertEquals(0, start("", currentIndex = -1))
    }
}
