// Port of app/src/main/kotlin/zenith/app/MusicStill.kt.
import SwiftUI
import UIKit
import ZenithCore

/** How the still picture melts with the map under it: one painted for each, never one per image. */
struct StillFade: Equatable {
    /** From the left, else from the top. */
    let across: Bool
    /** The map's opacity, and the picture's own, along the fade: stops over the whole place. */
    let map: [FadeStop]
    let own: [FadeStop]
    /** Of the cover over the background, under a veil of that colour (top, middle, bottom). */
    let strength: Double
    let veil: [Double]
    var dim: Double = 1

    static func == (a: StillFade, b: StillFade) -> Bool {
        a.across == b.across && a.strength == b.strength && a.veil == b.veil && a.dim == b.dim && same(a.map, b.map) && same(a.own, b.own)
    }

    private static func same(_ a: [FadeStop], _ b: [FadeStop]) -> Bool {
        a.count == b.count && zip(a, b).allSatisfy { $0.at == $1.at && $0.opacity == $1.opacity }
    }
}

/**
 * The music behind the map where its video does not play ([Fluid]): the cover, soft, laid OVER the map
 * with the map's own fade painted in it (core StillPicture), so nothing needs a mask any more. Painted
 * off the main thread; from one to the next (a track, an alert), a soft crossfade.
 */
struct MusicStill: View {
    let art: UIImage?
    let fade: StillFade
    @Environment(\.colorScheme) private var scheme
    @State private var place = CGSize.zero
    @State private var shown: Painted? = nil

    private struct Painted {
        let id: Int
        let image: CGImage
    }

    /** What the picture depends on. */
    private struct Wanted: Equatable {
        let art: ObjectIdentifier?
        let fade: StillFade
        let dark: Bool
        let place: CGSize
    }

    private static let changeMs = Int(Bridge.shared.stillChangeS() * 1_000)

    var body: some View {
        Color.clear
            .overlay {
                ZStack {
                    if let shown {
                        Image(decorative: shown.image, scale: 1)
                            .resizable()
                            .interpolation(.medium)
                            .id(shown.id)
                            .zIndex(Double(shown.id))
                            // The one that leaves stays whole for the first half: the map never flashes between the two.
                            .transition(.asymmetric(
                                insertion: Moves.fade(Moves.tween(Self.changeMs)),
                                removal: Moves.fade(Moves.tween(Self.changeMs / 2, delay: Self.changeMs / 2))
                            ))
                    }
                }
                .animation(Moves.tween(Self.changeMs), value: shown?.id)
            }
            .onGeometryChange(for: CGSize.self) { $0.size } action: { place = $0 }
            .task(id: Wanted(art: art.map(ObjectIdentifier.init), fade: fade, dark: scheme == .dark, place: place)) {
                guard place.width > 0, place.height > 0 else { return }
                let background = UIColor(Zen.background).resolvedColor(with: UITraitCollection(userInterfaceStyle: scheme == .dark ? .dark : .light))
                let cover = art?.cgImage, fade = fade, place = place
                let next = await Task.detached(priority: .userInitiated) { StillPainter.paint(cover, fade, background, place) }.value
                guard !Task.isCancelled, let next else { return }
                shown = Painted(id: (shown?.id ?? 0) + 1, image: next)
            }
            .allowsHitTesting(false)
            .accessibilityHidden(true)
    }
}

/** Paints the picture; any thread. */
private enum StillPainter {
    /** Down to a handful of pixels, then up again by halves, which rounds them off. */
    private static let softSteps: [CGFloat] = [0.5, 0.2, 0.08, 0.16, 0.32, 0.64, 1]
    private static let space = CGColorSpace(name: CGColorSpace.sRGB) ?? CGColorSpaceCreateDeviceRGB()

