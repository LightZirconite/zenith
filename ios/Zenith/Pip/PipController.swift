import AVFoundation
import AVKit
import CoreMedia
import CoreVideo
import QuartzCore
import SwiftUI
import UIKit
import VideoToolbox
import ZenithCore

/**
 * The small window over Waze / Maps (Android's picture-in-picture). iOS has no free floating
 * window, so it is a video window: AVPictureInPictureController on an AVSampleBufferDisplayLayer
 * fed with frames of PipScreen rendered offscreen. The layer lives in the drive screen while
 * driving (PipAnchor); leaving Zenith opens the window by itself (setting), or start() opens it
 * now. Frames: about 1 a second while Zenith is in front (the window then opens on a fresh one), 4
 * a second in the window, 10 while the red frame pulses; none in the
 * background with the window closed. The drive over, the window closes rather than staying on the
 * last speed. While the Canvas plays in the window it moves at 24 frames a second, 12 on a hot
 * iPhone or in low power mode (core Fluidity.smallWindowVideoFps): the rest of the
 * window (map, speed, pills) is still drawn by SwiftUI at its own pace, onto a transparent picture,
 * and only laid over each new video frame with Core Graphics, which costs little ([renderLayered]).
 * Nothing at all on a device without picture-in-picture. Main thread.
 */
final class PipController: NSObject {
    static let shared = PipController()
    /** The window is open. */
    private(set) var isActive = false

    /**
     * The window shows, is asked for, or may open any moment (Zenith in front, about to be left):
     * only then are its roads worth working out (DriveEngine). Main thread.
     */
    var needsRoads: Bool {
        MainActor.assumeIsolated {
            pip != nil && (isActive || wantStart != nil || UIApplication.shared.applicationState != .background)
        }
    }

    private let displayLayer = AVSampleBufferDisplayLayer()
    private var pip: AVPictureInPictureController?
    private weak var host: UIView?
    private var renderer: ImageRenderer<PipFrame>?
    private var pool: CVPixelBufferPool?
    private var poolWidth = 0
    private var poolHeight = 0
    private var tick: DispatchWorkItem?
    /** start() asked while the window could not open yet: tried again for a few seconds. */
    private var wantStart: Date?
    private var observers: [NSObjectProtocol] = []
    private let canvasPlayer = PipCanvasPlayer()
    /** Everything but the Canvas, transparent where the video shows through, and when it was drawn. */
    private var overlay: CGImage?
    private var overlayAt = Date.distantPast
    private var overlayContext: CGContext?

    /** Light or dark, as the app; what the phone would have it be instead, and since when ([followLook]). */
    private var look = PipLook.dark
    private var nextLook: (look: PipLook, since: Date)?

    /** Points × scale of a frame: wide, 16:9 as on Android; iOS alone decides how large it shows. */
    private static let scale: CGFloat = 2
    private static let size = CGSize(width: 640, height: 360)

    private override init() {
        super.init()
        displayLayer.videoGravity = .resizeAspect
        displayLayer.backgroundColor = look.groundColor
    }

    /** Starts it now (button), if possible. */
    func start() {
        MainActor.assumeIsolated {
            guard let pip else { return }
            AudioFocus.shared.ensureActive()
            if pip.isPictureInPicturePossible {
                pip.startPictureInPicture()
            } else {
                wantStart = Date()
                schedule(after: 0.1)
            }
        }
    }

    func stop() {
        MainActor.assumeIsolated {
            wantStart = nil
            if let pip, pip.isPictureInPictureActive { pip.stopPictureInPicture() }
        }
    }

    // MARK: - Layer host

    @MainActor
    fileprivate func attach(_ view: UIView) {
        if host !== view {
            host = view
            displayLayer.removeFromSuperlayer()
            view.layer.addSublayer(displayLayer)
        }
        layout(view)
        prepare()
    }

    @MainActor
    fileprivate func layout(_ view: UIView) {
        guard host === view else { return }
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        displayLayer.frame = view.bounds
        CATransaction.commit()
    }

