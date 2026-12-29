import SwiftUI
import UIKit

/** Colors and sizes of the music card and its backdrop. */
private enum MusicLook {
    static let dim = Zen.secondary
    static let liked = Color(red: 0x1E / 255, green: 0xD7 / 255, blue: 0x60 / 255)
    static let coverWell = Color(uiColor: UIColor { $0.userInterfaceStyle == .dark
        ? UIColor(red: 0x2C / 255, green: 0x2C / 255, blue: 0x30 / 255, alpha: 1)
        : UIColor(red: 0xE5 / 255, green: 0xE5 / 255, blue: 0xEA / 255, alpha: 1) })
    static let shape = RoundedRectangle(cornerRadius: 20, style: .continuous)
    /** The big player's height: a little lower than first drawn (the author: "un poil trop gros"). */
    static let bigHeight: CGFloat = 148
    /** How far the strip must travel for a swipe to change track (about 120 pt of finger). */
    static let swipeThreshold: CGFloat = 72
    /** The strip moves slower than the finger. */
    static let resistance: CGFloat = 0.6
    /** No second change within this delay: a quick double swipe skips one track, not two. */
    static let swipeCooldown: TimeInterval = 1

    /**
     * Opacity of the backdrop down the screen: nothing above a fifth, a faint tail, whole from the
     * middle of the screen, where the map has melted away.
     */
    static let mask: [FadeStop] = [(0, 0), (0.2, 0), (0.3, 0.5), (0.42, 1), (1, 1)]
    /**
     * Music mode: it rises higher, whole from a third of the screen, but still through a long soft
     * fade under the map's top (a hard edge up there would spoil the crossfade).
     */
    static let maskFocus: [FadeStop] = [(0, 0), (0.05, 0), (0.18, 0.5), (0.33, 1), (1, 1)]
    /**
     * Landscape, across the backdrop's own width (62 % of the scene from the right, read from its
     * inner edge, the left one): the reverse of the map's fade over the Canvas, stop for
     * stop on screen, so map and Canvas always add up to a whole picture, no dark seam between them.
     */
    static let landMask: [FadeStop] = [(0, 0), (0.13, 0.45), (0.31, 0.82), (0.45, 1), (1, 1)]
    /** Landscape music mode (85 % of the scene): the reverse of the map's music mode the same way. */
    static let landMaskFocus: [FadeStop] = [(0, 0), (0.07, 0), (0.227, 0.55), (0.38, 0.88), (0.6, 1)]
    /** Landscape, the music's page: the backdrop whole (as many stops as the masks above, to blend with them). */
    static let landWhole: [FadeStop] = [(0, 1), (0.1, 1), (0.25, 1), (0.5, 1), (1, 1)]

    /** The cover over the background, and how much more in music mode. */
    static func coverStrength(calm: Bool) -> Double { calm ? 0.3 : 0.62 }
    static let coverFocus = 0.3

    /**
     * The veil over the music for the speed and the buttons to stay readable, at the top, in the
     * middle and at the bottom; lighter in music mode. Kept light (13/11/2026, the author: "le Canvas
     * n'est pas assez visible").
     */
    static func veil(_ focus: Double) -> [Double] { [0.12 - 0.08 * focus, 0.24 - 0.12 * focus, 0.58 - 0.08 * focus] }
}

/**
 * Music controls under the alerts, for Spotify and Apple Music: title, artist and the buttons a
 * driver needs, on a glass strip over [MusicBackdrop]. A tap anywhere off the buttons opens the
 * player, the whole strip pressing in. Its [form] follows the moment ([Cockpit.Scene]): big when
 * stopped (title, artist, heart, progress, large buttons), a low strip on the road (no cover: the
 * Canvas is the picture; a thin line at the bottom follows the track), one line when fast or near
 * a radar. Without Premium, Spotify
 * takes no command from Zenith: the buttons dim. Swiping the strip changes track like on the lock
 * screen, to the left the next one, to the right the previous one; never by accident: only a long,
 * clearly sideways swipe counts, a tick and a label tell when it will, coming back before letting
 * go cancels it, and a second change waits a second. The strip moves under the finger as it swipes,
 * so the finger may end on a button: no button and no open fires after a swipe ([MediaSwipe]).
 */
