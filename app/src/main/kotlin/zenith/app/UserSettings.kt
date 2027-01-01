package zenith.app

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import zenith.core.AnnouncePrefs
import zenith.core.AutoStartPause
import zenith.core.BuzzStrength
import zenith.core.DriverProfile
import zenith.core.Fluidity
import zenith.core.SoundChoice

/** A car paired for the automatic start: its CompanionDeviceManager association and its name. */
data class Car(val associationId: Int, val name: String)

/** User choices, kept in SharedPreferences. */
data class SettingsState(
    val probationary: Boolean = false,
    val raining: Boolean = false,
    /** False: alert tones only, no voice. */
    val voice: Boolean = true,
    /** Where the alerts go out while Bluetooth is linked ([zenith.core.SoundRouter]). */
    val soundChoice: SoundChoice = SoundChoice.AUTO,
    /** "Limite 80" when too fast for the road; off: the radars only. */
    val speeding: Boolean = true,
    val brake: Boolean = true,
    /** Too fast from 3 km/h over the limit, instead of from the speed a radar flashes at. */
    val earlySpeeding: Boolean = false,
    /** After a radar or a section: "flash probable", the average. */
    val passResult: Boolean = true,
    /** Control itineraries announced on entry. */
    val zones: Boolean = true,
    /** Dangers of the road announced: level crossings, dangerous bends, children. */
    val hazards: Boolean = true,
    /** Places where an autonomous radar is sometimes put: announced as possible radars. */
    val possibleRadars: Boolean = true,
    /** Roads the private radar cars keep driving at this time of the week: said on entering one. */
    val patrols: Boolean = true,
    /** "GPS perdu, plus d'alertes" said aloud when the signal stays lost. */
    val sayGps: Boolean = true,
    /** Beeps getting faster while too fast near a radar. */
    val dangerBeeps: Boolean = true,
    /** The music pauses for the voice and the danger beeps (else it only slides down and back up). */
    val pauseMusic: Boolean = true,
    /** Temporary duck at toll booths and level crossings, independent of alert sounds. */
    val lowerMusic: Boolean = true,
    /** The media volume (alerts and voice) raised to 60 % for a drive when lower, put back after. */
    val raiseVolume: Boolean = true,
    /** Battery saver: a drive started by hand ends by itself once the car is parked. */
    val autoStop: Boolean = true,
    /** Master switch of every automatic start (riding, cars): off, a drive only starts by hand. */
    val autoStart: Boolean = true,
    /** With a paired car: only it starts Zenith by itself, no other vehicle (bus, train, a friend's car). */
    val carOnly: Boolean = false,
    /** Rain mode from the weather (Open-Meteo) while driving. */
    val autoRain: Boolean = true,
    /** Rain, snow, storm, fog drawn over the screen from the weather where the phone is ([SkyWatch]). */
    val weatherFx: Boolean = true,
    /** Cars paired for the automatic start: any of them connecting starts the drive. */
    val cars: List<Car> = emptyList(),
    /** Spotify Canvas behind the music card and in picture-in-picture (unofficial free services). */
    val spotifyCanvas: Boolean = true,
    /** The music's video keeps most of the screen at any speed ([zenith.core.Cockpit]); off: the map first. */
    val canvasFirst: Boolean = true,
    /** Soft sounds under the finger on every button ([UiSound]); the alerts are not concerned. */
    val uiSounds: Boolean = true,
    /**
     * The take-off at "Démarrer" (stars, Earth, satellites) and the way back into the stars at the
     * stop; off: straight to the speed and the map, and straight back home.
     */
    val flight: Boolean = false,
    /** How much is drawn: what the device can take (the default), or always the same ([Fluid]). */
    val fluidity: Fluidity.Choice = Fluidity.Choice.AUTO,
    /** On battery, the drive screen dims while nothing is to be watched ([zenith.core.ScreenRest]). */
    val restScreen: Boolean = true,
    /** Light or dark: the phone's choice (the default), or always one of them ([Appearance]). */
    val appearance: Appearance = Appearance.SYSTEM,
    /** How strong the driving-test practice's vibrations are ([Buzzer]): light, not to be heard. */
    val buzzStrength: BuzzStrength = BuzzStrength.LIGHT,
) {
    val profile: DriverProfile
        get() = DriverProfile(probationary = probationary, raining = raining, earlySpeeding = earlySpeeding, possibleRadars = possibleRadars)

    val announce: AnnouncePrefs
        get() = AnnouncePrefs(speeding = speeding, passResult = passResult, zones = zones, hazards = hazards, patrols = patrols, brake = brake)

    /** Zenith starts by itself as soon as the phone rides ([Motion]), and not only with the paired car. */
    val motionWanted: Boolean get() = autoStart && !(carOnly && cars.isNotEmpty())
}

