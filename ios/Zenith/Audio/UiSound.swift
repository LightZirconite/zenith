import AVFoundation
import Foundation
import UIKit

/**
 * The sounds under the finger, of the same family as the alerts (`sounds/ui`, made by
 * `scripts/sounds.py`, the same files as on Android): short electric notes, each with a soft
 * attack, never a click. Changing something is heard, barely; moving between pages is silent (the
 * air it used to make sounded like a page being turned). Played by a small pool of players per sound
 * so quick taps overlap, on
 * Zenith's mixable session: the music is never touched. Turned down when the volume is high (core
 * Loudness), never louder than the alerts. Every press also gives a haptic, which stays when the
 * setting "Sons des boutons" turns the sounds off. Called on the main thread; iOS is asked for the
 * sound aside ([voice]), as it may take its time and the screen must not wait.
 */
enum UiSound {
    enum Kind: CaseIterable {
        /** Any button: a short round note. */
        case tap
        /** A switch going on (rising pair) or off (falling pair). */
        case on, off
        /** A page or another app opening, a page closing: only the touch. */
        case open, close
        /** Something done: a permission granted, the demo. Three rising notes. */
        case success
        /** The heart: two notes rising, or falling. */
        case like, unlike
        /** Play (two notes going up) and pause (going down). */
        case play, pause
        /** A swipe on the music card, armed, then let go: only the touch. */
        case tick, swipe
        /** The map comes back on the car. */
        case recenter
        /** Start and Stop, the big actions: the notes of a switch, clearly heard. */
        case start, stop
        /** Start and Stop when the flight has its own sounds: only the touch. */
        case silent

        /** Its sound in `sounds/ui`; nil, only the touch. */
        var file: String? {
            switch self {
            case .tap: "tap"
            case .on, .start: "on"
            case .off, .stop: "off"
            case .success: "success"
            case .like: "like"
            case .unlike: "unlike"
            case .play: "play"
            case .pause: "pause"
            case .recenter: "recenter"
            case .open, .close, .tick, .swipe, .silent: nil
            }
        }
    }

    /** Players for one sound at most: a fifth quick tap restarts the one furthest along. */
    private static let voices = 4

    /** Each sound's file, once read. */
    private static var wavs: [Kind: Data] = [:]
    private static var pools: [Kind: [AVAudioPlayer]] = [:]
    private static var preparing = false
    private static let voice = DispatchQueue(label: "zenith.ui-sound", qos: .userInteractive)

    /** Reads the sounds once (at launch), off the main thread; a press before they are ready is silent. */
    static func prepare() {
        guard !preparing else { return }
        preparing = true
        DispatchQueue.global(qos: .utility).async {
            var made: [Kind: Data] = [:]
            for kind in Kind.allCases {
                if let file = kind.file, let wav = SoundFiles.data("ui", file) { made[kind] = wav }
            }
            let ready = made
            DispatchQueue.main.async {
                UiSound.wavs = ready
                for (kind, data) in ready {
                    if let player = UiSound.makePlayer(data) { UiSound.pools[kind] = [player] }
                }
            }
        }
    }

    /** Set by a tap's action that did not happen, or whose answer comes later: see [attempt]. */
    private static var held = false

    /** Another app was asked for and iOS has not answered yet: no "no" meanwhile. */
    private static var waiting = false

    /** Called from inside a tap's action when it did not happen: that tap plays no sound. */
    static func failed() { held = true }

    /**
     * Runs a tap's [action] and says whether it worked: its sound plays only then (the author:
     * "joués uniquement une fois que l'action a fonctionné"). Main thread.
     */
    static func attempt(_ action: () -> Void) -> Bool {
        held = false
        action()
        defer { held = false }
        return !held
    }

    /** An action that did not happen: a short "no" under the finger, without a sound. */
    static func refused() {
        guard !waiting else { return }
        UINotificationFeedbackGenerator().notificationOccurred(.error)
    }

    /**
     * Opens [url] in another app from a tap: iOS answers later, so the tap stays silent and
     * [sound] plays once iOS says the app opened (nothing installed for it: a short "no").
     * [then]: told whether it opened.
     */
    static func open(_ url: URL, sound: Kind = .open, then: ((Bool) -> Void)? = nil) {
        held = true
        waiting = true
        UIApplication.shared.open(url) { opened in
            waiting = false
            if opened { play(sound) } else { refused() }
            then?(opened)
        }
    }

    /** Stop even the tail of a button sound already queued before Pause. */
    static func hush() {
        let players = pools.values.flatMap { $0 }
        voice.async { players.forEach { $0.stop() } }
    }

    /** Plays [kind] (if the setting allows) and gives a haptic tick; [long]: a long press. */
    static func play(_ kind: Kind, long: Bool = false) {
        touch(kind, long: long)
        guard SettingsStore.shared.uiSounds, let data = wavs[kind] else { return }
        // The driving-test practice cuts every sound, the buttons' too (the touch's tick stays).
        if DriveModel.shared.practicing || DriveModel.shared.paused != nil { return }
        var pool = pools[kind] ?? []
        let player: AVAudioPlayer
        if let free = pool.first(where: { !$0.isPlaying }) {
            player = free
        } else if pool.count < voices, let fresh = makePlayer(data) {
            pool.append(fresh)
            pools[kind] = pool
            player = fresh
        } else if let furthest = pool.max(by: { $0.currentTime < $1.currentTime }) {
            furthest.stop()
            player = furthest
        } else {
            return
        }
        voice.async {
            AudioFocus.shared.ensureActive()
            // Turned down when the volume is high (car, loud phone): never louder than the alerts.
            player.volume = Cockpit.buttonGain(volume: AVAudioSession.sharedInstance().outputVolume, big: kind == .start || kind == .stop)
            player.currentTime = 0
            player.play()
        }
    }

    private static func makePlayer(_ data: Data) -> AVAudioPlayer? {
        guard let player = try? AVAudioPlayer(data: data, fileTypeHint: AVFileType.wav.rawValue) else { return nil }
        player.prepareToPlay()
        AudioFocus.shared.track(player)
        return player
    }

    /** The haptic of each gesture, like the touch feedback of Android's buttons. */
    private static func touch(_ kind: Kind, long: Bool) {
        if long {
            UIImpactFeedbackGenerator(style: .heavy).impactOccurred()
            return
        }
        switch kind {
        case .tick:
            UISelectionFeedbackGenerator().selectionChanged()
        case .on, .start:
            UIImpactFeedbackGenerator(style: .rigid).impactOccurred(intensity: 0.75)
        case .off, .stop:
            UIImpactFeedbackGenerator(style: .soft).impactOccurred(intensity: 0.75)
        case .success, .silent:
            UINotificationFeedbackGenerator().notificationOccurred(.success)
        case .swipe:
            UIImpactFeedbackGenerator(style: .soft).impactOccurred()
        default:
            UIImpactFeedbackGenerator(style: .light).impactOccurred()
        }
    }
}