    @MainActor
    fileprivate func detach(_ view: UIView) {
        guard host === view else { return }
        host = nil
        displayLayer.removeFromSuperlayer()
        teardown()
    }

    // MARK: - Window

    @MainActor
    private func prepare() {
        guard pip == nil, AVPictureInPictureController.isPictureInPictureSupported() else { return }
        // Picture-in-picture needs a playback audio session, mixable here: the music is never touched.
        AudioFocus.shared.ensureActive()
        let source = AVPictureInPictureController.ContentSource(sampleBufferDisplayLayer: displayLayer, playbackDelegate: self)
        let controller = AVPictureInPictureController(contentSource: source)
        controller.delegate = self
        controller.requiresLinearPlayback = true
        PipController.hideVideoControls(controller)
        controller.canStartPictureInPictureAutomaticallyFromInline = SettingsStore.shared.autoPip
        pip = controller
        let center = NotificationCenter.default
        observers = [
            // About to leave Zenith: the session active and a fresh frame, so the window opens at once.
            center.addObserver(forName: UIApplication.willResignActiveNotification, object: nil, queue: .main) { [weak self] _ in
                self?.leaving()
            },
            // Back in Zenith (by its icon, not the window's button): the small window closes, as on Android.
            center.addObserver(forName: UIApplication.didBecomeActiveNotification, object: nil, queue: .main) { [weak self] _ in
                if let pip = self?.pip, pip.isPictureInPictureActive { pip.stopPictureInPicture() }
                self?.schedule(after: 0)
            },
        ]
        schedule(after: 0)
    }

    /**
     * The window is Zenith, not a video: no play / pause, no progress bar, no skip buttons; only
     * iOS's close and back-to-Zenith remain. There is no public way: `controlsStyle` (1) is AVKit's
     * own undocumented key, used by many apps (Zenith is installed through BariStore, no review).
     * Set only if the controller still answers to it, so a future iOS without it changes nothing
     * instead of crashing (an unknown key would raise).
     */
    private static func hideVideoControls(_ controller: AVPictureInPictureController) {
        guard controller.responds(to: NSSelectorFromString("setControlsStyle:")) else { return }
        controller.setValue(1, forKey: "controlsStyle")
    }

    private func leaving() {
        MainActor.assumeIsolated {
            guard pip != nil else { return }
            AudioFocus.shared.ensureActive()
            render()
        }
    }

    @MainActor
    private func teardown() {
        tick?.cancel()
        tick = nil
        wantStart = nil
        observers.forEach { NotificationCenter.default.removeObserver($0) }
        observers = []
        if let pip, pip.isPictureInPictureActive { pip.stopPictureInPicture() }
        pip?.delegate = nil
        pip = nil
        isActive = false
        renderer = nil
        pool = nil
        overlay = nil
        overlayContext = nil
        canvasPlayer.follow(file: nil, playing: false)
        displayLayer.sampleBufferRenderer.flush(removingDisplayedImage: true, completionHandler: nil)
    }

    private func windowOpen(_ open: Bool) {
        isActive = open
        schedule(after: 0)
    }

    // MARK: - Frames

    private func schedule(after seconds: TimeInterval) {
        tick?.cancel()
        let work = DispatchWorkItem { [weak self] in self?.step() }
        tick = work
        DispatchQueue.main.asyncAfter(deadline: .now() + seconds, execute: work)
    }

    private func step() {
        MainActor.assumeIsolated { stepOnMain() }
    }

