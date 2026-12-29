// Port of app/src/main/kotlin/zenith/app/MapMarks.kt, and of core/Puck.kt's CarMark.
import CoreLocation
import UIKit

/** What stands on the map, drawn once: the same on the online map ([DriveMap]) and on ours ([SimpleMap]). Main thread. */
enum MapMarks {
    static let accent = mapColor(0x0A84FF)
    static let puck = puckImage()
    static let dot = dotImage()
    static let beam = beamImage()
    /** Under the car. */
    static let glow = light(accent.withAlphaComponent(0.4), radius: 22)
    private static var pins: [String: UIImage] = [:]
    private static var halos: [RadarKind: UIImage] = [:]

    /** A radar's pin, [limit] the driver's; [active]: alerting. */
    static func pin(_ r: RadarInfo, limit: Int?, active: Bool) -> UIImage {
        let name = pinName(r, limit: limit, active: active)
        if let made = pins[name] { return made }
        let made = radarPin(color: mapColor(radarRGB(r.kind)), limit: limit, active: active)
        pins[name] = made
        return made
    }

    /** One name for each picture of [pin]. */
    static func pinName(_ r: RadarInfo, limit: Int?, active: Bool) -> String {
        "pin-\(radarColorHex(r.kind).dropFirst())-\(limit.map(String.init) ?? "x")-\(active ? 1 : 0)"
    }

    /** The light on the road, where a radar of this kind stands. */
    static func halo(_ kind: RadarKind) -> UIImage {
        if let made = halos[kind] { return made }
        let made = light(mapColor(radarRGB(kind)).withAlphaComponent(0.5), radius: 14)
        halos[kind] = made
        return made
    }

    /** A soft round light lying on the road. */
    private static func light(_ color: UIColor, radius: CGFloat) -> UIImage {
        UIGraphicsImageRenderer(size: CGSize(width: 2 * radius, height: 2 * radius)).image { context in
            let c = CGPoint(x: radius, y: radius)
            let colors = [color.cgColor, color.withAlphaComponent(0).cgColor] as CFArray
            if let gradient = CGGradient(colorsSpace: CGColorSpaceCreateDeviceRGB(), colors: colors, locations: [0, 1]) {
                context.cgContext.drawRadialGradient(gradient, startCenter: c, startRadius: 0, endCenter: c, endRadius: radius, options: [])
            }
        }
    }

    /** Arrow pointing up: blue body, white outline, soft blue glow. */
    private static func puckImage() -> UIImage {
        let side: CGFloat = 40
        return UIGraphicsImageRenderer(size: CGSize(width: side, height: side)).image { context in
            let path = UIBezierPath()
            path.move(to: CGPoint(x: side * 0.5, y: side * 0.12))
            path.addLine(to: CGPoint(x: side * 0.82, y: side * 0.86))
            path.addLine(to: CGPoint(x: side * 0.5, y: side * 0.68))
            path.addLine(to: CGPoint(x: side * 0.18, y: side * 0.86))
            path.close()
            let cg = context.cgContext
            cg.saveGState()
            cg.setShadow(offset: .zero, blur: side * 0.08, color: accent.withAlphaComponent(CGFloat(0xAA) / 255).cgColor)
            accent.setFill()
            path.fill()
            cg.restoreGState()
            path.lineJoinStyle = .round
            path.lineWidth = side * 0.07
            UIColor.white.setStroke()
            path.stroke()
        }
    }

