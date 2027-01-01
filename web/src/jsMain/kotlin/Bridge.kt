@file:OptIn(ExperimentalJsExport::class)

package zenith.web

import zenith.core.*
import kotlin.math.roundToInt

// Only plain numbers, strings and structured-cloneable objects cross the worker boundary.
// Epoch milliseconds stay Long inside core, Number in JavaScript.
@JsExport
class WebTheme {
    private val clock = ThemeClock()

    fun locate(at: Double, lat: Double, lon: Double) = clock.locate(at.toLong(), lat, lon)
    fun dark(now: Double, hour: Int, summer: Boolean): Boolean = clock.dark(now.toLong(), hour, summer)
}

internal fun json(vararg entries: Pair<String, Any?>): dynamic {
    val result = js("({})")
    for ((name, value) in entries) result[name] = value
    return result
}

@JsExport
fun layout(width: Float, height: Float, scene: String, pip: Boolean = false): dynamic {
    val wide = width > height
    val home = if (wide) HomeLayout.across(width, height) else HomeLayout.upright(width, height)
    val state = Cockpit.Scene.valueOf(scene)
    val panel = width - 112
    val pause = Cockpit.suspendWidth(wide, state.fullActions)
    val bar = minOf(560f, width - 40f) - pause - 8f - (if (pip) 52f else 0f)
    return json(
        "logo" to home.logo, "title" to home.title, "column" to home.column,
        "margin" to home.margin, "bar" to home.bar, "low" to home.low,
        "ring" to state.ring, "ringAcross" to state.ringAcross(panel, height - 16),
        "roomAcross" to state.roomAcross, "mapRoomAcross" to Cockpit.mapRoomAcross(panel, height - 16),
        "fullActions" to state.fullActions, "player" to state.player.name,
        "dashboardInset" to Cockpit.dashboardInset(height), "dockTile" to Cockpit.dockTile(height),
        "suspendWidth" to pause, "shortcutWidth" to Cockpit.shortcutWidth(bar),
    )
}

@JsExport
fun buzz(pulses: Int, strength: Int): Array<Int> =
    BuzzPattern.timingsMs(Buzz.entries.first { it.pulses == pulses }, BuzzStrength.entries[strength])
        .drop(1).map { it.toInt() }.toTypedArray()

@JsExport
fun flightTiming(): dynamic = json(
    "hold" to FlightAudio.HOLD_MS, "dive" to FlightAudio.DIVE_MS, "landing" to FlightAudio.LANDING,
    "impact" to FlightAudio.JUMP_IMPACT_MS, "recede" to FlightAudio.RECEDE_MS, "home" to FlightAudio.HOMECOMING_MS,
    "rate" to FlightAudio.RATE,
)

@JsExport
fun audioOptions(): dynamic = json(
    "sample" to Speech.clips(Speech.SAMPLE).toTypedArray(), "gap" to Speech.GAP_MS,
    "small" to Loudness.buttonGain(100, 100, false), "big" to Loudness.buttonGain(100, 100, true),
    "settle" to Moves.SETTLE_MS.toInt(), "tick" to DangerBeeps.TICK_MS.toInt(),
)

@JsExport
fun canvasServices(id: String): Array<String> = CanvasService.entries.map { it.url(id) }.toTypedArray()

@JsExport
fun canvasVideo(service: Int, id: String, status: Int, body: String): String? =
    when (val answer = CanvasService.entries[service].parse(HttpAnswer(status, body), id)) {
        is CanvasAnswer.Video -> answer.url
        CanvasAnswer.None -> ""
        else -> null
    }

@JsExport
class WebMusic {
    private val gate = MusicGate()
    fun visible(playing: Boolean) = gate.shows(playing)
    fun duck(type: String?, volume: Int, supported: Boolean, playing: Boolean, premium: Boolean?): Int? =
        if (SpotifyDuck.shouldDuck(type, supported, playing, premium)) SpotifyDuck.duckedVolume(volume) else null
    fun pause(type: String?, playing: Boolean, premium: Boolean?) = SpotifyDuck.shouldPause(type, playing, premium, true)
    fun resume(before: String, active: String?) = SpotifyDuck.shouldResume(before, active)
    fun restore(before: Int, lowered: Int, now: Int?): Array<Int> =
        SpotifyDuck.restoreVolume(before, lowered, now)?.let { SpotifyDuck.rampUp(lowered, it) }.orEmpty().toTypedArray()
}