    @MainActor
    private func stepOnMain() {
        guard let pip else { return }
        // The drive is over: the window closes rather than staying on the last speed.
        guard DriveModel.shared.running else {
            teardown()
            return
        }
        let settings = SettingsStore.shared
        if pip.canStartPictureInPictureAutomaticallyFromInline != settings.autoPip {
            pip.canStartPictureInPictureAutomaticallyFromInline = settings.autoPip
        }
        let media = MusicCenter.shared.media
        canvasPlayer.follow(
            file: isActive && settings.canvasWanted ? MusicCenter.shared.canvasFile : nil,
            playing: media?.playing == true
        )
        if isActive || UIApplication.shared.applicationState != .background {
            if isActive && canvasPlayer.showing { renderLayered() } else { render() }
        }
        if let asked = wantStart {
            if pip.isPictureInPicturePossible {
                wantStart = nil
                pip.startPictureInPicture()
            } else if Date().timeIntervalSince(asked) > 3 {
                wantStart = nil
            }
        }
        let danger = DriveModel.shared.snapshot?.alerts.first?.overLimit == true
        let interval: TimeInterval
        if isActive {
            // Snow falling: frames often enough for it to fall, not to jump (the rain here is drops on the glass).
            let falling = settings.weatherFx && Fluid.shared.level.movingWeather && SkyWatch.shared.look.kind == .snow
            interval = canvasPlayer.showing ? 1 / Double(Bridge.shared.smallWindowVideoFps(strained: Fluid.shared.strain != 0)) : danger ? 0.1 : falling ? 0.125 : 0.25
        } else {
            interval = wantStart != nil ? 0.2 : 1
        }
        schedule(after: interval)
    }

    /**
     * The look the driver picked, at once; as the phone (« Automatique »), only once it has held for
     * two seconds: iOS shows an app both ways for a moment as it is left, for the app switcher's picture.
     */
    @MainActor
    private func followLook(now: Date) {
        let picked = Appearance(rawValue: UserDefaults.standard.string(forKey: Appearance.key) ?? "") ?? .system
        // The scene's, not the window's: the app sets its own choice on the windows.
        let scene = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.first
        let phone = scene?.traitCollection.userInterfaceStyle ?? .unspecified
        let wanted: PipLook
        switch picked.style == .unspecified ? phone : picked.style {
        case .light: wanted = .light
        case .dark: wanted = .dark
        default: wanted = look
        }
        guard wanted != look else {
            nextLook = nil
            return
        }
        if picked == .system {
            if nextLook?.look != wanted { nextLook = (wanted, now) }
            // Nothing on screen yet: right from the first picture.
            if let since = nextLook?.since, renderer != nil, now.timeIntervalSince(since) < 2 { return }
        }
        look = wanted
        nextLook = nil
        overlay = nil
        displayLayer.backgroundColor = wanted.groundColor
    }

    /** The window's content at [now]; [canvasBehind]: the Canvas is laid under it afterwards. */
    @MainActor
    private func screen(size: CGSize, now: Date, canvasFrame: CGImage?, canvasBehind: Bool) -> PipFrame {
        let model = DriveModel.shared
        let music = MusicCenter.shared
        let settings = SettingsStore.shared
        let screen = PipScreen(
            look: look,
            snapshot: model.snapshot,
            radars: model.nearbyRadars,
            zones: model.nearbyZones,
            patrols: model.nearbyPatrols,
            media: music.media,
            canvas: settings.spotifyCanvas,
            canvasFirst: settings.canvasFirst,
            speedKmh: model.shownSpeed,
            roads: model.nearbyRoads,
            canvasFrame: canvasFrame,
            canvasBehind: canvasBehind,
            now: now,
            weather: settings.weatherFx ? SkyWatch.shared.look : .clear,
            outage: model.gpsOutage?.label,
            note: model.note
        )
        return PipFrame(screen: screen, size: size)
    }

    /** The offscreen renderer, kept from frame to frame, on [content]. */
    @MainActor
    private func renderer(for content: PipFrame, size: CGSize) -> ImageRenderer<PipFrame> {
        let renderer: ImageRenderer<PipFrame>
        if let existing = self.renderer {
            existing.content = content
            renderer = existing
        } else {
            renderer = ImageRenderer(content: content)
            self.renderer = renderer
        }
        renderer.proposedSize = ProposedViewSize(size)
        return renderer
    }

