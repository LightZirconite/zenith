package zenith.core

/**
 * [earlySpeeding]: too fast from 3 km/h over the limit, instead of from the radar's flash speed.
 * [possibleRadars]: also announce the places where a movable radar may stand ([RadarType.possible]).
 */
data class DriverProfile(
    val probationary: Boolean = false,
    val raining: Boolean = false,
    val earlySpeeding: Boolean = false,
    val possibleRadars: Boolean = true,
)

/** Everything the UI needs after one GPS fix. */
data class DriveSnapshot(
    val timeMs: Long,
    val position: LatLon,
    /** Speed to display; null until the GPS is accurate enough. */
    val speedKmh: Int?,
    val gpsAccuracyM: Double?,
    val headingDeg: Double?,
    val road: RoadCandidate?,
    /** Limit after rain and licence rules; null when unknown. */
    val limitKmh: Int?,
    val limitSource: LimitSource?,
    val alerts: List<ActiveAlert>,
    val section: SectionStatus?,
    val upcoming: UpcomingRadar?,
    /** Next limit change on the road ahead, after rain and licence rules. */
    val limitAhead: LimitAhead?,
    /** Road ahead the driver most likely follows, from the car onwards; empty without road data. */
    val ahead: List<LatLon>,
    val events: List<AlertEvent>,
    /** No GPS (tunnel): position estimated along the road at the last speed. */
    val estimated: Boolean = false,
    /** Control itinerary being driven, if any. */
    val zone: ZoneStatus? = null,
    /** The rain rule lowered [limitKmh] (130 → 110…): the sign shows a raindrop. */
    val rainLowered: Boolean = false,
    /** Next danger of the road ahead, once announced, until passed. */
    val hazard: HazardAhead? = null,
    /** On a stretch the private radar cars keep driving at this time of the week. */
    val patrol: Boolean = false,
    /** Driving-test practice ([DrivingSession.practice]): what comes, and the vibrations to play. */
    val practice: PracticeStatus? = null,
    /** The radar the driver has just ignored ([DrivingSession.ignore]), while it can still be taken back. */
    val ignored: Radar? = null,
)

/**
 * Real-time pipeline: GPS fix → Kalman filter → map matching → alerts and control zones. Pure and
 * deterministic, so a recorded GPX trace replays exactly like a live drive.
 */
