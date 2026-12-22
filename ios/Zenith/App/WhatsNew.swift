import Foundation
import Observation
import SwiftUI

/** The "what's new" window: closed, asking, what changed since the driver's last version, or why it is not there. */
enum WhatsNewState: Equatable {
    case closed
    case loading
    /** [since]: the version the driver had before, when it was not the one just before this one. */
    case shown(version: String, since: String?, sections: [NoteSection])
    case failed(String)
}

/**
 * Port of WhatsNew.kt. What changed since the build the driver had, every one skipped in between
 * included, from the texts kept in the SideStore source (written by the CI from the commit titles,
 * `scripts/release_notes.py`; the core reads them as one). Once after each update, on home, a window
 * says it; the settings open it again. A first install says nothing (everything is new). The text is
 * kept, so the settings show it offline. Main thread.
 */
@MainActor
@Observable
final class WhatsNew {
    static let shared = WhatsNew()

    private(set) var state = WhatsNewState.closed

    private let defaults = UserDefaults.standard
    private static let seenKey = "whats_new_seen"
    // New keys: the earlier ones kept the text of a single build.
    private static let notesKey = "whats_new_text"
    private static let notesForKey = "whats_new_text_for"
    private static let notesSinceKey = "whats_new_text_since"

    private var build: Int { Updater.shared.currentBuild }
    private var version: String { Updater.shared.currentVersion }

    /**
     * After an update, once: opens the window with all that changed since the build seen last.
     * Offline, it waits for the next time home shows; nothing written is let go.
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
        if !notes.sections.isEmpty && state == .closed { state = .shown(version: version, since: notes.since, sections: notes.sections) }
    }

    /** From the settings: the same again, kept or asked now. */
    func open() {
        state = .loading
        Task { @MainActor in
            let notes = await notes()
            guard state == .loading else { return }
            if let notes, !notes.sections.isEmpty {
                state = .shown(version: version, since: notes.since, sections: notes.sections)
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

    /** What changed since the build seen last, kept or from the SideStore source (no line: nothing was written); nil: not reachable now. */
    private func notes() async -> (since: String?, sections: [NoteSection])? {
        if defaults.object(forKey: Self.notesForKey) != nil && defaults.integer(forKey: Self.notesForKey) == build {
            return shown(defaults.string(forKey: Self.notesKey) ?? "", since: defaults.integer(forKey: Self.notesSinceKey))
        }
        guard let app = await Updater.source() else { return nil }
        // Nothing skipped, or nothing known of before: this build alone.
        let seen = defaults.object(forKey: Self.seenKey) == nil ? build : defaults.integer(forKey: Self.seenKey)
        let since = max(0, min(seen, build - 1))
        let text = Updater.notes(app, since: since, upTo: build)
        defaults.set(build, forKey: Self.notesForKey)
        defaults.set(since, forKey: Self.notesSinceKey)
        defaults.set(text, forKey: Self.notesKey)
        // The single build of earlier versions.
        defaults.removeObject(forKey: "whats_new_notes")
        defaults.removeObject(forKey: "whats_new_notes_for")
        return shown(text, since: since)
    }

    private func shown(_ text: String, since: Int) -> (since: String?, sections: [NoteSection]) {
        // Versions are numbered 0.1.N, N the build.
        let line = version.split(separator: ".").dropLast().joined(separator: ".")
        return (since > 0 && since < build - 1 ? "\(line).\(since)" : nil, NoteSection.parse(text))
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
        GlassWindow {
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
                    if case .shown(let version, let since, _) = state {
                        Text("Version \(version)" + (since.map { ", tout depuis ta version \($0)" } ?? ""))
                            .font(.system(size: 13))
                            .foregroundStyle(Zen.dim)
                    }
                }
            }
            // Many versions skipped make a long list: it scrolls, the button stays in sight.
            ViewThatFits(in: .vertical) {
                list
                ScrollView { list }
            }
            Text("Super")
                .font(.system(size: 17, weight: .semibold))
                .foregroundStyle(Zen.onProminent)
                .frame(maxWidth: .infinity, minHeight: 50)
                .glass(RoundedRectangle(cornerRadius: 18, style: .continuous), color: Zen.prominent)
                .tap(shape: RoundedRectangle(cornerRadius: 18, style: .continuous), sound: .close, glow: PressShade, action: onClose)
                .padding(.top, 18)
        }
    }

    private var list: some View {
        VStack(alignment: .leading, spacing: 0) { content }
            .frame(maxWidth: .infinity, alignment: .leading)
    }

    @ViewBuilder
    private var content: some View {
        switch state {
        case .shown(_, _, let sections):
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
