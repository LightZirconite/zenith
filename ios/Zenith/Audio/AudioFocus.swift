import AVFoundation
import Foundation
import UIKit
import ZenithCore

/**
 * Makes room for Zenith's sounds, like a navigation app (Android's AudioDucker). The music ducks
 * under the beeps and the voice: iOS slides it down when Zenith's session activates with
 * duckOthers, and back up when it deactivates, a little after the last sound so close alerts do not
 * make it pump. An alert, beep or voice, pauses it instead (setting, on by default): ducked first,
 * then interrupted (Spotify, Apple Music pause), given back still low (they resume), then up again.
 * When iOS refuses to interrupt (Zenith in the background), the players it can reach are paused
 * directly ([MusicCenter], [SpotifyRemoteDuck]). One owner for tones, voice and
 * take-off, so one never releases the other's. Main thread only, but for [ensureActive] and [track].
 */
final class AudioFocus {
    static let shared = AudioFocus()

    private enum Held { case none, duck, pause }

    private let session = AVAudioSession.sharedInstance()
    private var generation = 0
    private var holders = 0
    private var pausers = 0
    private var held = Held.none
    /** The mixable session is on already ([ensureActive]): asking iOS again costs time for nothing. */
    private var mixable = false
    /** Around every change of the session, and of [held] and [mixable]. */
    private let sessionLock = NSRecursiveLock()
    private var duckedAt = Date.distantPast
    /**
     * Spotify on another device was asked to go down: it comes back once Zenith's sounds are done,
     * whatever became of the session (a call or Siri may have taken it meanwhile), as on Android.
     */
    private var remoteDucked = false
    private var abandon: DispatchWorkItem?
    private var toPause: DispatchWorkItem?
    private var toDuck: DispatchWorkItem?
    private var roadTimeout: DispatchWorkItem?
    /** Sentences that wait for the music to be paused before they start (see [acquire]). */
    private var ready: [() -> Void] = []
    /** Every player of the app's own sounds: the session is never handed back while one sounds. */
    private let players = NSHashTable<AVAudioPlayer>.weakObjects()
    private let playersLock = NSLock()

    static let holdMs = 900
    /** iOS's own duck ramp: the pause waits for the bottom of it. */
    static let fadeMs = 650
    /** Time for a paused player to start again, ducked, before the volume goes back up. */
    static let riseMs = 700

    /** One non-pausing hold, renewed by fixes. Never change the phone's media volume. */
    func roadMusic(_ on: Bool) {
        let had = roadTimeout != nil
        guard on || had else { return }
        cancel(&roadTimeout)
        guard on else { release(holdMs: 0); return }
        if !had {
            guard holders > 0 || remoteDucked || session.isOtherAudioPlaying || MusicCenter.shared.media?.playing == true else { return }
            let handingBack = holders == 0 && remoteDucked
            acquire()
            // The marker can arrive during an alert's delayed hand-over.
            if handingBack { toDuck = schedule(after: 0) { [weak self] in self?.duckNow() } }
        }
        roadTimeout = schedule(after: Double(Bridge.shared.musicTimeoutMs()) / 1000) { [weak self] in
            self?.roadMusic(false)
        }
    }

    /**
     * [pause]: the music must stop rather than duck (spoken alerts, when the driver asked for it).
     * [whenReady] runs once the music is paused (at once if it already is, or without [pause]): a
     * sentence waits for it, since the switch that pauses the music would cut it.
     */
    func acquire(pause: Bool = false, whenReady: (() -> Void)? = nil) {
        holders += 1
        cancel(&abandon)
        if held == .none {
            activate(.duck)
        } else if holders == 1 && held == .duck {
            // Still handing the session back (the duck already lifted): down again.
            activate(.duck)
        }
        // Spotify playing on the car or a speaker: lowered there too (it goes back up as soon as the
        // duck lifts, before the session is handed back).
        if holders == 1 {
            remoteDucked = true
            SpotifyRemoteDuck.duck()
        }
        guard pause else { whenReady?(); return }
        pausers += 1
        cancel(&toDuck)
        if held == .pause {
            // The session may still be waiting to be handed back when Spotify was already put back.
            SpotifyRemoteDuck.pause()
            whenReady?()
            return
        }
        if let whenReady { ready.append(whenReady) }
        if toPause == nil {
            // Ducked first: the music is already low when it stops, never a hard cut.
            let wait = max(0, Double(Self.fadeMs) / 1000 - Date().timeIntervalSince(duckedAt))
            toPause = schedule(after: wait) { [weak self] in self?.pauseNow(tries: 0) }
        }
    }