struct MediaBar: View {
    let media: MediaInfo
    /** How much of it shows, by the moment. */
    var form: Cockpit.Player = .slim
    @State private var swipe: CGFloat = 0
    @State private var armed = false
    @State private var tracking = false
    @State private var drift: CGFloat = 0
    @State private var lastY: CGFloat = 0
    @State private var lastChange = Date.distantPast
    @GestureState private var dragging = false

    var body: some View {
        let reveal = min(1, abs(swipe) / MusicLook.swipeThreshold)
        let height: CGFloat = switch form {
        case .big: MusicLook.bigHeight
        case .slim: 58
        case .mini: 44
        }
        let corner: CGFloat = switch form {
        case .big: 28
        case .slim: 20
        case .mini: 22
        }
        let shape = RoundedRectangle(cornerRadius: corner, style: .continuous)
        ZStack {
            // What letting go will do, revealed on the side the strip leaves.
            if swipe != 0 {
                Text(swipe < 0 ? "Suivant ›" : "‹ Précédent")
                    .font(.system(size: 14, weight: .semibold))
                    .foregroundStyle(Zen.text.opacity(reveal >= 1 ? 0.95 : reveal * 0.5))
                    .padding(.horizontal, 18)
                    .frame(maxWidth: .infinity, alignment: swipe < 0 ? .trailing : .leading)
            }
            // One form fades into the next while the strip changes height.
            ZStack {
                switch form {
                case .big: big.transition(Moves.appear(from: Moves.leaveScale))
                case .slim: slim.transition(Moves.appear(from: Moves.leaveScale))
                case .mini: mini.transition(Moves.appear(from: Moves.leaveScale))
                }
            }
            .offset(x: swipe)
            .opacity(1 - min(0.6, abs(swipe) / (MusicLook.swipeThreshold * 2.5)))
        }
        .frame(maxWidth: .infinity)
        .frame(height: height)
        // The thin line along the bottom edge; the big player has its own bar.
        .overlay(alignment: .bottom) {
            if form == .slim {
                MediaProgressLine(progress: media.progress, playing: media.playing)
                    .transition(Moves.appear(from: Moves.leaveScale))
            }
        }
        .glass(shape)
        .clipShape(shape)
        .contentShape(shape)
        // The whole strip presses in and opens the player; its buttons answer for themselves.
        .tap(shape: shape, sound: nil, lift: 0.98) {
            guard MediaSwipe.still else { return }
            MusicCenter.shared.open()
        }
        .accessibilityHint("Ouvrir le lecteur")
        .simultaneousGesture(swipeGesture)
        .onChange(of: dragging) { _, now in
            // A swipe cut short by the system: the strip comes back all the same.
            if !now && swipe != 0 { settle() }
        }
        .animation(Moves.glide, value: form)
        .padding(.bottom, 10)
    }

    /** Stopped: there is time to read it and to touch it. */
    private var big: some View {
        VStack(spacing: 0) {
            HStack(spacing: 0) {
                words(title: .system(size: 19, weight: .bold), artist: .system(size: 14), artistLine: true)
                if let liked = media.liked {
                    MediaHeartButton(liked: liked)
                }
            }
            MediaProgressLine(progress: media.progress, playing: media.playing, thick: true)
                .clipShape(Capsule())
                .padding(.top, 8)
                .padding(.trailing, 8)
            Spacer(minLength: 0)
            HStack(spacing: 22) {
                previous
                MediaPlayButton(playing: media.playing, enabled: media.canControl, size: 56)
                next
            }
            .frame(maxWidth: .infinity)
            .padding(.trailing, 8)
        }
        .padding(EdgeInsets(top: 12, leading: 18, bottom: 10, trailing: 10))
        .frame(maxWidth: .infinity, maxHeight: .infinity)
    }

