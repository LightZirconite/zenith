import SwiftUI
import UIKit
import UserNotifications

@main
struct ZenithApp: App {
    @UIApplicationDelegateAdaptor(AppDelegate.self) private var appDelegate
    @Environment(\.scenePhase) private var phase
    @AppStorage(Appearance.key) private var appearance = Appearance.system.rawValue

    var body: some Scene {
        WindowGroup {
            RootView()
                .onAppear { Appearance.apply(appearance) }
                .onOpenURL { LiveContainer.open($0) }
                .onChange(of: appearance) { _, value in Appearance.apply(value) }
                .onChange(of: phase) { _, value in
                    if value == .active { Appearance.apply(appearance) }
                }
                .task(id: appearance) {
                    guard appearance == Appearance.system.rawValue else { return }
                    while !Task.isCancelled {
                        let seconds = 60 - Date().timeIntervalSince1970.truncatingRemainder(dividingBy: 60)
                        do { try await Task.sleep(nanoseconds: UInt64(seconds * 1_000_000_000)) }
                        catch { return }
                        if phase == .active || DriveModel.shared.running { Appearance.apply(appearance) }
                    }
                }
        }
    }
}

/**
 * Launch, including a background relaunch by a significant location change (the motion start
 * watches again at once, and picks up a drive iOS had cut), and notifications shown even while
 * Zenith is in front.
 */
final class AppDelegate: NSObject, UIApplicationDelegate, UNUserNotificationCenterDelegate {
    func application(_ application: UIApplication, didFinishLaunchingWithOptions launchOptions: [UIApplication.LaunchOptionsKey: Any]? = nil) -> Bool {
        CrashGuard.shared.install()
        UNUserNotificationCenter.current().delegate = self
        UiSound.prepare()
        AlertSounds.prewarm()
        if SettingsStore.shared.flies { WarpSound.shared.prepare() }
        MotionStarter.shared.sync()
        // A Live Activity left by a killed app goes away at once.
        if !DriveModel.shared.running { LiveActivityManager.shared.end() }
        return true
    }

    /**
     * Swiped away during a drive: the drive ends properly (GPX, volume put back, music given back)
     * and the Live Activity goes from the lock screen instead of staying frozen. iOS gives a few
     * seconds at most: the Live Activity is waited for one.
     */
    func applicationWillTerminate(_ application: UIApplication) {
        if DriveEngine.shared.running { DriveEngine.shared.stop() } else { LiveActivityManager.shared.end() }
        DriveEngine.shared.putAway()
        AudioFocus.shared.shutdown()
        LiveActivityManager.shared.waitForEnd(seconds: 1)
    }

    func userNotificationCenter(_ center: UNUserNotificationCenter, willPresent notification: UNNotification) async -> UNNotificationPresentationOptions {
        [.banner, .sound]
    }

    /**
     * "Zenith s'est arrêté" touched: the drive iOS had cut goes on. The update asked for at the arrival:
     * handed to BariStore. « Ignorer » on a radar's notification ([RadarNotices]). The other notifications only open Zenith.
     */
    func userNotificationCenter(_ center: UNUserNotificationCenter, didReceive response: UNNotificationResponse, withCompletionHandler completionHandler: @escaping () -> Void) {
        let touched = response.notification.request.identifier
        DispatchQueue.main.async {
            if response.actionIdentifier == RadarNotices.ignore { RadarNotices.shared.ignored(response.notification) }
            if touched == DriveEngine.cutNotice { DriveEngine.shared.resumeFromNotice() }
            if touched == Updater.notice { Updater.shared.installFromNotice() }
            completionHandler()
        }
    }
}