    /** One frame of the window into the layer. */
    @MainActor
    private func render() {
        let size = Self.size
        let now = Date()
        followLook(now: now)
        let content = screen(size: size, now: now, canvasFrame: isActive ? canvasPlayer.frame() : nil, canvasBehind: false)
        let renderer = renderer(for: content, size: size)
        guard let buffer = pixelBuffer(width: Int(size.width * Self.scale), height: Int(size.height * Self.scale)),
              draw(renderer, into: buffer) else { return }
        enqueue(buffer)
    }

    /**
     * One frame with the Canvas playing: its newest video frame, veiled like PipScreen veils it, then
     * the rest of the window over it, redrawn only a few times a second (more while the red frame
     * pulses or snow falls).
     */
    @MainActor
    private func renderLayered() {
        guard let video = canvasPlayer.frame() else {
            render()
            return
        }
        let settings = SettingsStore.shared
        let size = Self.size
        let width = Int(size.width * Self.scale)
        let height = Int(size.height * Self.scale)
        let alert = DriveModel.shared.snapshot?.alerts.first
        let now = Date()
        followLook(now: now)
        let falling = settings.weatherFx && Fluid.shared.level.movingWeather && SkyWatch.shared.look.kind == .snow
        let every: TimeInterval = alert?.overLimit == true ? 0.1 : falling ? 0.125 : 0.25
        if overlay == nil || overlay?.width != width || overlay?.height != height || now.timeIntervalSince(overlayAt) >= every {
            overlay = drawOverlay(size: size, width: width, height: height, now: now)
            overlayAt = now
        }
        guard let buffer = pixelBuffer(width: width, height: height) else { return }
        CVPixelBufferLockBaseAddress(buffer, [])
        defer { CVPixelBufferUnlockBaseAddress(buffer, []) }
        guard let base = CVPixelBufferGetBaseAddress(buffer),
              let ctx = CGContext(
                data: base,
                width: width,
                height: height,
                bitsPerComponent: 8,
                bytesPerRow: CVPixelBufferGetBytesPerRow(buffer),
                space: CGColorSpaceCreateDeviceRGB(),
                bitmapInfo: CGImageAlphaInfo.premultipliedFirst.rawValue | CGBitmapInfo.byteOrder32Little.rawValue
              ) else { return }
        let whole = CGRect(x: 0, y: 0, width: width, height: height)
        ctx.setFillColor(look.groundColor)
        ctx.fill(whole)
        // The video fills the window, centred and cropped; calmer during an alert, under a light veil.
        let k = max(CGFloat(width) / CGFloat(video.width), CGFloat(height) / CGFloat(video.height))
        let w = CGFloat(video.width) * k
        let h = CGFloat(video.height) * k
        ctx.interpolationQuality = .medium
        ctx.setAlpha(alert != nil ? 0.6 : 1)
        ctx.draw(video, in: CGRect(x: (CGFloat(width) - w) / 2, y: (CGFloat(height) - h) / 2, width: w, height: h))
        ctx.setAlpha(PipLook.veil)
        ctx.fill(whole)
        ctx.setAlpha(1)
        if let overlay { ctx.draw(overlay, in: whole) }
        enqueue(buffer)
    }

    /** Everything but the Canvas, onto a transparent picture of [width] × [height] pixels. */
    @MainActor
    private func drawOverlay(size: CGSize, width: Int, height: Int, now: Date) -> CGImage? {
        if overlayContext?.width != width || overlayContext?.height != height {
            overlayContext = CGContext(
                data: nil,
                width: width,
                height: height,
                bitsPerComponent: 8,
                bytesPerRow: 0,
                space: CGColorSpaceCreateDeviceRGB(),
                bitmapInfo: CGImageAlphaInfo.premultipliedFirst.rawValue | CGBitmapInfo.byteOrder32Little.rawValue
            )
        }
        guard let ctx = overlayContext else { return nil }
        ctx.clear(CGRect(x: 0, y: 0, width: width, height: height))
        let renderer = renderer(for: screen(size: size, now: now, canvasFrame: nil, canvasBehind: true), size: size)
        ctx.saveGState()
        ctx.scaleBy(x: Self.scale, y: Self.scale)
        renderer.render(rasterizationScale: Self.scale) { _, drawView in drawView(ctx) }
        ctx.restoreGState()
        return ctx.makeImage()
    }