    /** On the road: one low strip. */
    private var slim: some View {
        HStack(spacing: 0) {
            words(title: .system(size: 15, weight: .semibold), artist: .system(size: 12), artistLine: false)
            previous
            MediaPlayButton(playing: media.playing, enabled: media.canControl, size: 44)
            next
        }
        .padding(.leading, 16)
        .padding(.trailing, 6)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
    }

    /** Fast or near a radar: one line, pause and next. */
    private var mini: some View {
        HStack(spacing: 0) {
            Text(media.artist.map { "\(media.title) · \($0)" } ?? media.title)
                .font(.system(size: 14, weight: .semibold))
                .foregroundStyle(Zen.text)
                .lineLimit(1)
                .contentTransition(.opacity)
                .shadow(color: Zen.halo.opacity(0.8), radius: 6)
                .frame(maxWidth: .infinity, alignment: .leading)
                .animation(Moves.fadeIn, value: media.id)
            MediaGlyphButton(
                symbol: media.playing ? "pause.fill" : "play.fill",
                label: media.playing ? "Pause" : "Lecture",
                enabled: media.canControl,
                sound: media.playing ? .pause : .play
            ) { MusicCenter.shared.playPause() }
            next
        }
        .padding(.leading, 16)
        .padding(.trailing, 2)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
    }

    private var previous: some View {
        MediaGlyphButton(symbol: "backward.fill", label: "Précédent", enabled: media.canControl) { MusicCenter.shared.previous() }
    }

    private var next: some View {
        MediaGlyphButton(symbol: "forward.fill", label: "Suivant", enabled: media.canControl) { MusicCenter.shared.next() }
    }

    /** The title over the artist; [artistLine]: the artist's line keeps its room when there is none. */
    private func words(title: Font, artist: Font, artistLine: Bool) -> some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(media.title)
                .font(title)
                .foregroundStyle(Zen.text)
                .lineLimit(1)
                .contentTransition(.opacity)
            if let name = media.artist ?? (artistLine ? " " : nil) {
                Text(name)
                    .font(artist)
                    .foregroundStyle(MusicLook.dim)
                    .lineLimit(1)
                    .contentTransition(.opacity)
            }
        }
        .shadow(color: Zen.halo.opacity(0.8), radius: 6)
        .frame(maxWidth: .infinity, alignment: .leading)
        .animation(Moves.fadeIn, value: media.id)
        .accessibilityElement(children: .combine)
    }

    private var swipeGesture: some Gesture {
        DragGesture(minimumDistance: 12)
            .updating($dragging) { _, state, _ in state = true }
            .onChanged { value in
                // The finger travels with the strip: whatever it lifts on stays quiet.
                if abs(value.translation.width) > 6 || abs(value.translation.height) > 6 { MediaSwipe.moved() }
                if !tracking {
                    tracking = true
                    drift = 0
                    lastY = 0
                }
                drift += abs(value.translation.height - lastY)
                lastY = value.translation.height
                let x = value.translation.width * MusicLook.resistance
                swipe = x
                let past = abs(x) >= MusicLook.swipeThreshold
                // A tick when the swipe would now change track; coming back cancels it.
                if past && !armed { UiSound.play(.tick) }
                armed = past
            }
            .onEnded { value in
                if abs(value.translation.width) > 6 || abs(value.translation.height) > 6 { MediaSwipe.moved() }
                let finger = abs(value.translation.width)
                let now = Date()
                // Sideways enough (a scroll or a fumble drifts up or down) and not right after a change.
                if finger * MusicLook.resistance >= MusicLook.swipeThreshold && drift < finger * 0.5
                    && now.timeIntervalSince(lastChange) > MusicLook.swipeCooldown {
                    lastChange = now
                    // The sound once the player took the change (no player any more: silent).
                    if UiSound.attempt({ if value.translation.width < 0 { MusicCenter.shared.next() } else { MusicCenter.shared.previous() } }) {
                        UiSound.play(.swipe)
                    }
                }
                settle()
            }
    }

    private func settle() {
        tracking = false
        armed = false
        withAnimation(Moves.arrive) { swipe = 0 }
    }
}

