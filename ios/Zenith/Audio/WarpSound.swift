import AVFoundation
import Foundation
import ZenithCore

/**
 * The flight's sounds, synthesized like the alert tones (no assets): the engines spooling up at
 * Start, a low hum looping while the GPS searches, a soft "tac" at each satellite locked, then the
 * arrival: a deep tone swelling at the lock-on, the rush of the jump ending in a round deep boom
 * and a warm chord as the map appears. At the end of a drive, the way back: a soft breath falling
 * away and the chord of home.
 *
 * The music steps aside for the flight through [AudioFocus], the app's one audio session: it slides
 * down at Start, with the animation, stays low under the flight and rises again from the boom. On
 * iOS it is ducked, not paused as on Android: a paused player only plays again once the session is
 * handed back, which stops every sound of the app, so the music came back seconds after the landing.
 * A flight cut short fades its sounds out first: nothing ever ends dead. The sounds follow the media volume
 * like the interface sounds ([Cockpit.uiGain]). Main thread.
 */
final class WarpSound {
    static let shared = WarpSound()

    /** The synthesized sounds, as WAV files in memory: built once, kept across [release]. */
    private struct Waves {
        let engage: Data
        let hum: Data
        let locks: [Data]
        let arrive: Data
        let homecoming: Data
    }

    private var waves: Waves?
    private var preparing = false
    private var engagePlayer: AVAudioPlayer?
    private var humPlayer: AVAudioPlayer?
    private var lockPlayers: [AVAudioPlayer?] = []

    /** The arrival or the way back now playing, a fresh player each time so its clock starts at zero. */
    private var moment: AVAudioPlayer?
    private var momentKind: FlightSound?
    private var momentHeard: Date?

    /** [musicAway] asked, [musicBack] not yet. */
    private var away = false
    /** The music ducked for the flight: our hold on [AudioFocus]. */
    private var duckHeld = false
    /** The next step of the music's way back, waiting. */
    private var musicStep: DispatchWorkItem?

    private var humWanted = false
    private var humLevel = WarpSound.humBase
    private var humStop: DispatchWorkItem?

    /** Builds the sounds off the main thread; anything asked before is silently skipped. Safe to call again. */
    func prepare() {
        if let waves {
            if engagePlayer == nil { load(waves) }
            return
        }
        guard !preparing else { return }
        preparing = true
        DispatchQueue.global(qos: .userInitiated).async {
            let built = Waves(
                engage: WarpSound.wave(0),
                hum: WarpSound.wave(1),
                locks: (4...7).map { WarpSound.wave(Int32($0)) },
                arrive: WarpSound.wave(2),
                homecoming: WarpSound.wave(3)
            )
            DispatchQueue.main.async {
                self.preparing = false
                self.waves = built
                self.load(built)
            }
        }
    }

    /** "Démarrer": the engines. */
    func engage() { replay(engagePlayer) }

    /** Satellite [n] (1 to 4) locked: a soft "tac", a step higher each time. */
    func lock(_ n: Int) {
        guard lockPlayers.indices.contains(n - 1) else { return }
        replay(lockPlayers[n - 1])
    }

    /** The lock-on, the jump and the boom, in one sound: the pictures follow it ([heardAt]). */
    func arrive() { play(.arrive, waves?.arrive) }

    /** The way back at the end of a drive; the music ducks a moment under it. */
    func homecoming() {
        // A flight cut short just before (the music still on its way back): given back now, so it
        // does not tear the way back's session down in the middle of it.
        if duckHeld { giveBack() }
        // Until the sound has died away: ending the duck stops whatever still sounds.
        AudioFocus.shared.duckFor(
            durationMs: Int((WarpSound.homecomingSeconds * 1_000).rounded()) - WarpSound.homecomingHoldMs,
            holdMs: WarpSound.homecomingHoldMs
        )
        play(.homecoming, waves?.homecoming)
    }

    /**
     * When the first sample of [kind] reaches the ear: when it was started, plus the output's delay
     * (Bluetooth or CarPlay included, as iOS reports it), believed up to 350 ms.
     */
    func heardAt(_ kind: FlightSound) -> Date? {
        guard moment != nil, momentKind == kind else { return nil }
        return momentHeard
    }

    /** At Start: the music slides down with the animation and stays low under the flight. */
    func musicAway() {
        guard !away else { return }
        away = true
        cancelStep()
        if !duckHeld {
            duckHeld = true
            AudioFocus.shared.acquire()
        }
    }

    /**
     * At the boom (or after a long search): the music stays low under the chord a moment, then rises;
     * [AudioFocus] hands the session back only once the flight's sounds have rung out.
     */
    func musicBack() {
        guard away else { return }
        away = false
        cancelStep()
        guard duckHeld else { return }
        duckHeld = false
        AudioFocus.shared.release(holdMs: WarpSound.musicRiseMs)
    }

    /** Flight cut short: the music comes back at once, the flight's sounds fading out just before. */
    func musicNow() {
        away = false
        cancelStep()
        guard duckHeld else { return }
        let sounding = playing
        if sounding.isEmpty {
            giveBack()
            return
        }
        for player in sounding { player.setVolume(0, fadeDuration: WarpSound.cutFade) }
        step(after: WarpSound.cutFade) { [weak self] in self?.giveBack() }
    }

