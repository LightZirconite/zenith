package zenith.core

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

data class AlertSettings(
    /** Announce a radar this many seconds before reaching it, plus the comfortable braking distance. */
    val lookaheadS: Double = 20.0,
    val minAlertM: Double = 300.0,
    val maxAlertM: Double = 3_000.0,
    val comfortDecelMps2: Double = 1.5,
    /** Time a driver needs to hear "Ralentis" and start braking: said that much earlier. */
    val reactionS: Double = 1.5,
    /** Half-angle of the cone in front of the car where radars count as ahead. */
    val aheadConeDeg: Double = 35.0,
    /** Max difference between travel heading and the radar's measured direction. */
    val directionToleranceDeg: Double = 50.0,
    /** Early warning ([AlertEngine.earlySpeeding]): from this many km/h above the limit. */
    val earlyToleranceKmh: Int = 3,
    /**
     * A limit is said only once it has held this long: right after a change the road match may
     * still lag behind the sign, and a driver needs a moment to slow down.
     */
    val overspeedGraceMs: Long = 6_000,
    /** Fixes in a row over the threshold before it is said (one fix of GPS noise is not speeding). */
    val overspeedFixes: Int = 2,
    /** Allow for road matching lag near a higher posted limit. */
    val limitAnticipateM: Double = 60.0,
    /** A road matched farther than this from the fix may not be the road driven: its limit is never said. */
    val spokenMatchM: Double = 25.0,
    val mobileMaxAgeMs: Long = Radar.MOBILE_MAX_AGE_MS,
    /** How far ahead the "next radar" is looked up along the road. */
    val upcomingRangeM: Double = 15_000.0,
    /**
     * A radar on a side branch (not on the most probable road) is announced only this close, so an
     * exit ramp radar does not alert the whole motorway, yet still alerts before the turn-off.
     */
    val branchAlertM: Double = 500.0,
    /** Without a matched road, the "next radar" is only guessed this close, in a straight line. */
    val fallbackUpcomingM: Double = 3_000.0,
    /** Length of the road ahead drawn on the map. */
    val aheadDrawnM: Double = 1_500.0,
    /** Next limit change shown this far ahead along the road. */
    val limitAheadM: Double = 2_000.0,
    /** A repeat for the same limit needs this long since the last warning... */
    val overspeedRepeatMs: Long = 30_000,
    /** ...or this long back under the limit. */
    val overspeedResetMs: Long = 10_000,
    /** Extra margin for repeating a warning while the driver is still over the limit. */
    val overspeedRepeatStepKmh: Int = 3,
    /**
     * A radar of the same kind this close to one already announced is the same camera from another
     * source (positions differ a little): tracked, but silent.
     */
    val twinM: Double = 150.0,
    /** A section already under way is picked up only with at least this much of it left. */
    val minResumeM: Double = 300.0,
) {
    fun warnAt(limit: Int, early: Boolean): Int =
        if (early) limit + earlyToleranceKmh else SpeedRules.flashThresholdKmh(limit)
}

enum class OverspeedLevel { NONE, OVER, WARN }

sealed interface AlertEvent {
    val timeMs: Long

    data class Approach(override val timeMs: Long, val radar: Radar, val distanceM: Double, val limitKmh: Int?) : AlertEvent
    data class Brake(override val timeMs: Long, val radar: Radar, val distanceM: Double, val limitKmh: Int) : AlertEvent
    /** [points]: licence points at stake when [wouldFlash], from the retained speed. */
    data class Passed(
        override val timeMs: Long,
        val radar: Radar,
        val speedKmh: Double,
        val limitKmh: Int?,
        val wouldFlash: Boolean,
        val points: Int = 0,
    ) : AlertEvent
    /** [resumed]: the car was already inside (drive started there, road found late); [lengthM] is what is left. */
    data class SectionStarted(
        override val timeMs: Long,
        val radar: Radar,
        val lengthM: Double,
        val limitKmh: Int,
        val resumed: Boolean = false,
    ) : AlertEvent
    data class SectionEnded(override val timeMs: Long, val averageKmh: Double, val limitKmh: Int, val wouldFlash: Boolean) : AlertEvent
    data class Overspeed(override val timeMs: Long, val level: OverspeedLevel, val speedKmh: Int, val limitKmh: Int) : AlertEvent
    data class LimitChanged(override val timeMs: Long, val fromKmh: Int?, val toKmh: Int?) : AlertEvent
    data class ZoneEntered(override val timeMs: Long, val zone: ControlZone, val remainingM: Double) : AlertEvent
    data class ZoneLeft(override val timeMs: Long, val zone: ControlZone) : AlertEvent
    /** A danger of the road ahead ([HazardWatch]), [distanceM] by the road. */
    data class Hazard(override val timeMs: Long, val kind: HazardKind, val distanceM: Double) : AlertEvent
    /** The car is now on a stretch the private radar cars keep driving at this time of the week ([PatrolWatch]). */
    data class PatrolEntered(override val timeMs: Long) : AlertEvent
}

data class ActiveAlert(val radar: Radar, val distanceM: Double, val limitKmh: Int?, val overLimit: Boolean, val ageMs: Long?)

/** Average-speed section under way. [lengthM]: what was tracked (the whole section, or what was left when picked up). */
data class SectionStatus(
    val limitKmh: Int,
    val averageKmh: Double,
    val remainingM: Double,
    val maxSpeedToFinishKmh: Double?,
    val lengthM: Double = remainingM,
) {
    /** Speed to hold until the end: the limit when the average allows it, never above it. */
    val targetKmh: Int get() = minOf(limitKmh, maxSpeedToFinishKmh?.toInt() ?: limitKmh)

    /** The average can no longer end under the limit at any reasonable speed. */
    val lost: Boolean get() = maxSpeedToFinishKmh != null && maxSpeedToFinishKmh < MIN_REASONABLE_KMH

    private companion object {
        const val MIN_REASONABLE_KMH = 30.0
    }
}

/**
 * Closest radar on the road ahead, even before its alert distance. [distanceM] is along the road
 * when [roadName] comes from the horizon, else a straight line (no road matched).
 */
data class UpcomingRadar(val radar: Radar, val distanceM: Double, val limitKmh: Int?, val roadName: String? = null)

data class AlertOutput(
    val events: List<AlertEvent>,
    val active: List<ActiveAlert>,
    val section: SectionStatus?,
    val upcoming: UpcomingRadar? = null,
    val limitAhead: LimitAhead? = null,
    /** Road the driver most likely follows, from the car onwards (for the map). */
    val ahead: List<LatLon> = emptyList(),
    /** The same road as horizon steps (for the dangers of the road); empty without a matched road. */
    val path: List<HorizonStep> = emptyList(),
)