/**
 * Landscape: the music's own page, over the Canvas that has the whole panel (MusicPage in
 * MediaBar.kt). The title big, the artist, the progress and the buttons at the bottom; the speed
 * and the limit kept small in the top right corner; "‹ Carte" at the top left comes back to the
 * map (so does the cover in the dock).
 */
struct MusicPage: View {
    let media: MediaInfo
    let snapshot: Snapshot?
    /** Straight from each GPS fix, as the big speed. */
    let speed: Int?
    let onBack: () -> Void

    var body: some View {
        let limit = snapshot?.limitKmh
        let words = RoundedRectangle(cornerRadius: 12, style: .continuous)
        ZStack {
            LinearGradient(
                stops: [
                    .init(color: Zen.background.opacity(0.25), location: 0),
                    .init(color: Zen.background.opacity(0), location: 0.3),
                    .init(color: Zen.background.opacity(0), location: 0.5),
                    .init(color: Zen.background.opacity(0.7), location: 1),
                ],
                startPoint: .top,
                endPoint: .bottom
            )
            .allowsHitTesting(false)
            Text(verbatim: "‹ Carte")
                .font(.system(size: 15, weight: .semibold))
                .foregroundStyle(Zen.text)
                .lineLimit(1)
                .fixedSize()
                .padding(.horizontal, 16)
                .frame(height: 42)
                .glass(Capsule())
                .tap(shape: Capsule(), sound: .close, action: onBack)
                .padding(14)
                .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
            // The speed stays in sight, small: the page is for the music, the road goes on.
            HStack(spacing: 0) {
                Text(verbatim: speed.map { "\($0)" } ?? "--")
                    .font(.system(size: 22, weight: .bold).monospacedDigit())
                    .foregroundStyle(DriveScreen.Ink.speed(speed, limit))
                Text(verbatim: " km/h")
                    .font(.system(size: 12))
                    .foregroundStyle(Zen.dim)
                if let limit {
                    DriveScreen.LimitSign(limit: limit, uncertain: snapshot?.limitSource?.isGuess == true, size: 32, rain: RainBadge.kind(snapshot))
                        .padding(.leading, 10)
                }
            }
            .padding(.leading, 14)
            .padding(.trailing, limit != nil ? 5 : 14)
            .frame(height: 42)
            .glass(Capsule())
            .padding(14)
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topTrailing)
            VStack(spacing: 0) {
                HStack(spacing: 0) {
                    VStack(alignment: .leading, spacing: 0) {
                        Text(media.title)
                            .font(.system(size: 28, weight: .bold))
                            .foregroundStyle(Zen.text)
                            .lineLimit(1)
                            .contentTransition(.opacity)
                        Text(media.artist ?? " ")
                            .font(.system(size: 17))
                            .foregroundStyle(MusicLook.dim)
                            .lineLimit(1)
                            .contentTransition(.opacity)
                    }
                    .shadow(color: Zen.halo.opacity(0.8), radius: 8)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .animation(Moves.fadeIn, value: media.id)
                    .contentShape(words)
                    .tap(shape: words, sound: nil, lift: 0.98) { MusicCenter.shared.open() }
                    .accessibilityElement(children: .combine)
                    .accessibilityHint("Ouvrir le lecteur")
                    if let liked = media.liked {
                        MediaHeartButton(liked: liked)
                    }
                }
                MediaProgressLine(progress: media.progress, playing: media.playing, thick: true)
                    .clipShape(Capsule())
                    .padding(.top, 12)
                HStack(spacing: 30) {
                    MediaGlyphButton(symbol: "backward.fill", label: "Précédent", enabled: media.canControl, size: 21) { MusicCenter.shared.previous() }
                    MediaPlayButton(playing: media.playing, enabled: media.canControl, size: 64)
                    MediaGlyphButton(symbol: "forward.fill", label: "Suivant", enabled: media.canControl, size: 21) { MusicCenter.shared.next() }
                }
                .frame(maxWidth: .infinity)
                .padding(.top, 10)
            }
            .padding(.horizontal, 28)
            .padding(.vertical, 18)
            .frame(maxWidth: 640)
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .bottom)
        }
    }
}