    /** The frame into the layer, shown at once. */
    private func enqueue(_ buffer: CVPixelBuffer) {
        guard let sample = Self.sampleBuffer(buffer) else { return }
        let output = displayLayer.sampleBufferRenderer
        if output.status == .failed || output.requiresFlushToResumeDecoding { output.flush() }
        output.enqueue(sample)
    }

    /** Draws the view straight into the pixel buffer with Core Graphics: no GPU, so it works in the background. */
    @MainActor
    private func draw(_ renderer: ImageRenderer<PipFrame>, into buffer: CVPixelBuffer) -> Bool {
        CVPixelBufferLockBaseAddress(buffer, [])
        defer { CVPixelBufferUnlockBaseAddress(buffer, []) }
        let width = CVPixelBufferGetWidth(buffer)
        let height = CVPixelBufferGetHeight(buffer)
        guard let base = CVPixelBufferGetBaseAddress(buffer),
              let ctx = CGContext(
                data: base,
                width: width,
                height: height,
                bitsPerComponent: 8,
                bytesPerRow: CVPixelBufferGetBytesPerRow(buffer),
                space: CGColorSpaceCreateDeviceRGB(),
                bitmapInfo: CGImageAlphaInfo.premultipliedFirst.rawValue | CGBitmapInfo.byteOrder32Little.rawValue
              ) else { return false }
        ctx.setFillColor(look.groundColor)
        ctx.fill(CGRect(x: 0, y: 0, width: width, height: height))
        ctx.scaleBy(x: Self.scale, y: Self.scale)
        renderer.render(rasterizationScale: Self.scale) { _, drawView in drawView(ctx) }
        return true
    }

    /** BGRA buffers backed by IOSurface, recycled once the layer is done with them. */
    private func pixelBuffer(width: Int, height: Int) -> CVPixelBuffer? {
        if pool == nil || poolWidth != width || poolHeight != height {
            let attributes: [String: Any] = [
                kCVPixelBufferPixelFormatTypeKey as String: kCVPixelFormatType_32BGRA,
                kCVPixelBufferWidthKey as String: width,
                kCVPixelBufferHeightKey as String: height,
                kCVPixelBufferIOSurfacePropertiesKey as String: [String: Any](),
                kCVPixelBufferCGBitmapContextCompatibilityKey as String: true,
            ]
            var created: CVPixelBufferPool?
            CVPixelBufferPoolCreate(kCFAllocatorDefault, nil, attributes as CFDictionary, &created)
            pool = created
            poolWidth = width
            poolHeight = height
        }
        guard let pool else { return nil }
        var buffer: CVPixelBuffer?
        CVPixelBufferPoolCreatePixelBuffer(kCFAllocatorDefault, pool, &buffer)
        return buffer
    }