@JsExport
class WebFluid(choice: String, slow: Boolean, history: String?, now: Double) {
    private val device = if (slow) Fluidity.LIGHT else Fluidity.FULL
    private var memory = FluidMemory.of(history).opened(device, now.toLong())
    private val setting = Fluidity.Choice.of(choice.uppercase())
    private val base = Fluidity.of(setting, device, memory)
    private var relief = if (setting == Fluidity.Choice.AUTO && base == Fluidity.MINIMAL) MapRelief() else null
    private val stage get() = relief?.stage ?: 0
    private val drawn get() = base.mapLevel(stage)
    private var meter = DriveMeter(now.toLong())
    private var screen = FrameWatch()
    private var map = FrameWatch(FrameWatch.mapLateMs(base.mapFrameMs))
    private var figures: DriveFigures? = null
    private var lastDrawn: Fluidity? = null
    val level get() = drawn.name.lowercase()
    val label = setting.label
    val summary = Fluidity.Choice.SUMMARY
    val footer = Fluidity.Choice.AUTO_DETAIL
    val choices: dynamic = Fluidity.Choice.entries.map {
        json("key" to it.name.lowercase(), "label" to it.label, "detail" to it.explained(base))
    }.toTypedArray<Any?>()
    val idleMoves = base.idleMoves
    val movingVideo = base.movingVideo
    val movingWeather = base.movingWeather
    val simpleMap = base.simpleMap
    val essential get() = drawn == Fluidity.ESSENTIAL
    val gap get() = base.mapGapMs(stage, calm = false).toInt()
    val smallGap get() = base.mapGapMs(stage, calm = true).toInt()

    fun frame(ms: Double, isMap: Boolean): Boolean {
        if (ms > 0 && ms <= FrameWatch.MAP_ASLEEP_MS) (if (isMap) map else screen).frame(ms)
        return relief?.frame(ms, isMap) == true
    }
    fun battery(level: Double, charging: Boolean, now: Double) = meter.battery(level, charging, now.toLong())
    fun finish(now: Double, learn: Boolean): String {
        val at = now.toLong()
        figures = meter.figures(at, screen, map)
        lastDrawn = drawn
        relief = null
        if (learn && setting == Fluidity.Choice.AUTO) {
            val verdicts = listOf(screen.verdict, map.verdict)
            if (FrameWatch.Verdict.STRUGGLES in verdicts) memory = memory.struggled(base, at)
            else if (FrameWatch.Verdict.KEEPS_UP in verdicts) memory = memory.keptUp(base, device, at)
        }
        return memory.text()
    }
    fun report(readMs: Double?, version: String): String {
        val facts = FluidFacts(setting, device, base, lastDrawn ?: drawn, Strain.NONE, memory, readMs?.toLong(), false, null, figures)
        return FluidReport.text("Zenith $version", "Web", FluidReport.lines(facts))
    }
}

@JsExport
fun gpx(): dynamic = json("header" to Gpx.header(), "segment" to Gpx.SEGMENT, "footer" to Gpx.FOOTER)

@JsExport
fun autoAllowed(since: Double, now: Double) = AutoStartPause.allows(since.toLong(), now.toLong())

@JsExport
fun autoDelay(since: Double, now: Double) = if (autoAllowed(since, now)) 0.0 else since + AutoStartPause.MAX_MS - now

@JsExport
fun pauseAutoStart(automatic: Boolean, practice: Boolean) = AutoStartPause.pausesOnStop(automatic, practice)

@JsExport
fun updatePrompt(since: Double, count: Int, last: Double, now: Double): dynamic {
    val late = UpdateReminder.late(since.toLong(), now.toLong())
    return json(
        "late" to late, "title" to UpdateReminder.title(late), "message" to UpdateReminder.nudge(count, late),
        "due" to (last <= 0 || now - last >= UpdateReminder.holdMs(count, late)),
        "later" to if (late) null else UpdateReminder.laterLabel(count),
        "notice" to UpdateReminder.noticeTitle(late) + ". " + UpdateReminder.NOTICE_TEXT,
    )
}

@JsExport
fun weatherUrl(lat: Double, lon: Double): String = Weather.url(LatLon(lat, lon))

@JsExport
fun skyLook(text: String): dynamic = Weather.parse(text)?.let {
    val sky = Sky.of(it)
    json("kind" to sky.kind.name, "intensity" to sky.intensity)
}

@JsExport
class WebSpeed {
    private val dial = SpeedStabilizer()
    private var lastMs = 0L

