package zenith.ios

import zenith.core.ActiveAlert
import zenith.core.AlertEvent
import zenith.core.AlertTone
import zenith.core.AnnouncePrefs
import zenith.core.Announcer
import zenith.core.ControlZone
import zenith.core.DriveSnapshot
import zenith.core.Fluidity
import zenith.core.Island
import zenith.core.OverspeedLevel
import zenith.core.Radar
import zenith.core.SkyLook
import zenith.core.SoundNote

// What Swift reads from a drive: plain classes with simple fields, so the Swift side never deals
// with Kotlin's boxed optionals or sealed types. A missing number is -1 (counts, limits, speeds,
// distances, angles are never negative here); a missing object or text is nil in Swift.

/** A radar. [kind]: the RadarType name ("FIXED", "SECTION_END"…). */
class CoreRadar(
    val radarId: String,
    val lat: Double,
    val lon: Double,
    val kind: String,
    val label: String,
    val limitKmh: Int,
    val directionDeg: Double,
    /** False: nothing says which way it measures (both ways alerted). */
    val senseKnown: Boolean,
    val measuresSpeed: Boolean,
    val mobile: Boolean,
    val reportedAtMs: Long,
) {
    internal companion object {
        fun of(r: Radar) = CoreRadar(
            radarId = r.id,
            lat = r.position.lat,
            lon = r.position.lon,
            kind = r.type.name,
            label = r.type.label,
            limitKmh = r.limitKmh ?: -1,
            directionDeg = r.directionDeg ?: -1.0,
            senseKnown = r.senseKnown,
            measuresSpeed = r.type.measuresSpeed,
            mobile = r.type.mobile,
            reportedAtMs = r.reportedAtMs ?: -1,
        )
    }
}

/** A road around the car, for the small window's map: [points] flat [lat, lon, …], OSM [roadClass]. */
class CoreRoad(val points: List<Double>, val roadClass: String?, val keepInEssential: Boolean = true)

/** A radar being announced; [ageMs] -1 unless a dated mobile report. */
class CoreAlert(val radar: CoreRadar, val distanceM: Double, val limitKmh: Int, val overLimit: Boolean, val ageMs: Long) {
    internal companion object {
        fun of(a: ActiveAlert) = CoreAlert(CoreRadar.of(a.radar), a.distanceM, a.limitKmh ?: -1, a.overLimit, a.ageMs ?: -1)
    }
}

/** The closest radar on the road ahead; [roadName] nil when guessed in a straight line. */
class CoreUpcoming(val radar: CoreRadar, val distanceM: Double, val limitKmh: Int, val roadName: String?)

/** Average-speed section under way. */
class CoreSection(
    val limitKmh: Int,
    val averageKmh: Double,
    val remainingM: Double,
    val lengthM: Double,
    val targetKmh: Int,
    val lost: Boolean,
)

/** A control itinerary: [points] flat [lat, lon, …]; [remainingM] -1 when not being driven. */
class CoreZone(val zoneId: String, val points: List<Double>, val lengthM: Double, val remainingM: Double) {
    internal companion object {
        fun of(z: ControlZone, remainingM: Double = -1.0) =
            CoreZone(z.id, z.points.flatMap { listOf(it.lat, it.lon) }, z.lengthM, remainingM)
    }
}

/** Why a sound was heard, in a few words (SoundNote); [warn]: the driver goes too fast. */
class CoreNote(val text: String, val warn: Boolean) {
    internal companion object {
        fun of(n: SoundNote) = CoreNote(n.text, n.warn)
    }
}

/**
 * One alert event. [kind]: approach, brake, passed, sectionStarted, sectionEnded, overspeed,
 * limitChanged, zoneEntered, zoneLeft, hazard, patrolEntered. [cue]: tone played,
 * nil when nothing is heard; [text]: what the voice says then, nil for none;
 * both as the driver chose (AnnouncePrefs). [urgent]: said first, older queued texts dropped.
 * [level]: overspeed level name (NONE, OVER, WARN). [note]: on screen, nil when the island already says it.
 */
