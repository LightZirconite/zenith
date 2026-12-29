package zenith.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ScreenRestTest {
    private fun ScreenRest.update(s: DriveSnapshot?, allowed: Boolean, nowMs: Long, demo: Boolean = false) =
        update(ScreenRest.worthWatching(s, demo), allowed, nowMs, demo)

    private val radar = Radar("r", LatLon(48.0, 2.0), RadarType.FIXED, 80, null)

    private fun moment(speed: Int? = 78, limit: Int? = 80, upcomingM: Double? = null, alert: Boolean = false) = DriveSnapshot(
        timeMs = 0, position = LatLon(48.0, 2.0), speedKmh = speed, gpsAccuracyM = 5.0, headingDeg = 0.0, road = null,
        limitKmh = limit, limitSource = null,
        alerts = if (alert) listOf(ActiveAlert(radar, 400.0, 80, false, null)) else emptyList(),
        section = null, upcoming = upcomingM?.let { UpcomingRadar(radar, it, 80) }, limitAhead = null, ahead = emptyList(), events = emptyList(),
    )

    @Test
    fun `dims after a while without anything, lit again before the alert`() {
        val rest = ScreenRest()
        assertFalse(rest.update(moment(upcomingM = 5_000.0), true, 0))
        assertFalse(rest.update(moment(upcomingM = 4_500.0), true, ScreenRest.QUIET_MS - 1))
        assertTrue(rest.update(moment(upcomingM = 4_000.0), true, ScreenRest.QUIET_MS))
        assertTrue(rest.update(moment(upcomingM = 1_100.0), true, ScreenRest.QUIET_MS + 1_000))
        // Well before the alert itself (about 600 m at this speed).
        assertFalse(rest.update(moment(upcomingM = 990.0), true, ScreenRest.QUIET_MS + 2_000))
        assertFalse(rest.update(moment(alert = true), true, ScreenRest.QUIET_MS + 3_000))
        // Passed: lit for a while still.
        assertFalse(rest.update(moment(), true, 2 * ScreenRest.QUIET_MS))
        assertTrue(rest.update(moment(), true, 2 * ScreenRest.QUIET_MS + 3_000))
    }

    @Test
    fun `earlier on the motorway`() {
        val rest = ScreenRest()
        rest.update(moment(speed = 128, limit = 130), true, 0)
        assertTrue(rest.update(moment(speed = 128, limit = 130, upcomingM = 1_700.0), true, ScreenRest.QUIET_MS))
        assertFalse(rest.update(moment(speed = 128, limit = 130, upcomingM = 1_590.0), true, ScreenRest.QUIET_MS + 1))
        val settings = AlertSettings()
        for (kmh in listOf(50, 90, 130, 160)) {
            val v = kmh / 3.6
            val alertM = (v * (settings.lookaheadS + settings.reactionS) + v * v / (2 * settings.comfortDecelMps2)).coerceIn(settings.minAlertM, settings.maxAlertM)
            assertFalse(ScreenRest().run { update(moment(kmh, null, alertM + 100), true, 0); update(moment(kmh, null, alertM + 100), true, 99_999) }, "$kmh")
        }
    }

    @Test
    fun `never while too fast, without a speed, on charge, nor under the driver's finger`() {
        val rest = ScreenRest()
        fun late(s: DriveSnapshot?, allowed: Boolean = true) = ScreenRest().run { update(s, allowed, 0); update(s, allowed, 999_999) }
        assertTrue(late(moment()))
        assertFalse(late(moment(speed = 81)))
        assertFalse(late(moment(speed = null)))
        assertFalse(late(null))
        assertFalse(late(moment(), allowed = false))
        rest.update(moment(), true, 0)
        assertTrue(rest.update(moment(), true, 40_000))
        rest.touched(41_000)
        assertFalse(rest.resting)
        assertFalse(rest.update(moment(), true, 70_000))
        assertTrue(rest.update(moment(), true, 71_000))
    }

    @Test
    fun `the demo shows it, between two things to watch`() {
        val demo = DemoDrive.load()
        val rest = ScreenRest()
        val snaps = DrivingSession.replay(demo.fixes, DrivingSession(demo.network, demo.radars, zones = demo.zones))
        val states = snaps.map { rest.update(it, true, it.timeMs, demo = true) }
        val dimmed = states.count { it }
        assertTrue(dimmed in 10..90, "$dimmed s of ${snaps.size}")
        assertTrue(snaps.zip(states).none { (s, dim) -> dim && Cockpit.alerting(s) })
        // Without the demo's shorter wait it would hardly be seen.
        assertEquals(false, states.first())
    }
}
