import Foundation
import Observation
import SwiftUI

/** The "what's new" window: closed, asking for the notes, the notes of a version, or why they are not there. */
enum WhatsNewState: Equatable {
    case closed
    case loading
    case shown(version: String, sections: [NoteSection])
    case failed(String)
}

/**
 * Port of WhatsNew.kt. What the installed build brings, from its entry in the SideStore source
 * (the CI writes it from the commit titles, `scripts/release_notes.py`; the core reads it). Once
 * after each update, on home, a window says it; the settings open it again. A first install says
 * nothing (everything is new). The text is kept, so the settings show it offline. Main thread.
 */
@MainActor
@Observable
final class WhatsNew {
    static let shared = WhatsNew()

    private(set) var state = WhatsNewState.closed

    private let defaults = UserDefaults.standard
    private static let seenKey = "whats_new_seen"
    private static let notesKey = "whats_new_notes"
    private static let notesForKey = "whats_new_notes_for"

    private var build: Int { Updater.shared.currentBuild }
    private var version: String { Updater.shared.currentVersion }

    /**
     * After an update, once: opens the window with this build's notes. Offline, it waits for the
     * next time home shows; a build without notes (gone from the source) is let go.
     */
    func afterUpdate() async {
        guard defaults.object(forKey: Self.seenKey) != nil else {
            // First install: nothing to tell, everything is new.
            defaults.set(build, forKey: Self.seenKey)
            return
        }
        guard defaults.integer(forKey: Self.seenKey) < build, state == .closed else { return }
        guard let notes = await notes() else { return }
        defaults.set(build, forKey: Self.seenKey)
        if !notes.isEmpty && state == .closed { state = .shown(version: version, sections: notes) }
    }

    /** From the settings: this build's notes, kept or asked now. */
    func open() {
        state = .loading
        Task { @MainActor in
            let notes = await notes()
            guard state == .loading else { return }
            if let notes, !notes.isEmpty {
                state = .shown(version: version, sections: notes)
            } else if notes == nil {
                state = .failed("Impossible de lire les nouveautés : vérifie la connexion et réessaie.")
            } else {
                state = .failed("Pas de notes pour cette version (\(version)).")
            }
        }
    }

    func close() {
        state = .closed
    }

    /** This build's sections, kept or from the SideStore source; empty: it has none; nil: not reachable now. */
    private func notes() async -> [NoteSection]? {
        if defaults.object(forKey: Self.notesForKey) != nil && defaults.integer(forKey: Self.notesForKey) == build {
            return NoteSection.parse(defaults.string(forKey: Self.notesKey) ?? "")
        }
        var request = URLRequest(url: Updater.sourceURL, cachePolicy: .reloadIgnoringLocalCacheData, timeoutInterval: 20)
        request.setValue("Zenith", forHTTPHeaderField: "User-Agent")
        guard let answer = try? await URLSession.shared.data(for: request),
              (answer.1 as? HTTPURLResponse)?.statusCode == 200,
              let json = try? JSONSerialization.jsonObject(with: answer.0) as? [String: Any],
              let app = (json["apps"] as? [[String: Any]])?.first,
              let versions = app["versions"] as? [[String: Any]] else { return nil }
        // Only the latest builds are listed: an older one finds nothing, and says nothing.
        let mine = versions.first { Int($0["buildVersion"] as? String ?? "") == build }
        let text = mine?["localizedDescription"] as? String ?? ""
        defaults.set(build, forKey: Self.notesForKey)
        defaults.set(text, forKey: Self.notesKey)
        return NoteSection.parse(text)
    }
}

/** What a version brings: its sections, as short lists. */
struct NoteList: View {
    let sections: [NoteSection]

    var body: some View {
        ForEach(sections) { section in
            Text(section.title.uppercased())
                .font(.system(size: 12, weight: .semibold))
                .kerning(0.6)
                .foregroundStyle(Zen.dim)
                .padding(.top, 14)
            ForEach(Array(section.items.enumerated()), id: \.offset) { _, item in
                HStack(alignment: .firstTextBaseline, spacing: 9) {
                    Text(verbatim: "•")
                        .font(.system(size: 15, weight: .bold))
                        .foregroundStyle(Color(.sRGB, red: 0x0A / 255, green: 0x84 / 255, blue: 0xFF / 255, opacity: 1))
                    Text(item)
                        .font(.system(size: 15))
                        .foregroundStyle(Zen.text.opacity(0.88))
                        .fixedSize(horizontal: false, vertical: true)
                }
                .padding(.top, 7)
            }
        }
    }
}

/**
 * The window (port of WhatsNewWindow in Onboarding.kt): a glass card rising over a dim veil, the
 * sections as short lists; a loading or offline line when the notes are not there yet.
 */
struct WhatsNewWindow: View {
    let state: WhatsNewState
    let onClose: () -> Void

    var body: some View {
        ZStack(alignment: .bottom) {
            Color.black.opacity(0.55).ignoresSafeArea()
                .contentShape(Rectangle())
                .onTapGesture {}
            VStack(alignment: .leading, spacing: 0) {
                HStack(spacing: 12) {
                    Image(systemName: "sparkles")
                        .font(.system(size: 16, weight: .bold))
                        .foregroundStyle(.white)
                        .frame(width: 34, height: 34)
                        .background(Circle().fill(Color(.sRGB, red: 0x0A / 255, green: 0x84 / 255, blue: 0xFF / 255, opacity: 1)))
                    VStack(alignment: .leading, spacing: 1) {
                        Text("Nouveautés")
                            .font(.system(size: 20, weight: .bold))
                            .foregroundStyle(Zen.text)
                        if case .shown(let version, _) = state {
                            Text("Version \(version)")
                                .font(.system(size: 13))
                                .foregroundStyle(Zen.dim)
                        }
                    }
                }
                ScrollView {
                    VStack(alignment: .leading, spacing: 0) { content }
                        .frame(maxWidth: .infinity, alignment: .leading)
                }
                .scrollBounceBehavior(.basedOnSize)
                .frame(maxHeight: 420)
                Text("Super")
                    .font(.system(size: 17, weight: .semibold))
                    .foregroundStyle(Zen.onProminent)
                    .frame(maxWidth: .infinity, minHeight: 50)
                    .glass(RoundedRectangle(cornerRadius: 18, style: .continuous), color: Zen.prominent)
                    .tap(shape: RoundedRectangle(cornerRadius: 18, style: .continuous), sound: .close, glow: PressShade, action: onClose)
                    .padding(.top, 18)
            }
            .padding(20)
            .glass(RoundedRectangle(cornerRadius: 28, style: .continuous))
            .frame(maxWidth: 520)
            .padding(.horizontal, 16)
            .padding(.bottom, 12)
            .transition(.move(edge: .bottom).combined(with: .scale(scale: 0.9)).combined(with: .opacity))
        }
        .onAppear { UiSound.play(.open) }
    }

    @ViewBuilder
    private var content: some View {
        switch state {
        case .shown(_, let sections):
            NoteList(sections: sections)
        case .failed(let message):
            Text(message)
                .font(.system(size: 15))
                .foregroundStyle(Zen.text.opacity(0.8))
                .fixedSize(horizontal: false, vertical: true)
                .padding(.top, 12)
        default:
            Text("Lecture des nouveautés…")
                .font(.system(size: 15))
                .foregroundStyle(Zen.dim)
                .padding(.top, 12)
        }
    }
}
