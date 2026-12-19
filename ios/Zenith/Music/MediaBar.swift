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
     * Landscape, across the backdrop's own width (62 % of the screen from the left, read from its
     * inner edge and mirrored when drawn): the reverse of the map's fade over the Canvas, stop for
     * stop on screen, so map and Canvas always add up to a whole picture, no dark seam between them.
     */
    static let landMask: [FadeStop] = [(0, 0), (0.13, 0.45), (0.31, 0.82), (0.45, 1), (1, 1)]
    /** Landscape music mode (85 % of the screen): the reverse of the map's music mode the same way. */
    static let landMaskFocus: [FadeStop] = [(0, 0), (0.07, 0), (0.227, 0.55), (0.38, 0.88), (0.6, 1)]
}

/**
 * Music controls under the alerts, for Spotify and Apple Music: cover, title, artist and the
 * buttons a driver needs, on a glass strip over [MusicBackdrop]. The heart (Spotify) shows when
 * the strip is wide enough; a thin line at the bottom follows the track. A tap anywhere off the
 * buttons opens the player, the whole strip pressing in. [compact] (the phone across): lower, a
 * smaller cover. Without Premium, Spotify
 * takes no command from Zenith: the buttons dim. Swiping the strip changes track like on the lock
 * screen, to the left the next one, to the right the previous one; never by accident: only a long,
 * clearly sideways swipe counts, a tick and a label tell when it will, coming back before letting
 * go cancels it, and a second change waits a second. The strip moves under the finger as it swipes,
 * so the finger may end on a button: no button and no open fires after a swipe ([MediaSwipe]).
 */
struct MediaBar: View {
    let media: MediaInfo
    /** Lower, a smaller cover: the phone across, the speed first. */
    var compact = false
    /** In the landscape rail: the buttons under the title, the card the rail's width (the heart only if wide enough). */
    var stacked = false

    @State private var swipe: CGFloat = 0
    @State private var armed = false
    @State private var tracking = false
    @State private var drift: CGFloat = 0
    @State private var lastY: CGFloat = 0
    @State private var lastChange = Date.distantPast
    @State private var width: CGFloat = 0
    @GestureState private var dragging = false

    var body: some View {
        let reveal = min(1, abs(swipe) / MusicLook.swipeThreshold)
        ZStack {
            // What letting go will do, revealed on the side the strip leaves.
            if swipe != 0 {
                Text(swipe < 0 ? "Suivant ›" : "‹ Précédent")
                    .font(.system(size: 14, weight: .semibold))
                    .foregroundStyle(Zen.text.opacity(reveal >= 1 ? 0.95 : reveal * 0.5))
                    .padding(.horizontal, 18)
                    .frame(maxWidth: .infinity, alignment: swipe < 0 ? .trailing : .leading)
            }
            row
                .offset(x: swipe)
                .opacity(1 - min(0.6, abs(swipe) / (MusicLook.swipeThreshold * 2.5)))
        }
        .frame(maxWidth: .infinity)
        .frame(height: stacked ? 112 : compact ? 58 : 72)
        .overlay(alignment: .bottom) {
            if let progress = media.progress {
                MediaProgressLine(progress: progress, playing: media.playing)
            }
        }
        .glass(MusicLook.shape)
        .clipShape(MusicLook.shape)
        .contentShape(MusicLook.shape)
        // The whole strip presses in and opens the player; its buttons answer for themselves.
        .tap(shape: MusicLook.shape, sound: nil, lift: 0.98) {
            guard MediaSwipe.still else { return }
            MusicCenter.shared.open()
        }
        .accessibilityHint("Ouvrir le lecteur")
        .simultaneousGesture(swipeGesture)
        .onChange(of: dragging) { _, now in
            // A swipe cut short by the system: the strip comes back all the same.
            if !now && swipe != 0 { settle() }
        }
        .onGeometryChange(for: CGFloat.self) { proxy in
            proxy.size.width
        } action: { newWidth in
            width = newWidth
        }
        .padding(.bottom, 10)
    }

    @ViewBuilder
    private var row: some View {
        if stacked {
            VStack(spacing: 4) {
                words.padding(.horizontal, 12).padding(.top, 10)
                HStack(spacing: 0) {
                    // A narrow rail keeps room for the three buttons only.
                    if let liked = media.liked, width >= 200 { MediaHeartButton(liked: liked) }
                    Spacer(minLength: 0)
                    controls
                    Spacer(minLength: 0)
                }
                .padding(.horizontal, 6)
                .padding(.bottom, 4)
            }
        } else {
            HStack(spacing: 0) {
                words
                // Below that width the heart would leave the title almost no room.
                if let liked = media.liked, width >= 340 {
                    MediaHeartButton(liked: liked)
                }
                controls
            }
            .padding(.leading, 12)
            .padding(.trailing, 6)
        }
    }

