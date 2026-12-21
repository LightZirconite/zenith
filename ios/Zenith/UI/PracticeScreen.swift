import SwiftUI

/** The practice's colours (Android's PracticeScreen), the same in the settings' tries. */
enum PracticeColors {
    static let teal = Color(.sRGB, red: 0x30 / 255, green: 0xB0 / 255, blue: 0xC7 / 255, opacity: 1)
    static let orange = Color(.sRGB, red: 0xFF / 255, green: 0x9F / 255, blue: 0x0A / 255, opacity: 1)
    static let red = Color(.sRGB, red: 0xFF / 255, green: 0x69 / 255, blue: 0x61 / 255, opacity: 1)
    static let blue = Color(.sRGB, red: 0x0A / 255, green: 0x84 / 255, blue: 0xFF / 255, opacity: 1)
    static let gray = Color(.sRGB, red: 0x8E / 255, green: 0x8E / 255, blue: 0x93 / 255, opacity: 1)

    /** A vibration's colour by its number of pulses: blue information, orange priority to the right, red too fast. */
    static func buzz(_ pulses: Int) -> Color { pulses >= 3 ? red : pulses == 2 ? orange : blue }
}

/**
 * The driving-test practice's screen (Android's PracticeScreen): the map alone, what comes next,
 * and "Arrêter". No speed, no music, no Canvas, no sound: the phone stays in a pocket, its screen
 * turned off by the proximity sensor, and it vibrates before each junction (Buzzer, from the engine).
 */
struct PracticeScreen: View {
    @State private var model = DriveModel.shared

    var body: some View {
        let practice = model.snapshot?.practice
        ZStack {
            Zen.background.ignoresSafeArea()
            DriveMap(
                snapshot: model.snapshot,
                radars: model.nearbyRadars,
                zones: model.nearbyZones,
                // Low on the screen: the road ahead takes most of it.
                carAt: 0.62,
                lastKnown: model.lastKnown
            )
            // Only the edges fade, under the words at the top and the button at the bottom.
            .overlay {
                LinearGradient(
                    stops: [
                        .init(color: Zen.background.opacity(0.7), location: 0),
                        .init(color: Zen.background.opacity(0), location: 0.2),
                        .init(color: Zen.background.opacity(0), location: 0.74),
                        .init(color: Zen.background.opacity(0.92), location: 1),
                    ],
                    startPoint: .top,
                    endPoint: .bottom
                )
                .allowsHitTesting(false)
            }
            .ignoresSafeArea()
            VStack(spacing: 0) {
                VStack(alignment: .leading, spacing: 8) {
                    PracticeChip(
                        text: model.demo ? "Entraînement au permis · trajet simulé" : "Entraînement au permis · son coupé",
                        dots: [PracticeColors.teal]
                    )
                    if !model.demo, let outage = model.gpsOutage {
                        PracticeChip(text: outage.label, dots: [PracticeColors.orange])
                            .transition(.opacity)
                    }
                    if !model.demo && (model.data.loading || model.data.error != nil) {
                        PracticeChip(text: model.data.error ?? "Chargement des routes…", dots: [PracticeColors.gray])
                            .transition(.opacity)
                    }
                    // What comes next, with as many dots as its vibration has pulses.
                    if let practice, let label = practice.label, practice.pulses > 0 {
                        PracticeChip(
                            text: label + (practice.distanceM >= 0 ? " · \(DriveScreen.Words.distance(practice.distanceM))" : ""),
                            dots: Array(repeating: PracticeColors.buzz(practice.pulses), count: practice.pulses),
                            big: true
                        )
                        .id("\(label)·\(practice.pulses)")
                        .transition(.asymmetric(
                            insertion: .scale(scale: 0.85).combined(with: .opacity),
                            removal: .scale(scale: 0.9).combined(with: .opacity)
                        ))
                    }
                    if practice?.noJunctions == true {
                        PracticeNote(text: "Les carrefours de cette zone ne sont pas encore dans les données de Zenith : pour l'instant, " +
                            "seuls les dangers, les radars et la vitesse font vibrer.")
                    }
                    if !model.demo {
                        PracticeNote(text: "Appels et notifications : iOS ne laisse pas Zenith les couper. Active le mode silencieux et " +
                            "« Ne pas déranger » dans le Centre de contrôle.")
                    }
                }
                .frame(maxWidth: 460, alignment: .leading)
                .frame(maxWidth: .infinity, alignment: .leading)
                .animation(.spring(response: 0.4, dampingFraction: 0.7), value: practice?.label)
                .animation(.easeInOut(duration: 0.25), value: model.gpsOutage)
                .animation(.easeInOut(duration: 0.25), value: model.data)
                Spacer(minLength: 12)
                Text("Une vibration : un carrefour, un stop, un feu, un rond-point, un danger ou un radar.\n" +
                    "Deux : une priorité à droite. Trois : trop vite.")
                    .font(.system(size: 13))
                    .lineSpacing(3)
                    .foregroundStyle(Zen.secondary)
                    .multilineTextAlignment(.center)
                    .fixedSize(horizontal: false, vertical: true)
                    .frame(maxWidth: .infinity)
                    .padding(.bottom, 12)
                Text("Arrêter l'entraînement")
                    .font(.system(size: 18, weight: .semibold))
                    .foregroundStyle(PracticeColors.red)
                    .frame(maxWidth: 460, minHeight: 58)
                    .glass(RoundedRectangle(cornerRadius: 18, style: .continuous))
                    .tap(shape: RoundedRectangle(cornerRadius: 18, style: .continuous), sound: .off, lift: 1.04) {
                        DriveEngine.shared.stopByHand()
                    }
            }
            .padding(.horizontal, 16)
            .padding(.vertical, 12)
        }
    }
}

/** A glass pill: coloured dots (one per pulse for what comes next), then its words on one line. */
private struct PracticeChip: View {
    let text: String
    let dots: [Color]
    var big = false

    var body: some View {
        HStack(spacing: 0) {
            HStack(spacing: 4) {
                ForEach(Array(dots.enumerated()), id: \.offset) { _, color in
                    Circle().fill(color).frame(width: big ? 10 : 8, height: big ? 10 : 8)
                }
            }
            Text(text)
                .font(.system(size: big ? 20 : 13, weight: big ? .semibold : .regular))
                .foregroundStyle(Zen.text)
                .lineLimit(1)
                .minimumScaleFactor(0.7)
                .padding(.leading, big ? 10 : 8)
        }
        .padding(.horizontal, big ? 16 : 12)
        .padding(.vertical, big ? 10 : 6)
        .glass(Capsule())
    }
}

/** A few words on glass, wrapped: something the driver should know about this practice. */
private struct PracticeNote: View {
    let text: String

    var body: some View {
        Text(text)
            .font(.system(size: 13))
            .lineSpacing(3)
            .foregroundStyle(Zen.text)
            .fixedSize(horizontal: false, vertical: true)
            .padding(.horizontal, 14)
            .padding(.vertical, 10)
            .glass(RoundedRectangle(cornerRadius: 16, style: .continuous))
    }
}