/** Under the cover in the landscape dock: the next track, one touch, without opening anything. */
struct DockNext: View {
    let width: CGFloat
    let enabled: Bool

    var body: some View {
        Image(systemName: "forward.fill")
            .font(.system(size: 14, weight: .semibold))
            .foregroundStyle(Zen.text)
            .opacity(enabled ? 1 : 0.35)
            .frame(width: width, height: 30)
            .glass(Capsule())
            .tap(enabled: enabled, shape: Capsule(), lift: 1.1) { MusicCenter.shared.next() }
            .accessibilityLabel("Titre suivant")
    }
}

/**
 * In the music card's place while nothing plays (or before the player is found): says to start the
 * music, and a tap opens the music app (MusicCenter.openMusicApp). Same strip as [MediaBar]
 * (MusicPrompt in MediaBar.kt).
 */
struct MusicPrompt: View {
    var compact = false

    var body: some View {
        let cover: CGFloat = compact ? 40 : 52
        let note = RoundedRectangle(cornerRadius: 10, style: .continuous)
            .fill(MusicLook.coverWell)
            .frame(width: cover, height: cover)
            .overlay {
                Image(systemName: "music.note")
                    .font(.system(size: cover * 0.42, weight: .semibold))
                    .foregroundStyle(Zen.text.opacity(0.85))
            }
        let words = VStack(alignment: .leading, spacing: 2) {
            Text("Lance ta musique")
                .font(.system(size: compact ? 15 : 16, weight: .semibold))
                .foregroundStyle(Zen.text)
                .lineLimit(1)
            Text("Spotify ou Apple Music · touche pour ouvrir")
                .font(.system(size: compact ? 12 : 13))
                .foregroundStyle(MusicLook.dim)
                .lineLimit(1)
        }
        .shadow(color: Zen.halo.opacity(0.8), radius: 6)
        .frame(maxWidth: .infinity, alignment: .leading)
        HStack(spacing: compact ? 10 : 12) {
            note
            words
        }
        .padding(.horizontal, 12)
        .frame(maxWidth: .infinity)
        .frame(height: compact ? 58 : 72)
        .glass(MusicLook.shape)
        .clipShape(MusicLook.shape)
        .contentShape(MusicLook.shape)
        .tap(shape: MusicLook.shape, sound: nil, lift: 0.98) { MusicCenter.shared.openMusicApp() }
        .accessibilityElement(children: .combine)
        .accessibilityHint("Ouvrir l'appli de musique")
        .padding(.bottom, 10)
    }
}

/**
 * The strip was just dragged: a button under the finger (it travelled with the strip) must not fire
 * as it lifts, nor the strip open the player. Main thread.
 */
enum MediaSwipe {
    private static var lastMove = Date.distantPast

    static func moved() { lastMove = Date() }

    /** No drag for a moment: a tap is a tap. */
    static var still: Bool { Date().timeIntervalSince(lastMove) > 0.35 }

    /** [action], then its [sound] once it worked, unless the strip was just dragged. */
    static func tap(_ sound: UiSound.Kind?, _ action: @escaping () -> Void) -> () -> Void {
        {
            guard still else { return }
            if UiSound.attempt(action) {
                if let sound { UiSound.play(sound) }
            } else {
                UiSound.refused()
            }
        }
    }
}

/**
 * Thin line along the bottom edge ([thick]: the bar of the big player); redrawn four times a
 * second while playing, never laid out again. No [progress] (radio, live): the empty track alone.
 */
private struct MediaProgressLine: View {
    let progress: PlaybackProgress?
    let playing: Bool
    var thick = false

