package zenith.core

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class VehicleExitTest {
    private val min = 60_000L

    @Test
    fun `an exit while slow ends the drive at once`() {
        assertTrue(VehicleExit().left(0, 4, "residential"))
        assertTrue(VehicleExit().left(0, null, null))
    }

    @Test
    fun `an exit while still rolling ends the drive at the first slow fix`() {
        val exit = VehicleExit()
        assertFalse(exit.left(0, 32, "residential"))
        assertFalse(exit.onFix(5_000, 18, "residential"))
        assertTrue(exit.onFix(9_000, 6, "residential"))
    }

    @Test
    fun `an exit is forgotten after three minutes of driving`() {
        val exit = VehicleExit()
        assertFalse(exit.left(0, 50, "secondary"))
        assertFalse(exit.onFix(2 * min, 45, "secondary"))
        assertFalse(exit.onFix(3 * min + 1_000, 0, "secondary"))
        // Forgotten for good: a red light later is not the end of the drive.
        assertFalse(exit.onFix(3 * min + 2_000, 0, "secondary"))
    }

    @Test
    fun `stopped in a motorway jam is no exit`() {
        for (road in listOf("motorway", "trunk", "motorway_link", "trunk_link")) {
            assertFalse(VehicleExit().left(0, 0, road), road)
        }
        // Nothing is left pending either: the drive goes on once off the motorway.
        val exit = VehicleExit()
        exit.left(0, 0, "motorway")
        assertFalse(exit.onFix(60_000, 0, "residential"))
    }

    @Test
    fun `a pending exit does not end the drive in a jam on the motorway`() {
        val exit = VehicleExit()
        assertFalse(exit.left(0, 30, "primary"))
        assertFalse(exit.onFix(30_000, 0, "motorway"))
        assertTrue(exit.onFix(60_000, 0, "primary"))
    }

    @Test
    fun `no fix without an exit ends a drive`() {
        assertFalse(VehicleExit().onFix(0, 0, "residential"))
    }
}
