import Foundation
import Observation
import ZenithCore

/**
 * User choices, kept in UserDefaults with the same keys as the Android app. Shared by the screens
 * and the drive engine; main thread.
 */
@Observable
final class SettingsStore {
    static let shared = SettingsStore()

    @ObservationIgnored private let defaults = UserDefaults.standard

    var probationary: Bool { didSet { defaults.set(probationary, forKey: "probationary") } }
    /** Set by the weather during a drive, never kept from one drive to the next. */
    var raining = false
    /** False: alert tones only, no voice. */
    var voice: Bool { didSet { defaults.set(voice, forKey: "voice") } }
    /** "Limite 80" when too fast for the road; off: the radars only. */
    var speeding: Bool { didSet { defaults.set(speeding, forKey: "say_speeding") } }
    var brake: Bool { didSet { defaults.set(brake, forKey: "say_brake") } }
    /** Too fast from 3 km/h over the limit, instead of from the speed a radar flashes at. */
    var earlySpeeding: Bool { didSet { defaults.set(earlySpeeding, forKey: "early_speeding") } }
    /** After a radar or a section: "flash probable", the average. */
    var passResult: Bool { didSet { defaults.set(passResult, forKey: "say_pass") } }
    /** Control itineraries announced on entry. */
    var zones: Bool { didSet { defaults.set(zones, forKey: "say_zones") } }
    /** Dangers of the road announced: level crossings, dangerous bends, children. */
    var hazards: Bool { didSet { defaults.set(hazards, forKey: "say_hazards") } }
    /** Places where an autonomous radar is sometimes put: announced as possible radars. */
    var possibleRadars: Bool { didSet { defaults.set(possibleRadars, forKey: "say_possible") } }
    /** Roads the private radar cars keep driving at this time of the week: said on entering one. */
    var patrols: Bool { didSet { defaults.set(patrols, forKey: "say_patrols") } }
    /** "GPS perdu, plus d'alertes" said aloud when the signal stays lost. */
    var sayGps: Bool { didSet { defaults.set(sayGps, forKey: "say_gps") } }
    /** Beeps getting faster while too fast near a radar. */
    var dangerBeeps: Bool { didSet { defaults.set(dangerBeeps, forKey: "danger_beeps") } }
    /** The music pauses for the voice and the danger beeps (else it only slides down and back up). */
    var pauseMusic: Bool { didSet { defaults.set(pauseMusic, forKey: "alerts_pause") } }
    var lowerMusic: Bool { didSet { defaults.set(lowerMusic, forKey: "lower_music_stops") } }
    /** The media volume raised to 60 % for a drive when lower, put back after. */
    var raiseVolume: Bool { didSet { defaults.set(raiseVolume, forKey: "raise_volume") } }
    /** A drive started by hand ends by itself once the car is parked. */
    var autoStop: Bool { didSet { defaults.set(autoStop, forKey: "auto_stop") } }
    /** Zenith starts by itself as soon as the phone rides in a vehicle (MotionStarter). A shortcut always starts it. */
    var autoStart: Bool { didSet { defaults.set(autoStart, forKey: "auto_start") } }
    /**
     * Earlier versions opened Zenith at home when the phone wrongly said "in a vehicle", and some
     * turned the automatic start off for it: those who had it off when this version came are asked
     * once to turn it back on (Android's auto_start_invite). Whoever turns it off later is never asked.
     */
    var autoStartInvite: Bool { didSet { defaults.set(autoStartInvite, forKey: "auto_start_invite") } }
    /** Rain mode from the weather (Open-Meteo) while driving. */
    var autoRain: Bool { didSet { defaults.set(autoRain, forKey: "auto_rain") } }
    /** Rain, snow, storm, fog drawn over the screen from the weather where the phone is (SkyWatch). */
    var weatherFx: Bool { didSet { defaults.set(weatherFx, forKey: "weather_fx") } }
    /** Spotify Canvas behind the music card and in the small window. */
    var spotifyCanvas: Bool { didSet { defaults.set(spotifyCanvas, forKey: "spotify_canvas") } }
    /** The music's video keeps most of the screen at any speed (Cockpit); off: the map first. */
    var canvasFirst: Bool { didSet { defaults.set(canvasFirst, forKey: "canvas_first") } }
    /** On battery, the drive screen dims while nothing is to be watched (core ScreenRest). */
    var restScreen: Bool { didSet { defaults.set(restScreen, forKey: "rest_screen") } }
    /** Soft sounds under the finger on every button; the alerts are not concerned. */
    var uiSounds: Bool { didSet { defaults.set(uiSounds, forKey: "ui_sounds") } }
    /**
     * The take-off at "Démarrer" (stars, Earth, satellites) and the way back into the stars at the
     * stop; off: straight to the speed and the map, and straight back home.
     */
    var flight: Bool { didSet { defaults.set(flight, forKey: "flight_fx") } }
    /** How much is drawn (Fluid), the place in the core's Fluidity.Choice: 0, automatic, by default. Kept by name, as on Android. */
    var fluidity: Int {
        didSet {
            defaults.set(Bridge.shared.fluidityKey(choice: Int32(fluidity)), forKey: "fluidity")
            if fluidity != oldValue { Fluid.shared.chosen() }
        }
    }
    /** iOS: speed, limit and next radar on the lock screen and in the Dynamic Island; where that cannot be, the radar's notification. */
    var liveActivity: Bool { didSet { defaults.set(liveActivity, forKey: "live_activity") } }
    /** iOS: the small window opens by itself when Zenith goes to the background during a drive. */
    var autoPip: Bool { didSet { defaults.set(autoPip, forKey: "auto_pip") } }
    /**
     * How strong the driving-test practice's vibrations are (Buzzer), the core's BuzzStrength
     * ordinal: 0 light (the default, not to be heard), 1 medium, 2 strong. Kept by name, as on Android.
     */
    var buzzStrength: Int { didSet { defaults.set(Self.buzzNames[min(max(buzzStrength, 0), 2)], forKey: "practice_buzz") } }
    private static let buzzNames = ["LIGHT", "MEDIUM", "STRONG"]