    var body: some View {
        TimelineView(.animation(minimumInterval: 0.25, paused: !playing || progress == nil)) { timeline in
            Canvas { context, size in
                context.fill(Path(CGRect(origin: .zero, size: size)), with: .color(Zen.text.opacity(0.16)))
                if let progress {
                    let done = size.width * progress.fraction(at: timeline.date, playing: playing)
                    context.fill(Path(CGRect(x: 0, y: 0, width: done, height: size.height)), with: .color(Zen.text.opacity(0.85)))
                }
            }
        }
        .frame(height: thick ? 4 : 3)
        .allowsHitTesting(false)
    }
}

/** Previous or next: a big touch target, a small symbol; dimmed while the player takes no command. */
private struct MediaGlyphButton: View {
    let symbol: String
    let label: String
    let enabled: Bool
    var sound: UiSound.Kind = .tap
    /** The symbol's size; the touch target stays 44. */
    var size: CGFloat = 17
    let action: () -> Void

    var body: some View {
        Image(systemName: symbol)
            .font(.system(size: size, weight: .semibold))
            .foregroundStyle(Zen.text)
            .opacity(enabled ? 1 : 0.35)
            .frame(width: 44, height: 44)
            .contentShape(Circle())
            .tap(enabled: enabled, shape: Circle(), sound: nil, lift: 1.15, action: MediaSwipe.tap(sound, action))
            .accessibilityLabel(label)
    }
}

/** Play / pause, the main button: a white disc; the symbol turns into the other one. */
private struct MediaPlayButton: View {
    let playing: Bool
    let enabled: Bool
    var size: CGFloat = 48

    var body: some View {
        Color.clear
            .glass(Circle(), color: Zen.prominent)
            .padding(3)
            .overlay {
                Image(systemName: playing ? "pause.fill" : "play.fill")
                    .font(.system(size: size * 17 / 48, weight: .bold))
                    .foregroundStyle(Zen.onProminent)
                    // The triangle's weight sits left of its box: nudged to look centered.
                    .offset(x: playing ? 0 : 1.5)
                    .contentTransition(.symbolEffect(.replace))
            }
            .animation(Moves.touch, value: playing)
            .frame(width: size, height: size)
            .opacity(enabled ? 1 : 0.35)
            .tap(
                enabled: enabled,
                shape: Circle(),
                sound: nil,
                lift: 1.12,
                glow: PressShade,
                action: MediaSwipe.tap(playing ? .pause : .play) { MusicCenter.shared.playPause() }
            )
            .accessibilityLabel(playing ? "Pause" : "Lecture")
    }
}

/** Spotify's Liked Songs: outlined heart, green and filled once liked, bouncing as it changes. */
private struct MediaHeartButton: View {
    let liked: Bool

    var body: some View {
        Image(systemName: liked ? "heart.fill" : "heart")
            .font(.system(size: 19, weight: .semibold))
            .foregroundStyle(liked ? MusicLook.liked : Zen.text)
            .contentTransition(.symbolEffect(.replace))
            .symbolEffect(.bounce, value: liked)
            .animation(Moves.pop, value: liked)
            .frame(width: 44, height: 44)
            .contentShape(Circle())
            .tap(
                shape: Circle(),
                sound: nil,
                lift: 1.15,
                action: MediaSwipe.tap(liked ? .unlike : .like) { MusicCenter.shared.toggleLike() }
            )
            .accessibilityLabel(liked ? "Retirer des titres likés" : "Ajouter aux titres likés")
    }
}

/**
 * The music's mood at the scale of the screen: the Canvas video, else the blurred cover, rising
 * from the bottom under the map. [focus] 0…1: music mode. [calm]: an alert, it fades further.
 */
struct MusicBackdrop: View {
    let media: MediaInfo
    let canvas: Bool
    let calm: Bool
    var focus: Double = 0
    /** Landscape: from the right, under the speed, beside the map. */
    var fromRight: Bool = false
    /** Landscape, the music's page (0 to 1): no fade at all, the video has the whole panel. */
    var whole: Double = 0
    /** The video is seen playing, or not any more. */
    var onVideo: (Bool) -> Void = { _ in }

    /** The file whose first frame is up: the video fades in only then, never onto black. */
    @State private var shownFile: URL? = nil