    /** The hum while searching, looping. */
    func startHum() {
        humWanted = true
        humStop?.cancel()
        humStop = nil
        guard let hum = humPlayer else { return }
        AudioFocus.shared.ensureActive()
        humLevel = WarpSound.humBase * gain()
        if hum.isPlaying {
            hum.setVolume(humLevel, fadeDuration: 0.1)
        } else {
            hum.volume = humLevel
            hum.play()
        }
    }

    /** The hum dies away over [ms] instead of stopping dead. */
    func fadeHum(ms: Int = 700) {
        humWanted = false
        guard let hum = humPlayer, hum.isPlaying else { return }
        let seconds = Double(ms) / 1_000
        hum.setVolume(0, fadeDuration: seconds)
        humStop?.cancel()
        let work = DispatchWorkItem { [weak self] in
            guard let self, !self.humWanted else { return }
            self.humPlayer?.pause()
        }
        humStop = work
        DispatchQueue.main.asyncAfter(deadline: .now() + seconds, execute: work)
    }

    func release() {
        humWanted = false
        humStop?.cancel()
        humStop = nil
        for player in all { player.stop() }
        engagePlayer = nil
        humPlayer = nil
        lockPlayers = []
        moment = nil
        momentKind = nil
        momentHeard = nil
        musicNow()
    }

    // MARK: - Music

    /** Our holds on the music given back now (whatever still sounds is silent by then). */
    private func giveBack() {
        cancelStep()
        for player in playing { player.stop() }
        if duckHeld {
            duckHeld = false
            AudioFocus.shared.release(holdMs: 0)
        }
        step(after: WarpSound.settleSeconds) { [weak self] in self?.resumeHum() }
    }

    /** Still searching once the music is back: the hum comes in again over it, softly. */
    private func resumeHum() {
        guard humWanted, let hum = humPlayer, !hum.isPlaying else { return }
        AudioFocus.shared.ensureActive()
        humLevel = WarpSound.humBase * gain()
        hum.volume = 0
        hum.play()
        hum.setVolume(humLevel, fadeDuration: 0.6)
    }

    private func step(after seconds: TimeInterval, _ block: @escaping () -> Void) {
        musicStep?.cancel()
        let work = DispatchWorkItem(block: block)
        musicStep = work
        DispatchQueue.main.asyncAfter(deadline: .now() + seconds, execute: work)
    }

    private func cancelStep() {
        musicStep?.cancel()
        musicStep = nil
    }

    // MARK: - Players

    private var all: [AVAudioPlayer] {
        ([engagePlayer, humPlayer, moment] + lockPlayers).compactMap { $0 }
    }

    private var playing: [AVAudioPlayer] { all.filter { $0.isPlaying } }

    private func load(_ waves: Waves) {
        engagePlayer = WarpSound.player(waves.engage)
        humPlayer = WarpSound.player(waves.hum)
        humPlayer?.numberOfLoops = -1
        lockPlayers = waves.locks.map { WarpSound.player($0) }
    }

    /** Turned down when the media volume is high (car head unit), like the interface sounds. */
    private func gain() -> Float {
        Cockpit.uiGain(volume: AVAudioSession.sharedInstance().outputVolume)
    }

    private func play(_ kind: FlightSound, _ wav: Data?) {
        guard let wav, let player = try? AVAudioPlayer(data: wav, fileTypeHint: AVFileType.wav.rawValue) else { return }
        moment?.stop()
        AudioFocus.shared.ensureActive()
        player.volume = gain()
        player.prepareToPlay()
        AudioFocus.shared.track(player)
        moment = player
        momentKind = kind
        let session = AVAudioSession.sharedInstance()
        let lag = min(max(session.outputLatency + session.ioBufferDuration, 0), WarpSound.maxLag)
        let started = Date()
        player.play()
        momentHeard = started.addingTimeInterval(lag)
    }

    private func replay(_ player: AVAudioPlayer?) {
        guard let player else { return }
        AudioFocus.shared.ensureActive()
        player.volume = gain()
        player.currentTime = 0
        player.play()
    }

    private static func player(_ wav: Data) -> AVAudioPlayer? {
        let player = try? AVAudioPlayer(data: wav, fileTypeHint: AVFileType.wav.rawValue)
        player?.prepareToPlay()
        if let player { AudioFocus.shared.track(player) }
        return player
    }

    // MARK: - Waves

    /** The hum's own level, under the other flight sounds. */
    private static let humBase: Float = 0.55

    /** After the music comes back, it stays low this long before rising. */
    private static let musicRiseMs = 800

    /** A sound heard later than this after it was started is not believed. */
    private static let maxLag: TimeInterval = 0.35

    /** Fade of the flight's sounds before the music takes the session back. */
    private static let cutFade: TimeInterval = 0.25

    /** After a hand-back, the time for iOS to finish it before a sound starts again. */
    private static let settleSeconds: TimeInterval = 0.2

    /** The way back's sound, its tail included. */
    private static let homecomingSeconds = Double(HOMECOMING_MS) / 1_000 + 0.8
    private static let homecomingHoldMs = 500

    private static func wave(_ index: Int32) -> Data {
        let wave = Bridge.shared.flightAudio(index: index)
        var samples = [Int16](repeating: 0, count: Int(wave.count))
        samples.withUnsafeMutableBytes { bytes in
            wave.write(buffer: bytes.baseAddress, byteCount: Int32(bytes.count))
        }
        return Synth.wav(samples, rate: Int(wave.rate), channels: 1)
    }
}