    static func paint(_ art: CGImage?, _ fade: StillFade, _ background: UIColor, _ place: CGSize) -> CGImage? {
        let size = Bridge.shared.stillSize(width: Double(place.width), height: Double(place.height)).map(\.intValue)
        guard size.count == 2 else { return nil }
        let (w, h) = (size[0], size[1])
        let along = fade.across ? w : h
        func values(_ stops: [FadeStop]) -> KotlinFloatArray {
            let out = KotlinFloatArray(size: Int32(along))
            for i in 0..<along { out.set(index: Int32(i), value: Float(fadeValue(stops, at: CGFloat(i) / CGFloat(max(along - 1, 1))))) }
            return out
        }
        let plain = argb(background)
        let cover = KotlinIntArray(size: Int32(w * h))
        // No cover: the background alone, and the map still melts into it.
        let soft = art.flatMap { soften($0, w, h) }
        for i in 0..<(w * h) { cover.set(index: Int32(i), value: soft.map { Int32(bitPattern: $0[i]) } ?? plain) }
        let veil = KotlinFloatArray(size: 3)
        for (i, v) in fade.veil.prefix(3).enumerated() { veil.set(index: Int32(i), value: Float(v)) }
        guard let painted = Bridge.shared.stillPaint(
            cover: cover, w: Int32(w), h: Int32(h), background: plain, across: fade.across,
            map: values(fade.map), own: values(fade.own), strength: Float(fade.strength), veil: veil, dim: Float(fade.dim)
        ) else { return nil }
        var pixels = [UInt32](repeating: 0, count: w * h)
        for i in 0..<(w * h) { pixels[i] = UInt32(bitPattern: painted.get(index: Int32(i))) }
        guard let provider = CGDataProvider(data: pixels.withUnsafeBytes { Data($0) } as CFData) else { return nil }
        return CGImage(
            width: w, height: h, bitsPerComponent: 8, bitsPerPixel: 32, bytesPerRow: w * 4, space: space,
            bitmapInfo: CGBitmapInfo(rawValue: CGImageAlphaInfo.first.rawValue | CGBitmapInfo.byteOrder32Little.rawValue),
            provider: provider, decode: nil, shouldInterpolate: true, intent: .defaultIntent
        )
    }

    /** [art] cropped to [w] by [h] and made soft. */
    private static func soften(_ art: CGImage, _ w: Int, _ h: Int) -> [UInt32]? {
        guard art.width > 0, art.height > 0 else { return nil }
        var picture = art
        for (step, share) in softSteps.enumerated() {
            let width = max(2, Int((CGFloat(w) * share).rounded()))
            let height = max(2, Int((CGFloat(h) * share).rounded()))
            guard let context = CGContext(
                data: nil, width: width, height: height, bitsPerComponent: 8, bytesPerRow: width * 4, space: space,
                bitmapInfo: CGImageAlphaInfo.noneSkipFirst.rawValue | CGBitmapInfo.byteOrder32Little.rawValue
            ) else { return nil }
            context.interpolationQuality = .medium
            var place = CGRect(x: 0, y: 0, width: width, height: height)
            if step == 0 {
                // Its middle fills the place.
                let scale = max(place.width / CGFloat(art.width), place.height / CGFloat(art.height))
                let whole = CGSize(width: CGFloat(art.width) * scale, height: CGFloat(art.height) * scale)
                place = CGRect(x: (place.width - whole.width) / 2, y: (place.height - whole.height) / 2, width: whole.width, height: whole.height)
            }
            context.draw(picture, in: place)
            if step == softSteps.count - 1 {
                guard width == w, height == h, let data = context.data else { return nil }
                return Array(UnsafeBufferPointer(start: data.assumingMemoryBound(to: UInt32.self), count: w * h))
            }
            guard let next = context.makeImage() else { return nil }
            picture = next
        }
        return nil
    }

    private static func argb(_ color: UIColor) -> Int32 {
        var r: CGFloat = 0, g: CGFloat = 0, b: CGFloat = 0, a: CGFloat = 0
        color.getRed(&r, green: &g, blue: &b, alpha: &a)
        func byte(_ v: CGFloat) -> UInt32 { UInt32((min(max(v, 0), 1) * 255).rounded()) }
        return Int32(bitPattern: 0xFF00_0000 | byte(r) << 16 | byte(g) << 8 | byte(b))
    }
}
