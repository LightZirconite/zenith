package zenith.core

import kotlin.math.roundToInt

/**
 * Why a sound was just heard, in a few words on screen, with or without speech.
 * Only for the sounds nothing on screen explains yet: a radar ahead, "Ralentis", a section or a pass
 * already have the alert island ([Island]), a lost position has its chip. [warn]: the driver goes too fast.
 */
data class SoundNote(val text: String, val warn: Boolean = false) {
    companion object {
        /** How long it stays. */
        const val SHOWN_MS = 4_000L

        /** [inSection]: the island follows an average-speed section, which hides the dangers and passes on the way. */
        fun of(event: AlertEvent, inSection: Boolean): SoundNote? = when (event) {
            is AlertEvent.Overspeed -> SoundNote("Trop vite : limite ${event.limitKmh}", warn = true).takeIf { event.level == OverspeedLevel.WARN }
            is AlertEvent.ZoneEntered -> SoundNote("Itinéraire de contrôle sur ${distance(event.remainingM)}")
            is AlertEvent.PatrolEntered -> SoundNote("Voiture radar possible ici")
            is AlertEvent.SectionEnded -> SoundNote("Fin du tronçon : ${event.averageKmh.roundToInt()} de moyenne", warn = event.wouldFlash)
            is AlertEvent.Hazard -> SoundNote("${event.kind.label} dans ${distance(event.distanceM)}").takeIf { inSection }
            is AlertEvent.Passed -> when {
                !inSection -> null
                event.wouldFlash -> SoundNote("Trop vite au radar", warn = true)
                else -> SoundNote("Radar passé")
            }
            is AlertEvent.Approach, is AlertEvent.Brake, is AlertEvent.SectionStarted, is AlertEvent.LimitChanged, is AlertEvent.ZoneLeft -> null
        }

        /** The position is back; missing, its chip says so for as long as it is. */
        fun of(say: GpsLossVoice.Say): SoundNote? =
            SoundNote(say.text).takeIf { say == GpsLossVoice.Say.BACK || say == GpsLossVoice.Say.FOUND }

        fun rain(raining: Boolean) = SoundNote(RainDetector.spoken(raining))

        /** As the voice says it, shorter: "300 m", "12 km". */
        private fun distance(m: Double) =
            Announcer.spokenDistance(m).replace("kilomètres", "km").replace("kilomètre", "km").replace("mètres", "m")
    }
}
