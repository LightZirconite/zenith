import Foundation
import ZenithCore

/**
 * Spotify lowered, then paused (setting), on another device (Spotify Connect: the car's head unit, a
 * speaker) while Zenith speaks, then put back: iOS's ducking only reaches what this phone plays. Same rules as Android
 * (core SpotifyDuck): only another device that takes volume commands, music playing, Premium
 * (Spotify refuses otherwise); never put back if the driver changed the volume meanwhile. Calls run
 * one after the other, off the alert's way (fire and forget). Main thread.
 */
enum SpotifyRemoteDuck {
    private static var ducked: (deviceId: String, before: Int32, to: Int32)?
    private static var last: Task<Void, Never>?
    /** The player as read when the last alert began. */
    private static var seen: (PlayerState, PlayerState.Device)?
    /** The device Zenith paused, until it plays again. */
    private static var pausedOn: String?
    /** An alert wants the music stopped: a pause that waited for the network until its end is dropped. */
    private static var pauseWanted = false
    private static let playTries = 4

    /** Counts the ducks asked: a way back up stops as soon as a newer one comes. */
    private static var turn = 0

    /** Zenith starts speaking (the first sound holds the session). A way back up under way stops and goes down again. */
    static func duck() {
        turn += 1
        chain {
            if let d = ducked {
                // Already lowered, or its way back up was cut short: down to the same level again.
                let to = Bridge.shared.spotifyDuckedVolume(current: d.before)
                if d.to != to, let answer = await setVolume(to, d.deviceId), (200..<300).contains(answer.status) {
                    ducked = (d.deviceId, d.before, to)
                }
                return
            }
            seen = await activeDevice()
            guard let found = seen, let id = found.1.id, let volume = found.1.volumePercent else { return }
            let (player, device) = found
            let premium: Int32 = SpotifyAuth.shared.premium.map { $0 ? 1 : 0 } ?? -1
            guard Bridge.shared.spotifyShouldDuck(
                deviceType: device.type, supportsVolume: device.supportsVolume ?? false,
                playing: player.isPlaying ?? false, premium: premium
            ) else { return }
            let to = Bridge.shared.spotifyDuckedVolume(current: Int32(volume))
            guard to < volume, let answer = await setVolume(to, id) else { return }
            if answer.status == 403 { SpotifyAuth.shared.notePremium(false) }
            if (200..<300).contains(answer.status) { ducked = (id, Int32(volume), to) }
        }
    }

    /**
     * The music is low by now: the device stops, for an alert that pauses the music (setting).
     * [phoneToo]: iOS refused to interrupt this phone's own music, Spotify is asked instead.
     */
    static func pause(phoneToo: Bool = false) {
        pauseWanted = true
        chain {
            guard pauseWanted, pausedOn == nil, let (player, device) = seen, let id = device.id else { return }
            let premium: Int32 = SpotifyAuth.shared.premium.map { $0 ? 1 : 0 } ?? -1
            guard Bridge.shared.spotifyShouldPause(
                deviceType: device.type, playing: player.isPlaying ?? false, premium: premium, phoneToo: phoneToo
            ), let answer = await playback("pause", id), (200..<300).contains(answer.status) else { return }
            pausedOn = id
            MusicCenter.shared.spotifyMoved()
        }
    }

    /** The driver touched play or pause meanwhile: the music is not started again for them. */
    static func forgetPause() {
        pausedOn = nil
    }

    /**
     * Zenith is done: a paused device plays again, still low, then goes back to its volume in a short
     * fade (core SpotifyDuck.rampUp), unless the driver changed it meanwhile.
     */
    static func restore(keepLow: Bool = false) {
        pauseWanted = false
        let mine = turn
        chain {
            guard (!keepLow && ducked != nil) || pausedOn != nil else { return }
            let active = await activeDevice()
            // Zenith speaks again already: the end of that alert puts everything back.
            guard await playAgain(active, turn: mine) else { return }
            guard !keepLow, let d = ducked else { return }
            let now = active.flatMap { $0.1.id == d.deviceId ? $0.1.volumePercent : nil } ?? -1
            let back = Bridge.shared.spotifyRestoreVolume(before: d.before, duckedTo: d.to, now: Int32(now))
            guard back >= 0 else {
                ducked = nil
                return
            }
            var sent = d.to
            for step in Bridge.shared.spotifyRampUp(from: d.to, to: back) {
                let volume = Int32(step.intValue)
                if turn != mine {
                    // Zenith speaks again: the next duck takes it down from here.
                    ducked = (d.deviceId, d.before, sent)
                    return
                }
                guard let answer = await setVolume(volume, d.deviceId), (200..<300).contains(answer.status) else { break }
                sent = volume
                try? await Task.sleep(nanoseconds: UInt64(Bridge.shared.spotifyRampStepMs()) * 1_000_000)
            }
            ducked = nil
        }
    }

    /** Plays again on the device Zenith paused, trying a few times; false when a new alert came first. */
    @MainActor
    private static func playAgain(_ active: (PlayerState, PlayerState.Device)?, turn mine: Int) async -> Bool {
        for _ in 0..<playTries {
            guard let id = pausedOn else { return true }
            if pauseWanted || turn != mine { return false }
            var done = !Bridge.shared.spotifyShouldResume(pausedOn: id, activeOn: active?.1.id)
            // 403: Spotify says it plays already.
            if !done, let answer = await playback("play", id) { done = (200..<300).contains(answer.status) || answer.status == 403 }
            if done {
                pausedOn = nil
                MusicCenter.shared.spotifyMoved()
                return true
            }
            try? await Task.sleep(nanoseconds: 1_000_000_000)
        }
        pausedOn = nil
        return true
    }

    @MainActor
    private static func playback(_ verb: String, _ deviceId: String) async -> SpotifyAnswer? {
        let answer = await SpotifyAuth.shared.request("PUT", "/v1/me/player/\(verb)", query: [("device_id", deviceId)])
        if let answer, answer.status == 403, answer.reason == "PREMIUM_REQUIRED" { SpotifyAuth.shared.notePremium(false) }
        return answer
    }

    private static func chain(_ work: @escaping @MainActor () async -> Void) {
        guard SpotifyAuth.shared.connected else { return }
        let previous = last
        last = Task { @MainActor in
            await previous?.value
            await work()
        }
    }

    @MainActor
    private static func activeDevice() async -> (PlayerState, PlayerState.Device)? {
        guard let answer = await SpotifyAuth.shared.request("GET", "/v1/me/player"), answer.status == 200,
              let player = try? JSONDecoder().decode(PlayerState.self, from: answer.data),
              let device = player.device else { return nil }
        return (player, device)
    }

    @MainActor
    private static func setVolume(_ percent: Int32, _ deviceId: String) async -> SpotifyAnswer? {
        await SpotifyAuth.shared.request("PUT", "/v1/me/player/volume", query: [("volume_percent", String(percent)), ("device_id", deviceId)])
    }

    /** The part of GET /v1/me/player read here. */
    private struct PlayerState: Decodable {
        struct Device: Decodable {
            let id: String?
            let type: String?
            let volumePercent: Int?
            let supportsVolume: Bool?

            enum CodingKeys: String, CodingKey {
                case id, type
                case volumePercent = "volume_percent"
                case supportsVolume = "supports_volume"
            }
        }

        let isPlaying: Bool?
        let device: Device?

        enum CodingKeys: String, CodingKey {
            case isPlaying = "is_playing"
            case device
        }
    }
}
