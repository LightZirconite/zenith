import SwiftUI
import UIKit
import UIKit.UIGestureRecognizerSubclass

/**
 * Sees each finger land on the screen, wherever it lands, and leaves the touch to what is under it:
 * the screen at rest is lit again by a touch that still does what it does (DriveScreen.kt, its pointerInput).
 */
struct TouchWatch: UIViewRepresentable {
    let onTouch: () -> Void

    func makeUIView(context: Context) -> TouchWatchView {
        let view = TouchWatchView()
        view.isUserInteractionEnabled = false
        return view
    }

    func updateUIView(_ view: TouchWatchView, context: Context) { view.spy.onTouch = onTouch }
}

/** Nothing to see: it only takes the recognizer to its window. */
final class TouchWatchView: UIView {
    fileprivate let spy = TouchSpy()

    override func didMoveToWindow() {
        super.didMoveToWindow()
        spy.view?.removeGestureRecognizer(spy)
        window?.addGestureRecognizer(spy)
    }
}

/** Gives up as soon as it has seen the finger: it takes nothing from the other gestures. */
private final class TouchSpy: UIGestureRecognizer {
    var onTouch: () -> Void = {}

    init() {
        super.init(target: nil, action: nil)
        cancelsTouchesInView = false
        delaysTouchesEnded = false
    }

    override func touchesBegan(_ touches: Set<UITouch>, with event: UIEvent) {
        super.touchesBegan(touches, with: event)
        onTouch()
        state = .failed
    }
}