    fun update(at: Double, lat: Double, lon: Double, accuracy: Double, speed: Double?, previous: Int?): dynamic {
        if (GpsLoss.rough(accuracy, speed != null)) return json("rough" to true)
        val fix = GpsFix(at.toLong(), LatLon(lat, lon), accuracy, speed)
        val shown = dial.update(fix, (previous ?: 0) / 3.6)
        val due = SpeedStabilizer.pipelineDue(fix.timeMs, lastMs)
        if (due) lastMs = fix.timeMs
        return json("speed" to shown, "due" to due)
    }
}

@JsExport
class WebNotice {
    private val notice = RadarNotice()
    fun update(id: String?, visible: Boolean) = notice.update(id, visible).name
    fun text(limit: Int?, road: String?) = RadarNotice.text(limit, road)
}

@JsExport
fun releaseText(notes: String) = ReleaseNotes.parse(notes).joinToString("\n\n") { section ->
    section.title + "\n" + section.items.joinToString("\n") { "• $it" }
}

@JsExport
class WebConfirm(now: Double) {
    private val check = DriveConfirm(now.toLong())
    fun fix(at: Double, lat: Double, lon: Double, speed: Double?, accuracy: Double?) =
        check.onFix(at.toLong(), LatLon(lat, lon), speed?.times(3.6), accuracy)
    fun expired(now: Double) = check.expired(now.toLong())
}

@JsExport
fun maintenance(tiles: dynamic, needed: Array<String>, now: Double): dynamic {
    val names: Array<String> = js("Object.keys(tiles)")
    val at = now.toLong()
    val used = names.associateWith { (tiles[it] as Double).toLong() }
    val plan = TileCache.plan(names.toList(), used, at, needed.toSet())
    val kept = plan.lastUsed.toMutableMap()
    for (name in needed) if (TileCache.touch(kept[name], at)) kept[name] = at
    return json("remove" to plan.stale.toTypedArray(), "changed" to (kept != used),
        "kept" to json(*kept.map { it.key to it.value.toDouble() }.toTypedArray()))
}

@JsExport
fun outdated(size: Double, published: Double?, age: Double) = TileCache.outdated(size.toLong(), published?.toLong(), age.toLong())

@JsExport
class WebData {
    private var home = RadarData(emptyList(), emptyList())
    private var awayPack: RadarData? = null
    internal var pack = home
        private set
    internal var index: RadarIndex? = null
    internal var roads: RoadNetwork? = null
    private val tiles = mutableMapOf<String, List<RoadSegment>>()

    fun radars(text: String, away: Boolean): dynamic {
        val data = RadarPack.forUse(text, if (away) awayPack else home)
        if (away) awayPack = data else home = data
        pack = awayPack?.let(home::withAbroad) ?: home
        index = RadarIndex(pack.radars)
        return json("count" to pack.radars.size, "generatedMs" to pack.generatedMs?.toDouble())
    }

    fun around(lat: Double, lon: Double, heading: Double?): dynamic {
        val p = LatLon(lat, lon)
        val near = RoadTiles.keysAround(p, 5000.0).map { it.fileName }
        val keep = RoadTiles.keysAround(p, 12000.0).map { it.fileName }.toSet()
        if (tiles.keys.retainAll(keep)) rebuild()
        return json(
            "here" to RoadTiles.keyOf(p).fileName, "near" to near.toTypedArray(), "keep" to keep.toTypedArray(),
            "ahead" to heading?.let { RoadTiles.keysAhead(p, it) }.orEmpty().map { it.fileName }.toTypedArray(),
        )
    }

    fun clearRoads() {
        tiles.clear()
        roads = null
    }

    // The source is incremental, even for the largest cities. Only the worker reads the Blob.
    fun tile(name: String, nextBlock: () -> String) {
        var block = ""
        var offset = 0
        val segments = RoadTiles.parse(CharSource { dest ->
            if (offset >= block.length) {
                block = nextBlock()
                offset = 0
            }
            if (block.isEmpty()) return@CharSource -1
            val n = minOf(dest.size, block.length - offset)
            for (i in 0 until n) dest[i] = block[offset++]
            n
        })
        tiles[name] = segments
        rebuild()
    }

    private fun rebuild() {
        roads = if (tiles.isEmpty()) null else RoadNetwork(tiles.values.flatten().distinctBy { it.id })
    }
}

@JsExport
fun flightAudio(index: Int): FloatArray {
    val samples = FlightAudio.samples(index)
    return FloatArray(samples.size) { samples[it] / 32768f }
}

@JsExport
fun shapeVoice(input: FloatArray) {
    VoiceTone.shape(input.size, { (input[it].coerceIn(-1f, 1f) * 32767).roundToInt().toShort() },
        { i, value -> input[i] = value / 32768f })
}