    var body: some View {
        let file = canvas ? MusicCenter.shared.canvasFile : nil
        let videoUp = file != nil && shownFile == file
        let videoAlpha = videoUp ? min(1, (calm ? 0.45 : 1) + 0.15 * focus) : 0
        let artAlpha = min(1, MusicLook.coverStrength(calm: calm) + MusicLook.coverFocus * focus)
        let veil = MusicLook.veil(focus)
        ZStack {
            if let art = media.art {
                // A tiny copy upscaled is already soft; the blur smooths it out.
                Color.clear
                    .overlay {
                        Image(uiImage: CoverWash.of(art))
                            .resizable()
                            .interpolation(.medium)
                            .scaledToFill()
                    }
                    .blur(radius: Fluid.shared.level.blur ? 24 : 0, opaque: true)
                    .opacity(artAlpha)
                    .animation(Moves.drift, value: calm)
            }
            if let file {
                CanvasVideo(file: file, playing: media.playing) { shownFile = file }
                    .opacity(videoAlpha)
                    .animation(Moves.drift, value: videoAlpha)
            }
            LinearGradient(
                stops: [
                    .init(color: Zen.background.opacity(veil[0]), location: 0),
                    .init(color: Zen.background.opacity(veil[1]), location: 0.5),
                    .init(color: Zen.background.opacity(veil[2]), location: 1),
                ],
                startPoint: .top,
                endPoint: .bottom
            )
        }
        .clipped()
        .backdropFade(focus: focus, fromRight: fromRight, whole: whole)
        .allowsHitTesting(false)
        .accessibilityHidden(true)
        .onChange(of: videoUp && media.playing, initial: true) { _, plays in onVideo(plays) }
        .onDisappear { onVideo(false) }
    }
}

/**
 * The same picture as [MusicBackdrop] under the map's mask, for [MusicStill]: [map], the map's stops
 * over the same place. Landscape: [fromRight], the backdrop on [width] of the panel; [whole], the
 * music's page.
 */
func backdropStill(map: [FadeStop], calm: Bool, focus: Double, dim: Double, fromRight: Bool = false, width: CGFloat = 1, whole: Bool = false) -> StillFade {
    let own: [FadeStop] = whole ? [(0, 1), (1, 1)]
        : fromRight ? within(blendStops(MusicLook.landMask, MusicLook.landMaskFocus, focus), from: 1 - width, k: width, after: 1)
        : blendStops(MusicLook.mask, MusicLook.maskFocus, focus)
    return StillFade(
        across: fromRight,
        map: whole ? [(0, 0), (1, 0)] : map,
        own: own,
        strength: min(1, MusicLook.coverStrength(calm: calm) + MusicLook.coverFocus * focus),
        veil: MusicLook.veil(focus),
        dim: dim
    )
}

private extension View {
    /**
     * The top fades to transparent (a mask, not a black band): faint high up, whole where the map
     * has gone. In landscape it comes in from the right instead, beside the map; [whole], no fade.
     */
    @ViewBuilder
    func backdropFade(focus: Double, fromRight: Bool, whole: Double) -> some View {
        if fromRight {
            horizontalFade(blendStops(blendStops(MusicLook.landMask, MusicLook.landMaskFocus, focus), MusicLook.landWhole, whole))
        } else {
            verticalFade(blendStops(MusicLook.mask, MusicLook.maskFocus, focus))
        }
    }
}

/** A 24-pixel-wide copy of the cover: upscaled, it is a soft wash of its colors. */
@MainActor
private enum CoverWash {
    private static var last: (source: UIImage, wash: UIImage)?

    static func of(_ art: UIImage) -> UIImage {
        if let last, last.source === art { return last.wash }
        let width: CGFloat = 24
        let ratio = art.size.width > 0 ? art.size.height / art.size.width : 1
        let size = CGSize(width: width, height: min(48, max(1, (width * ratio).rounded())))
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        format.opaque = true
        let wash = UIGraphicsImageRenderer(size: size, format: format).image { _ in
            art.draw(in: CGRect(origin: .zero, size: size))
        }
        last = (art, wash)
        return wash
    }
}