    /**
     * When "Arrêter" was touched on a drive that started by itself (ms since 1970, 0: none): no
     * automatic start until the trip is over (core AutoStartPause).
     */
    var autoPauseSince: Int64 { didSet { defaults.set(autoPauseSince, forKey: "auto_pause_since") } }

    /**
     * When a drive was stopped by hand or ended as a false start (ms since 1970, 0: none, or the
     * phone has been seen out of the vehicle since): the phone still riding in the same vehicle
     * does not start a new one (MotionStarter).
     */
    var motionQuietSince: Int64 { didSet { defaults.set(motionQuietSince, forKey: "motion_quiet_since") } }

    /** Inside LiveContainer: what is lost there was said (the welcome's page). */
    var containerTold: Bool { didSet { defaults.set(containerTold, forKey: "container_told") } }

    private init() {
        let d = UserDefaults.standard
        func bool(_ key: String, _ fallback: Bool) -> Bool {
            d.object(forKey: key) == nil ? fallback : d.bool(forKey: key)
        }
        probationary = bool("probationary", false)
        voice = bool("voice", true)
        speeding = bool("say_speeding", true)
        brake = bool("say_brake", true)
        earlySpeeding = bool("early_speeding", false)
        passResult = bool("say_pass", true)
        zones = bool("say_zones", true)
        hazards = bool("say_hazards", true)
        possibleRadars = bool("say_possible", true)
        patrols = bool("say_patrols", true)
        sayGps = bool("say_gps", true)
        dangerBeeps = bool("danger_beeps", true)
        // New keys, as on Android: the music now pauses for the alerts and the animations are off
        // by default; the older choices ("voice_pause", "flight") are not kept.
        pauseMusic = bool("alerts_pause", true)
        lowerMusic = bool("lower_music_stops", true)
        raiseVolume = bool("raise_volume", true)
        autoStop = bool("auto_stop", true)
        // Earlier versions had a switch of its own for the riding: off, nothing started by itself but the shortcuts.
        autoStart = bool("auto_start", true) && bool("motion_start", true)
        if d.object(forKey: "motion_start") != nil {
            d.set(bool("auto_start", true) && bool("motion_start", true), forKey: "auto_start")
            d.removeObject(forKey: "motion_start")
        }
        if d.object(forKey: "auto_start_invite") == nil { d.set(!bool("auto_start", true), forKey: "auto_start_invite") }
        autoStartInvite = d.bool(forKey: "auto_start_invite")
        autoPauseSince = (d.object(forKey: "auto_pause_since") as? NSNumber)?.int64Value ?? 0
        motionQuietSince = (d.object(forKey: "motion_quiet_since") as? NSNumber)?.int64Value ?? 0
        containerTold = bool("container_told", false)
        autoRain = bool("auto_rain", true)
        weatherFx = bool("weather_fx", true)
        spotifyCanvas = bool("spotify_canvas", true)
        canvasFirst = bool("canvas_first", true)
        restScreen = bool("rest_screen", true)
        uiSounds = bool("ui_sounds", true)
        flight = bool("flight_fx", false)
        fluidity = Int(Bridge.shared.fluidityChoice(key: d.string(forKey: "fluidity")))
        d.removeObject(forKey: "flight")
        d.removeObject(forKey: "voice_pause")
        d.removeObject(forKey: "voice_name")
        liveActivity = bool("live_activity", true)
        autoPip = bool("auto_pip", true)
        buzzStrength = d.string(forKey: "practice_buzz").flatMap { Self.buzzNames.firstIndex(of: $0) } ?? 0
    }
}