    /**
     * A radar's pin, standing on the map: a limit sign (white disc, ring in the radar's colour, its
     * limit inside, or a camera when it has none) on a short pointer down to the road, softly
     * shadowed; [active] (alerting) a third larger.
     */
    private static func radarPin(color: UIColor, limit: Int?, active: Bool) -> UIImage {
        let k: CGFloat = active ? 1.3 : 1
        let w = 34 * k
        let h = 46 * k
        return UIGraphicsImageRenderer(size: CGSize(width: w, height: h)).image { context in
            let cg = context.cgContext
            let cx = w / 2
            let r = 13 * k
            let cy = 3 * k + r
            // The pointer, from under the sign down to the road.
            let pointer = UIBezierPath()
            pointer.move(to: CGPoint(x: cx - r * 0.42, y: cy + r * 0.7))
            pointer.addLine(to: CGPoint(x: cx, y: h - 2 * k))
            pointer.addLine(to: CGPoint(x: cx + r * 0.42, y: cy + r * 0.7))
            pointer.close()
            cg.saveGState()
            cg.setShadow(offset: CGSize(width: 0, height: k), blur: 2 * k, color: UIColor.black.withAlphaComponent(0.27).cgColor)
            color.setFill()
            pointer.fill()
            cg.restoreGState()
            cg.saveGState()
            cg.setShadow(offset: CGSize(width: 0, height: 1.2 * k), blur: 3 * k, color: UIColor.black.withAlphaComponent(0.4).cgColor)
            UIColor.white.setFill()
            cg.fillEllipse(in: CGRect(x: cx - r, y: cy - r, width: 2 * r, height: 2 * r))
            cg.restoreGState()
            let ring = r * 0.24
            color.setStroke()
            cg.setLineWidth(ring)
            cg.strokeEllipse(in: CGRect(x: cx - r + ring / 2, y: cy - r + ring / 2, width: 2 * r - ring, height: 2 * r - ring))
            if let limit {
                let text = "\(limit)" as NSString
                let font = UIFont.systemFont(ofSize: r * (limit >= 100 ? 0.78 : 0.95), weight: .bold)
                let attributes: [NSAttributedString.Key: Any] = [.font: font, .foregroundColor: UIColor.black]
                let size = text.size(withAttributes: attributes)
                text.draw(at: CGPoint(x: cx - size.width / 2, y: cy - size.height / 2), withAttributes: attributes)
            } else {
                // No limit known (red light, level crossing…): a little camera in the radar's colour.
                color.setFill()
                UIBezierPath(roundedRect: CGRect(x: cx - r * 0.5, y: cy - r * 0.3, width: r, height: r * 0.64), cornerRadius: r * 0.12).fill()
                UIBezierPath(rect: CGRect(x: cx - r * 0.18, y: cy - r * 0.44, width: r * 0.36, height: r * 0.16)).fill()
                UIColor.white.setFill()
                cg.fillEllipse(in: CGRect(x: cx - r * 0.19, y: cy + r * 0.02 - r * 0.19, width: r * 0.38, height: r * 0.38))
            }
        }
    }

    /** The still position: a blue dot in a white ring, softly shadowed. */
    private static func dotImage() -> UIImage {
        let side: CGFloat = 26
        return UIGraphicsImageRenderer(size: CGSize(width: side, height: side)).image { context in
            let cg = context.cgContext
            let c = side / 2
            cg.saveGState()
            cg.setShadow(offset: .zero, blur: side * 0.12, color: UIColor.black.withAlphaComponent(0.53).cgColor)
            UIColor.white.setFill()
            cg.fillEllipse(in: CGRect(x: c - side * 0.36, y: c - side * 0.36, width: side * 0.72, height: side * 0.72))
            cg.restoreGState()
            mapColor(0x0A84FF).setFill()
            cg.fillEllipse(in: CGRect(x: c - side * 0.27, y: c - side * 0.27, width: side * 0.54, height: side * 0.54))
        }
    }

    /** The beam pointing up from the middle: a 60° cone of blue light fading outwards. */
    private static func beamImage() -> UIImage {
        let side: CGFloat = 120
        return UIGraphicsImageRenderer(size: CGSize(width: side, height: side)).image { context in
            let cg = context.cgContext
            let c = CGPoint(x: side / 2, y: side / 2)
            let cone = UIBezierPath()
            cone.move(to: c)
            // Up is -90°: the cone from -120° to -60°.
            cone.addArc(withCenter: c, radius: side / 2, startAngle: -.pi * 2 / 3, endAngle: -.pi / 3, clockwise: true)
            cone.close()
            cg.addPath(cone.cgPath)
            cg.clip()
            let blue = mapColor(0x0A84FF)
            let colors = [blue.withAlphaComponent(0.6).cgColor, blue.withAlphaComponent(0.33).cgColor, blue.withAlphaComponent(0).cgColor] as CFArray
            if let gradient = CGGradient(colorsSpace: CGColorSpaceCreateDeviceRGB(), colors: colors, locations: [0, 0.45, 1]) {
                cg.drawRadialGradient(gradient, startCenter: c, startRadius: 0, endCenter: c, endRadius: side / 2, options: [])
            }
        }
    }
}

/** 0xRRGGBB as an opaque colour, for the map. */
func mapColor(_ rgb: UInt32) -> UIColor {
    UIColor(
        red: CGFloat((rgb >> 16) & 0xFF) / 255,
        green: CGFloat((rgb >> 8) & 0xFF) / 255,
        blue: CGFloat(rgb & 0xFF) / 255,
        alpha: 1
    )
}

/**
 * How the car is drawn on the maps (core CarMark): an arrow on the move, a dot when still with a beam
 * towards where the phone looks, pale while only its last known position is known; from one to the
 * other, eased. Moved on by whichever map draws ([step]). Main thread; times are the system's uptime.
 */
