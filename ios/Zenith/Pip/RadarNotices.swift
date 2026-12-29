import UIKit
import UserNotifications
import ZenithCore

/**
 * The radar being announced as a silent notification with « Ignorer », on an iPhone without the
 * Live Activity ([LiveActivityManager.installed]): over Waze and on the lock screen (core
 * RadarNotice says when). Main thread.
 */
final class RadarNotices {
    static let shared = RadarNotices()

    static let ignore = "radar-ignore"
    private static let id = "radar"

    private var notice: RadarNotice?

    func start() {
        notice = Bridge.shared.radarNotice()
        let button = UNNotificationAction(identifier: Self.ignore, title: "Ignorer", options: [])
        let category = UNNotificationCategory(identifier: Self.id, actions: [button], intentIdentifiers: [], options: [])
        UNUserNotificationCenter.current().setNotificationCategories([category])
    }

    func update(_ s: Snapshot?) {
        guard let notice else { return }
        let radar = s?.alerts.first?.radar
        let inFront = MainActor.assumeIsolated { UIApplication.shared.applicationState == .active }
        switch Bridge.shared.radarNoticeStep(notice: notice, radar: radar?.id ?? "", inFront: inFront) {
        case 1: if let radar { post(radar, road: s?.roadName) }
        case -1: remove()
        default: break
        }
    }

    func end() {
        guard notice != nil else { return }
        notice = nil
        remove()
    }

    /** « Ignorer » touched on [notification]. */
    func ignored(_ notification: UNNotification) {
        if let radar = notification.request.content.userInfo[Self.id] as? String { DriveEngine.shared.ignore(radar) }
        remove()
    }

    private func post(_ radar: RadarInfo, road: String?) {
        let content = UNMutableNotificationContent()
        content.title = radar.label
        content.body = Bridge.shared.radarNoticeText(limitKmh: Int32(radar.limitKmh ?? -1), road: road ?? "")
        content.categoryIdentifier = Self.id
        content.userInfo = [Self.id: radar.id]
        UNUserNotificationCenter.current().add(UNNotificationRequest(identifier: Self.id, content: content, trigger: nil))
    }

    private func remove() {
        let center = UNUserNotificationCenter.current()
        center.removePendingNotificationRequests(withIdentifiers: [Self.id])
        center.removeDeliveredNotifications(withIdentifiers: [Self.id])
    }
}
