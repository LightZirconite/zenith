package zenith.core

import kotlin.test.Test
import kotlin.test.assertEquals
import zenith.core.RadarNotice.Step

class RadarNoticeTest {
    @Test
    fun `a radar is told once, then taken away once passed`() {
        val n = RadarNotice()
        assertEquals(Step.NONE, n.update(null, inFront = false))
        assertEquals(Step.POST, n.update("a", inFront = false))
        assertEquals(Step.NONE, n.update("a", inFront = false))
        assertEquals(Step.REMOVE, n.update(null, inFront = false))
        assertEquals(Step.NONE, n.update("a", inFront = false))
    }

    @Test
    fun `the next radar takes the place of the one before`() {
        val n = RadarNotice()
        n.update("a", inFront = false)
        assertEquals(Step.POST, n.update("b", inFront = false))
        assertEquals(Step.REMOVE, n.update("a", inFront = false))
    }

    @Test
    fun `nothing while Zenith is in front, told once it is left`() {
        val n = RadarNotice()
        assertEquals(Step.NONE, n.update("a", inFront = true))
        assertEquals(Step.POST, n.update("a", inFront = false))
        assertEquals(Step.REMOVE, n.update("a", inFront = true))
    }

    @Test
    fun `the words say the road and the limit when they are known`() {
        assertEquals("Devant toi, D906. Limite 80.", RadarNotice.text(80, "D906"))
        assertEquals("Devant toi.", RadarNotice.text(null, " "))
    }
}