    private var controls: some View {
        HStack(spacing: 0) {
            MediaGlyphButton(symbol: "backward.fill", label: "Précédent", enabled: media.canControl) { MusicCenter.shared.previous() }
            MediaPlayButton(playing: media.playing, enabled: media.canControl)
            MediaGlyphButton(symbol: "forward.fill", label: "Suivant", enabled: media.canControl) { MusicCenter.shared.next() }
        }
    }

    private var words: some View {
        HStack(spacing: 0) {
            HStack(spacing: compact || stacked ? 10 : 12) {
                cover
                VStack(alignment: .leading, spacing: 2) {
                    Text(media.title)
                        .font(.system(size: compact || stacked ? 15 : 16, weight: .semibold))
                        .foregroundStyle(Zen.text)
                        .lineLimit(1)
                        .contentTransition(.opacity)
                    if let artist = media.artist {
                        Text(artist)
                            .font(.system(size: compact || stacked ? 12 : 13))
                            .foregroundStyle(MusicLook.dim)
                            .lineLimit(1)
                            .contentTransition(.opacity)
                    }
                }
                .shadow(color: Zen.halo.opacity(0.8), radius: 6)
                .frame(maxWidth: .infinity, alignment: .leading)
                .animation(.easeInOut(duration: 0.3), value: media.id)
            }
            .frame(maxHeight: stacked ? nil : .infinity)
            .accessibilityElement(children: .combine)
        }
    }

    private var cover: some View {
        MusicLook.coverWell
            .overlay {
                if let art = media.art {
                    Image(uiImage: art)
                        .resizable()
                        .scaledToFill()
                        .transition(.opacity)
                }
            }
            .animation(.easeInOut(duration: 0.35), value: media.art)
            .frame(width: compact || stacked ? 40 : 52, height: compact || stacked ? 40 : 52)
            .clipShape(RoundedRectangle(cornerRadius: compact || stacked ? 8 : 10, style: .continuous))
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
        withAnimation(.spring(response: 0.45, dampingFraction: 0.6)) { swipe = 0 }
    }
}

/**
 * The strip was just dragged: a button under the finger (it travelled with the strip) must not fire
 * as it lifts, nor the strip open the player. Main thread.
 */
/**
 * In the music card's place while nothing plays (or before the player is found): says to start the
 * music, and a tap opens the music app (MusicCenter.openMusicApp). Same strip as [MediaBar]
 * (MusicPrompt in MediaBar.kt).
 */
struct MusicPrompt: View {
    var compact = false
    /** In the landscape rail: the note above the words, the same height as the stacked player. */
    var stacked = false

    var body: some View {
        let cover: CGFloat = stacked ? 34 : compact ? 40 : 52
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
                .font(.system(size: compact || stacked ? 15 : 16, weight: .semibold))
                .foregroundStyle(Zen.text)
                .lineLimit(1)
            Text("Spotify ou Apple Music · touche pour ouvrir")
                .font(.system(size: compact || stacked ? 12 : 13))
                .foregroundStyle(MusicLook.dim)
                .lineLimit(stacked ? 2 : 1)
        }
        .shadow(color: Zen.halo.opacity(0.8), radius: 6)
        .frame(maxWidth: .infinity, alignment: .leading)
        Group {
            if stacked {
                VStack(alignment: .leading, spacing: 8) {
                    note
                    words
                }
                .padding(.vertical, 12)
            } else {
                HStack(spacing: compact ? 10 : 12) {
                    note
                    words
                }
            }
        }
        .padding(.horizontal, 12)
        .frame(maxWidth: .infinity)
        .frame(height: stacked ? 112 : compact ? 58 : 72)
        .glass(MusicLook.shape)
        .clipShape(MusicLook.shape)
        .contentShape(MusicLook.shape)
        .tap(shape: MusicLook.shape, sound: nil, lift: 0.98) { MusicCenter.shared.openMusicApp() }
        .accessibilityElement(children: .combine)
        .accessibilityHint("Ouvrir l'appli de musique")
        .padding(.bottom, 10)
    }
}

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