    /** The frame as a sample shown as soon as it is enqueued (no timebase: a live picture). */
    private static func sampleBuffer(_ buffer: CVPixelBuffer) -> CMSampleBuffer? {
        var format: CMVideoFormatDescription?
        guard CMVideoFormatDescriptionCreateForImageBuffer(allocator: kCFAllocatorDefault, imageBuffer: buffer, formatDescriptionOut: &format) == noErr,
              let format else { return nil }
        var timing = CMSampleTimingInfo(duration: .invalid, presentationTimeStamp: CMClockGetTime(CMClockGetHostTimeClock()), decodeTimeStamp: .invalid)
        var sample: CMSampleBuffer?
        guard CMSampleBufferCreateReadyWithImageBuffer(
            allocator: kCFAllocatorDefault,
            imageBuffer: buffer,
            formatDescription: format,
            sampleTiming: &timing,
            sampleBufferOut: &sample
        ) == noErr, let sample else { return nil }
        if let attachments = CMSampleBufferGetSampleAttachmentsArray(sample, createIfNecessary: true), CFArrayGetCount(attachments) > 0 {
            let first = unsafeBitCast(CFArrayGetValueAtIndex(attachments, 0), to: CFMutableDictionary.self)
            CFDictionarySetValue(
                first,
                Unmanaged.passUnretained(kCMSampleAttachmentKey_DisplayImmediately).toOpaque(),
                Unmanaged.passUnretained(kCFBooleanTrue).toOpaque()
            )
        }
        return sample
    }
}

// MARK: - Delegates

extension PipController: AVPictureInPictureControllerDelegate {
    func pictureInPictureControllerWillStartPictureInPicture(_ pictureInPictureController: AVPictureInPictureController) {
        DispatchQueue.main.async { [weak self] in self?.windowOpen(true) }
    }

    func pictureInPictureControllerDidStopPictureInPicture(_ pictureInPictureController: AVPictureInPictureController) {
        DispatchQueue.main.async { [weak self] in self?.windowOpen(false) }
    }

    func pictureInPictureController(_ pictureInPictureController: AVPictureInPictureController, failedToStartPictureInPictureWithError error: Error) {
        NSLog("Zenith pip: \(error)")
        DispatchQueue.main.async { [weak self] in self?.windowOpen(false) }
    }

    func pictureInPictureController(
        _ pictureInPictureController: AVPictureInPictureController,
        restoreUserInterfaceForPictureInPictureStopWithCompletionHandler completionHandler: @escaping @Sendable (Bool) -> Void
    ) {
        completionHandler(true)
    }
}

/** A live picture: always playing, no end, nothing to skip. */
extension PipController: AVPictureInPictureSampleBufferPlaybackDelegate {
    func pictureInPictureController(_ pictureInPictureController: AVPictureInPictureController, setPlaying playing: Bool) {}

    func pictureInPictureControllerTimeRangeForPlayback(_ pictureInPictureController: AVPictureInPictureController) -> CMTimeRange {
        CMTimeRange(start: .negativeInfinity, duration: .positiveInfinity)
    }

    func pictureInPictureControllerIsPlaybackPaused(_ pictureInPictureController: AVPictureInPictureController) -> Bool { false }

    func pictureInPictureController(_ pictureInPictureController: AVPictureInPictureController, didTransitionToRenderSize newRenderSize: CMVideoDimensions) {}

    func pictureInPictureController(
        _ pictureInPictureController: AVPictureInPictureController,
        skipByInterval skipInterval: CMTime,
        completion completionHandler: @escaping @Sendable () -> Void
    ) {
        completionHandler()
    }

    /** Zenith's alerts keep sounding with the window open. */
    func pictureInPictureControllerShouldProhibitBackgroundAudioPlayback(_ pictureInPictureController: AVPictureInPictureController) -> Bool { false }
}

// MARK: - Pieces

/** PipScreen at the window's size, for the offscreen renderer. */
private struct PipFrame: View {
    let screen: PipScreen
    let size: CGSize

    var body: some View {
        screen.frame(width: size.width, height: size.height)
            .environment(\.colorScheme, screen.look == .dark ? .dark : .light)
    }
}

/**
 * The Spotify Canvas for the window, like Android's: the track's local video played muted and
 * looping while the window is open and the music plays, a frame taken for each render. Its first
 * frame shows it; if frames stop coming while it plays (decoding refused in the background, broken
 * file), none is given and the cover glows instead. Main thread.
 */
private final class PipCanvasPlayer {
    private var file: URL?
    private var player: AVPlayer?
    private var output: AVPlayerItemVideoOutput?
    private var loop: NSObjectProtocol?
    private var last: CGImage?
    private var lastAt = Date.distantPast
    private var playingSince = Date.distantPast