/**
 * Turns the filtered vehicle state into radar, section and overspeed alerts.
 * Radars are only considered when they are ahead, measure the travel direction and are within
 * the speed-dependent alert distance; each one goes approach → (brake) → passed exactly once.
 * With a matched road, "ahead" means reachable by road ([RoadHorizon]); radars off every road, or
 * drives without road data, fall back to a cone in front of the car so no alert is lost.
 * A section end that carries the section length but has no start camera gets a virtual start,
 * placed that far back on the road; a car already inside such a section picks it up.
 */
class AlertEngine(
    private var radars: RadarIndex,
    private val settings: AlertSettings = AlertSettings(),
    /** Turns a nominal limit into the one that applies to the driver (rain, probationary licence). */
    private val effectiveLimit: (Int) -> Int = { it },
) {
    /**
     * Too fast from 3 km/h over the limit, instead of from the speed a radar flashes at once its
     * margin is taken off (56 for 50, 96 for 90, 138 for 130). Can change during a drive.
     */
    @kotlin.concurrent.Volatile
    var earlySpeeding: Boolean = false

    /** Places where a movable radar may stand ([RadarType.possible]): off, they are neither announced nor shown. */
    @kotlin.concurrent.Volatile
    var possibleRadars: Boolean = true

    /** [silent]: same camera as one already announced, from another source. */
    private class Track(
        var radar: Radar,
        var minDistanceM: Double,
        var speedAtMinMps: Double,
        var brakeAnnounced: Boolean = false,
        var silent: Boolean = false,
        /** Limit of the road the radar stands on, for a radar that comes without its own. */
        var roadLimitKmh: Int?,
        var hasRoad: Boolean,
        var estimatedAtMin: Boolean,
    ) {
        /** Still ahead at the last fix. */
        var ahead = true

        /** The camera watches a crossing street. Keep its detection, not a speed warning for our road. */
        var across = false

        /** At its nearest, the car was running along the radar's road (not crossing it, nor on a street behind it). */
        var alongAtMin = true

        /** The car's heading at its nearest: which way it went past the radar. */
        var headingAtMin: Double? = null

        /** Distance last said (or shown when picked up in silence), and the distance driven then. */
        var saidM = 0.0
        var odometerAtSaidM = 0.0

        /** Fixes in a row where the radar was much further than what was said allows. */
        var staleFixes = 0

        /** Last distance by road while it was still ahead, and the speed then; null in straight-line mode. */
        var lastRoadM: Double? = null
        var speedAtLastRoadMps = 0.0

        /** Nearest it has been by road. */
        var minRoadM: Double? = null

        /** A turn just past the camera can change the heading before the closest GPS fix. */
        var reachedOnPath = false

        /** The car is not where it was thought to be ([signalBack]): its distances so far say nothing. */
        fun forgetDistances() {
            minDistanceM = Double.MAX_VALUE
            lastRoadM = null
            minRoadM = null
            reachedOnPath = false
        }
    }

    /**
     * A radar the car went by at [timeMs], heading [headingDeg]. [passed]: seen through to the end
     * (not only driven by after turning off, nor the copy of one just passed). [estimated]: the
     * position was only estimated then (tunnel).
     */
    private class Gone(val radar: Radar, val timeMs: Long, val headingDeg: Double?, val passed: Boolean, val estimated: Boolean) {
        /** A heading reversal inside the same intersection is not a new approach. */
        var cleared = false

        /** Fixes in a row the car has been driving the other way since. */
        var returning = 0
        val turnedBack get() = returning >= RETURN_FIXES

        /** Going past it on [bearingDeg] is going past it the other way, and the car did turn round. */
        fun comesBack(bearingDeg: Double) = turnedBack && headingDeg != null && Geo.headingDiffDeg(bearingDeg, headingDeg) > AGAINST_DEG
    }

    /**
     * A track given up: when, and where the radar was expected by road ([roadM], with the distance
     * driven then, [odometerM]); null [roadM] without a road.
     */
    private class Dropped(val timeMs: Long, val odometerM: Double, val roadM: Double?)

    /** Where radars stand on the road ahead, for one step. Null fields: no matched road. */
    private class Horizon(
        val snapper: RadarSnapper,
        val path: List<HorizonStep>,
        val road: RoadCandidate,
        reachM: Double,
    ) {
        // Most fixes need only the main path. Expand the branches once, when an alert needs them.
        private val search by lazy(LazyThreadSafetyMode.NONE) { RoadHorizon.Search(snapper.network, road, reachM) }
        private val bySegment by lazy(LazyThreadSafetyMode.NONE) { path.associateBy { it.segment.id } }

        /** Snaps of [r]; empty when it stands on no known road. */
        fun snaps(r: Radar) = snapper.snap(r)

        /** Shortest distance by any road, with the snap it reaches. */
        fun roadDistance(snaps: List<RadarOnRoad>, withinM: Double): Pair<Double, RadarOnRoad>? {
            val reachable = search.through(withinM)
            return nearest(snaps) { reachable[it.segment.id to it.forward] }?.takeIf { it.first <= withinM }
        }

        fun pathDistance(snaps: List<RadarOnRoad>): Pair<Double, RadarOnRoad>? = nearest(snaps) {
            bySegment[it.segment.id]?.takeIf { step -> step.forward == it.forward }
        }

        private inline fun nearest(snaps: List<RadarOnRoad>, step: (RadarOnRoad) -> HorizonStep?): Pair<Double, RadarOnRoad>? {
            var best: Pair<Double, RadarOnRoad>? = null
            for (s in snaps) {
                val distance = (step(s)?.startM ?: continue) + s.offsetM
                if (distance >= 0 && (best == null || distance < best.first)) best = distance to s
            }
            return best
        }
    }

    private val tracked = LinkedHashMap<String, Track>()
    /** A second source can put the same camera a little further along the road. */
    private val pendingPasses = mutableListOf<AlertEvent.Passed>()

    /**
     * Radars behind the car, not announced again for a few minutes; unless the car turns round and
     * comes back to them the other way ([comesBack]): a camera that measures both ways is then a
     * new one to announce.
     */
    private val recentlyPassed = HashMap<String, Gone>()
    /**
     * Radars the car drove right by, whatever came of their track (other carriageway, other
     * direction, twin): once behind the car, they are behind it, even when the road ahead loops
     * back to them (U-turn at a roundabout onto the other carriageway of the same road).
     */
    private val drivenBy = HashMap<String, Long>()
    /**
     * Tracks given up (turned off before them, or the road to them grew longer). Picked up again
     * where the drive since then says it should be (the road match hesitated), they are shown, not
     * spoken twice; picked up nearer by far (a side road announced it, the car went the long way
     * and now really comes to it), they are announced again.
     */
    private val dropped = HashMap<String, Dropped>()
    /** Distance driven since the start, meters. */
    private var odometerM = 0.0
    private var section: SectionTracker? = null
    private var sectionEndId: String? = null
    private var sectionLimit = 0
    private var lastState: KinematicState? = null
    private var overspeed = OverspeedLevel.NONE
    private var lastWarnMs: Long? = null
    private var lastWarnLimit: Int? = null
    private var underLimitSinceMs: Long? = null
    private var lastLimit: Int? = null
    private var limitSinceMs = 0L
    private var overFixes = 0
    private var snapper: RadarSnapper? = null

    /** Section ends whose section was started without a start camera, with the time it was. */
    private val sectionsHandled = HashMap<String, Long>()

    /** Radars the driver asked to ignore ([ignore]), until the end of the drive. */
    private val ignored = HashMap<String, Radar>()
    internal var trip: TripStats? = null

    /** Reattach the matching cameras after a pause so their copies stay quiet too. */
    internal fun rememberIgnored(radars: List<Radar>) {
        val ids = trip?.ignoredIds ?: return
        if (ids.isNotEmpty()) for (r in radars) if (r.id in ids) ignored[r.id] = r
    }

    /** Preserve live approaches across a download, but never keep following a removed or relocated camera. */
    internal fun replaceRadars(list: List<Radar>) {
        radars = RadarIndex(list)
        rememberIgnored(list)
        if (tracked.isEmpty()) return
        val wanted = tracked.keys.map { it.removeSuffix(VIRTUAL_START) }.toSet()
        val updates = list.filter { it.id in wanted }.associateBy { it.id }
        val announced = tracked.values.filterNot { it.silent }
        tracked.values.removeAll { track ->
            val r = track.radar
            if (r.id.endsWith(VIRTUAL_START)) {
                val end = updates[r.id.removeSuffix(VIRTUAL_START)]
                end?.type != RadarType.SECTION_END || end.sectionLengthM != r.sectionLengthM
            } else {
                val fresh = updates[r.id]
                if (fresh == null || fresh.type != r.type || Geo.distanceM(fresh.position, r.position) > PASS_MIN_M ||
                    fresh.directionDeg != r.directionDeg || fresh.towardDeg != r.towardDeg || fresh.axisDeg != r.axisDeg
                ) true else {
                    if (fresh.position != r.position) track.forgetDistances()
                    if (fresh.limitKmh != r.limitKmh) track.brakeAnnounced = false
                    track.radar = fresh
                    false
                }
            }
        }
        // A merge may retire the first source but keep its twin. Continue the same alert.
        for (old in announced) if (old.radar.id !in tracked) {
            val twin = tracked.values.firstOrNull { it.silent && sameCamera(it.radar, old.radar) } ?: continue
            twin.silent = false
            twin.brakeAnnounced = old.brakeAnnounced
        }
    }
    /** The section under way, once the driver ignored its end camera: neither shown nor said any more. */
    private var mutedSection: SectionTracker? = null
    internal val sectionMuted: Boolean get() = section != null && section === mutedSection
    /** The section whose start was ignored: its end camera is ignored with it. */
    private var skipped: SkippedSection? = null

    /** An ignored section entered: [endM], the distance driven at its end; [endId], its end camera once met. */
    private class SkippedSection(val startId: String, val endM: Double, val slackM: Double) {
        var endId: String? = null
    }

    /**
     * The driver ignores the radar [id], announced and still ahead: until the end of the drive,
     * nothing more is said or shown of it, nor of its copies from other sources; an average-speed
     * section goes with its camera. Every other radar stays. False when it is no longer followed.
     */
    fun ignore(id: String): Boolean {
        val r = tracked[id]?.radar ?: return false
        ignored[id] = r
        trip?.let { it.ignoredIds = it.ignoredIds + id }
        if (r.type == RadarType.SECTION_END && matchesSection(r)) mutedSection = section
        return true
    }

    /** Takes [ignore] back: the radar, if still ahead, is shown and warned about again. */
    fun restore(id: String) {
        trip?.let { it.ignoredIds = it.ignoredIds - id }
        if (ignored.remove(id)?.type == RadarType.SECTION_END) mutedSection = null
        skipped?.takeIf { it.startId == id }?.let {
            ignored.remove(it.endId)
            it.endId?.let { end -> trip?.let { t -> t.ignoredIds = t.ignoredIds - end } }
            skipped = null
        }
    }

    /** [r], or another source's copy of it, was ignored by the driver. */
    fun ignores(r: Radar): Boolean = r.id in ignored || ignored.values.any { it.sectionEndId == r.id || sameCamera(it, r) } ||
        (r.type == RadarType.SECTION_START && trip?.ignoredIds?.contains(r.id) == true) ||
        (r.type == RadarType.SECTION_END && trip?.ignoredIds?.contains(r.id + VIRTUAL_START) == true)

    /** The end camera [end], [distanceM] away, is the one of a section whose start was ignored. */
    private fun endsSkipped(end: Radar, distanceM: Double): Boolean {
        val s = skipped ?: return false
        if (end.type != RadarType.SECTION_END || s.endId != null || abs(distanceM - (s.endM - odometerM)) > s.slackM) return false
        s.endId = end.id
        ignored[end.id] = end
        trip?.let { it.ignoredIds = it.ignoredIds + end.id }
        return true
    }

    /**
     * One step of the drive. [road] is the matched road in [network]; both null without road data,
     * which keeps the straight-line behaviour. [motion] comes from [MotionGate]: while not moving
     * (stopped at a light, or parked) nothing new is announced and radars already announced are
     * left as they were; parked (phone at home), nothing is shown either, until the car drives again.
     */
    fun step(
        state: KinematicState,
        road: RoadCandidate? = null,
        network: RoadNetwork? = null,
        motion: Motion = Motion.MOVING,
        /** Speed shown to the driver (accurate Doppler); "too fast" is judged on it when known. */
        shownKmh: Int? = null,
        /** No GPS: the position is only estimated along the road (tunnel). */
        estimated: Boolean = false,
        accuracyM: Double? = null,
    ): AlertOutput {
        val events = mutableListOf<AlertEvent>()
        val now = state.timeMs
        val v = state.speedMps
        val speedKmh = shownKmh?.toDouble() ?: (v * 3.6)
        val limit = road?.limitKmh?.let(effectiveLimit)
        // Estimated limits and uncertain matches are shown but never spoken or lent to a radar.
        val sure = road != null && road.segment.limitSource.reliable && road.distanceM <= settings.spokenMatchM
        val roadLimit = limit.takeIf { sure }

        if (limit != lastLimit) {
            if (lastState != null) events += AlertEvent.LimitChanged(now, lastLimit, limit)
            lastLimit = limit
            limitSinceMs = now
            underLimitSinceMs = null
            overFixes = 0
            overspeed = OverspeedLevel.NONE
        }

        // Standing (red light, jam): heading and road match are noise, so nothing moves on until the car does.
        val moving = motion == Motion.MOVING
        tracked.values.removeAll { !eligible(it.radar, now) }
        pendingPasses.removeAll { !eligible(it.radar, now) }
        lastState?.let { previous ->
            // Side-to-side GPS noise can double the apparent distance at city speeds. Integrate
            // filtered speed between regular fixes. Across a gap, also require displacement.
            val seconds = (now - previous.timeMs).coerceAtLeast(0L) / 1000.0
            val travel = (previous.speedMps + v) * 0.5 * seconds
            val step = when {
                !moving -> 0.0
                seconds <= 2.5 -> travel
                else -> minOf(Geo.distanceM(previous.position, state.position), travel * 1.25)
            }
            odometerM += step
            section?.advance(step, now)
        }
        recentlyPassed.entries.removeAll { now - it.value.timeMs > 5 * 60_000 }
        if (moving) state.headingDeg?.let { watchTurnBack(state.position, it) }
        drivenBy.entries.removeAll { now - it.value > 5 * 60_000 }
        dropped.entries.removeAll { now - it.value.timeMs > DROPPED_MS }
        sectionsHandled.entries.removeAll { now - it.value > 30 * 60_000 }

        val heading = state.headingDeg
        val triggerM = (v * settings.lookaheadS + v * v / (2 * settings.comfortDecelMps2))
            .coerceIn(settings.minAlertM, settings.maxAlertM)
        val horizon = horizon(road, network)
        if (moving) for (r in radars.near(state.position, DRIVEN_BY_M)) if (alongside(r, heading, horizon)) {
            drivenBy[r.id] = now
            // A tentative passage can be a short road mismatch. Resume the same approach
            // silently inside the junction, and announce a new one after a real return.
            val gone = recentlyPassed[r.id]
            if (gone?.turnedBack == true) {
                if (!gone.cleared) dropped[r.id] = Dropped(now, odometerM, null)
                recentlyPassed.remove(r.id)
            }
        }

        var upcoming: UpcomingRadar? = null
        val searchM = if (horizon != null) settings.upcomingRangeM else maxOf(triggerM + 200, settings.fallbackUpcomingM)
        // Virtual section starts are queued behind the radars they come from.
        val queue = ArrayDeque(if (moving) radars.near(state.position, searchM) else emptyList())
        while (queue.isNotEmpty()) {
            val r = queue.removeFirst()
            if (!eligible(r, now)) continue
            val gone = recentlyPassed[r.id]
            if (heading == null || gone?.turnedBack == false) continue
            val onRoads = horizon?.snaps(r).orEmpty()
            val snaps = if (gone == null) onRoads else onRoads.filter { gone.comesBack(it.bearingDeg) }
            if (gone != null && if (onRoads.isEmpty()) !gone.comesBack(heading) else snaps.isEmpty()) continue
            val d: Double
            var ownRoad: RadarOnRoad? = null
            if (horizon != null && snaps.isNotEmpty()) {
                val onPath = horizon.pathDistance(snaps)?.takeUnless { turnedRound(state.position, heading, r, it) }
                val quiet = ignores(r) || (onPath != null && endsSkipped(r, onPath.first))
                if (onPath != null && !quiet && (upcoming == null || onPath.first < upcoming.distanceM)) {
                    upcoming = UpcomingRadar(r, onPath.first, radarLimit(r, ownLimit(onPath.second), null), onPath.second.segment.name)
                }
                // Only when the measured direction is known: a section the other way must not show.
                val oneWay = r.senseKnown || snaps.singleOrNull()?.segment?.oneway == true
                if (onPath != null && !quiet && r.type == RadarType.SECTION_END && r.sectionLengthM != null && oneWay) {
                    sectionWithoutStart(r, onPath.first, horizon.path, now, ownLimit(onPath.second), events)?.let(queue::addLast)
                }
                // A road route cannot beat straight-line distance minus both projection errors.
                if (r.id in tracked || Geo.distanceM(state.position, r.position) > triggerM + horizon.road.distanceM + horizon.snapper.farDistanceM) continue
                val byRoad = horizon.roadDistance(snaps, minOf(triggerM, onPath?.first ?: triggerM)) ?: continue
                if (turnedRound(state.position, heading, r, byRoad)) continue
                d = byRoad.first
                ownRoad = (onPath ?: byRoad).second
                // A side branch only counts ahead of the car: behind it, it could only be reached by
                // turning back (roundabout, loop), and its camera measures the other way.
                // Back towards a radar already passed, no doubt is kept: on a roundabout, every exit runs
                // for a moment back to it. Announced once the car is on its way there.
                if (onPath == null && (gone != null || d > settings.branchAlertM || behind(state.position, heading, r.position))) continue
            } else {
                d = Geo.distanceM(state.position, r.position)
                if (!isAhead(state.position, heading, r.position, d)) continue
                if (r.directionDeg != null && Geo.headingDiffDeg(heading, r.directionDeg) > settings.directionToleranceDeg) continue
                // The official "from A to B" is coarse: it only rules out driving the other way.
                if (r.directionDeg == null && r.towardDeg != null && Geo.headingDiffDeg(heading, r.towardDeg) >= AGAINST_DEG) continue
                // Only the camera's line is known: it measures one of its two ways, not a road across it.
                if (!r.senseKnown && r.axisDeg != null &&
                    Geo.headingDiffDeg(heading, r.axisDeg).let { minOf(it, 180 - it) } > settings.directionToleranceDeg
                ) continue
                val quiet = ignores(r) || endsSkipped(r, d)
                if (horizon == null && !quiet && d <= settings.fallbackUpcomingM && (upcoming == null || d < upcoming.distanceM)) {
                    upcoming = UpcomingRadar(r, d, radarLimit(r, null, roadLimit))
                }
            }
            if (r.id !in tracked && d <= triggerM) {
                // A copy of the camera just passed, a little further (sources disagree on its spot):
                // it is behind the car in truth, never "radar dans 150 mètres" right after it.
                val copied = recentlyPassed.values.firstOrNull { it.passed && !it.turnedBack && now - it.timeMs <= JUST_PASSED_MS && sameCamera(it.radar, r) }
                if (copied != null) {
                    recentlyPassed[r.id] = Gone(r, now, copied.headingDeg, passed = false, estimated = copied.estimated)
                    continue
                }
                val twin = tracked.values.any { t -> !t.silent && sameCamera(t.radar, r) }
                val track = Track(r, Geo.distanceM(state.position, r.position), speedKmh / 3.6, silent = twin,
                    roadLimitKmh = ownRoad?.let(::ownLimit), hasRoad = ownRoad != null, estimatedAtMin = estimated)
                track.alongAtMin = alongside(r, heading, horizon)
                track.headingAtMin = heading
                track.saidM = d
                track.odometerAtSaidM = odometerM
                tracked[r.id] = track
                recentlyPassed.remove(r.id)
                val hesitated = dropped[r.id]?.let { x ->
                    val driven = odometerM - x.odometerM
                    if (x.roadM == null) driven < DROPPED_NEAR_M else d <= x.roadM - driven + DROPPED_NEAR_M
                } == true
                if (!twin && !hesitated && !ignores(r)) events += AlertEvent.Approach(now, r, d, limitOf(track, roadLimit))
            }
        }

        val distances = HashMap<String, Double>()
        val iterator = tracked.values.iterator()
        while (moving && iterator.hasNext()) {
            val t = iterator.next()
            val r = t.radar
            val straight = Geo.distanceM(state.position, r.position)
            if (straight < t.minDistanceM) {
                t.minDistanceM = straight
                t.speedAtMinMps = speedKmh / 3.6
                t.estimatedAtMin = estimated
                t.alongAtMin = alongside(r, heading, horizon)
                t.headingAtMin = heading
            }
            val snaps = horizon?.snaps(r).orEmpty()
            // Reachable only by turning round (loop, roundabout behind it): it is behind, not ahead.
            // Not while it comes nearer by road just as the drive since its announcement says: the
            // road driven does lead to it, whichever way it winds.
            val expected = t.saidM - (odometerM - t.odometerAtSaidM)
            val onPath = horizon?.pathDistance(snaps)
            if (onPath != null && onPath.first <= PASS_MIN_M && road != null &&
                road.segment.id == onPath.second.segment.id && road.distanceM <= settings.spokenMatchM
            ) t.reachedOnPath = true
            // A turn is still possible, so the factual approach stays. Until the car makes
            // that turn, a different, transverse road's speed does not apply here.
            t.across = onPath == null && road != null && road.distanceM <= settings.spokenMatchM &&
                !road.segment.name.isNullOrBlank() && heading != null && Geo.headingDiffDeg(heading, road.bearingDeg) <= 25 &&
                snaps.isNotEmpty() && snaps.all { s ->
                    !s.segment.name.isNullOrBlank() && s.segment.name != road.segment.name &&
                        Geo.headingDiffDeg(heading, s.bearingDeg) in 60.0..120.0
                }
            val roadD = if (horizon != null && snaps.isNotEmpty()) {
                val reached = horizon.roadDistance(snaps, onPath?.first ?: Double.POSITIVE_INFINITY)
                    ?.takeUnless { heading != null && turnedRound(state.position, heading, r, it, onCourse = it.first <= expected + STALE_M) }
                if (reached != null) {
                    t.roadLimitKmh = ownLimit((onPath ?: reached).second)
                    t.hasRoad = true
                }
                reached?.first
            } else {
                null
            }
            val ahead = if (horizon != null && snaps.isNotEmpty()) {
                roadD != null
            } else {
                heading != null && isAhead(state.position, heading, r.position, straight)
            }
            t.ahead = ahead
            // At the radar one fix, far by road the next: the car is past it, and what is found now is
            // the way round the block back to it (or to its other carriageway).
            val before = t.lastRoadM
            val jumped = roadD != null && before != null && before < maxOf(REACHED_M, 2.5 * t.speedAtLastRoadMps) && roadD > before + JUMP_M
            if (roadD != null && !jumped) {
                t.lastRoadM = roadD
                t.speedAtLastRoadMps = v
                if (t.minRoadM.let { it == null || roadD < it }) t.minRoadM = roadD
            }
            // Gone by: the road distance was nearly used up when it vanished (two fixes at most), or
            // without road, the radar is now behind. Otherwise the car turned off before it.
            val reached = t.lastRoadM?.let { it < maxOf(REACHED_M, 2.5 * t.speedAtLastRoadMps) }
                ?: (heading == null || behind(state.position, heading, r.position))
            val leaving = (t.minDistanceM < 120 && straight > t.minDistanceM + 25) || (!ahead && straight < 60 && t.minDistanceM < 60)
            if (jumped || (leaving && reached && !ahead)) {
                // A turn was possible, but the car crossed the camera's road without taking it.
                // At a junction the heading can change right on a spot camera. A point within
                // GPS clearance still counts as a passage, never as proof of the measured speed.
                val spot = r.type != RadarType.SECTION_START && r.type != RadarType.SECTION_END
                val close = t.minDistanceM <= PASS_MIN_M ||
                    (t.minDistanceM <= PASSED_NEAR_M && (t.minRoadM ?: Double.MAX_VALUE) <= PASS_MIN_M)
                if ((!spot || !close) && !t.reachedOnPath && !t.alongAtMin && !alongside(r, heading, horizon) && onPath == null) {
                    iterator.remove()
                    dropped[r.id] = drop(t, now)
                    continue
                }
                // A road match can jump to the far side of the camera while the car is still
                // approaching. Keep tracking the nearest speed until the position agrees.
                // Section boundaries, unlike spot cameras, must start and stop the actual clock.
                if (spot) {
                    val margin = (accuracyM ?: 0.0).coerceIn(PASS_MIN_M, PASS_MAX_M)
                    val along = (heading ?: t.headingAtMin)?.let {
                        straight * cos(rad(Geo.headingDiffDeg(it, Geo.bearingDeg(state.position, r.position))))
                    }
                    // Around a bend the bearing can swing back. A growing gap also confirms departure.
                    if ((along == null || along > -margin) && straight - t.minDistanceM < margin) {
                        distances[r.id] = (along ?: 0.0).coerceAtLeast(0.0)
                        continue
                    }
                }
                iterator.remove()
                recentlyPassed[r.id] = Gone(r, now, t.headingAtMin, passed = true, estimated = estimated)
                onPassed(t, now, roadLimit, events)
                continue
            }
            if (!ahead && (straight > 150 || leaving)) {
                // Turned off before reaching it, unless the car drove right by it (a red light at the
                // crossroads, whose road distance vanished a little early): then it is behind, done.
                iterator.remove()
                if (t.minDistanceM < PASSED_NEAR_M && t.alongAtMin) {
                    recentlyPassed[r.id] = Gone(r, now, t.headingAtMin, passed = false, estimated = estimated)
                } else {
                    dropped[r.id] = drop(t, now)
                }
                continue
            }
            // Further and further by road: the car goes another way (it came by a side road, or
            // turned off where the radar stays reachable). Let it go; met again, it is announced anew.
            val minRoad = t.minRoadM
            if (roadD != null && minRoad != null && roadD > minRoad + GROWING_M && roadD > triggerM) {
                iterator.remove()
                dropped[r.id] = drop(t, now)
                continue
            }
            val d = roadD ?: straight
            distances[r.id] = d
            val rl = limitOf(t, roadLimit)
            // Said from a side road that reaches it sooner, and the car went the long way: what was
            // said no longer holds. Really coming to it now, it is said again, with the true distance
            // (a side branch only as near as it would be announced the first time).
            t.staleFixes = if (d > expected + STALE_M) t.staleFixes + 1 else 0
            val quiet = t.silent || ignores(r)
            val near = roadD == null || d <= settings.branchAlertM || onPath != null
            if (!quiet && t.staleFixes >= STALE_FIXES && d <= triggerM && d >= REMIND_MIN_M && near) {
                t.staleFixes = 0
                t.saidM = d
                t.odometerAtSaidM = odometerM
                events += AlertEvent.Approach(now, r, d, rl)
            }
            // "Ralentis" only from the speed the radar flashes at (like the island and the beeps),
            // early enough to hear it and still brake gently down to the limit.
            if (rl != null && !t.across && !t.brakeAnnounced && !quiet && speedKmh >= warnAt(rl)) {
                val vl = rl / 3.6
                val needed = (v * v - vl * vl) / (2 * maxOf(d - 20 - v * settings.reactionS, 1.0))
                if (v > vl && needed > settings.comfortDecelMps2) {
                    t.brakeAnnounced = true
                    events += AlertEvent.Brake(now, r, d, rl)
                }
            }
        }

        // Confirm only once and never while a second position for the same camera is still
        // being followed. Keep the speed measured at the original point.
        if (moving && pendingPasses.isNotEmpty()) {
            pendingPasses.removeAll { pass ->
                when {
                    ignores(pass.radar) -> true
                    tracked.values.any { it.silent && sameCamera(pass.radar, it.radar) } -> false
                    else -> {
                        events += if (pass.timeMs == now) pass else pass.copy(timeMs = now)
                        true
                    }
                }
            }
        }
        anchorSection(distances, now, events)

        val limitAhead = horizon?.let { RoadHorizon.nextLimit(it.path, settings.limitAheadM, effectiveLimit) }
        val spoken = sure && now - limitSinceMs >= settings.overspeedGraceMs
        overspeed(now, speedKmh, limit, spoken, limitAhead, events)

        lastState = state
        val active = tracked.values.filter { motion != Motion.PARKED && !ignores(it.radar) }.map { t ->
            val rl = limitOf(t, roadLimit).takeUnless { t.across }
            ActiveAlert(
                radar = t.radar,
                distanceM = distances[t.radar.id] ?: Geo.distanceM(state.position, t.radar.position),
                limitKmh = rl,
                overLimit = rl != null && speedKmh >= warnAt(rl),
                ageMs = t.radar.reportedAtMs?.let { now - it },
            )
        }.sortedBy { it.distanceM }
        val ahead = horizon?.let { RoadHorizon.polyline(it.path, settings.aheadDrawnM) }.orEmpty()
        return AlertOutput(events, active, sectionStatus(), upcoming, limitAhead, ahead, horizon?.path.orEmpty())
    }

    /** Counts the fixes the car has been driving against the way it went past each radar. */
    private fun watchTurnBack(position: LatLon, heading: Double) {
        for (g in recentlyPassed.values) {
            if (!g.cleared) {
                g.cleared = Geo.distanceM(position, g.radar.position) > DRIVEN_BY_M
                if (g.passed && !g.cleared) continue
            }
            g.returning = if (g.headingDeg != null && Geo.headingDiffDeg(heading, g.headingDeg) > AGAINST_DEG) g.returning + 1 else 0
        }
    }

    /**
     * The GPS is back, and the car is not where the estimate had put it: radars "passed" on the
     * estimate alone may still be ahead, and what was measured to the others no longer holds.
     */
    fun signalBack() {
        pendingPasses.removeAll { recentlyPassed[it.radar.id]?.estimated == true }
        recentlyPassed.values.removeAll { it.estimated }
        tracked.values.forEach { it.forgetDistances() }
        lastState = null
    }

    /** Where a track given up should be found again: what was last said of it, less the drive since (not its nearest by a side road). */
    private fun drop(t: Track, now: Long) =
        if (t.minRoadM != null) Dropped(now, t.odometerAtSaidM, t.saidM) else Dropped(now, odometerM, null)

    private fun horizon(road: RoadCandidate?, network: RoadNetwork?): Horizon? {
        if (road == null || network == null) return null
        val s = snapper?.takeIf { it.network === network } ?: RadarSnapper(network).also { snapper = it }
        return Horizon(
            snapper = s,
            path = RoadHorizon.mostProbablePath(network, road, settings.upcomingRangeM),
            // Constant range: a tracked radar must stay reachable when the car slows down.
            road = road, reachM = settings.maxAlertM + 200,
        )
    }

    /** Speed from which the driver is too fast for [limit]: the radar's flash speed, or 3 km/h over when early. */
    private fun warnAt(limit: Int): Int =
        settings.warnAt(limit, earlySpeeding)

    /**
     * Silent "over" state, spoken warning from [warnAt] on, not repeated while hovering around it.
     * Not [spoken] (limit guessed, unsure road, sign just passed): never past the silent state, so
     * it is said once the limit is sure, if the car is still too fast then.
     */
    private fun overspeed(
        now: Long, speedKmh: Double, limit: Int?, spoken: Boolean, ahead: LimitAhead?, events: MutableList<AlertEvent>,
    ) {
        if (limit == null) return
        val threshold = warnAt(limit)
        val tooFast = speedKmh >= threshold
        if (speedKmh <= limit && spoken) {
            val since = underLimitSinceMs ?: now.also { underLimitSinceMs = it }
            if (now - since >= settings.overspeedResetMs) lastWarnMs = null
        } else underLimitSinceMs = null

        // The radar already says the limit. A simultaneous urgent "Limite X" would cut it off.
        val radarSaid = tooFast && events.any {
            (it is AlertEvent.Approach && it.limitKmh == limit) || (it is AlertEvent.Brake && it.limitKmh == limit)
        }
        val last = lastWarnMs?.takeIf { lastWarnLimit == limit }
        val repeat = last != null
        val trigger = threshold + if (repeat) settings.overspeedRepeatStepKmh else 0
        overFixes = if (speedKmh >= trigger) overFixes + 1 else 0
        // Only extend the sign's usual GPS tolerance for a reminder. A guessed limit or
        // one the driver would still exceed never silences the warning.
        val nearSignM = maxOf(settings.limitAnticipateM, speedKmh / 3.6 * if (repeat) 6 else 2)
        val rising = ahead != null && ahead.reliable && ahead.limitKmh > limit &&
            speedKmh <= ahead.limitKmh && ahead.distanceM <= nearSignM
        val level = when {
            radarSaid || (tooFast && overspeed == OverspeedLevel.WARN) -> OverspeedLevel.WARN
            spoken && !rising && overFixes >= settings.overspeedFixes &&
                (last == null || now - last >= settings.overspeedRepeatMs) -> OverspeedLevel.WARN
            speedKmh >= limit + 1 -> OverspeedLevel.OVER
            else -> OverspeedLevel.NONE
        }
        if (!radarSaid && level > overspeed) events += AlertEvent.Overspeed(now, level, speedKmh.roundToInt(), limit)
        if (radarSaid || (level == OverspeedLevel.WARN && level > overspeed)) {
            lastWarnMs = now
            lastWarnLimit = limit
        }
        overspeed = level
    }

    /**
     * [r] is reached at [byRoad] only by turning round: its road there runs against the car's
     * heading and the road to it is a long detour compared with the straight line (a level
     * crossing's camera for the other direction, joined through the roundabout just after), or it
     * is behind the car after the car drove right by it. A radar merely behind in a straight line
     * stays: a winding road puts radars ahead by road behind the car's heading. [onCourse]: an
     * announced radar still where the drive since then puts it, so no detour at all.
     */
    private fun turnedRound(p: LatLon, heading: Double, r: Radar, byRoad: Pair<Double, RadarOnRoad>, onCourse: Boolean = false): Boolean {
        val straight = Geo.distanceM(p, r.position)
        val against = Geo.headingDiffDeg(heading, byRoad.second.bearingDeg) > AGAINST_DEG
        val detour = byRoad.first > maxOf(DETOUR_FACTOR * straight, straight + DETOUR_SLACK_M)
        return (against && detour && !onCourse) || (r.id in drivenBy && behind(p, heading, r.position))
    }

    /**
     * The car, right next to [r], runs along its road (either way): it is driving by it. On a
     * street that crosses or joins that road, it is not: the radar may still be ahead, round the
     * corner (a street 30 m behind the camera that turns onto its boulevard).
     */
    private fun alongside(r: Radar, heading: Double?, horizon: Horizon?): Boolean {
        val snaps = horizon?.snaps(r).orEmpty()
        if (heading == null || snaps.isEmpty()) return true
        return snaps.any { s -> Geo.headingDiffDeg(heading, s.bearingDeg).let { it <= ALONG_DEG || it >= 180 - ALONG_DEG } }
    }

    /**
     * [b] is [a] seen by another source: same kind of camera (fixed and discriminant alike, as the
     * data merge counts them), close, limits and measured directions that do not disagree. Two
     * measured directions that differ: two cameras (level crossing, crossroads), not one.
     */
    private fun sameCamera(a: Radar, b: Radar): Boolean {
        if (family(a.type) != family(b.type)) return false
        val distance = Geo.distanceM(a.position, b.position)
        if (distance > settings.twinM) return false
        // Two official speed cameras often face opposite ways with no usable heading. One
        // announcement covers the pair. Keep successive lights down the street separate,
        // except when one looks across that line (different arms of the same junction).
        if (a.id != b.id && a.id.startsWith("fr-") && b.id.startsWith("fr-") &&
            (a.type == RadarType.SECTION_END || (a.type == RadarType.RED_LIGHT && distance > 2 * PASSED_NEAR_M &&
                alongLine(a, b) && alongLine(b, a)))
        ) return false
        return (a.sectionEndId == null || b.sectionEndId == null || a.sectionEndId == b.sectionEndId) &&
            (a.limitKmh == null || b.limitKmh == null || a.limitKmh == b.limitKmh) &&
            (a.directionDeg == null || b.directionDeg == null || Geo.headingDiffDeg(a.directionDeg, b.directionDeg) <= TWIN_DIRECTION_DEG)
    }

    private fun alongLine(a: Radar, b: Radar): Boolean {
        val direction = a.directionDeg ?: return true
        val off = Geo.headingDiffDeg(direction, Geo.bearingDeg(a.position, b.position))
        return minOf(off, 180 - off) <= settings.directionToleranceDeg
    }

    private fun family(t: RadarType) = if (t == RadarType.DISCRIMINANT) RadarType.FIXED else t

    private fun behind(p: LatLon, heading: Double, target: LatLon): Boolean =
        Geo.distanceM(p, target) > 15 && Geo.headingDiffDeg(heading, Geo.bearingDeg(p, target)) > 90

    private fun isAhead(p: LatLon, heading: Double, target: LatLon, d: Double): Boolean {
        if (d < 15) return true
        val angle = Geo.headingDiffDeg(heading, Geo.bearingDeg(p, target))
        // Near the radar, accept a wider angle as long as it stays close to the road axis.
        return angle <= settings.aheadConeDeg || (angle < 90 && d * sin(rad(angle)) < 25)
    }

    /**
     * Limit a radar enforces for this driver: its own, else the limit of the road it stands on
     * ([ownRoadLimit]), else the limit of the road driven now ([roadLimit], already the driver's).
     */
    private fun radarLimit(r: Radar, ownRoadLimit: Int?, roadLimit: Int?): Int? =
        if (!r.type.measuresSpeed) null else (r.limitKmh ?: ownRoadLimit)?.let(effectiveLimit) ?: roadLimit

    private fun eligible(r: Radar, now: Long) =
        (!r.type.possible || possibleRadars) && r.currentAt(now, settings.mobileMaxAgeMs)

    /** A known road with no reliable limit cannot inherit an earlier road's speed. */
    private fun limitOf(track: Track, roadLimit: Int?) =
        radarLimit(track.radar, track.roadLimitKmh, roadLimit.takeUnless { track.hasRoad })

    private fun ownLimit(snap: RadarOnRoad): Int? =
        snap.segment.limitKmh(snap.forward).takeIf { snap.segment.limitSource.reliable }

    /**
     * Section end [end] ahead on [path], [distanceM] away, with the section length but no start
     * camera. While the start is ahead, returns it as a virtual radar placed on the road; once the
     * car is inside without having passed it, picks the section up with what is left.
     */
    private fun sectionWithoutStart(
        end: Radar,
        distanceM: Double,
        path: List<HorizonStep>,
        now: Long,
        ownRoadLimit: Int?,
        events: MutableList<AlertEvent>,
    ): Radar? {
        val length = end.sectionLengthM ?: return null
        if (end.id in sectionsHandled) return null
        val startId = end.id + VIRTUAL_START
        val entryM = distanceM - length
        if (entryM > 0) {
            val (position, bearing) = RoadHorizon.pointAt(path, entryM) ?: return null
            return Radar(startId, position, RadarType.SECTION_START, end.limitKmh ?: ownRoadLimit, bearing,
                sectionLengthM = length, sectionEndId = end.id)
        }
        // Its start just reached: passing it begins the section.
        if (startId in tracked || startId in ignored || trip?.ignoredIds?.contains(startId) == true) return null
        val limit = radarLimit(end, ownRoadLimit, null) ?: return null
        if (section == null && distanceM >= settings.minResumeM) {
            section = SectionTracker(distanceM, limit, now)
            sectionEndId = end.id
            sectionLimit = limit
            sectionsHandled[end.id] = now
            events += AlertEvent.SectionStarted(now, end, distanceM, limit, resumed = true)
        }
        return null
    }

    private fun onPassed(t: Track, now: Long, roadLimit: Int?, events: MutableList<AlertEvent>) {
        val r = t.radar
        if (ignores(r)) {
            if (r.type == RadarType.SECTION_START && r.sectionLengthM != null) {
                skipped = if (r.sectionEndId == null) {
                    SkippedSection(r.id, odometerM + r.sectionLengthM, sectionSlackM(r.sectionLengthM))
                } else null
                if (r.id.endsWith(VIRTUAL_START)) sectionsHandled[r.id.removeSuffix(VIRTUAL_START)] = now
            }
            if (r.type == RadarType.SECTION_END && matchesSection(r) && section === mutedSection) endSection(now, events)
            return
        }
        val rl = limitOf(t, roadLimit)
        val speedKmh = t.speedAtMinMps * 3.6
        // Section cameras time the car: they never flash its speed on the spot.
        val spot = r.type != RadarType.SECTION_START && r.type != RadarType.SECTION_END
        val retained = SpeedRules.retainedSpeed(speedKmh, movingRadar = r.type == RadarType.MOBILE_VEHICLE)
        // Nobody knows whether the cabin was there today: no verdict on a radar that is only possible.
        val measured = !t.estimatedAtMin && (t.alongAtMin || t.reachedOnPath)
        val flash = spot && !r.type.possible && measured && rl != null && retained > rl
        val points = if (flash) SpeedRules.pointsLost(retained - rl) else 0
        if (!t.silent) {
            val pass = AlertEvent.Passed(now, r, speedKmh, rl, wouldFlash = flash, points = points)
            if (spot) pendingPasses += pass else events += pass
        }
        when (r.type) {
            RadarType.SECTION_START -> if (r.sectionLengthM != null && rl != null && (!t.silent || section == null)) {
                section = SectionTracker(r.sectionLengthM, rl, now)
                sectionEndId = r.sectionEndId
                sectionLimit = rl
                if (r.id.endsWith(VIRTUAL_START)) sectionsHandled[r.id.removeSuffix(VIRTUAL_START)] = now
                events += AlertEvent.SectionStarted(now, r, r.sectionLengthM, rl)
            }
            RadarType.SECTION_END -> if (matchesSection(r, 0.0)) endSection(now, events)
            else -> Unit
        }
    }

    /**
     * The end camera in sight says where the section ends better than the distance driven (official
     * lengths are rounded, GPS noise adds meters): what is left is the road to it, and the section
     * ends when it is passed, never a little before it. Without it, the section ends by its length.
     */
    private fun anchorSection(distances: Map<String, Double>, now: Long, events: MutableList<AlertEvent>) {
        val s = section ?: return
        val toEnd = tracked.values.filter { it.radar.type == RadarType.SECTION_END && it.ahead }
            .mapNotNull { t -> distances[t.radar.id]?.takeIf { matchesSection(t.radar, it) } }.minOrNull()
        if (toEnd != null) s.anchor(toEnd)
        if (s.remainingM <= 0) endSection(now, events)
    }

    /** Only an unpaired legacy section needs its length to identify the likely end. */
    private fun matchesSection(end: Radar, distanceM: Double? = null): Boolean {
        val s = section ?: return false
        if (sectionEndId != null) return end.id == sectionEndId
        return distanceM == null || abs(distanceM - s.remainingM) <= sectionSlackM(s.lengthM)
    }

    /** How far from where the length puts it an end camera still counts as the section's. */
    private fun sectionSlackM(lengthM: Double) = maxOf(SECTION_END_SLACK_M, SECTION_END_SLACK * lengthM)

    private fun endSection(now: Long, events: MutableList<AlertEvent>) {
        val s = section ?: return
        val avg = s.averageKmh()
        if (s !== mutedSection) events += AlertEvent.SectionEnded(now, avg, sectionLimit, wouldFlash = SpeedRules.retainedSpeed(avg) > sectionLimit)
        section = null
        sectionEndId = null
        mutedSection = null
    }

    private fun sectionStatus(): SectionStatus? = section?.takeIf { it !== mutedSection }?.let {
        SectionStatus(sectionLimit, it.averageKmh(), it.remainingM, it.maxSpeedToFinishKmh(), it.lengthM)
    }

    private companion object {
        /** Id suffix of the start placed on the road for a section end without a start camera. */
        const val VIRTUAL_START = ">start"

        /** A tracked radar whose road distance vanishes under this (or two fixes of travel) was reached. */
        const val REACHED_M = 30.0

        /** Clearance before confirming a spot camera, allowing for GPS and map offsets. */
        const val PASS_MIN_M = 20.0
        const val PASS_MAX_M = 40.0

        /** A road running more than this against the car's heading is the way back. */
        const val AGAINST_DEG = 120.0

        /** Reached by road beyond this many times the straight line (and this many meters more): a detour. */
        const val DETOUR_FACTOR = 2.5
        const val DETOUR_SLACK_M = 150.0

        /** A track given up and found again within this time and distance is not announced again. */
        const val DROPPED_MS = 120_000L
        const val DROPPED_NEAR_M = 150.0

        /** A track left after the car came this close to it, in a straight line, along its road, was driven by. */
        const val PASSED_NEAR_M = 40.0

        /** A tracked radar this much further by road than it has been is not on the way any more. */
        const val GROWING_M = 200.0

        /** Road distance that leaps this much right at the radar: the car is past it. */
        const val JUMP_M = 100.0

        /** An announced radar this much further than the drive since then says: the announcement no longer holds. */
        const val STALE_M = 150.0

        /** ...for this many fixes in a row (one fix matched to the road next door is not the long way). */
        const val STALE_FIXES = 2

        /** Nearer than this, saying it again comes too late to be of use. */
        const val REMIND_MIN_M = 120.0

        /** An end camera counts as the section's when it stands this close to where the length puts it. */
        const val SECTION_END_SLACK_M = 400.0
        const val SECTION_END_SLACK = 0.2

        /** A radar this close to the car was driven by, when the car runs within this angle of its road. */
        const val DRIVEN_BY_M = 40.0
        const val ALONG_DEG = 45.0

        /** The car has turned round once it has driven against its passage for this many fixes (a bend of a roundabout is no return). */
        const val RETURN_FIXES = 2

        /** A radar met this soon after passing a copy of it is that same camera. */
        const val JUST_PASSED_MS = 90_000L

        /** Same camera seen by two sources: their measured directions agree within this. */
        const val TWIN_DIRECTION_DEG = 25.0
    }
}