class CoreEvent(
    val kind: String,
    val timeMs: Long,
    val radar: CoreRadar?,
    val distanceM: Double,
    val limitKmh: Int,
    val speedKmh: Double,
    val wouldFlash: Boolean,
    val points: Int,
    val averageKmh: Double,
    val level: String,
    val resumed: Boolean,
    val fromKmh: Int,
    val toKmh: Int,
    val text: String?,
    val cue: CoreTone?,
    val urgent: Boolean,
    val note: CoreNote?,
) {
    internal companion object {
        fun of(e: AlertEvent, prefs: AnnouncePrefs, inSection: Boolean): CoreEvent {
            val plan = runCatching { Announcer.plan(e, prefs, inSection) }.getOrNull()
            fun v(
                kind: String,
                radar: Radar? = null,
                distanceM: Double = -1.0,
                limitKmh: Int? = null,
                speedKmh: Double = -1.0,
                wouldFlash: Boolean = false,
                points: Int = 0,
                averageKmh: Double = -1.0,
                level: OverspeedLevel = OverspeedLevel.NONE,
                resumed: Boolean = false,
                fromKmh: Int? = null,
                toKmh: Int? = null,
            ) = CoreEvent(
                kind, e.timeMs, radar?.let(CoreRadar::of), distanceM, limitKmh ?: -1, speedKmh, wouldFlash, points,
                averageKmh, level.name, resumed, fromKmh ?: -1, toKmh ?: -1, plan?.text, plan?.cue?.let(CoreTone::of), plan?.urgent == true, plan?.note?.let(CoreNote::of),
            )
            return when (e) {
                is AlertEvent.Approach -> v("approach", e.radar, e.distanceM, e.limitKmh)
                is AlertEvent.Brake -> v("brake", e.radar, e.distanceM, e.limitKmh)
                is AlertEvent.Passed -> v("passed", e.radar, limitKmh = e.limitKmh, speedKmh = e.speedKmh, wouldFlash = e.wouldFlash, points = e.points)
                is AlertEvent.SectionStarted -> v("sectionStarted", e.radar, e.lengthM, e.limitKmh, resumed = e.resumed)
                is AlertEvent.SectionEnded -> v("sectionEnded", limitKmh = e.limitKmh, wouldFlash = e.wouldFlash, averageKmh = e.averageKmh)
                is AlertEvent.Overspeed -> v("overspeed", limitKmh = e.limitKmh, speedKmh = e.speedKmh.toDouble(), level = e.level)
                is AlertEvent.LimitChanged -> v("limitChanged", fromKmh = e.fromKmh, toKmh = e.toKmh)
                is AlertEvent.ZoneEntered -> v("zoneEntered", distanceM = e.remainingM)
                is AlertEvent.ZoneLeft -> v("zoneLeft")
                is AlertEvent.Hazard -> v("hazard", distanceM = e.distanceM)
                is AlertEvent.PatrolEntered -> v("patrolEntered")
            }
        }
    }
}

/**
 * Everything the screen needs after one fix. [ahead]: road ahead, flat [lat, lon, …].
 * [limitSource]: LimitSource name (EXPLICIT, IMPLICIT, INFERRED, AREA) or nil.
 */