    /** A frame is on show: the window renders faster so the video moves. */
    private(set) var showing = false

    /** Follows the current track's video; nil releases the player. */
    func follow(file: URL?, playing: Bool) {
        if file != self.file {
            release()
            if let file { open(file) }
        }
        guard let player else { return }
        if playing && player.timeControlStatus == .paused {
            playingSince = Date()
            player.play()
        } else if !playing && player.timeControlStatus != .paused {
            player.pause()
        }
    }

    /** The newest frame; nil before the first one, or once frames stop coming while it plays. */
    func frame() -> CGImage? {
        guard let player, let output, player.currentItem?.status != .failed else {
            showing = false
            return nil
        }
        let time = output.itemTime(forHostTime: CACurrentMediaTime())
        if output.hasNewPixelBuffer(forItemTime: time), let buffer = output.copyPixelBuffer(forItemTime: time, itemTimeForDisplay: nil) {
            var image: CGImage?
            if VTCreateCGImageFromCVPixelBuffer(buffer, options: nil, imageOut: &image) == noErr, let image {
                last = image
                lastAt = Date()
            }
        }
        let stalled = player.timeControlStatus == .playing && Date().timeIntervalSince(max(lastAt, playingSince)) > 2
        showing = last != nil && !stalled
        return showing ? last : nil
    }

    private func open(_ url: URL) {
        let item = AVPlayerItem(url: url)
        // Small BGRA frames: enough for a window, cheap to turn into images.
        let out = AVPlayerItemVideoOutput(pixelBufferAttributes: [
            kCVPixelBufferPixelFormatTypeKey as String: kCVPixelFormatType_32BGRA,
            kCVPixelBufferWidthKey as String: 360,
            kCVPixelBufferHeightKey as String: 640,
        ])
        item.add(out)
        let p = AVPlayer(playerItem: item)
        p.isMuted = true
        p.actionAtItemEnd = .none
        p.allowsExternalPlayback = false
        p.preventsDisplaySleepDuringVideoPlayback = false
        p.audiovisualBackgroundPlaybackPolicy = .continuesIfPossible
        loop = NotificationCenter.default.addObserver(forName: AVPlayerItem.didPlayToEndTimeNotification, object: item, queue: .main) { [weak p] _ in
            p?.seek(to: .zero)
        }
        file = url
        player = p
        output = out
    }

    private func release() {
        if let loop { NotificationCenter.default.removeObserver(loop) }
        loop = nil
        player?.pause()
        player = nil
        output = nil
        file = nil
        last = nil
        lastAt = .distantPast
        showing = false
    }
}

/** Hosts the window's layer in the drive screen while driving: iOS needs it on screen to open the window. */
struct PipAnchor: View {
    /** Once Start's movement is over ([Moves.settleMs]): making the window's controller takes a moment. */
    @State private var up = false

    var body: some View {
        ZStack {
            if up { PipLayerHost() }
        }
        .frame(width: 2, height: 2)
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
        .ignoresSafeArea()
        .task {
            try? await Task.sleep(nanoseconds: UInt64(Moves.settleMs) * 1_000_000)
            if !Task.isCancelled { up = true }
        }
    }
}

/** The view holding PipController's display layer, a 2-point dot in the top corner. */
private struct PipLayerHost: UIViewRepresentable {
    func makeUIView(context: Context) -> PipHostView { PipHostView() }

    func updateUIView(_ uiView: PipHostView, context: Context) {}

    static func dismantleUIView(_ uiView: PipHostView, coordinator: ()) {
        PipController.shared.detach(uiView)
    }
}

private final class PipHostView: UIView {
    override func didMoveToWindow() {
        super.didMoveToWindow()
        if window != nil { PipController.shared.attach(self) }
    }

    override func layoutSubviews() {
        super.layoutSubviews()
        PipController.shared.layout(self)
    }
}