final class CarMark: NSObject, CLLocationManagerDelegate {
    private var arrow = false
    /** Only the phone's last known position so far. */
    private var provisional = true
    /** 1 = the dot, 0 = the arrow. */
    private var dotness = 1.0
    /** Which way the phone looks (true north), only while the dot shows on a visible screen. */
    private var compass: CLLocationManager?
    private var beamTarget: Double?
    private var beamAt: TimeInterval = 0
    private var beamNow: Double?
    private var beamShown = 0.0
    private var lastStep: TimeInterval = 0
    /** A map shows it; Zenith is behind another app. */
    private var shown = false
    private var inBackground = false

    /** No compass reading for this long: the beam fades away. */
    private static let beamStale: TimeInterval = 2

    var arrowAlpha: Double { 1 - dotness }
    var dotAlpha: Double { dotness * (provisional ? 0.55 : 1) }
    var beamAlpha: Double { beamShown * (provisional ? 0.6 : 1) }
    /** By half a degree: less would not show, and would have the map draw itself again. */
    var beamDeg: Double { ((beamNow ?? 0) * 2).rounded() / 2 }

    /** The map is on screen, or no more. */
    func show(_ on: Bool) {
        guard on != shown else { return }
        shown = on
        let center = NotificationCenter.default
        if on {
            inBackground = UIApplication.shared.applicationState == .background
            center.addObserver(self, selector: #selector(wentAway), name: UIApplication.didEnterBackgroundNotification, object: nil)
            center.addObserver(self, selector: #selector(cameBack), name: UIApplication.willEnterForegroundNotification, object: nil)
        } else {
            center.removeObserver(self)
        }
        updateCompass()
    }

    func follow(_ s: Snapshot) {
        provisional = false
        let was = arrow
        arrow = Cockpit.puckArrow(speedKmh: s.speedKmh, headingKnown: s.headingDeg != nil, wasArrow: arrow)
        if arrow != was { updateCompass() }
    }

    /** Moves on to [t]. */
    func step(at t: TimeInterval) {
        let dt = lastStep == 0 ? 0.016 : min(max(t - lastStep, 0), 0.2)
        lastStep = t
        // Arrow and dot melt into each other (a quarter of a second); the beam shows only with a
        // fresh compass reading.
        let melt = 1 - exp(-dt / 0.25)
        dotness = Self.ease(dotness, arrow ? 0 : 1, melt)
        if let target = beamTarget { beamNow = Cockpit.compassEase(from: beamNow, target: target, dtMs: Int64(dt * 1_000)) }
        beamShown = Self.ease(beamShown, beamTarget != nil && t - beamAt < Self.beamStale ? dotness : 0, melt)
        if let compass {
            let o = Self.headingOrientation()
            if compass.headingOrientation != o { compass.headingOrientation = o }
        }
    }

    /** There once near, so that what is still stops being drawn again. */
    private static func ease(_ from: Double, _ to: Double, _ k: Double) -> Double {
        abs(to - from) < 0.01 ? to : from + (to - from) * k
    }

    // MARK: Compass

    private func updateCompass() {
        let wanted = shown && !arrow && !inBackground && CLLocationManager.headingAvailable()
        if wanted && compass == nil {
            let m = CLLocationManager()
            m.delegate = self
            m.headingFilter = 2
            m.headingOrientation = Self.headingOrientation()
            m.startUpdatingHeading()
            compass = m
        } else if !wanted {
            compass?.stopUpdatingHeading()
            compass?.delegate = nil
            compass = nil
        }
    }

    /** iOS turns the heading to the screen's way (landscape): the top of the picture. */
    private static func headingOrientation() -> CLDeviceOrientation {
        let scene = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.first
        switch scene?.effectiveGeometry.interfaceOrientation {
        case .landscapeLeft: return .landscapeRight
        case .landscapeRight: return .landscapeLeft
        case .portraitUpsideDown: return .portraitUpsideDown
        default: return .portrait
        }
    }

    func locationManager(_ manager: CLLocationManager, didUpdateHeading newHeading: CLHeading) {
        guard newHeading.headingAccuracy >= 0 else { return }
        beamTarget = newHeading.trueHeading >= 0 ? newHeading.trueHeading : newHeading.magneticHeading
        beamAt = ProcessInfo.processInfo.systemUptime
    }

    func locationManagerShouldDisplayHeadingCalibration(_ manager: CLLocationManager) -> Bool { false }

    @objc private func wentAway() {
        inBackground = true
        updateCompass()
    }

    @objc private func cameBack() {
        inBackground = false
        updateCompass()
    }
}