    /**
     * The music comes back [holdMs] after the last holder is done, unless another sound starts. The
     * last pausing holder gone while others remain, it plays on ducked after the same wait.
     */
    func release(pause: Bool = false, holdMs: Int = AudioFocus.holdMs) {
        holders = max(0, holders - 1)
        if pause { pausers = max(0, pausers - 1) }
        if pausers == 0 {
            cancel(&toPause)
            ready = []
        }
        if holders == 0 {
            cancel(&toDuck)
            cancel(&abandon)
            abandon = schedule(after: Double(holdMs) / 1000) { [weak self] in self?.releaseNow(tries: 0) }
        } else if pause && pausers == 0 {
            toDuck = schedule(after: Double(holdMs) / 1000) { [weak self] in self?.duckNow() }
        }
    }

    /**
     * Ducks for a sound of [durationMs] starting now, the music back [holdMs] after it. [pause]: the
     * music stops, and stays stopped until [holdMs] after the last of these sounds (danger beeps).
     */
    func duckFor(durationMs: Int, holdMs: Int = AudioFocus.holdMs, pause: Bool = false) {
        acquire(pause: pause)
        let current = generation
        let wait = Double(pause ? durationMs + holdMs : durationMs) / 1000
        DispatchQueue.main.asyncAfter(deadline: .now() + wait) { [weak self] in
            guard self?.generation == current else { return }
            if pause { self?.release(pause: true, holdMs: 0) } else { self?.release(holdMs: holdMs) }
        }
    }

    /**
     * Registers a player of Zenith's own sounds (any thread). Handing the session back (to let the
     * music up) stops every sound of the app on iOS, so it waits until none of them sounds.
     */
    func track(_ player: AVAudioPlayer) {
        playersLock.lock()
        players.add(player)
        playersLock.unlock()
    }

    private var sounding: Bool {
        playersLock.lock()
        defer { playersLock.unlock() }
        return players.allObjects.contains { $0.isPlaying }
    }

    /** The phone plays music, or did until Zenith took its place: a Bluetooth link is awake. */
    var musicAwake: Bool { held != .none || session.isOtherAudioPlaying }

    /** Bluetooth or CarPlay output: sounds start after a short silence (core SmartSound). Checked at each sound. */
    var bluetooth: Bool {
        session.currentRoute.outputs.contains { [.bluetoothA2DP, .bluetoothLE, .bluetoothHFP, .carAudio].contains($0.portType) }
    }

    /**
     * A mixable session (never touches the music) for sounds that must just play: button sounds,
     * the small window, the Canvas video. Nothing changes while an alert holds the session. Any thread.
     */
    func ensureActive() {
        sessionLock.lock()
        defer { sessionLock.unlock() }
        guard held == .none, !mixable else { return }
        do {
            try session.setCategory(.playback, mode: .default, options: [.mixWithOthers])
            try session.setActive(true)
            mixable = true
        } catch {
            NSLog("Zenith audio: mixable session: \(error)")
        }
    }

    private init() {
        // A call, Siri, or iOS restarting its audio services took the session away: it is no longer
        // held, whatever was believed, so the next alert asks for it again.
        let center = NotificationCenter.default
        center.addObserver(forName: AVAudioSession.interruptionNotification, object: nil, queue: .main) { [weak self] n in
            let began = (n.userInfo?[AVAudioSessionInterruptionTypeKey] as? UInt) == AVAudioSession.InterruptionType.began.rawValue
            if began { self?.sessionLost() }
        }
        center.addObserver(forName: AVAudioSession.mediaServicesWereResetNotification, object: nil, queue: .main) { [weak self] _ in
            self?.sessionLost()
        }
        // While Zenith was away, iOS may have taken the session without a word: asked for again.
        center.addObserver(forName: UIApplication.willEnterForegroundNotification, object: nil, queue: .main) { [weak self] _ in
            self?.forgetMixable()
        }
    }

    private func forgetMixable() {
        sessionLock.lock()
        mixable = false
        sessionLock.unlock()
    }

    /** The session went away: no longer held; Spotify on the car back up unless a sound still holds it. */
    private func sessionLost() {
        sessionLock.lock()
        held = .none
        mixable = false
        sessionLock.unlock()
        if holders == 0 { restoreRemote() }
    }

    /** End of a drive: everything given back now. */
    func shutdown() {
        generation += 1
        cancel(&roadTimeout)
        cancel(&abandon)
        cancel(&toPause)
        cancel(&toDuck)
        holders = 0
        pausers = 0
        ready = []
        releaseNow(tries: 0, atOnce: true)
    }

    // MARK: -

    private func activate(_ wanted: Held) {
        sessionLock.lock()
        defer { sessionLock.unlock() }
        mixable = false
        do {
            switch wanted {
            case .duck:
                // Mode .default, not .voicePrompt: the volume buttons stay on the media volume during an alert.
                // Only ducked: interruptSpokenAudio paused podcasts and videos, which never came back
                // when the session could not be handed over (a Canvas video or the small window playing).
                try session.setCategory(.playback, mode: .default, options: [.duckOthers])
                duckedAt = Date()
            case .pause:
                // Not mixable: the other app is interrupted (and resumes when this session ends).
                try session.setCategory(.playback, mode: .default, options: [])
            case .none:
                return
            }
            try session.setActive(true)
            held = wanted
        } catch {
            // In the background iOS may refuse to interrupt another app: the music stays ducked.
            NSLog("Zenith audio: \(wanted): \(error)")
            if wanted == .pause, held == .none { activate(.duck) }
        }
    }

