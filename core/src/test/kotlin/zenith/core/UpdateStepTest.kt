package zenith.core

import kotlin.test.Test
import kotlin.test.assertEquals

class UpdateStepTest {
    private fun step(latest: Long, refused: Long? = null, agoMs: Long = 0, kept: Boolean = false, forced: Boolean = false) =
        UpdateStep.of(latest, installed = 100, refused = refused, refusedAgoMs = agoMs, kept = kept, forced = forced)

    @Test
    fun `a newer version is downloaded once, then installed from its file`() {
        assertEquals(UpdateStep.UP_TO_DATE, step(100, kept = true))
        assertEquals(UpdateStep.DOWNLOAD, step(101))
        assertEquals(UpdateStep.INSTALL, step(101, kept = true))
    }

    @Test
    fun `a refused version waits half a day or to be asked for, without a new download`() {
        assertEquals(UpdateStep.REFUSED, step(101, refused = 101, kept = true))
        assertEquals(UpdateStep.REFUSED, step(101, refused = 101))
        assertEquals(UpdateStep.INSTALL, step(101, refused = 101, kept = true, forced = true))
        assertEquals(UpdateStep.INSTALL, step(101, refused = 101, agoMs = UpdateStep.HOLD_MS, kept = true))
    }

    @Test
    fun `the version after a refused one is offered at once`() {
        assertEquals(UpdateStep.DOWNLOAD, step(102, refused = 101))
    }
}
