@file:OptIn(ExperimentalJsExport::class)

package zenith.web

import zenith.core.*
import kotlin.math.roundToInt

// Zone distances are intentionally coarser. Keep the last ten metres of an approach visible.
private fun distanceText(m: Double): String =
    if (m < 1_000) "${(m / 10).roundToInt() * 10} m" else Weather.oneDecimal(m / 1_000).replace('.', ',') + " km"

private fun speedColor(speed: Int?, limit: Int?): String = when {
    speed == null || limit == null -> "var(--ink)"
    speed > limit -> "#ff3b30"
    speed >= limit - 3 -> "#ff9f0a"
    else -> "var(--ink)"
}

/** The window can update the digits and ring between two road matches. */
@JsExport
fun gauge(speed: Int?, limit: Int?): dynamic = json(
    "speed" to speed, "speedColor" to speedColor(speed, limit),
    "fill" to Gauge.fill(speed, limit), "tick" to Gauge.tick(limit),
)

/** One instance per drive in the dedicated worker. All decisions use the native core. */
@JsExport
class WebDrive(
    private val data: WebData, private val prefs: dynamic, demoText: String?, practice: Boolean,
    startMs: Double, resume: String?, private val emit: (dynamic) -> Unit,
) {
    private val start = startMs.toLong()
    private val pause = resume?.let { TripStats.readPause(it) }
    private val trip = pause?.trip ?: TripStats()
    private val demo = demoText?.let { DemoDrive.scenario(it) }
    private var next = pause?.demoNext ?: 0
    private val origin = start - next * 1000L
    private val network get() = demo?.network ?: data.roads
    private val zones get() = demo?.zones ?: data.pack.zones
    private val demoIndex = demo?.let { RadarIndex(it.radars) }
    private val session = DrivingSession({ network }, demo?.radars ?: data.pack.radars, zones = zones)
    private val announce = AnnouncePrefs(prefs.speeding, prefs.passResult, prefs.zones, prefs.hazards, prefs.patrols, prefs.brake != false)
    private val rain = RainDetector()
    private val map = WebMap()
    private val beeps = DangerBeeps()
    private val park = ParkDetector(start)
    private val gps = GpsLossVoice()
    private val rest = ScreenRest()
    private var last: DriveSnapshot? = null
    private var loweringMusic = false
    private var lastSignal: Long? = null
    private var goodSince: Long? = null
    private var accuracyM: Int? = null
    private var fixLevel = 0
    private var rough: Long? = null
    private var lastWeather = 0L
    private var sky = SkyLook.CLEAR
    private var note: SoundNote? = null
    private var noteAt = 0L
    private var passedAt: Long? = null
    private var passedFlash = false
    private var ignoredAt = 0L
    private var approach: String? = null
    private var distance = 0.0
    private var scene = Cockpit.Scene.STOPPED
    private var lost = false
    private var liveSpeed: Int? = null
    private var danger: ActiveAlert? = null
    private var mapFailed = false

    init {
        session.practice = practice
        session.profile = DriverProfile(prefs.probationary, false, prefs.earlySpeeding, prefs.possibleRadars)
        session.keepIgnores(trip, demo?.radars ?: data.pack.radars)
        demo?.fixes?.take(next)?.forEach { session.process(it.copy(timeMs = origin + it.timeMs)) }
    }

    fun refresh() {
        if (demo == null) {
            session.setRadars(data.pack.radars)
            session.setZones(zones)
            refreshMap()
        }
    }

    // A stationary browser may deliver just one fix before the road file arrives.
    // Refresh the map without processing that fix or announcing its alerts twice.
    fun refreshMap() {
        val s = last ?: return
        try {
            map.follow(s, network, demoIndex ?: data.index, zones, session.profile, s.timeMs)
            mapFailed = false
        } catch (_: Exception) {
            if (!mapFailed) emit(json("type" to "warning", "message" to "La carte est momentanément indisponible."))
            mapFailed = true
        }
    }

    fun remindUpdate(at: Double, late: Boolean, said: Double): Boolean {
        val now = at.toLong()
        val s = last ?: return false
        if (lost || demo != null || session.practice || prefs.voice != true || !UpdateReminder.reminds(late, said.toLong(), now) ||
            !UpdateReminder.calm(now - start, s.speedKmh, Cockpit.alerting(s))) return false
        play(Announcement(AlertTone.CHIME, UpdateReminder.spoken(late), false, null), now)
        return true
    }

    fun weather(text: String, at: Double): String? {
        val w = Weather.parse(text) ?: return null
        lastWeather = at.toLong()
        sky = Sky.of(w)
        if (prefs.autoRain == true) {
            val wet = rain.report(w)
            if (wet != session.profile.raining) {
                session.profile = session.profile.copy(raining = wet)
                play(Announcement(AlertTone.CHIME, RainDetector.spoken(wet), false, SoundNote.rain(wet)), lastWeather)
            }
        }
        return sky.kind.name
    }

    /** A fresh receiver speed changes the danger threshold, never the age of the radar distance. */
    fun live(speed: Int?, at: Double) {
        liveSpeed = speed
        last?.let { updateDanger(it, at.toLong()) }
    }

    fun fix(at: Double, lat: Double, lon: Double, accuracy: Double, speed: Double?, heading: Double?, charging: Boolean) {
        val fix = GpsFix(at.toLong(), LatLon(lat, lon), accuracy, speed, heading)
        accuracyM = accuracy.roundToInt()
        // As on iPhone, the four flight lights follow accuracy, not a satellite count.
        fixLevel = maxOf(fixLevel, when {
            accuracy <= 10 -> 4
            accuracy <= 25 -> 3
            accuracy <= 65 -> 2
            accuracy <= 150 -> 1
            else -> 0
        })
        goodSince = if (accuracy > 15) null else goodSince ?: fix.timeMs
        if (GpsLoss.rough(accuracy, speed != null)) {
            rough = fix.timeMs
            return
        }
        val s = session.process(fix) ?: return
        lastSignal = s.timeMs
        lost = false
        accept(s)
        emit(json("type" to "point", "point" to Gpx.point(fix)))
        if (prefs.autoStop == true && park.onFix(s.timeMs, fix.position, s.speedKmh, s.road?.segment?.roadClass, charging)) {
            emit(json("type" to "stop"))
        }
    }

    /** Called once per second, including when watchPosition stops delivering fixes. */
    fun tick(at: Double) {
        val now = at.toLong()
        if (demo != null) {
            while (next < demo.fixes.size && origin + demo.fixes[next].timeMs <= now) {
                val fix = demo.fixes[next++]
                session.process(fix.copy(timeMs = origin + fix.timeMs))?.let { accept(it) }
            }
            if (now >= origin + demo.fixes.last().timeMs + 3000) emit(json("type" to "stop"))
            return
        }
        val silence = now - (lastSignal ?: start)
        val coast = if (lastSignal != null && silence > 2500) session.coast(now) else null
        if (coast != null) accept(coast)
        val never = lastSignal == null && GpsLoss.never(silence)
        lost = never || (lastSignal != null && GpsLoss.lost(silence, coast != null, liveSpeed ?: last?.speedKmh, rough?.let { now - it }))
        if (lost) {
            goodSince = null
            liveSpeed = null
        }
        if (prefs.sayGps == true) gps.step(lost && !never, false, now, never)?.let {
            play(Announcement(AlertTone.CHIME, it.text, false, SoundNote.of(it)), now)
        }
        // An expired report says nothing about a return to dry weather.
        if (rain.forget(lastWeather, now)) session.profile = session.profile.copy(raining = false)
        if (now - lastWeather >= RainDetector.FORGET_MS) sky = SkyLook.CLEAR
        if (prefs.autoStop == true && park.onSilence(now)) emit(json("type" to "stop"))
    }

    private fun accept(s: DriveSnapshot) {
        val lower = s.lowerMusic && prefs.lowerMusic != false
        if (lower || loweringMusic) {
            emit(json("type" to "roadMusic", "on" to lower, "timeout" to HazardWatch.MUSIC_TIMEOUT_MS.toInt()))
        }
        loweringMusic = lower
        last = s
        trip.add(s.timeMs, s.position, s.speedKmh, s.events.count { it is AlertEvent.Passed })
        s.events.firstNotNullOfOrNull {
            when (it) {
                is AlertEvent.Passed -> it.wouldFlash
                is AlertEvent.SectionEnded -> it.wouldFlash
                else -> null
            }
        }?.let {
            passedAt = s.timeMs
            passedFlash = it
        }
        for (event in s.events) {
            Announcer.plan(event, announce, s.section != null)?.let { play(it, s.timeMs) }
        }
        s.practice?.buzzes?.forEach { emit(json("type" to "buzz", "pulses" to it.pulses)) }
        val radar = s.alerts.firstOrNull()
        if (radar?.radar?.id != approach || (radar != null && radar.distanceM > distance)) {
            approach = radar?.radar?.id
            distance = radar?.distanceM ?: 0.0
        }
        updateDanger(s, s.timeMs)
        scene = Cockpit.scene(s.speedKmh, Cockpit.alerting(s), scene)
        refreshMap()
    }

    private fun updateDanger(s: DriveSnapshot, now: Long) {
        if (session.practice || prefs.dangerBeeps != true) return
        val speed = liveSpeed ?: s.speedKmh
        val nextDanger = s.alerts.firstOrNull { DangerBeeps.tooFast(it.limitKmh, speed, prefs.earlySpeeding) }
        if (nextDanger == null && danger != null) {
            beeps.belowThreshold(now)
            emit(json("type" to "stopBeep"))
        }
        danger = nextDanger
    }

    private fun play(plan: Announcement, now: Long) {
        if (session.practice) return
        if (plan.note != null) {
            note = plan.note
            noteAt = now
        }
        val speed = liveSpeed ?: last?.speedKmh
        emit(json(
            "type" to "say", "cue" to plan.cue.file, "delay" to plan.cue.voiceAfterMs,
            "urgent" to plan.urgent, "text" to plan.text,
            "clips" to plan.text?.takeIf { prefs.voice == true }?.let { Speech.clips(it).toTypedArray() },
            "gain" to SmartSound.gain(SmartSound.beepDb(speed, 0.0)),
            "voiceGain" to SmartSound.gain(SmartSound.voiceDb(speed, 0.0)),
        ))
    }

    fun beep(at: Double) {
        if (session.practice || prefs.dangerBeeps != true || lost) return
        val s = last ?: return
        val a = danger ?: return
        val speed = liveSpeed ?: s.speedKmh
        beeps.next(at.toLong(), s.timeMs, a.distanceM, (speed ?: 0) / 3.6, a.radar.id)?.let {
            emit(json("type" to "beep", "tone" to it.tone.file, "gain" to DangerBeeps.gain(speed, 0.0, it.softDb)))
        }
    }

    fun ignore(id: String?) {
        val s = if (id == null) session.restoreIgnored() else session.ignore(id)
        s?.let {
            if (id != null) ignoredAt = it.timeMs
            accept(it)
        }
    }

    fun touch(at: Double) = rest.touched(at.toLong())
    fun online(active: Boolean) { map.online = active }
    fun frame(at: Double, w: Double, h: Double, landscape: Boolean, small: Boolean, essential: Boolean = false): dynamic =
        if (lost || mapFailed || last == null) null else map.frame(at.toLong(), w, h, landscape, small, essential)

    // The next one-second tick may be too late to retire a pass, an undo or a sound note.
    private fun refreshMs(s: DriveSnapshot?, now: Long): Int? = listOfNotNull(
        passedAt?.plus(Island.PASSED_MS),
        s?.ignored?.let { ignoredAt + Island.IGNORED_MS },
        note?.let { noteAt + SoundNote.SHOWN_MS },
        goodSince?.plus(3_000),
    ).filter { it > now }.minOrNull()?.let { (it - now).toInt() }

    private fun island(s: DriveSnapshot?, now: Long): dynamic {
        val a = s?.alerts?.firstOrNull()
        val ignored = s?.ignored?.takeIf { now - ignoredAt < Island.IGNORED_MS }
        val message = note?.takeIf { now - noteAt < SoundNote.SHOWN_MS }
        val state = Island.state(a != null, a?.overLimit == true, s?.section != null, passedAt?.let { now - it } ?: -1,
            s?.hazard != null, ignored != null, message != null)
        // A note or a camera may take precedence over a section or a hazard. Never mix their details.
        val section = s?.section?.takeIf { state == Island.State.SECTION }
        val hazard = s?.hazard?.takeIf { state == Island.State.HAZARD }
        val title = when (state) {
            Island.State.NONE -> ""
            Island.State.APPROACH, Island.State.SLOW_DOWN -> a!!.radar.type.label
            Island.State.PASSED -> if (passedFlash) "Trop vite au radar" else "Radar passé"
            Island.State.HAZARD -> hazard!!.kind.label
            Island.State.SECTION -> "Tronçon"
            Island.State.IGNORED -> Island.ignoredText(ignored!!.type)
            Island.State.NOTE -> message!!.text
        }
        val detail = when (state) {
            Island.State.APPROACH -> when {
                a!!.ageMs != null -> "signalé il y a ${(a.ageMs / 60_000).coerceAtLeast(1)} min"
                s.road?.segment?.name != null -> "sur ${s.road.segment.name}"
                !a.radar.senseKnown -> "sens non vérifié"
                else -> null
            }
            Island.State.SLOW_DOWN -> Island.overText(s?.speedKmh, a!!.limitKmh)
            Island.State.SECTION -> when {
                section!!.lost -> "Moyenne trop haute : elle finira au-dessus de ${section.limitKmh}"
                section.targetKmh < section.limitKmh -> "Pas plus de ${section.targetKmh} jusqu'au bout"
                else -> "Moyenne bonne : roule jusqu'à ${section.limitKmh}"
            }
            else -> null
        }
        val progress = when {
            a != null -> Island.progress(a.distanceM, distance)
            section != null -> Island.progress(section.remainingM, section.lengthM)
            else -> 0f
        }
        return json("state" to state.name, "title" to title, "detail" to detail, "progress" to progress,
            "limit" to (a?.limitKmh ?: section?.limitKmh), "id" to a?.radar?.id,
            "color" to a?.let { radarColor(it.radar.type) }, "road" to s?.road?.segment?.name,
            "warn" to when (state) {
                Island.State.SLOW_DOWN -> true
                Island.State.NOTE -> message?.warn == true
                Island.State.PASSED -> passedFlash
                Island.State.SECTION -> section!!.lost || section.targetKmh < section.limitKmh
                else -> false
            },
            "distance" to when {
                a != null -> distanceText(a.distanceM)
                section != null -> "encore " + distanceText(section.remainingM)
                hazard != null -> distanceText(hazard.distanceM)
                else -> null
            },
            "average" to section?.averageKmh?.roundToInt())
    }

    fun view(at: Double, charging: Boolean): dynamic {
        val now = at.toLong()
        val s = last.takeUnless { lost }
        val v = if (lost) null else liveSpeed ?: s?.speedKmh
        val limit = s?.limitKmh
        val outage = when {
            !lost -> null
            lastSignal == null -> "GPS introuvable"
            else -> "GPS perdu"
        }
        val chips = buildList {
            if (demo != null) add("Démo · trajet simulé")
            when {
                outage != null -> add(outage)
                s?.estimated == true -> add("Tunnel · position estimée")
                s?.patrol == true -> add("Voiture radar possible")
                s?.zone != null -> add("Zone radar · " + Cockpit.zoneDistance(s.zone.remainingM))
                demo == null && accuracyM == null -> add("Recherche du GPS…")
                demo == null && goodSince == null -> add("GPS faible ±$accuracyM m")
                demo == null && now - (goodSince ?: now) < 3000 -> add("GPS ±$accuracyM m")
            }
            if (demo == null && data.index == null) add("Radars indisponibles")
        }
        val weather = when {
            prefs.weatherFx != true -> SkyLook.CLEAR
            demo != null -> demoSky[((now - origin).coerceAtLeast(0) / 45000 % demoSky.size).toInt()]
            else -> sky
        }
        val alerting = Cockpit.alerting(s)
        val musicFocus = Cockpit.music(s?.speedKmh, prefs.canvasFirst, alerting)
        val stillFocus = if (!alerting && prefs.canvasFirst == true) Cockpit.MUSIC_ON_ROAD else 0f
        val cue = s?.practice?.next
        return json(
            "scene" to (if (lost) Cockpit.scene(null, false, scene) else scene).name,
            "speed" to v, "limit" to limit, "rainLowered" to s?.rainLowered, "snow" to (sky.kind == SkyKind.SNOW),
            "guessed" to (s?.limitSource == LimitSource.AREA || s?.limitSource == LimitSource.INFERRED),
            "speedColor" to speedColor(v, limit), "fill" to Gauge.fill(v, limit), "tick" to Gauge.tick(limit),
            "chips" to chips.toTypedArray(), "island" to island(s, now), "refreshMs" to refreshMs(s, now),
            "lost" to lost, "outage" to outage, "estimated" to s?.estimated,
            "passedAt" to passedAt?.takeIf { now - it in 0 until Island.PASSED_MS }?.toDouble(), "passedFlash" to passedFlash,
            "upcoming" to s?.upcoming?.let { distanceText(it.distanceM) }, "upcomingLimit" to s?.upcoming?.limitKmh,
            "upcomingColor" to s?.upcoming?.let { radarColor(it.radar.type) },
            "roadName" to s?.road?.segment?.name, "lat" to s?.position?.lat, "lon" to s?.position?.lon,
            "limitAhead" to s?.limitAhead?.let { "${it.limitKmh} dans ${distanceText(it.distanceM)}" },
            "practiceCue" to cue?.let { "${it.label} · ${distanceText(it.distanceM)}" },
            "practicePulses" to cue?.buzz?.pulses, "noJunctions" to s?.practice?.noJunctions,
            "musicFocus" to musicFocus, "stillFocus" to stillFocus,
            "weather" to json("kind" to weather.kind.name, "intensity" to Sky.strength(weather, alerting, 0f),
                "withMusic" to Sky.strength(weather, alerting, musicFocus), "withStill" to Sky.strength(weather, alerting, stillFocus)),
            "night" to (s != null && Daylight.isNight(s.position, now)),
            "rest" to rest.update(ScreenRest.worthWatching(s, demo != null), prefs.restScreen == true && !charging, now, demo != null),
            "hasFix" to (s != null), "fixLevel" to fixLevel, "roadsReady" to (network != null),
        )
    }

    fun checkpoint(recording: String) = trip.pause(if (demo != null) "demo" else "hand", recording, next)
    fun summary(): dynamic = trip.summary()?.let { json("headline" to it.headline(), "details" to it.details()) }
}

private val demoSky = listOf(SkyLook(SkyKind.RAIN, .55f), SkyLook(SkyKind.SNOW, .7f),
    SkyLook(SkyKind.STORM, 1f), SkyLook(SkyKind.FOG, .8f))
