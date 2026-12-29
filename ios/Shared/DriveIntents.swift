import AppIntents
import Foundation

// Actions of Zenith for Shortcuts, Siri and the Live Activity's button. iOS gives apps no event
// when the car's Bluetooth or CarPlay connects: a personal automation of the Shortcuts app does
// ("CarPlay connecté" or "Bluetooth : <voiture>", run immediately) and runs "Démarrer la conduite",
// which starts the drive in the background, like Android's car link. One action to start, one to
// stop: whatever launches them, they do what they say. Compiled into the widget extension too (the
// Live Activity's "Arrêter" button), where perform() is never run: iOS runs a LiveActivityIntent in
// the app's process.

/** The car's automation, Siri or any shortcut: the drive starts now, always. */
struct StartDriveIntent: AppIntent, LiveActivityIntent {
    static let title: LocalizedStringResource = "Démarrer la conduite"
    static let description = IntentDescription("Démarre tout de suite les alertes radars de Zenith. C'est aussi l'action à choisir dans une automatisation, quand CarPlay ou le Bluetooth de ta voiture se connecte.")

    func perform() async throws -> some IntentResult {
        #if ZENITH_APP
        await MainActor.run { DriveEngine.shared.startFromShortcut() }
        #endif
        return .result()
    }
}

/** The same to stop. */
struct StopDriveIntent: AppIntent, LiveActivityIntent {
    static let title: LocalizedStringResource = "Arrêter la conduite"
    static let description = IntentDescription("Arrête les alertes radars de Zenith. Facultatif dans une automatisation : garé, Zenith s'arrête tout seul.")

    func perform() async throws -> some IntentResult {
        #if ZENITH_APP
        await MainActor.run { DriveEngine.shared.stopFromShortcut() }
        #endif
        return .result()
    }
}

/** The Live Activity's "Arrêter": the driver's finger, as on the screen. */
struct EndDriveIntent: AppIntent, LiveActivityIntent {
    static let title: LocalizedStringResource = "Arrêter la conduite en cours"
    static let isDiscoverable = false

    func perform() async throws -> some IntentResult {
        #if ZENITH_APP
        await MainActor.run { DriveEngine.shared.stopByHand() }
        #endif
        return .result()
    }
}

/** Earlier versions had an action of its own for the car: the automations made with it still start the drive. */
struct CarConnectedIntent: AppIntent, LiveActivityIntent, DeprecatedAppIntent {
    static let title: LocalizedStringResource = "Voiture connectée"
    static let description = IntentDescription("Ancienne action : elle démarre la conduite, comme « Démarrer la conduite ».")
    static var deprecation: IntentDeprecation<StartDriveIntent> {
        IntentDeprecation(message: "Choisis « Démarrer la conduite » : elle fait la même chose.", replacedBy: StartDriveIntent.self)
    }

    func perform() async throws -> some IntentResult {
        #if ZENITH_APP
        await MainActor.run { DriveEngine.shared.startFromShortcut() }
        #endif
        return .result()
    }
}

/** The same at the car's disconnection: a drive started by hand goes on. */
struct CarDisconnectedIntent: AppIntent, LiveActivityIntent, DeprecatedAppIntent {
    static let title: LocalizedStringResource = "Voiture déconnectée"
    static let description = IntentDescription("Ancienne action : elle arrête la conduite si c'est la voiture qui l'a démarrée.")
    static var deprecation: IntentDeprecation<StopDriveIntent> {
        IntentDeprecation(message: "Choisis « Arrêter la conduite ».", replacedBy: StopDriveIntent.self)
    }

    func perform() async throws -> some IntentResult {
        #if ZENITH_APP
        await MainActor.run {
            DriveEngine.shared.tripEnded()
            DriveEngine.shared.stopIfStartedBy(.car)
        }
        #endif
        return .result()
    }
}

/** The Live Activity's « Ignorer »: nothing more of this radar for the drive under way. */
struct IgnoreRadarIntent: AppIntent, LiveActivityIntent {
    static let title: LocalizedStringResource = "Ignorer le radar"
    /** Only the Live Activity's button: it needs the radar's id. */
    static let isDiscoverable = false

    @Parameter(title: "Radar")
    var radar: String

    init() {}

    init(radar: String) {
        self.radar = radar
    }

    func perform() async throws -> some IntentResult {
        #if ZENITH_APP
        let id = radar
        await MainActor.run { DriveEngine.shared.ignore(id) }
        #endif
        return .result()
    }
}

/** « Annuler », just after: the radar alerts again. */
struct RestoreRadarIntent: AppIntent, LiveActivityIntent {
    static let title: LocalizedStringResource = "Ne plus ignorer le radar"
    static let isDiscoverable = false

    func perform() async throws -> some IntentResult {
        #if ZENITH_APP
        await MainActor.run { DriveEngine.shared.restoreIgnored() }
        #endif
        return .result()
    }
}
