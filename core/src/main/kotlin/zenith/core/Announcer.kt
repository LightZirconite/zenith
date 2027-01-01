package zenith.core

import kotlin.math.roundToInt

/**
 * What the driver chose to hear besides the detection itself (radar ahead, section start).
 */
data class AnnouncePrefs(
    /** "Limite 80" when too fast for the road, away from any radar. */
    val speeding: Boolean = true,
    /** Two falling notes at a radar, the warning if needed, or the average after a section. */
    val passResult: Boolean = true,
    /** "Itinéraire de contrôle sur 12 kilomètres, radar possible". */
    val zones: Boolean = true,
    /** "Passage à niveau dans 300 mètres", "Virage dangereux…", "Attention, enfants…". */
    val hazards: Boolean = true,
    /** "Voiture radar possible sur cette route". */
    val patrols: Boolean = true,
    /** The separate "Ralentis" cue and voice. Approach and progressive beeps are independent. */
    val brake: Boolean = true,
)

/** [cue]: the sound before the voice. [urgent]: changes the driver's speed now, so it goes first and older announcements still queued are dropped. [note]: on screen with or without the voice. */
data class Announcement(val cue: AlertTone, val text: String?, val urgent: Boolean, val note: SoundNote? = null)

/** French spoken texts for alert events. Null for events that stay silent. All of them are recorded ([Speech]). */
object Announcer {
    const val PATROL = "Voiture radar possible sur cette route"

    /** Sound and text for [event] as the driver chose ([prefs]); null when nothing is heard. [inSection]: see [SoundNote.of]. */
    fun plan(event: AlertEvent, prefs: AnnouncePrefs = AnnouncePrefs(), inSection: Boolean = false): Announcement? {
        val cue = when (event) {
            is AlertEvent.Approach -> if (event.radar.type.measuresSpeed) AlertTone.APPROACH else AlertTone.CHIME
            is AlertEvent.SectionStarted -> AlertTone.APPROACH
            is AlertEvent.Brake -> AlertTone.BRAKE.takeIf { prefs.brake }
            is AlertEvent.Overspeed -> AlertTone.OVERSPEED.takeIf { event.level == OverspeedLevel.WARN && prefs.speeding }
            // The notes mark the location, even when the cabin is only possible. Section
            // boundaries have their own announcements, including one tone with the average.
            is AlertEvent.Passed -> AlertTone.PASSED.takeIf {
                prefs.passResult && event.radar.type != RadarType.SECTION_START && event.radar.type != RadarType.SECTION_END
            }
            is AlertEvent.SectionEnded -> AlertTone.PASSED.takeIf { prefs.passResult }
            is AlertEvent.ZoneEntered -> AlertTone.CHIME.takeIf { prefs.zones }
            is AlertEvent.Hazard -> AlertTone.CHIME.takeIf { prefs.hazards && event.kind.spoken != null }
            is AlertEvent.PatrolEntered -> AlertTone.CHIME.takeIf { prefs.patrols }
            is AlertEvent.LimitChanged, is AlertEvent.ZoneLeft -> null
        } ?: return null
        val urgent = event is AlertEvent.Brake || event is AlertEvent.Overspeed || (event is AlertEvent.Passed && event.wouldFlash)
        return Announcement(cue, text(event), urgent, SoundNote.of(event, inSection))
    }

    fun text(event: AlertEvent): String? = when (event) {
        is AlertEvent.Approach -> buildString {
            append(event.radar.type.label)
            append(" dans ").append(spokenDistance(event.distanceM))
            event.limitKmh?.let { append(", limité à ").append(it) }
        }
        is AlertEvent.Brake -> "Ralentis, ${event.limitKmh}"
        is AlertEvent.Passed -> if (event.wouldFlash) {
            "Radar passé à ${event.speedKmh.roundToInt()}, flash probable" +
                if (event.points > 0) ", ${event.points} point" + if (event.points > 1) "s" else "" else ""
        } else {
            null
        }
        is AlertEvent.SectionStarted ->
            if (event.resumed) "Radar tronçon en cours, limite ${event.limitKmh} en moyenne"
            else "Radar tronçon sur ${spokenDistance(event.lengthM)}, limite ${event.limitKmh} en moyenne"
        is AlertEvent.SectionEnded ->
            "Fin du tronçon, ta moyenne : ${event.averageKmh.roundToInt()}" + if (event.wouldFlash) ", trop rapide" else ", c'est bon"
        is AlertEvent.Overspeed -> if (event.level == OverspeedLevel.WARN) "Limite ${event.limitKmh}" else null
        is AlertEvent.LimitChanged -> null
        is AlertEvent.ZoneEntered -> "Itinéraire de contrôle sur ${spokenDistance(event.remainingM)}, radar possible"
        is AlertEvent.ZoneLeft -> null
        is AlertEvent.Hazard -> event.kind.spoken?.let { "$it dans ${spokenDistance(event.distanceM)}" }
        is AlertEvent.PatrolEntered -> PATROL
    }

    /**
     * Distance rounded the way it is said: 50 m steps up to 500 m, 100 m steps up to 1 km, tenths of
     * km up to 2, halves up to 3, then whole kilometres, by 5 from 20 on ("sur 35 kilomètres").
     */
    fun spokenDistance(m: Double): String {
        if (m < 525) return "${(m / 50).roundToInt().coerceAtLeast(1) * 50} mètres"
        if (m < 950) return "${(m / 100).roundToInt() * 100} mètres"
        val step = when {
            m < 2_050 -> 100
            m < 3_250 -> 500
            m < 20_500 -> 1_000
            else -> 5_000
        }
        val tenths = (m / step).roundToInt() * step / 100
        val km = "${tenths / 10}" + if (tenths % 10 == 0) "" else ",${tenths % 10}"
        return "$km kilomètre" + if (tenths >= 20) "s" else ""
    }
}