class DrivingSession(
    /** Current road network; may change as road tiles load. */
    private val network: () -> RoadNetwork?,
    radars: List<Radar>,
    profile: DriverProfile = DriverProfile(),
    settings: AlertSettings = AlertSettings(),
    zones: List<ControlZone> = emptyList(),
) {
    /** Licence and weather rules; can change during a drive (rain starting). */
    @kotlin.concurrent.Volatile
    var profile: DriverProfile = profile

    /**
     * Driving-test practice ([PracticeWatch]): vibrations instead of words, the limits of a
     * learner (Code de la route R413-5: 110, 100, 80, as a new licence) and "too fast" from 3 km/h
     * over the limit (one threshold everywhere, as with [DriverProfile.earlySpeeding]).
     */
    @kotlin.concurrent.Volatile
    var practice: Boolean = false

    /** The rules the limits follow: the driver's, a learner's in practice. */
    private val rules: DriverProfile
        get() = profile.let { if (practice) it.copy(probationary = true) else it }

    constructor(
        network: RoadNetwork?,
        radars: List<Radar>,
        profile: DriverProfile = DriverProfile(),
        settings: AlertSettings = AlertSettings(),
        zones: List<ControlZone> = emptyList(),
    ) : this({ network }, radars, profile, settings, zones)

    private val filter = KalmanFilter()
    private val stabilizer = SpeedStabilizer()
    private val matcher = MapMatcher(network)
    private val effective: (Int) -> Int = { SpeedRules.effectiveLimit(it, rules.raining, rules.probationary) }
    private val engine = AlertEngine(RadarIndex(radars), settings, effective)
    private val zoneTracker = ZoneTracker(zones)
    private val motion = MotionGate()
    private val hazards = HazardWatch()
    private val patrols = PatrolWatch()
    private val practiceWatch = PracticeWatch()

    /** Bind before processing any fixes. The demo already has its cameras, a live drive loads them later. */
    fun keepIgnores(trip: TripStats, radars: List<Radar> = emptyList()) {
        engine.trip = trip
        engine.rememberIgnored(radars)
    }

    /** Swaps in a newer radar list (e.g. after a pack download) without resetting the drive. */
    fun setRadars(radars: List<Radar>) {
        engine.replaceRadars(radars)
    }

    /** A refresh never repeats the announcement of the zone being driven. */
    fun setZones(zones: List<ControlZone>) {
        zoneTracker.replace(zones)
    }

    /**
     * The driver ignores the radar [id] now alerting, for this drive ([AlertEngine.ignore]). Returns
     * the last snapshot without it, for the screen and the sounds to stop at once; null when the
     * radar is no longer followed. On the thread that calls [process].
     */
    fun ignore(id: String): DriveSnapshot? {
        val before = last ?: return null
        val radar = before.alerts.firstOrNull { it.radar.id == id }?.radar ?: return null
        if (!engine.ignore(id)) return null
        justIgnored = radar
        ignoredAtMs = before.timeMs
        return before.copy(
            alerts = before.alerts.filterNot { engine.ignores(it.radar) },
            upcoming = before.upcoming?.takeUnless { engine.ignores(it.radar) },
            section = before.section?.takeUnless { engine.sectionMuted },
            events = emptyList(),
            practice = before.practice?.copy(buzzes = emptyList()),
            ignored = radar,
        ).also { last = it }
    }

    /** Takes back the last [ignore], while it is offered: the alert is back with the next fix. */
    fun restoreIgnored(): DriveSnapshot? {
        val radar = justIgnored ?: return null
        engine.restore(radar.id)
        justIgnored = null
        return last?.let { it.copy(events = emptyList(), practice = it.practice?.copy(buzzes = emptyList()), ignored = null) }?.also { last = it }
    }

    private var justIgnored: Radar? = null
    private var ignoredAtMs = 0L

    private var last: DriveSnapshot? = null
    private var lastRealFixMs: Long? = null
    private var lastSpeedMps = 0.0

    /** Last time the car was, for real or by the estimate, on a road the tiles say runs in a tunnel. */
    private var lastTunnelMs: Long? = null

    /** Processes one fix; null when the filter rejected it as an outlier. */
    fun process(fix: GpsFix): DriveSnapshot? {
        // A delayed batch must not rewind the drive. A real fix may however supersede a coast estimate.
        if (!fix.usable || lastRealFixMs?.let { fix.timeMs <= it } == true) return null
        last?.takeIf { it.estimated }?.let { guess ->
            // Out of the tunnel, away from the estimate (a jam inside, a slower drive) or long after
            // it stopped: the fix is right, and radars the estimate alone went past may still be ahead.
            val silenceMs = (fix.timeMs - guess.timeMs).coerceAtLeast(0)
            val reach = lastSpeedMps * silenceMs / 1000.0 + maxOf(BACK_M, 2 * (fix.accuracyM ?: 0.0))
            if (silenceMs > BACK_MS || Geo.distanceM(guess.position, fix.position) > reach) {
                filter.restart()
                engine.signalBack()
            }
        }
        val snapshot = step(fix, estimated = false) ?: return null
        lastRealFixMs = fix.timeMs
        lastSpeedMps = fix.speedMps ?: (snapshot.speedKmh ?: 0) / 3.6
        return snapshot
    }

    /**
     * GPS lost (tunnel, trench): keeps the car moving along the road ahead at its last speed, so
     * radars inside still alert. Null when there is nothing to follow, the car was slow, or the
     * signal has been lost for more than [MAX_COAST_MS]; in a tunnel the tiles know, that minute
     * only starts at its end (Mont-Blanc: 11.6 km, 10 to 14 minutes), [MAX_TUNNEL_MS] in all.
     */
    fun coast(nowMs: Long): DriveSnapshot? {
        val prev = last ?: return null
        val lostSince = lastRealFixMs ?: return null
        val since = maxOf(lostSince, lastTunnelMs ?: lostSince)
        if (nowMs - since > MAX_COAST_MS || nowMs - lostSince > MAX_TUNNEL_MS) return null
        if (lastSpeedMps < MIN_COAST_MPS || prev.ahead.size < 2) return null
        val dt = (nowMs - prev.timeMs) / 1000.0
        if (dt <= 0) return null
        val road = Polyline(prev.ahead)
        val d = (lastSpeedMps * dt).coerceAtMost(road.lengthM)
        val fix = GpsFix(nowMs, road.pointAt(d), accuracyM = COAST_ACCURACY_M, speedMps = lastSpeedMps, bearingDeg = road.bearingAt(d))
        return step(fix, estimated = true)
    }

    private fun step(fix: GpsFix, estimated: Boolean): DriveSnapshot? {
        val state = filter.update(fix) ?: return null
        if (state.timeMs - ignoredAtMs >= Island.IGNORED_MS) justIgnored = null
        val net = network()
        val road = matcher.update(state)
        // Much farther than the fix's accuracy, the car is on a road the tiles lack (car park,
        // private lane): the nearest road is not its road, and its limit would be wrong.
        val sure = road != null && road.distanceM <= maxOf(MAX_MATCH_M, (fix.accuracyM ?: 0.0) + 10)
        val roadLimit = road?.limitKmh?.takeIf { sure }
        if (sure && road.segment.tunnel) lastTunnelMs = state.timeMs
        val moving = motion.update(state, fix)
        val shown = stabilizer.update(fix, state.speedMps)
        val practicing = practice
        engine.earlySpeeding = profile.earlySpeeding || practicing
        engine.possibleRadars = profile.possibleRadars
        val out = engine.step(state, road, net, motion = moving, shownKmh = shown, estimated = estimated, accuracyM = fix.accuracyM)
        // A phone at home next to a control itinerary must not enter it either.
        val zone = if (moving == Motion.MOVING) zoneTracker.step(state, road, net) else zoneTracker.idle()
        val (hazard, hazardEvents) = hazards.step(state.timeMs, out.path, moving == Motion.MOVING, state.speedMps * 3.6) { p ->
            // A camera on the other approach or a side street never speaks for this crossing.
            out.active.any { it.radar.type == RadarType.LEVEL_CROSSING && Geo.distanceM(p, it.radar.position) <= HAZARD_RADAR_M }
        }
        val (patrol, patrolEvents) = patrols.step(state.timeMs, state.position, road?.segment?.takeIf { sure }, moving == Motion.MOVING)
        val practiceStatus = if (practicing) {
            practiceWatch.step(state.timeMs, out.path, moving == Motion.MOVING, state.speedMps * 3.6, out.events, net)
        } else {
            null
        }
        return DriveSnapshot(
            timeMs = state.timeMs,
            position = state.position,
            speedKmh = shown,
            gpsAccuracyM = fix.accuracyM,
            headingDeg = state.headingDeg,
            road = road,
            limitKmh = roadLimit?.let(effective),
            limitSource = road?.segment?.limitSource?.takeIf { roadLimit != null },
            alerts = out.active,
            section = out.section,
            upcoming = out.upcoming,
            limitAhead = out.limitAhead,
            ahead = out.ahead,
            events = out.events + zone.events + hazardEvents + patrolEvents,
            estimated = estimated,
            zone = zone.status,
            rainLowered = roadLimit != null && rules.raining && SpeedRules.rainLimit(roadLimit) < roadLimit &&
                (!rules.probationary || SpeedRules.rainLimit(roadLimit) < SpeedRules.probationaryLimit(roadLimit)),
            hazard = hazard,
            patrol = patrol,
            practice = practiceStatus,
            ignored = justIgnored,
        ).also { last = it }
    }

    companion object {
        const val MAX_COAST_MS = 60_000L
        const val MAX_TUNNEL_MS = 15 * 60_000L

        /** The first fix after an estimate, this far from it or this long after its end: the estimate no longer holds. */
        private const val BACK_M = 60.0
        private const val BACK_MS = 5_000L
        private const val MAX_MATCH_M = 30.0
        private const val MIN_COAST_MPS = 3.0
        private const val COAST_ACCURACY_M = 10.0
        /** A level-crossing radar this close speaks for the crossing. */
        private const val HAZARD_RADAR_M = 80.0

        /** Replays a recorded trace and returns every snapshot. */
        fun replay(fixes: List<GpsFix>, session: DrivingSession): List<DriveSnapshot> = fixes.mapNotNull(session::process)
    }
}