/** Settings shared by the screen and the drive service; [init] is cheap and idempotent. */
object UserSettings {
    private const val DRIVE_PAUSE = "drive_pause"
    private val _paused = MutableStateFlow<zenith.core.DrivePause?>(null)
    val paused: StateFlow<zenith.core.DrivePause?> = _paused

    fun savePause(context: Context, value: String?) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit { putString(DRIVE_PAUSE, value) }
        _paused.value = value?.let { zenith.core.TripStats.readPause(it) }
    }

    private const val PREFS = "zenith_settings"
    private val _state = MutableStateFlow(SettingsState())
    val state: StateFlow<SettingsState> = _state

    @Volatile
    private var loaded = false

    fun init(context: Context) {
        if (loaded) return
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        _paused.value = p.getString(DRIVE_PAUSE, null)?.let { zenith.core.TripStats.readPause(it) }
        val cars = readCars(p.getString("cars", null))
            // The single car of earlier versions.
            ?: p.getInt("car_id", -1).takeIf { it >= 0 }?.let { listOf(Car(it, p.getString("car_name", null) ?: "Ta voiture")) }
            ?: emptyList()
        _state.value = SettingsState(
            probationary = p.getBoolean("probationary", false),
            // Set by the weather during a drive, never kept from one drive to the next.
            raining = false,
            voice = p.getBoolean("voice", true),
            soundChoice = SoundChoice.entries.firstOrNull { it.name == p.getString("sound_choice", null) } ?: SoundChoice.AUTO,
            speeding = p.getBoolean("say_speeding", true),
            brake = p.getBoolean("say_brake", true),
            earlySpeeding = p.getBoolean("early_speeding", false),
            passResult = p.getBoolean("say_pass", true),
            zones = p.getBoolean("say_zones", true),
            hazards = p.getBoolean("say_hazards", true),
            possibleRadars = p.getBoolean("say_possible", true),
            patrols = p.getBoolean("say_patrols", true),
            sayGps = p.getBoolean("say_gps", true),
            dangerBeeps = p.getBoolean("danger_beeps", true),
            // New key: the music now pauses for the alerts by default, the older choices are not kept.
            pauseMusic = p.getBoolean("alerts_pause", true),
            lowerMusic = p.getBoolean("lower_music_stops", true),
            autoStop = p.getBoolean("auto_stop", true),
            raiseVolume = p.getBoolean("raise_volume", true),
            autoRain = p.getBoolean("auto_rain", true),
            weatherFx = p.getBoolean("weather_fx", true),
            // Earlier versions had a switch for the riding: off without a car, nothing started by itself.
            autoStart = p.getBoolean("auto_start", true) && (p.getBoolean("motion_start", true) || cars.isNotEmpty()),
            carOnly = cars.isNotEmpty() && p.getBoolean("car_only", !p.getBoolean("motion_start", true)),
            cars = cars,
            spotifyCanvas = p.getBoolean("spotify_canvas", true),
            canvasFirst = p.getBoolean("canvas_first", true),
            uiSounds = p.getBoolean("ui_sounds", true),
            // New key: the animations are now off by default, the older choice is not kept.
            flight = p.getBoolean("flight_fx", false),
            fluidity = Fluidity.Choice.of(p.getString("fluidity", null)),
            restScreen = p.getBoolean("rest_screen", true),
            appearance = Appearance.of(p.getString("appearance", null)),
            buzzStrength = BuzzStrength.entries.firstOrNull { it.name == p.getString("practice_buzz", null) } ?: BuzzStrength.LIGHT,
        )
        loaded = true
    }

    // From the main thread (toggles) and the weather loop: one change at a time, none lost.
    @Synchronized
    fun update(context: Context, change: (SettingsState) -> SettingsState) {
        init(context)
        val before = _state.value
        // The last car removed: nothing left to wait for, any ride starts Zenith again.
        val next = change(before).let { if (it.cars.isEmpty()) it.copy(carOnly = false) else it }
        _state.value = next
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit {
            putBoolean("probationary", next.probationary)
            putBoolean("voice", next.voice)
            putString("sound_choice", next.soundChoice.name)
            putBoolean("say_speeding", next.speeding)
            putBoolean("say_brake", next.brake)
            putBoolean("early_speeding", next.earlySpeeding)
            putBoolean("say_pass", next.passResult)
            putBoolean("say_zones", next.zones)
            putBoolean("say_hazards", next.hazards)
            putBoolean("say_possible", next.possibleRadars)
            putBoolean("say_patrols", next.patrols)
            putBoolean("say_gps", next.sayGps)
            putBoolean("danger_beeps", next.dangerBeeps)
            putBoolean("alerts_pause", next.pauseMusic)
            putBoolean("lower_music_stops", next.lowerMusic)
            putBoolean("auto_stop", next.autoStop)
            putBoolean("raise_volume", next.raiseVolume)
            putBoolean("auto_rain", next.autoRain)
            putBoolean("weather_fx", next.weatherFx)
            putBoolean("auto_start", next.autoStart)
            putBoolean("car_only", next.carOnly)
            putString("cars", JSONArray(next.cars.map { JSONObject().put("id", it.associationId).put("name", it.name) }).toString())
            putBoolean("spotify_canvas", next.spotifyCanvas)
            putBoolean("canvas_first", next.canvasFirst)
            putBoolean("ui_sounds", next.uiSounds)
            putBoolean("flight_fx", next.flight)
            putString("fluidity", next.fluidity.name)
            putBoolean("rest_screen", next.restScreen)
            putString("appearance", next.appearance.key)
            putString("practice_buzz", next.buzzStrength.name)
            remove("flight")
            remove("voice_name")
            remove("voice_pause")
            remove("pause_music")
            remove("motion_start")
            remove("boot_start")
            remove("car_id")
            remove("car_name")
        }
        if (next.fluidity != before.fluidity) Fluid.chosen(context)
    }

    /**
     * "Arrêter" touched on a drive that started by itself, or on the practice (still in the car):
     * no automatic start until the trip is over.
     */
    fun stoppedByHand(context: Context, origin: DriveOrigin) {
        if (!AutoStartPause.pausesOnStop(origin == DriveOrigin.MOTION || origin == DriveOrigin.CAR, origin == DriveOrigin.PRACTICE)) return
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit { putLong(PAUSE_KEY, System.currentTimeMillis()) }
    }

    /** The trip is over (out of the vehicle, car gone) or a drive started by hand: automatic starts again. */
    fun resumeAutoStart(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit { remove(PAUSE_KEY) }
    }

    /** Out of the vehicle at [leftMs], heard of late perhaps: the pause of that trip is over, not one touched since. */
    fun tripEnded(context: Context, leftMs: Long) {
        val since = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong(PAUSE_KEY, 0)
        if (since > 0 && AutoStartPause.endedBy(since, leftMs)) resumeAutoStart(context)
    }

    fun autoStartAllowed(context: Context): Boolean =
        AutoStartPause.allows(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong(PAUSE_KEY, 0), System.currentTimeMillis())

    private const val PAUSE_KEY = "auto_pause_since"

    /**
     * Earlier versions opened Zenith at home when the phone wrongly said "in a vehicle", and some
     * turned the automatic start off for it, then forgot to start Zenith when really driving. Those
     * who had it off when this version came are asked once whether to turn it back on; whoever
     * turns it off later is never asked. The answer is kept in [INVITE_KEY].
     */
    fun autoStartInvitePending(context: Context): Boolean {
        init(context)
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (!p.contains(INVITE_KEY)) p.edit { putBoolean(INVITE_KEY, !_state.value.autoStart) }
        return p.getBoolean(INVITE_KEY, false) && !_state.value.autoStart
    }

    /** The invitation answered: [on] turns the automatic start back on. */
    fun answerAutoStartInvite(context: Context, on: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit { putBoolean(INVITE_KEY, false) }
        if (on) update(context) { it.copy(autoStart = true) }
    }

    private const val INVITE_KEY = "auto_start_invite"

    /**
     * What started the drive under way, kept so that Android restarting the service after killing
     * the app (no intent) still knows a car started it: such a drive ends with the car, not parked.
     * [hidden]: it still waits for the car to move, nobody has seen it.
     */
    fun rememberOrigin(context: Context, origin: DriveOrigin?, hidden: Boolean = false) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit {
            if (origin == null) remove(ORIGIN_KEY) else putString(ORIGIN_KEY, origin.name)
            putBoolean(ORIGIN_HIDDEN_KEY, hidden)
        }
    }

    fun rememberedHidden(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(ORIGIN_HIDDEN_KEY, false)

    fun rememberedOrigin(context: Context): DriveOrigin? =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(ORIGIN_KEY, null)
            ?.let { name -> DriveOrigin.entries.firstOrNull { it.name == name } }

    private const val ORIGIN_KEY = "drive_origin"
    private const val ORIGIN_HIDDEN_KEY = "drive_origin_hidden"

    private fun readCars(json: String?): List<Car>? = json?.let {
        runCatching {
            val array = JSONArray(it)
            List(array.length()) { i -> array.getJSONObject(i).let { o -> Car(o.getInt("id"), o.getString("name")) } }
        }.getOrNull()
    }
}