    /**
     * iOS interrupts another app only when a non-mixable session becomes active. During a drive the
     * session is nearly always active already (the Canvas video, the small window, the button
     * sounds): switching its category alone left the music playing, ducked. So the session goes
     * inactive for an instant and comes back non-mixable, in a gap between Zenith's own sounds (the
     * switch would cut them); none found within 4 s, the music stays ducked.
     */
    private func pauseNow(tries: Int = 0) {
        toPause = nil
        guard pausers > 0 else { return }
        // Spotify on the car or a speaker needs no gap between our sounds.
        if tries == 0 { SpotifyRemoteDuck.pause() }
        if held != .pause {
            if sounding && tries < 130 {
                // Often: two danger beeps close together leave a very short gap.
                toPause = schedule(after: 0.03) { [weak self] in self?.pauseNow(tries: tries + 1) }
                return
            }
            if !sounding {
                sessionLock.lock()
                defer { sessionLock.unlock() }
                mixable = false
                try? session.setCategory(.playback, mode: .default, options: [])
                // Not told to resume (no notifyOthers): it is about to be interrupted.
                try? session.setActive(false)
                held = .none
                activate(.pause)
            }
        }
        if held != .pause {
            // Refused (Waze or Maps in front), or no gap found: the players themselves are asked.
            SpotifyRemoteDuck.pause(phoneToo: true)
            MusicCenter.shared.pauseForAlert()
        }
        let waiting = ready
        ready = []
        for run in waiting { run() }
    }

    /** Back from pause to duck: the paused player resumes on the hand-over, then ducks at once. */
    private func duckNow() {
        guard pausers == 0, holders > 0 else { return }
        // Handing the session over would cut a sound of ours: once they have rung out.
        if held == .pause && sounding {
            toDuck = schedule(after: 0.2) { [weak self] in self?.duckNow() }
            return
        }
        if roadTimeout != nil {
            SpotifyRemoteDuck.restore(keepLow: true)
            MusicCenter.shared.resumeAfterAlert()
        }
        guard held == .pause else { return }
        sessionLock.lock()
        defer { sessionLock.unlock() }
        mixable = false
        try? session.setActive(false, options: .notifyOthersOnDeactivation)
        held = .none
        activate(.duck)
    }

    /** The music back: paused, it first plays again ducked, then goes up ([atOnce]: end of the drive). */
    private func releaseNow(tries: Int, atOnce: Bool = false) {
        guard holders == 0 else { return }
        // Spotify on the car or a speaker goes back up now, never kept waiting for the hand-over below
        // (which can take seconds while a sound or a video still plays), and whatever became of the
        // session (a call or Siri may have taken it meanwhile).
        restoreRemote()
        sessionLock.lock()
        defer { sessionLock.unlock() }
        guard held != .none else { return }
        mixable = false
        // Stop ducking at once (the music rises while our last sounds ring out)…
        if held == .duck { try? session.setCategory(.playback, mode: .default, options: [.mixWithOthers]) }
        // …and hand the session back once none of them sounds: on iOS that would cut them dead.
        if sounding && tries < 120 {
            abandon = schedule(after: 0.2) { [weak self] in self?.releaseNow(tries: tries + 1, atOnce: atOnce) }
            return
        }
        do {
            let paused = held == .pause
            try session.setActive(false, options: .notifyOthersOnDeactivation)
            held = .none
            if paused && !atOnce {
                activate(.duck)
                abandon = schedule(after: Double(Self.riseMs) / 1000) { [weak self] in self?.releaseNow(tries: 0) }
            }
        } catch {
            // Something else still holds the output (a video): tried again in a moment.
            if tries < 130 {
                abandon = schedule(after: 0.4) { [weak self] in self?.releaseNow(tries: tries + 1, atOnce: atOnce) }
            } else {
                held = .none
            }
        }
    }

    private func restoreRemote() {
        guard remoteDucked else { return }
        remoteDucked = false
        SpotifyRemoteDuck.restore()
        MusicCenter.shared.resumeAfterAlert()
    }

    private func schedule(after seconds: Double, _ block: @escaping () -> Void) -> DispatchWorkItem {
        let work = DispatchWorkItem(block: block)
        DispatchQueue.main.asyncAfter(deadline: .now() + seconds, execute: work)
        return work
    }

    private func cancel(_ work: inout DispatchWorkItem?) {
        work?.cancel()
        work = nil
    }
}