/** Thin line along the bottom edge; redrawn four times a second while playing, never laid out again. */
private struct MediaProgressLine: View {
    let progress: PlaybackProgress
    let playing: Bool

    var body: some View {
        TimelineView(.animation(minimumInterval: 0.25, paused: !playing)) { timeline in
            Canvas { context, size in
                context.fill(Path(CGRect(origin: .zero, size: size)), with: .color(Zen.text.opacity(0.16)))
                let done = size.width * progress.fraction(at: timeline.date, playing: playing)
                context.fill(Path(CGRect(x: 0, y: 0, width: done, height: size.height)), with: .color(Zen.text.opacity(0.85)))
            }
        }
        .frame(height: 3)
        .allowsHitTesting(false)
    }
}

/** Previous or next: a big touch target, a small symbol; dimmed while the player takes no command. */
private struct MediaGlyphButton: View {
    let symbol: String
    let label: String
    let enabled: Bool
    let action: () -> Void

    var body: some View {
        Image(systemName: symbol)
            .font(.system(size: 17, weight: .semibold))
            .foregroundStyle(Zen.text)
            .opacity(enabled ? 1 : 0.35)
            .frame(width: 44, height: 44)
            .contentShape(Circle())
            .tap(enabled: enabled, shape: Circle(), sound: nil, lift: 1.15, action: MediaSwipe.tap(.tap, action))
            .accessibilityLabel(label)
    }
}

/** Play / pause, the main button: a white disc; the symbol turns into the other one. */
private struct MediaPlayButton: View {
    let playing: Bool
    let enabled: Bool

    var body: some View {
        Circle()
            .fill(Zen.prominent)
            .padding(3)
            .overlay {
                Image(systemName: playing ? "pause.fill" : "play.fill")
                    .font(.system(size: 17, weight: .bold))
                    .foregroundStyle(Zen.onProminent)
                    // The triangle's weight sits left of its box: nudged to look centered.
                    .offset(x: playing ? 0 : 1.5)
                    .contentTransition(.symbolEffect(.replace))
            }
            .animation(.spring(response: 0.3, dampingFraction: 0.6), value: playing)
            .frame(width: 48, height: 48)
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
            .animation(.spring(response: 0.3, dampingFraction: 0.5), value: liked)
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
    /** Landscape: from the left, under the rail and the speed, beside the map. */
    var fromLeft: Bool = false

    /** The file whose first frame is up: the video fades in only then, never onto black. */
    @State private var shownFile: URL? = nil

    var body: some View {
        let file = canvas ? MusicCenter.shared.canvasFile : nil
        let videoUp = file != nil && shownFile == file
        let videoAlpha = videoUp ? min(1, (calm ? 0.45 : 1) + 0.15 * focus) : 0
        let artAlpha = min(1, (calm ? 0.3 : 0.62) + 0.3 * focus)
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
                    .blur(radius: 24, opaque: true)
                    .opacity(artAlpha)
                    .animation(.easeInOut(duration: 0.6), value: calm)
            }
            if let file {
                CanvasVideo(file: file, playing: media.playing) { shownFile = file }
                    .opacity(videoAlpha)
                    .animation(.easeInOut(duration: 0.9), value: videoAlpha)
            }
            // Darkening for the speed and the buttons to stay readable, stronger at the bottom; lighter in music mode.
            LinearGradient(
                stops: [
                    // Kept light (13/11/2026, the author: "le Canvas n'est pas assez visible").
                    .init(color: Zen.background.opacity(0.12 - 0.08 * focus), location: 0),
                    .init(color: Zen.background.opacity(0.24 - 0.12 * focus), location: 0.5),
                    .init(color: Zen.background.opacity(0.58 - 0.08 * focus), location: 1),
                ],
                startPoint: .top,
                endPoint: .bottom
            )
        }
        .clipped()
        .backdropFade(focus: focus, fromLeft: fromLeft)
        .allowsHitTesting(false)
        .accessibilityHidden(true)
    }
}

private extension View {
    /**
     * The top fades to transparent (a mask, not a black band): faint high up, whole where the map
     * has gone. In landscape it comes in from the left instead, beside the map.
     */
    @ViewBuilder
    func backdropFade(focus: Double, fromLeft: Bool) -> some View {
        if fromLeft {
            horizontalFade(mirrored(blendStops(MusicLook.landMask, MusicLook.landMaskFocus, focus)))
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