class CoreSnapshot(
    val timeMs: Long,
    val lat: Double,
    val lon: Double,
    val speedKmh: Int,
    val accuracyM: Double,
    val headingDeg: Double,
    val roadName: String?,
    val roadClass: String?,
    val limitKmh: Int,
    val limitSource: String?,
    val alerts: List<CoreAlert>,
    val section: CoreSection?,
    val upcoming: CoreUpcoming?,
    val limitAheadKmh: Int,
    val limitAheadM: Double,
    val ahead: List<Double>,
    val events: List<CoreEvent>,
    val estimated: Boolean,
    val drivenZone: CoreZone?,
    /** The rain rule lowered limitKmh: a drop on the sign. */
    val rainLowered: Boolean,
    /** Next danger of the road ahead once announced ("Passage à niveau"…), nil if none; [hazardM] -1 then. */
    val hazardLabel: String?,
    val hazardM: Double,
    /** On a stretch the private radar cars keep driving at this time of the week. */
    val patrol: Boolean,
    val lowerMusic: Boolean,
    /** Driving-test practice is on (the fields below are empty otherwise). */
    val practice: Boolean,
    /** Driving-test practice: the next thing ahead ("Priorité à droite"…), nil if none; [practiceM] -1 then. */
    val practiceLabel: String?,
    val practiceM: Double,
    /** The vibration it gave, as its number of pulses (its dots on screen); 0 if none. */
    val practicePulses: Int,
    /** Vibrations to play now, as their number of pulses (1, 2 or 3: see Bridge.buzzStarts). */
    val practiceBuzzes: List<Int>,
    /** The roads loaded have no junctions yet (data made before them): only dangers, radars and speed vibrate. */
    val practiceNoJunctions: Boolean,
    /** « Radar ignoré », while the driver can still take it back (Bridge.restoreIgnored); nil otherwise. */
    val ignored: String?,
) {
    internal companion object {
        fun of(s: DriveSnapshot, prefs: AnnouncePrefs) = CoreSnapshot(
            timeMs = s.timeMs,
            lat = s.position.lat,
            lon = s.position.lon,
            speedKmh = s.speedKmh ?: -1,
            accuracyM = s.gpsAccuracyM ?: -1.0,
            headingDeg = s.headingDeg ?: -1.0,
            roadName = s.road?.segment?.name,
            roadClass = s.road?.segment?.roadClass,
            limitKmh = s.limitKmh ?: -1,
            limitSource = s.limitSource?.name,
            alerts = s.alerts.map(CoreAlert::of),
            section = s.section?.let { CoreSection(it.limitKmh, it.averageKmh, it.remainingM, it.lengthM, it.targetKmh, it.lost) },
            upcoming = s.upcoming?.let { CoreUpcoming(CoreRadar.of(it.radar), it.distanceM, it.limitKmh ?: -1, it.roadName) },
            limitAheadKmh = s.limitAhead?.limitKmh ?: -1,
            limitAheadM = s.limitAhead?.distanceM ?: -1.0,
            ahead = s.ahead.flatMap { listOf(it.lat, it.lon) },
            events = s.events.map { CoreEvent.of(it, prefs, s.section != null) },
            estimated = s.estimated,
            drivenZone = s.zone?.let { CoreZone.of(it.zone, it.remainingM) },
            rainLowered = s.rainLowered,
            hazardLabel = s.hazard?.kind?.label,
            hazardM = s.hazard?.distanceM ?: -1.0,
            patrol = s.patrol,
            lowerMusic = s.lowerMusic,
            practice = s.practice != null,
            practiceLabel = s.practice?.next?.label,
            practiceM = s.practice?.next?.distanceM ?: -1.0,
            practicePulses = s.practice?.next?.buzz?.pulses ?: 0,
            practiceBuzzes = s.practice?.buzzes.orEmpty().map { it.pulses },
            practiceNoJunctions = s.practice?.noJunctions == true,
            ignored = s.ignored?.let { Island.ignoredText(it.type) },
        )
    }
}

/** Weather on screen: [kind] CLEAR, RAIN, SNOW, STORM or FOG; [intensity] 0..1. */
class CoreSky(val kind: String, val intensity: Float) {
    internal companion object {
        fun of(l: SkyLook) = CoreSky(l.kind.name, l.intensity)
    }
}

/** The car arrow at one instant (Glide); [headingDeg] -1 unknown. */
class CoreGlide(val lat: Double, val lon: Double, val headingDeg: Double)

/** An alert sound (AlertTone): its [file] in sounds/tones, its length and when the voice comes in after it. */
data class CoreTone(val file: String, val lengthMs: Int, val voiceAfterMs: Int) {
    internal companion object {
        fun of(t: AlertTone) = CoreTone(t.file, t.lengthMs, t.voiceAfterMs)
    }
}

/** A danger beep to play now (DangerBeeps), [softDb] under its full strength. */
class CoreBeep(val tone: CoreTone, val softDb: Double)

/** One part of a version's notes ("Nouveautés", "Corrections"…) and its lines (ReleaseNotes). */
class CoreNoteSection(val title: String, val items: List<String>)

/** What a level of core Fluidity draws; [number]: its place, starting at 0 for everything. */
class FluidLevel internal constructor(level: Fluidity) {
    val number: Int = level.ordinal
    val mapFrameMs: Double = level.mapFrameMs.toDouble()
    val essential: Boolean = level == Fluidity.ESSENTIAL
    val skyFrameS: Double = level.skyFrameMs / 1_000.0
    val particles: Double = level.particles.toDouble()
    val blur: Boolean = level.blur
    val flight: Boolean = level.flight
    val movingVideo: Boolean = level.movingVideo
    val movingWeather: Boolean = level.movingWeather
    val idleMoves: Boolean = level.idleMoves
    val buildings: Boolean = level.buildings
    val simpleMap: Boolean = level.simpleMap
}

/** One line of the page « Relevé de fluidité » (FluidReport). */
class CoreLine(val title: String, val value: String)

/** The roads of Zenith's own map (RoadSketch): small streets up to [minorM] from the car, larger ones up to [majorM]. */
class CoreSketch(val roads: List<CoreRoad>, val minorM: Double, val majorM: Double)
